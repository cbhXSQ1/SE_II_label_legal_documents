<script setup>
import { ref, reactive, computed, onMounted, watch, nextTick } from 'vue'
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
import { diffIds, formatDiffValue } from '@/utils/diff'
import ConflictContextBody from '@/components/ConflictContextBody.vue'

const route = useRoute()
const router = useRouter()
const taskId = computed(() => route.query.taskId || '')
const documentId = computed(() => route.query.documentId || '')
const annotatorA = computed(() => route.query.annotatorA || '')
const annotatorB = computed(() => route.query.annotatorB || '')
const hasParams = computed(() => !!taskId.value && !!documentId.value)
const hasPartialParams = computed(() => !!taskId.value !== !!documentId.value)
const needsPicker = computed(() => !taskId.value && !documentId.value)

const pickerTasks = ref([])
const loading = ref(false)
function emptyData() {
  return { conflicts: [], decidedCount: 0, undecidedCount: 0, nameA: '', nameB: '', documentText: '', segmentsA: [], segmentsB: [] }
}
const data = ref(emptyData())
const contextRow = ref(null)
const round = ref('CUTTING')
const taskInfo = ref(null)
const loadError = ref('')

const decideVisible = ref(false)
const current = ref(null)
const method = ref('认可甲')
const reason = ref('')
const experts = ref([])
const submitting = ref(false)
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
    // 与 CompareView 一致：根据任务状态选中真实存在的轮次，避免默认 STRUCTURED 触发“当前轮次不存在”。
    round.value = defaultRound(task.status)
    if (!availableRounds.value.includes(round.value)) {
      round.value = availableRounds.value[0] || 'CUTTING'
    }
    data.value = emptyData()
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
    const res = await adjudicationApi.conflicts({
      taskId: taskId.value,
      documentId: documentId.value,
      round: round.value,
      annotatorA: annotatorA.value || undefined,
      annotatorB: annotatorB.value || undefined
    })
    // 只接受当前任务 + 最后一次请求的响应，防止快速切换轮次时旧数据覆盖新数据。
    if (seq !== conflictSeq || epoch !== taskEpoch) return
    data.value = {
      conflicts: res?.conflicts || [],
      decidedCount: res?.decidedCount || 0,
      undecidedCount: res?.undecidedCount || 0,
      nameA: res?.nameA || '',
      nameB: res?.nameB || '',
      documentText: res?.documentText || '',
      segmentsA: res?.segmentsA || [],
      segmentsB: res?.segmentsB || []
    }
    contextRow.value = data.value.conflicts.find((item) => !item.decided)
      || data.value.conflicts[0] || null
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

function annotatorName(index) {
  if (index === 0 && data.value.nameA) return data.value.nameA
  if (index === 1 && data.value.nameB) return data.value.nameB
  const names = taskInfo.value?.annotators || []
  return names[index] || (index === 0 ? '标注员一' : '标注员二')
}

async function openContext(row) {
  contextRow.value = row
  await nextTick()
  document.getElementById('conflict-context')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function openDecide(row) {
  if (readOnly.value) {
    ElMessage.warning('任务已确认，当前为只读状态，不能继续裁定冲突')
    return
  }
  current.value = row
  method.value = '认可甲'
  reason.value = ''
  Object.assign(expertForm, {
    expertId: experts.value.length === 1 ? experts.value[0].id : '',
    guideClause: '',
    conflictLabel: [row.differenceType, row.differenceObject].filter(Boolean).join(' / '),
    annotatorResults: `${annotatorName(0)}：${formatDiffValue(row.valueA)}${row.detailA ? `（${row.detailA}）` : ''}；${annotatorName(1)}：${formatDiffValue(row.valueB)}${row.detailB ? `（${row.detailB}）` : ''}`,
    note: ''
  })
  decideVisible.value = true
}

function decidePayload(extra = {}) {
  return {
    taskId: taskId.value,
    documentId: documentId.value,
    round: round.value,
    conflictId: current.value.conflictId,
    differenceType: current.value.differenceType,
    differenceObject: current.value.differenceObject,
    valueA: current.value.valueA,
    valueB: current.value.valueB,
    reason: reason.value.trim(),
    ...extra
  }
}

async function onDecide() {
  if (submitting.value) return
  if (!current.value) return
  if (readOnly.value) {
    ElMessage.warning('任务已确认，当前为只读状态，不能继续裁定冲突')
    return
  }
  if (!reason.value.trim()) {
    ElMessage.warning('请填写裁定理由')
    return
  }
  // 单选项的值是“提交专家”，历史代码误写成“提交领域专家”，导致直接走 decide 且不创建专家问题。
  if (method.value === '提交专家') {
    return onAskExpert()
  }
  submitting.value = true
  try {
    const result = method.value === '认可甲'
      ? current.value.valueA
      : method.value === '认可乙'
        ? current.value.valueB
        : method.value
    await adjudicationApi.decide(decidePayload({ method: method.value, result }))
    decideVisible.value = false
    ElMessage.success('已裁定')
    await loadConflicts()
  } catch (e) {
    // 拦截器已提示（如“该冲突已经裁定”）
  } finally {
    submitting.value = false
  }
}

async function onAskExpert() {
  if (submitting.value) return
  if (!current.value) return
  if (readOnly.value) {
    ElMessage.warning('任务已确认，当前为只读状态，不能提交领域专家')
    return
  }
  if (!expertForm.expertId) {
    ElMessage.warning('请选择领域专家')
    return
  }
  const guideClause = expertForm.guideClause.trim()
  const conflictLabel = expertForm.conflictLabel.trim()
  // 指南条款与冲突标签至少填写一项，绝不静默变成一条“提交专家”的裁定记录。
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
    // 问题创建成功后，再把冲突标记为“提交专家”，保证不会出现没有专家问题的裁定记录。
    try {
      await adjudicationApi.decide(decidePayload({
        method: '提交专家',
        result: '已提交领域专家',
        differenceType: current.value.differenceType,
        differenceObject: conflictLabel || current.value.differenceObject
      }))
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
watch([taskId, documentId, annotatorA, annotatorB], load)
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

  <el-card v-else shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">
          裁定冲突
          <el-radio-group v-model="round" size="small" style="margin-left: 12px;" :disabled="!stageReady" @change="onRoundChange">
            <el-radio-button value="CUTTING" :disabled="!availableRounds.includes('CUTTING')">切分轮</el-radio-button>
            <el-radio-button value="STRUCTURED" :disabled="!availableRounds.includes('STRUCTURED')">结构化轮</el-radio-button>
          </el-radio-group>
        </span>
        <span class="stat">已裁定 <b class="green">{{ data.decidedCount }}</b>　未裁定 <b class="red">{{ data.undecidedCount }}</b></span>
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
    <el-table :data="data.conflicts" empty-text="暂无待裁定冲突">
      <el-table-column prop="differenceType" label="差异类型" width="110" />
      <el-table-column prop="differenceObject" label="差异对象" width="90" />
      <el-table-column :label="annotatorName(0) + ' 的值'" min-width="190">
        <template #default="{ row }">
          <el-tooltip :content="String(row.valueA ?? '')" placement="top">
            <span>{{ formatDiffValue(row.valueA) }}</span>
          </el-tooltip>
          <div v-if="row.detailA" class="diff-detail">{{ row.detailA }}</div>
        </template>
      </el-table-column>
      <el-table-column :label="annotatorName(1) + ' 的值'" min-width="190">
        <template #default="{ row }">
          <el-tooltip :content="String(row.valueB ?? '')" placement="top">
            <span>{{ formatDiffValue(row.valueB) }}</span>
          </el-tooltip>
          <div v-if="row.detailB" class="diff-detail">{{ row.detailB }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="note" label="判定说明" min-width="200" />
      <el-table-column prop="method" label="裁定方式" width="110">
        <template #default="{ row }">{{ row.method || '—' }}</template>
      </el-table-column>
      <el-table-column prop="result" label="裁定结果" min-width="140">
        <template #default="{ row }">{{ formatDiffValue(row.result) }}</template>
      </el-table-column>
      <el-table-column label="裁定理由" min-width="180">
        <template #default="{ row }">{{ row.reason || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="150">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openContext(row)">原文</el-button>
          <el-button type="primary" size="small" :disabled="row.decided || readOnly || !stageReady" @click="openDecide(row)">
            {{ row.decided ? '已裁定' : '裁定' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card v-if="!needsPicker && !loadError" id="conflict-context" shadow="never" class="context-card">
    <template #header>
      <div class="head">
        <span class="title">标注员标注情况</span>
        <span class="context-tip">点击上方「原文」可高亮差异段落</span>
      </div>
    </template>
    <ConflictContextBody
      :document-text="data.documentText"
      :segments-a="data.segmentsA"
      :segments-b="data.segmentsB"
      :name-a="annotatorName(0)"
      :name-b="annotatorName(1)"
      :highlight-a="diffIds(contextRow && contextRow.valueA)"
      :highlight-b="diffIds(contextRow && contextRow.valueB)"
      :row="contextRow"
    />
  </el-card>

  <el-dialog v-model="decideVisible" title="裁定冲突" width="520px">
    <template v-if="current">
      <p><b>差异对象：</b>{{ current.differenceObject }}</p>
      <p><b>{{ annotatorName(0) }} 的值：</b>{{ formatDiffValue(current.valueA) }}</p>
      <p v-if="current.detailA" class="diff-detail"><b>{{ annotatorName(0) }} 原文：</b>{{ current.detailA }}</p>
      <p><b>{{ annotatorName(1) }} 的值：</b>{{ formatDiffValue(current.valueB) }}</p>
      <p v-if="current.detailB" class="diff-detail"><b>{{ annotatorName(1) }} 原文：</b>{{ current.detailB }}</p>
      <el-form label-width="110px">
        <el-form-item label="裁定理由" required>
          <el-input v-model="reason" type="textarea" :rows="3" placeholder="写明认可/重新标注/提交专家的依据" />
        </el-form-item>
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
      </el-form>
    </template>
    <template #footer>
      <el-button :disabled="submitting" @click="decideVisible = false">取消</el-button>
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
.diff-detail { color: #909399; font-size: 12px; line-height: 1.6; margin-top: 2px; word-break: break-all; }
.context-card { margin-top: 14px; }
.context-tip { color: #909399; font-size: 12px; }
.mb { margin-bottom: 12px; }
</style>
