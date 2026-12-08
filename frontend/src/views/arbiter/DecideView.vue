<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { taskApi, adjudicationApi, userApi } from '@/api'
import {
  actionableTasks,
  CONFLICT_STAGE_STATUSES,
  defaultRound,
  matchesDocument,
  STRUCTURED_STATUSES
} from '@/utils/tasks'
import { TASK_STATUS } from '@/utils/dict'
import { percent } from '@/utils/format'
import IntervalDiffTable from '@/components/IntervalDiffTable.vue'

const route = useRoute()
const router = useRouter()
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const hasParams = computed(() => !!taskId.value && !!documentId.value)
const hasPartialParams = computed(() => !!taskId.value !== !!documentId.value)
const needsPicker = computed(() => !taskId.value && !documentId.value)

const pickerTasks = ref([])
const loading = ref(false)
const round = ref('CUTTING')
const taskInfo = ref(null)
const loadError = ref('')

function emptyData() {
  return { annotators: [], agreement: null, difference: null, documentText: '', conflicts: [], warnings: [] }
}
const data = ref(emptyData())

const decideVisible = ref(false)
const current = ref(null)
const mode = ref('adopt')
const selectedAnnotatorId = ref('')
const reason = ref('')
const submitting = ref(false)
const experts = ref([])
const expertForm = reactive({
  expertId: '',
  guideClause: '',
  conflictLabel: '',
  annotatorResults: '',
  note: ''
})

const readOnly = computed(() => taskInfo.value?.status === 'CONFIRMED')
const stageReady = computed(() => CONFLICT_STAGE_STATUSES.includes(taskInfo.value?.status))
const availableRounds = computed(() => {
  if (!taskInfo.value) return []
  return STRUCTURED_STATUSES.includes(taskInfo.value.status) ? ['STRUCTURED'] : ['CUTTING']
})
const statusHint = computed(() => {
  if (loadError.value) return loadError.value
  if (!taskInfo.value) return '正在加载任务信息…'
  if (readOnly.value) return '任务已确认，当前为只读状态，不能继续裁定冲突'
  if (!stageReady.value) return '任务尚未进入裁定阶段，暂无可裁定冲突'
  return ''
})

const tableAnnotators = computed(() => {
  if (data.value.annotators?.length) return data.value.annotators
  const ids = taskInfo.value?.annotatorIds || []
  const names = taskInfo.value?.annotators || []
  return ids.map((id, i) => ({ id, name: names[i] || id }))
})
const decidedCount = computed(() => (data.value.conflicts || []).filter((item) => item.decided).length)
const undecidedCount = computed(() => (data.value.conflicts || []).filter((item) => !item.decided).length)

const selectedValue = computed(() => {
  if (!current.value) return null
  return (current.value.values || []).find((item) => item.annotatorId === selectedAnnotatorId.value) || null
})

function isCuttingValue(value) {
  const type = String(value?.type || '').trim()
  if (type === '切分') return true
  return !type && /^切分\s*\[/.test(String(value?.value || '').trim())
}

// 采用值：优先后端给的 value，type 为空或 value 缺失时回退 type，避免切分轮被误判为空。
function adoptValue(value) {
  const text = String(value?.value ?? '').trim()
  if (text) return text
  return String(value?.type ?? '').trim()
}

function valueText(value) {
  if (!value) return '未标注'
  if (isCuttingValue(value)) return adoptValue(value) || '切分'
  return value.type || value.value || '未标注'
}

function annotatorName(id) {
  const byTask = tableAnnotators.value.find((item) => item.id === id)?.name
  if (byTask) return byTask
  const hit = (current.value?.values || []).find((item) => item.annotatorId === id)
  return hit?.annotatorName || id || '—'
}

// 深链校验：参数缺失/任务不存在/文书不匹配时给出明确提示，而不是空白页。
function invalid(message) {
  loadError.value = message || '任务/文书不存在或缺少参数'
  taskInfo.value = null
  data.value = emptyData()
}

function goPicker() {
  router.push({ path: '/arbiter/decide' })
}

async function loadExperts() {
  try {
    const res = await userApi.list({ identity: 'EXPERT' })
    experts.value = (res?.users || []).filter((u) => !u.identity || u.identity === 'EXPERT')
  } catch (e) {
    experts.value = []
  }
}

// 把区间上的多人取值拼成文本，供专家问题留档。
function annotatorResultsText(row) {
  return (row?.values || []).map((item) => {
    const name = item.annotatorName || annotatorName(item.annotatorId)
    const text = item.covered === false ? '不同切分/未覆盖' : valueText(item)
    return `${name}：${text}${item.detail ? `（${item.detail}）` : ''}`
  }).join('；')
}

// 各标注员取值对象，作为 decide 的 valueB 一并提交，便于后端精确回读。
function annotatorValuesPayload(row, selectedId = '', selectedValue = '') {
  return JSON.stringify({
    selectedAnnotatorId: selectedId || '',
    selectedValue: selectedValue || '',
    values: row?.values || []
  })
}

function baseDecidePayload(row, selectedId = '', selectedValue = '') {
  const first = row?.values?.[0]
  return {
    taskId: taskId.value,
    documentId: documentId.value,
    round: round.value,
    conflictId: row.conflictId,
    differenceType: row.differenceType || '区间标注',
    differenceObject: `${row.start}:${row.end}`,
    valueA: selectedValue || (first ? adoptValue(first) : ''),
    valueB: annotatorValuesPayload(row, selectedId, selectedValue)
  }
}

let taskEpoch = 0
let conflictSeq = 0

async function load() {
  loadError.value = ''
  if (needsPicker.value) {
    loading.value = true
    try {
      pickerTasks.value = actionableTasks((await taskApi.myTasks()).tasks)
    } catch (e) {
      pickerTasks.value = []
    } finally {
      loading.value = false
    }
    return
  }
  if (hasPartialParams.value) {
    invalid('任务/文书不存在或缺少参数')
    return
  }

  const epoch = ++taskEpoch
  conflictSeq++
  loading.value = true
  try {
    const task = await taskApi.detail(taskId.value)
    if (epoch !== taskEpoch) return
    if (!task || task.id !== taskId.value) {
      invalid('任务/文书不存在或缺少参数')
      return
    }
    if (!matchesDocument(task, documentId.value)) {
      invalid('任务/文书不存在或缺少参数')
      return
    }
    taskInfo.value = task
    // 根据任务状态选中真实存在的轮次，避免默认值触发“当前轮次不存在”。
    const preferred = route.query.round
    round.value = availableRounds.value.includes(preferred) ? preferred : defaultRound(task.status)
    if (!availableRounds.value.includes(round.value)) {
      round.value = availableRounds.value[0] || 'CUTTING'
    }
    data.value = emptyData()
    loading.value = false
    await loadConflicts(epoch)
  } catch (e) {
    if (epoch !== taskEpoch) return
    invalid('任务/文书不存在或缺少参数')
  } finally {
    if (epoch === taskEpoch) loading.value = false
  }
}

async function loadConflicts(epoch = taskEpoch) {
  if (!hasParams.value) return
  const seq = ++conflictSeq
  if (!stageReady.value) {
    data.value = emptyData()
    return
  }
  data.value = emptyData()
  try {
    const res = await adjudicationApi.intervalConflicts({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value
    })
    // 只接受当前任务 + 最后一次请求的响应，防止快速切换轮次时旧数据覆盖新数据。
    if (seq !== conflictSeq || epoch !== taskEpoch) return
    data.value = {
      annotators: Array.isArray(res?.annotators) ? res.annotators : [],
      agreement: res?.agreement ?? null,
      difference: res?.difference ?? null,
      documentText: res?.documentText || '',
      conflicts: res?.conflicts || [],
      warnings: Array.isArray(res?.warnings) ? res.warnings : []
    }
  } catch (e) {
    if (seq !== conflictSeq || epoch !== taskEpoch) return
    data.value = emptyData()
  }
}

function onRoundChange() {
  if (!availableRounds.value.includes(round.value)) return
  // 先清空旧轮次的行，再发请求，避免旧行短暂出现在新轮次下。
  data.value = emptyData()
  loadConflicts()
}

function openRow(row, nextMode) {
  if (readOnly.value || !stageReady.value) {
    ElMessage.warning(readOnly.value ? '任务已确认，当前为只读状态，不能继续裁定冲突' : '任务尚未进入裁定阶段')
    return
  }
  current.value = row
  mode.value = nextMode
  reason.value = ''
  const preferred = (row.values || []).find((item) => item.covered !== false && adoptValue(item))
    || (row.values || [])[0]
  selectedAnnotatorId.value = preferred?.annotatorId || ''
  Object.assign(expertForm, {
    expertId: experts.value.length === 1 ? experts.value[0].id : '',
    guideClause: '',
    conflictLabel: [row.differenceType, `${row.start}:${row.end}`].filter(Boolean).join(' / '),
    annotatorResults: annotatorResultsText(row),
    note: ''
  })
  decideVisible.value = true
}

function openDecide(row) {
  openRow(row, 'adopt')
}

function openExpert(row) {
  openRow(row, 'expert')
}

function onSubmit() {
  if (mode.value === 'expert') return onAskExpert()
  return onDecide()
}

async function onDecide() {
  if (submitting.value || !current.value) return
  if (readOnly.value) {
    ElMessage.warning('任务已确认，当前为只读状态，不能继续裁定冲突')
    return
  }
  const picked = selectedValue.value
  if (!picked) {
    ElMessage.warning('请选择要采用的标注员结果')
    return
  }
  if (picked.covered === false) {
    ElMessage.warning('该标注员在此区间为不同切分或未覆盖，请选择其他标注员')
    return
  }
  const result = adoptValue(picked)
  if (!result) {
    ElMessage.warning('该标注员在此区间没有可采用的标注值，请选择其他标注员')
    return
  }
  if (!reason.value.trim()) {
    ElMessage.warning('请填写裁定理由')
    return
  }
  const name = picked.annotatorName || annotatorName(picked.annotatorId)
  submitting.value = true
  try {
    await adjudicationApi.decide({
      ...baseDecidePayload(current.value, picked.annotatorId, result),
      valueA: result,
      method: `选择 ${name}`,
      result,
      reason: reason.value.trim()
    })
    decideVisible.value = false
    ElMessage.success('已保存裁定结果')
    await loadConflicts()
  } catch (e) {
    // 拦截器已提示（如“该冲突已经裁定”）
  } finally {
    submitting.value = false
  }
}

async function onAskExpert() {
  if (submitting.value || !current.value) return
  if (readOnly.value) {
    ElMessage.warning('任务已确认，当前为只读状态，不能继续提交领域专家')
    return
  }
  if (!reason.value.trim()) {
    ElMessage.warning('请填写裁定理由')
    return
  }
  if (!expertForm.expertId) {
    ElMessage.warning('请选择领域专家')
    return
  }
  const guideClause = expertForm.guideClause.trim()
  const conflictLabel = expertForm.conflictLabel.trim()
  // 指南条款与冲突标签至少填写一项，避免生成一条没有依据的专家问题。
  if (!guideClause && !conflictLabel) {
    ElMessage.warning('请填写指南条款或冲突标签后再提交领域专家')
    return
  }
  submitting.value = true
  try {
    await adjudicationApi.expertQuestion({
      taskId: taskId.value,
      conflictId: current.value.conflictId,
      guideClause,
      conflictLabel,
      annotatorResults: expertForm.annotatorResults,
      expertId: expertForm.expertId,
      note: expertForm.note
    })
    // 问题创建成功后再标记冲突，保证不会出现没有专家问题的“提交专家”裁定记录。
    try {
      await adjudicationApi.decide({
        ...baseDecidePayload(current.value),
        method: '提交专家',
        result: '已提交领域专家',
        reason: reason.value.trim()
      })
    } catch (decideError) {
      ElMessage.warning('专家问题已创建，但冲突状态更新失败，请刷新后确认')
    }
    decideVisible.value = false
    ElMessage.success('已提交领域专家')
    await loadConflicts()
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
  <el-card v-if="needsPicker" shadow="never" v-loading="loading">
    <template #header><span class="title">选择任务裁定冲突</span></template>
    <el-table :data="pickerTasks" empty-text="暂无可裁定任务">
      <el-table-column prop="name" label="任务名称" min-width="220" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">{{ TASK_STATUS[row.status] || row.status }}</template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="router.push({ path: '/arbiter/decide', query: { taskId: row.id, documentId: row.documentId } })">裁定</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-else-if="loadError" shadow="never">
    <el-result icon="warning" title="无法打开裁定页面" :sub-title="loadError">
      <template #extra>
        <el-button type="primary" @click="goPicker">返回任务列表</el-button>
      </template>
    </el-result>
  </el-card>

  <div v-else v-loading="loading">
    <div v-if="data.warnings.length" class="warnings">
      <el-alert
        v-for="(warning, index) in data.warnings"
        :key="index"
        type="warning"
        :closable="false"
        show-icon
        :title="warning"
      />
    </div>
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="head">
          <span class="title">
            裁定冲突
            <el-radio-group v-model="round" size="small" class="round-group" :disabled="!stageReady" @change="onRoundChange">
              <el-radio-button value="CUTTING" :disabled="!availableRounds.includes('CUTTING')">切分轮</el-radio-button>
              <el-radio-button value="STRUCTURED" :disabled="!availableRounds.includes('STRUCTURED')">结构化轮</el-radio-button>
            </el-radio-group>
          </span>
          <span class="stat">
            已裁定 <b class="green">{{ decidedCount }}</b>　未裁定 <b class="red">{{ undecidedCount }}</b>
          </span>
        </div>
      </template>
      <el-alert
        v-if="statusHint"
        :type="readOnly ? 'info' : 'warning'"
        :closable="false"
        show-icon
        :title="statusHint"
        class="mb"
      />
      <div class="stat-row">
        <div class="stat-block">
          <div class="stat-label">平均一致度</div>
          <div class="stat-value green">{{ percent(data.agreement) }}</div>
        </div>
        <div class="stat-block">
          <div class="stat-label">平均差异度</div>
          <div class="stat-value red">{{ percent(data.difference) }}</div>
        </div>
        <div class="stat-block annotators">
          <div class="stat-label">参与标注员</div>
          <div class="tags">
            <el-tag v-for="a in tableAnnotators" :key="a.id" size="small" effect="plain">{{ a.name }}</el-tag>
          </div>
        </div>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header><span class="title">区间对照（按原文位置对齐）</span></template>
      <IntervalDiffTable
        :annotators="tableAnnotators"
        :conflicts="data.conflicts"
        :document-text="data.documentText"
        :readonly="readOnly || !stageReady"
        :show-action="true"
        :show-expert="true"
        @decide="openDecide"
        @expert="openExpert"
      />
    </el-card>
  </div>

  <el-dialog v-model="decideVisible" title="裁定区间差异" width="620px" top="6vh">
    <template v-if="current">
      <div class="dialog-block">
        <div class="dialog-label">区间</div>
        <div class="dialog-range">[{{ current.start }}, {{ current.end }})</div>
        <div class="dialog-label">原文</div>
        <div class="dialog-text">{{ current.text || '（无原文）' }}</div>
      </div>
      <el-form label-width="90px">
        <el-form-item label="处理方式">
          <el-radio-group v-model="mode">
            <el-radio value="adopt">采纳标注员结果</el-radio>
            <el-radio value="expert">提交领域专家</el-radio>
          </el-radio-group>
        </el-form-item>

        <template v-if="mode === 'adopt'">
          <el-form-item label="采用标注" required>
            <el-radio-group v-model="selectedAnnotatorId" class="value-radio">
              <el-radio
                v-for="item in current.values || []"
                :key="item.annotatorId"
                :value="item.annotatorId"
                class="value-radio-item"
              >
                <span class="radio-name">{{ item.annotatorName || annotatorName(item.annotatorId) }}</span>
                <template v-if="item.covered !== false">
                  <el-tag size="small" effect="plain">{{ valueText(item) }}</el-tag>
                  <span v-if="item.detail" class="radio-detail">{{ item.detail }}</span>
                </template>
                <el-tag v-else size="small" type="warning" effect="plain">不同切分/未覆盖</el-tag>
              </el-radio>
              <span v-if="!(current.values || []).length" class="muted">该区间没有标注员结果</span>
            </el-radio-group>
          </el-form-item>
        </template>

        <template v-else>
          <el-form-item label="领域专家" required>
            <el-select v-model="expertForm.expertId" placeholder="请选择领域专家" style="width: 100%;">
              <el-option v-for="u in experts" :key="u.id" :label="u.name" :value="u.id" />
            </el-select>
            <div v-if="experts.length === 0" class="hint">暂无可用领域专家</div>
          </el-form-item>
          <el-form-item label="指南条款">
            <el-input v-model="expertForm.guideClause" placeholder="如：指南 8.2.4 关系类型判定" />
            <div class="hint">指南条款与冲突标签至少填写一项</div>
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

        <el-form-item label="裁定理由" required>
          <el-input
            v-model="reason"
            type="textarea"
            :rows="3"
            maxlength="300"
            show-word-limit
            :placeholder="mode === 'expert' ? '写明提交领域专家的依据' : '写明采纳该标注员标注结果的依据'"
          />
        </el-form-item>
      </el-form>
    </template>
    <template #footer>
      <el-button :disabled="submitting" @click="decideVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="onSubmit">{{ mode === 'expert' ? '提交专家' : '保存裁定' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.round-group { margin-left: 12px; }
.stat { color: #606266; }
.stat b { font-size: 16px; }
.green { color: #67c23a; }
.red { color: #f56c6c; }
.stat-row { display: flex; align-items: center; gap: 40px; flex-wrap: wrap; }
.stat-block { min-width: 110px; }
.stat-label { color: #909399; font-size: 13px; margin-bottom: 4px; }
.stat-value { font-size: 24px; font-weight: 700; line-height: 1.2; }
.tags { display: flex; gap: 6px; flex-wrap: wrap; }
.warnings { display: flex; flex-direction: column; gap: 8px; margin-bottom: 12px; }
.dialog-block { margin-bottom: 16px; }
.dialog-label { color: #909399; font-size: 13px; margin-bottom: 4px; }
.dialog-range { font-family: Consolas, Monaco, monospace; color: #303133; margin-bottom: 10px; }
.dialog-text {
  background: #f5f7fa;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 8px 10px;
  line-height: 1.8;
  font-size: 13px;
  color: #303133;
  word-break: break-all;
}
.value-radio { display: flex; flex-direction: column; align-items: stretch; gap: 6px; width: 100%; }
.value-radio :deep(.el-radio) { display: flex; align-items: flex-start; height: auto; margin-right: 0; padding: 4px 0; }
.value-radio :deep(.el-radio__label) { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; white-space: normal; line-height: 1.6; }
.radio-name { color: #303133; font-weight: 600; }
.radio-detail { color: #909399; font-size: 12px; }
.muted { color: #909399; font-size: 12px; }
.hint { color: #e6a23c; font-size: 12px; }
.mb { margin-bottom: 12px; }
</style>
