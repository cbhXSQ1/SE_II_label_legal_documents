<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { taskApi, adjudicationApi, userApi } from '@/api'

const route = useRoute()
const router = useRouter()
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const missingDocument = computed(() => !!taskId.value && !documentId.value)

const pickerTasks = ref([])
const loading = ref(false)
const data = ref({ conflicts: [], decidedCount: 0, undecidedCount: 0 })
const round = ref('STRUCTURED')

const decideVisible = ref(false)
const current = ref(null)
const method = ref('认可甲')
const experts = ref([])
const submitting = ref(false)
const expertForm = reactive({
  expertId: '',
  guideClause: '',
  conflictLabel: '',
  annotatorResults: '',
  note: ''
})

async function loadExperts() {
  try {
    const res = await userApi.list({ identity: 'EXPERT' })
    experts.value = (res?.users || []).filter((u) => !u.identity || u.identity === 'EXPERT')
  } catch (e) {
    experts.value = []
  }
}

async function load() {
  if (!taskId.value) {
    loading.value = true
    try { pickerTasks.value = (await taskApi.myTasks()).tasks } catch (e) { /* ignore */ } finally { loading.value = false }
    return
  }
  if (!documentId.value) {
    loading.value = false
    return
  }
  loading.value = true
  try { data.value = await adjudicationApi.conflicts({ taskId: taskId.value, documentId: documentId.value, round: round.value }) } catch (e) { /* ignore */ } finally { loading.value = false }
}

function openDecide(row) {
  current.value = row
  method.value = '认可甲'
  Object.assign(expertForm, {
    expertId: experts.value.length === 1 ? experts.value[0].id : '',
    guideClause: '',
    conflictLabel: [row.differenceType, row.differenceObject].filter(Boolean).join(' / '),
    annotatorResults: `甲：${row.valueA ?? ''}；乙：${row.valueB ?? ''}`,
    note: ''
  })
  decideVisible.value = true
}

async function onDecide() {
  if (method.value === '提交领域专家') {
    return onAskExpert()
  }
  await adjudicationApi.decide({ taskId: taskId.value, documentId: documentId.value, round: round.value, conflictId: current.value.conflictId, differenceType: current.value.differenceType, differenceObject: current.value.differenceObject, valueA: current.value.valueA, valueB: current.value.valueB, method: method.value, result: method.value === '认可甲' ? current.value.valueA : method.value === '认可乙' ? current.value.valueB : method.value })
  current.value.decided = true
  decideVisible.value = false
  data.value.decidedCount++
  data.value.undecidedCount--
  ElMessage.success('已裁定')
}

async function onAskExpert() {
  if (!expertForm.expertId) { ElMessage.warning('请选择领域专家'); return }
  if (!expertForm.guideClause.trim()) { ElMessage.warning('请填写指南条款'); return }
  submitting.value = true
  try {
    await adjudicationApi.expertQuestion({
      taskId: taskId.value,
      conflictId: current.value.conflictId,
      guideClause: expertForm.guideClause,
      conflictLabel: expertForm.conflictLabel,
      annotatorResults: expertForm.annotatorResults,
      expertId: expertForm.expertId,
      note: expertForm.note
    })
    decideVisible.value = false
    ElMessage.success('已提交领域专家')
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  load()
  loadExperts()
})
watch([taskId, documentId], load)
</script>

<template>
  <el-card v-if="!taskId" shadow="never" v-loading="loading">
    <template #header><span class="title">选择任务裁定冲突</span></template>
    <el-table :data="pickerTasks" empty-text="暂无任务">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="router.push({ path: '/arbiter/decide', query: { taskId: row.id, documentId: row.documentId } })">裁定</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-else-if="missingDocument" shadow="never">
    <el-empty description="请选择文书">
      <el-button type="primary" @click="router.push('/arbiter/decide')">返回任务列表</el-button>
    </el-empty>
  </el-card>

  <el-card v-else shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">
          裁定冲突
          <el-radio-group v-model="round" size="small" style="margin-left: 12px;" @change="load">
            <el-radio-button value="CUTTING">切分轮</el-radio-button>
            <el-radio-button value="STRUCTURED">结构化轮</el-radio-button>
          </el-radio-group>
        </span>
        <span class="stat">已裁定 <b class="green">{{ data.decidedCount }}</b>　未裁定 <b class="red">{{ data.undecidedCount }}</b></span>
      </div>
    </template>
    <el-table :data="data.conflicts" empty-text="暂无待裁定冲突">
      <el-table-column prop="differenceType" label="差异类型" width="110" />
      <el-table-column prop="differenceObject" label="差异对象" width="90" />
      <el-table-column prop="valueA" label="甲的值" width="160" />
      <el-table-column prop="valueB" label="乙的值" width="160" />
      <el-table-column prop="note" label="判定说明" min-width="200" />
      <el-table-column label="操作" width="100">
        <template #default="{ row }">
          <el-button type="primary" size="small" :disabled="row.decided" @click="openDecide(row)">{{ row.decided ? '已裁定' : '裁定' }}</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="decideVisible" title="裁定冲突" width="520px">
    <template v-if="current">
      <p><b>差异对象：</b>{{ current.differenceObject }}</p>
      <p><b>甲的值：</b>{{ current.valueA }}</p>
      <p><b>乙的值：</b>{{ current.valueB }}</p>
      <el-form label-width="110px">
        <el-form-item label="裁定方式">
          <el-radio-group v-model="method">
            <el-radio value="认可甲">认可甲</el-radio>
            <el-radio value="认可乙">认可乙</el-radio>
            <el-radio value="重新标注">重新标注</el-radio>
            <el-radio value="提交专家">提交领域专家</el-radio>
          </el-radio-group>
        </el-form-item>
        <template v-if="method === '提交专家'">
          <el-form-item label="领域专家" required>
            <el-select v-model="expertForm.expertId" placeholder="请选择领域专家" style="width: 100%;">
              <el-option v-for="u in experts" :key="u.id" :label="u.name" :value="u.id" />
            </el-select>
            <div v-if="experts.length === 0" class="hint">暂无可用领域专家</div>
          </el-form-item>
          <el-form-item label="指南条款" required>
            <el-input v-model="expertForm.guideClause" placeholder="如：指南 8.2.4 关系类型判定" />
          </el-form-item>
          <el-form-item label="冲突标签">
            <el-input v-model="expertForm.conflictLabel" placeholder="冲突差异标签" />
          </el-form-item>
          <el-form-item label="标注员结果/理由">
            <el-input v-model="expertForm.annotatorResults" type="textarea" :rows="3" placeholder="各标注员的标注结果与理由" />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="expertForm.note" type="textarea" :rows="2" placeholder="补充说明" />
          </el-form-item>
        </template>
      </el-form>
    </template>
    <template #footer>
      <el-button @click="decideVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="onDecide">{{ method === '提交专家' ? '提交专家' : '确认裁定' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; }
.stat { color: #606266; }
.green { color: #67c23a; }
.red { color: #f56c6c; }
.hint { color: #e6a23c; font-size: 12px; }
</style>
