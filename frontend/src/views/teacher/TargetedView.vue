<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi, guideApi } from '@/api'
import { describeLoadError } from '@/composables/useLoadState'

const loading = ref(false)
const loadError = ref('')
const poolTotal = ref(0)
const weakPoints = ref([])
const questions = ref([])
const classes = ref([])
const pointOptions = ref([])
const guideVersions = ref([])
const threshold = ref(60)
const basis = ref('')
const form = reactive({ name: '', description: '', deadline: '', classId: '', guideVersion: '', questionIds: [] })
const publishing = ref(false)

const canPublish = computed(() => weakPoints.value.length > 0 && !publishing.value)

function pointName(pointId) {
  const point = pointOptions.value.find((p) => p.pointId === pointId)
  return point?.name || ''
}

// 后端返回结构化知识点（pointId/pointName/bestScore）；Mock 可能只返回字符串，这里统一兜底。
function normalizePoints(raw) {
  return (Array.isArray(raw) ? raw : []).map((item) => {
    if (item && typeof item === 'object') {
      const pointId = item.pointId || item.id || ''
      return {
        pointId,
        name: item.pointName || item.name || pointName(pointId) || '未知知识点',
        bestScore: item.bestScore ?? item.score ?? item.latestScore ?? null
      }
    }
    return { pointId: String(item || ''), name: pointName(item) || String(item || ''), bestScore: null }
  })
}

async function loadClasses() {
  try {
    classes.value = (await teacherApi.classes()) || []
    if (!form.classId && classes.value.length) form.classId = classes.value[0].classId
  } catch (e) { /* 拦截器已提示 */ }
}
async function loadPointOptions() {
  try {
    pointOptions.value = (await teacherApi.points({ page: 1, size: 200 })).records || []
  } catch (e) { /* 拦截器已提示 */ }
}
async function loadGuides() {
  const g = await guideApi.list().catch(() => ({ versions: [] }))
  guideVersions.value = g.versions || []
}
async function load() {
  loading.value = true
  try {
    const params = {}
    if (form.classId) params.classId = form.classId
    const [r, pool] = await Promise.all([
      teacherApi.targeted(params),
      teacherApi.questions({ page: 1, size: 1 }).catch(() => null)
    ])
    loadError.value = ''
    weakPoints.value = normalizePoints(r.points)
    questions.value = r.questions || []
    poolTotal.value = Number(pool?.total ?? pool?.records?.length ?? 0)
    threshold.value = Number(r.threshold ?? r.weakThreshold ?? r.scoreThreshold ?? 60)
    basis.value = r.basis || r.reason || r.recommendBasis || r.rule || ''
  } catch (e) {
    loadError.value = describeLoadError(e, '针对性练习加载失败，请重试')
    weakPoints.value = []
    questions.value = []
  } finally { loading.value = false }
}
async function onPublish() {
  if (publishing.value) return
  if (!form.classId) { ElMessage.warning('请选择班级'); return }
  // 与后端保持一致：没有薄弱知识点时不推荐题目，也不应发布针对性练习。
  if (weakPoints.value.length === 0) { ElMessage.warning('本班暂无薄弱知识点，无需发布针对性练习'); return }
  if (form.questionIds.length === 0) { ElMessage.warning('请选择题目'); return }
  if (!form.deadline) { ElMessage.warning('请选择截止时间'); return }
  if (!form.guideVersion) { ElMessage.warning('请选择指南版本'); return }
  publishing.value = true
  try {
    await teacherApi.saveExercise({
      name: form.name || '针对性练习',
      description: form.description,
      deadline: form.deadline,
      allowRedo: true,
      guideVersion: form.guideVersion,
      classId: form.classId,
      questionIds: form.questionIds,
      publish: true,
      // 后端据此重新校验薄弱知识点；requestId 防止连点生成重复任务
      targeted: true,
      requestId: 'targeted-' + Date.now()
    })
    ElMessage.success('针对性练习已发布（指南版本 ' + form.guideVersion + '）')
  } catch (e) { /* 拦截器已提示 */ } finally { publishing.value = false }
}
onMounted(async () => {
  await loadClasses()
  await Promise.all([loadPointOptions(), loadGuides()])
  await load()
})
</script>

<template>
  <div v-loading="loading">
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="head">
          <span class="title">薄弱知识点（按最好成绩升序）</span>
          <el-tag size="small" type="info">薄弱阈值 {{ threshold }} 分</el-tag>
        </div>
      </template>
      <el-form inline>
        <el-form-item label="班级">
          <el-select v-model="form.classId" style="width: 180px;" @change="load">
            <el-option v-for="c in classes" :key="c.classId" :label="c.name || c.classCode" :value="c.classId" />
          </el-select>
        </el-form-item>
        <el-form-item label="指南版本">
          <el-select v-model="form.guideVersion" placeholder="请选择指南版本" style="width: 220px;">
            <el-option v-for="g in guideVersions" :key="g.version"
              :label="g.version + (g.scope ? `（${g.scope}）` : '')" :value="g.version" />
          </el-select>
        </el-form-item>
      </el-form>
      <el-alert
        v-if="loadError"
        class="basis"
        type="error"
        :closable="false"
        show-icon
        :title="loadError"
      >
        <el-button link type="primary" @click="load">重试</el-button>
      </el-alert>
      <el-alert
        v-if="!loadError"
        class="basis"
        type="info"
        :closable="false"
        show-icon
        :title="'推荐依据：' + (basis || `本班各知识点最好成绩低于 ${threshold} 分即视为薄弱，按最好成绩从低到高排列，优先针对薄弱知识点出题`)"
        description="推荐题目来自本班题目池；没有薄弱知识点时不推荐题目，也无法发布针对性练习。"
      />
      <el-alert
        v-if="!loadError && weakPoints.length === 0"
        class="basis"
        type="warning"
        :closable="false"
        show-icon
        title="当前没有薄弱知识点，发布已禁用"
        :description="`本班各知识点最好成绩都在薄弱阈值（${threshold} 分）以上，暂时无需针对性练习。`"
      />
      <div v-else class="tags">
        <el-tag v-for="p in weakPoints" :key="p.pointId || p.name" type="danger" class="mr">
          {{ p.name }}<template v-if="p.bestScore !== null">（最好 {{ p.bestScore }} 分）</template>
          <template v-else>（暂无作答）</template>
        </el-tag>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header><span class="title">从本班题目池选择题目</span></template>
      <div v-if="questions.length === 0" class="hint">
        {{ loadError ? '题目推荐加载失败，请重试。'
          : (weakPoints.length === 0 && poolTotal > 0
            ? `本班题目池已有 ${poolTotal} 道题；当前没有低于薄弱阈值的知识点，所以未推荐题目。`
            : '该班题目池暂无题目，请先到“题库/练习”页面添加题目') }}
      </div>
      <el-checkbox-group v-model="form.questionIds" class="qlist">
        <el-checkbox v-for="q in questions" :key="q.questionId || q.id" :value="q.questionId || q.id">
          {{ q.stem }}
          <span class="q-meta">
            <template v-if="q.difficulty">［{{ q.difficulty }}］</template>
            <template v-if="(q.pointIds || q.points || []).length">
              知识点：{{ (q.pointIds || q.points || []).map((id) => pointName(id) || id).join('、') }}
            </template>
          </span>
        </el-checkbox>
      </el-checkbox-group>
      <el-divider />
      <el-form inline>
        <el-form-item label="任务名称"><el-input v-model="form.name" placeholder="针对性练习" /></el-form-item>
        <el-form-item label="截止时间"><el-date-picker v-model="form.deadline" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" /></el-form-item>
        <el-form-item><el-button type="primary" :disabled="!canPublish" :loading="publishing" @click="onPublish">发布针对性练习</el-button></el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; }
.mb { margin-bottom: 14px; }
.hint { color: var(--faint); font-size: 13px; }
.tags { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 8px; }
.basis { margin-bottom: 8px; }
.version { color: var(--muted); }
.qlist { display: flex; flex-direction: column; gap: 8px; }
.q-meta { color: var(--faint); font-size: 12px; margin-left: 8px; }
.mr { margin-right: 6px; }
</style>
