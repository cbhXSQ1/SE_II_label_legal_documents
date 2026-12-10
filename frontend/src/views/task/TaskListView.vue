<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { taskApi, documentApi, userApi, guideApi } from '@/api'
import { TASK_STATUS, TASK_STATUS_TAG } from '@/utils/dict'
import {
  WORKFLOW_TEMPLATES,
  DEFAULT_WORKFLOW_TEMPLATE,
  templateDescription,
  buildWorkflow,
  normalizeWorkflow,
  workflowLabel,
  arbitrationLabel,
  minAnnotators
} from '@/utils/workflow'

const router = useRouter()
const loading = ref(false)
const tasks = ref([])
const keyword = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)

const createVisible = ref(false)
const createForm = reactive({
  name: '', description: '', deadline: '', guideVersion: '', documentIds: [],
  annotatorIds: [], arbiterId: '', draft: false,
  workflowTemplate: DEFAULT_WORKFLOW_TEMPLATE, arbitrationRequired: true
})
// 仲裁开关决定最少标注员数量，创建/修改时都按同一规则校验
const createMinAnnotators = computed(() => (createForm.arbitrationRequired ? 2 : 1))
const guides = ref([])
const documents = ref([])
const annotators = ref([])
const arbiters = ref([])
const creating = ref(false)

const editVisible = ref(false)
const editForm = reactive({ id: '', name: '', description: '', deadline: '', annotatorIds: [], arbiterId: '', arbiterReason: '' })
const editOriginalDeadline = ref('')
const editOriginalStatus = ref('')
const editHint = ref('')
const editTemplate = ref(DEFAULT_WORKFLOW_TEMPLATE)
const editArbitrationRequired = ref(true)
const editStoredWorkflow = ref(normalizeWorkflow(null))
// 草稿可改流程模板，其余状态沿用原流程（与后端能力保持一致）
const editWorkflow = computed(() => (editOriginalStatus.value === 'DRAFT'
  ? buildWorkflow(editTemplate.value, editArbitrationRequired.value)
  : editStoredWorkflow.value))
const editCanChangeWorkflow = computed(() => editOriginalStatus.value === 'DRAFT')
const editing = ref(false)
const editMinAnnotators = computed(() => minAnnotators(editWorkflow.value))

const detailVisible = ref(false)
const detailLoading = ref(false)
const taskDetail = ref(null)

// 与 TaskRule.nextStatus 保持一致：仅草稿/已发布可修改，裁定期可重开本轮
const UPDATABLE = ['DRAFT', 'PUBLISHED']
const REOPENABLE = ['CUTTING_PENDING', 'CUTTING_CONFIRMED', 'STRUCTURED_PENDING']
function canUpdate(status) { return UPDATABLE.includes(status) }
function canReopen(status) { return REOPENABLE.includes(status) }

// 列表/详情上的流程标签；后端未返回 workflow 时显示占位符而不是误标为“完整”
function rowWorkflowLabel(row) {
  return row?.workflow ? workflowLabel(row.workflow) : '—'
}
function rowArbitrationLabel(row) {
  return row?.workflow ? arbitrationLabel(row.workflow) : '—'
}

function isPastDeadline(value) {
  if (!value) return false
  const ts = new Date(String(value).replace(' ', 'T')).getTime()
  return !Number.isNaN(ts) && ts <= Date.now()
}

async function load() {
  loading.value = true
  try {
    const r = await taskApi.myTasks({
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value
    })
    tasks.value = r.tasks || []
    total.value = r.total ?? tasks.value.length
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}

function onSearch() {
  page.value = 1
  load()
}

function onResetSearch() {
  keyword.value = ''
  page.value = 1
  load()
}

async function loadPeople() {
  if (!annotators.value.length) annotators.value = (await userApi.list({ identity: 'ANNOTATOR' })).users || []
  if (!arbiters.value.length) arbiters.value = (await userApi.list({ identity: 'ARBITER' })).users || []
}

async function openCreate() {
  const [g, d, a, b] = await Promise.all([
    guideApi.list(),
    documentApi.list(),
    userApi.list({ identity: 'ANNOTATOR' }),
    userApi.list({ identity: 'ARBITER' })
  ])
  guides.value = g.versions || []
  documents.value = d.records || []
  annotators.value = a.users || []
  arbiters.value = b.users || []
  Object.assign(createForm, {
    name: '', description: '', deadline: '',
    guideVersion: guides.value[0]?.version || '',
    documentIds: [], annotatorIds: [], arbiterId: '', draft: false,
    workflowTemplate: DEFAULT_WORKFLOW_TEMPLATE, arbitrationRequired: true
  })
  createVisible.value = true
}

async function onCreate() {
  if (creating.value) return
  const min = createMinAnnotators.value
  if (!createForm.name || !createForm.guideVersion || !createForm.documentIds.length || createForm.annotatorIds.length < min || !createForm.arbiterId) {
    ElMessage.warning(`请填写任务名称，并选择指南版本、至少一份文书、至少 ${min} 名标注员和一名仲裁员`)
    return
  }
  if (!createForm.deadline) {
    ElMessage.warning('请选择截止时间')
    return
  }
  if (isPastDeadline(createForm.deadline)) {
    ElMessage.warning('截止时间不能早于当前时间')
    return
  }
  creating.value = true
  try {
    const { workflowTemplate, arbitrationRequired, documentIds, ...rest } = createForm
    await taskApi.create({
      ...rest,
      // 新契约使用 documentIds 支持多文书；documentId 作为单文书/旧后端的兼容字段
      documentId: documentIds[0],
      documentIds,
      workflow: buildWorkflow(workflowTemplate, arbitrationRequired)
    })
    ElMessage.success(createForm.draft ? '草稿已保存' : '任务已发布')
    createVisible.value = false
    page.value = 1
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { creating.value = false }
}

async function onPublish(t) {
  await taskApi.publish(t.id)
  ElMessage.success('已发布')
  load()
}

async function onWithdraw(t) {
  try { await ElMessageBox.confirm('确认撤回该任务？已提交的标注结果保留。', '撤回任务', { type: 'warning' }) } catch (e) { return }
  await taskApi.withdraw(t.id, { reason: '手动撤回' })
  ElMessage.success('已撤回')
  load()
}

// 仅草稿允许删除；已发布任务请使用撤回/重开，保留历史数据
async function onDeleteDraft(t) {
  try {
    await ElMessageBox.confirm(
      `确认删除草稿「${t.name}」？删除后不可恢复。`,
      '删除草稿',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  try {
    await taskApi.remove(t.id)
    ElMessage.success('草稿已删除')
    if (tasks.value.length === 1 && page.value > 1) page.value -= 1
    load()
  } catch (e) { /* 拦截器已提示 */ }
}

function toProgress(t) {
  router.push({ path: '/task/progress', query: { taskId: t.id } })
}

// 修改任务：优先使用详情返回的 annotatorIds 回填，避免同名学生/改名导致按姓名反查失败
async function openEdit(t) {
  try {
    const [d] = await Promise.all([taskApi.detail(t.id), loadPeople()])
    const names = d.annotators || []
    const ids = Array.isArray(d.annotatorIds) ? d.annotatorIds : null
    let annotatorIds = []
    let unmatched = []
    if (ids) {
      annotatorIds = ids.filter((id) => annotators.value.some((u) => u.id === id))
      unmatched = ids
        .map((id, index) => (annotators.value.some((u) => u.id === id) ? '' : (names[index] || id)))
        .filter(Boolean)
    } else {
      // 旧后端只返回姓名时的兼容回退
      annotatorIds = names
        .map((name) => annotators.value.find((u) => u.name === name))
        .filter(Boolean)
        .map((u) => u.id)
      unmatched = names.filter((name) => !annotators.value.some((u) => u.name === name))
    }
    const arbiter = d.arbiterId
      ? arbiters.value.find((u) => u.id === d.arbiterId)
      : arbiters.value.find((u) => u.name === d.arbiter)
    Object.assign(editForm, {
      id: t.id,
      name: d.name || '',
      description: d.description || '',
      deadline: d.deadline || '',
      annotatorIds,
      arbiterId: arbiter ? arbiter.id : '',
      arbiterReason: ''
    })
    editOriginalDeadline.value = d.deadline || ''
    editOriginalStatus.value = d.status || t.status || ''
    const wf = normalizeWorkflow(d.workflow)
    editStoredWorkflow.value = wf
    editTemplate.value = wf.template
    editArbitrationRequired.value = wf.arbitrationRequired
    editHint.value = unmatched.length
      ? `以下标注员账号当前不可用：${unmatched.join('、')}，请重新选择`
      : ''
    editVisible.value = true
  } catch (e) { /* 拦截器已提示 */ }
}

async function onEdit() {
  if (editing.value) return
  if (!editForm.name || !editForm.name.trim()) {
    ElMessage.warning('请填写任务名称')
    return
  }
  if (editForm.annotatorIds.length < editMinAnnotators.value) {
    ElMessage.warning(`当前流程需至少 ${editMinAnnotators.value} 名标注员`)
    return
  }
  if (!editForm.arbiterId) {
    ElMessage.warning('请选择一名仲裁员')
    return
  }
  if (editForm.deadline && editForm.deadline !== editOriginalDeadline.value && isPastDeadline(editForm.deadline)) {
    ElMessage.warning('截止时间不能早于当前时间')
    return
  }
  editing.value = true
  try {
    const payload = {
      name: editForm.name.trim(),
      description: editForm.description,
      annotatorIds: editForm.annotatorIds,
      arbiterId: editForm.arbiterId
    }
    if (editForm.deadline && editForm.deadline !== editOriginalDeadline.value) payload.deadline = editForm.deadline
    if (editForm.arbiterReason) payload.arbiterReason = editForm.arbiterReason
    // 草稿态允许调整流程模板；其他状态不传 workflow，后端沿用原流程
    if (editCanChangeWorkflow.value) payload.workflow = buildWorkflow(editTemplate.value, editArbitrationRequired.value)
    await taskApi.update(editForm.id, payload)
    ElMessage.success('任务已修改')
    editVisible.value = false
    load()
  } catch (e) { /* 拦截器已提示 */ } finally { editing.value = false }
}

// D16：撤回任务在 allowedActions 中包含“查看撤回原因”，这里提供对应入口
async function onViewWithdrawReason(t) {
  try {
    const d = await taskApi.detail(t.id)
    await ElMessageBox.alert(d.withdrawReason || '未填写撤回原因', '撤回原因', {
      confirmButtonText: '知道了'
    })
  } catch (e) { /* 拦截器已提示 */ }
}

async function onReopen(t) {
  let reason = ''
  try {
    const r = await ElMessageBox.prompt(
      '重开本轮会关闭当前轮次并开启新一轮：已提交标注、裁定与最终版本保留为只读历史，需重新完成本轮流程后才能再次确认最终版本。可填写重开原因：',
      `重开本轮${t?.name ? '：' + t.name : ''}`,
      { confirmButtonText: '确认重开', cancelButtonText: '取消', inputPlaceholder: '重开原因（可选）' }
    )
    reason = (r.value || '').trim()
  } catch (e) { return }
  try {
    await taskApi.reopen(t.id, reason ? { reason } : {})
    ElMessage.success('已重开本轮，可开始新一轮标注')
    load()
  } catch (e) { /* 拦截器已提示 */ }
}

async function openTaskDetail(t) {
  detailVisible.value = true
  detailLoading.value = true
  taskDetail.value = null
  try {
    taskDetail.value = await taskApi.detail(t.id)
  } catch (e) {
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">任务列表</span>
        <el-button type="primary" @click="openCreate">新建任务</el-button>
      </div>
    </template>
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="按任务名称/说明搜索"
        clearable
        style="width: 260px;"
        @keyup.enter="onSearch"
        @clear="onSearch"
      />
      <el-button type="primary" @click="onSearch">查询</el-button>
      <el-button @click="onResetSearch">重置</el-button>
    </div>
    <div class="mobile-hint">表格较宽，左右滑动可查看完整内容与操作按钮</div>
    <el-table :data="tasks" empty-text="暂无任务">
      <el-table-column prop="name" label="任务名称" min-width="200" />
      <el-table-column prop="guide" label="指南版本" width="100" />
      <el-table-column prop="due" label="截止时间" width="160" />
      <el-table-column label="标注员" min-width="130">
        <template #default="{ row }">{{ (row.annotators || []).join('、') }}</template>
      </el-table-column>
      <el-table-column label="流程" width="150">
        <template #default="{ row }">
          <div class="workflow-cell">
            <el-tag size="small" effect="plain">{{ rowWorkflowLabel(row) }}</el-tag>
            <el-tag size="small" :type="row.workflow && !normalizeWorkflow(row.workflow).arbitrationRequired ? 'info' : 'warning'" effect="plain">
              {{ rowArbitrationLabel(row) }}
            </el-tag>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="arbiter" label="仲裁员" width="90" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="TASK_STATUS_TAG[row.status]" size="small">{{ TASK_STATUS[row.status] || row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="430">
        <template #default="{ row }">
          <el-button v-if="row.status === 'DRAFT'" type="primary" size="small" @click="onPublish(row)">发布</el-button>
          <el-button v-if="row.status === 'DRAFT'" type="danger" size="small" plain @click="onDeleteDraft(row)">删除草稿</el-button>
          <el-button v-if="row.status === 'PUBLISHED'" type="danger" size="small" @click="onWithdraw(row)">撤回</el-button>
          <el-button v-if="row.status === 'WITHDRAWN'" size="small" @click="onViewWithdrawReason(row)">查看撤回原因</el-button>
          <el-button v-if="canUpdate(row.status)" size="small" @click="openEdit(row)">修改任务</el-button>
          <el-button v-if="canReopen(row.status)" size="small" type="warning" @click="onReopen(row)">重开本轮</el-button>
          <el-button size="small" @click="openTaskDetail(row)">任务详情</el-button>
          <el-button size="small" @click="toProgress(row)">进度</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @current-change="load"
        @size-change="onSearch"
      />
    </div>
  </el-card>

  <el-dialog v-model="createVisible" title="新建任务" width="620px" top="4vh">
    <el-form label-width="100px" @submit.prevent>
      <el-form-item label="任务名称" required><el-input v-model="createForm.name" /></el-form-item>
      <el-form-item label="任务说明"><el-input v-model="createForm.description" type="textarea" /></el-form-item>
      <el-form-item label="流程模板" required>
        <el-radio-group v-model="createForm.workflowTemplate" class="workflow-radio">
          <el-radio v-for="t in WORKFLOW_TEMPLATES" :key="t.value" :value="t.value">{{ t.label }}</el-radio>
        </el-radio-group>
        <div class="form-hint">{{ templateDescription(createForm.workflowTemplate) }}</div>
        <el-alert
          v-if="createForm.workflowTemplate === 'DIRECT_STRUCTURED'"
          type="info"
          :closable="false"
          show-icon
          title="发布后直接从结构化标注开始"
          class="form-alert"
        />
      </el-form-item>
      <el-form-item label="需要仲裁">
        <el-switch
          v-model="createForm.arbitrationRequired"
          active-text="需要仲裁"
          inactive-text="免仲裁"
          inline-prompt
        />
        <div class="form-hint">
          {{ createForm.arbitrationRequired ? '需仲裁：至少 2 名标注员参与比对与裁定' : '免仲裁：至少 1 名标注员，无需冲突裁定' }}
        </div>
      </el-form-item>
      <el-form-item label="截止时间" required>
        <el-date-picker v-model="createForm.deadline" type="datetime" placeholder="选择截止时间" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%;" />
      </el-form-item>
      <el-form-item label="指南版本" required>
        <el-select v-model="createForm.guideVersion" style="width: 100%;">
          <el-option v-for="g in guides" :key="g.version" :label="g.version + '（' + g.scope + '）'" :value="g.version" />
        </el-select>
      </el-form-item>
      <el-form-item label="文书" required>
        <el-select
          v-model="createForm.documentIds"
          multiple
          filterable
          collapse-tags
          collapse-tags-tooltip
          style="width: 100%;"
          placeholder="选择一份或多份文书"
        >
          <el-option v-for="d in documents" :key="d.id" :label="d.title" :value="d.id" />
        </el-select>
        <div class="form-hint">已选 {{ createForm.documentIds.length }} 份文书；多份文书会分别生成标注任务</div>
      </el-form-item>
      <el-form-item label="标注员" required>
        <el-select v-model="createForm.annotatorIds" multiple collapse-tags style="width: 100%;" :placeholder="`至少选择 ${createMinAnnotators} 名标注员`">
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <div class="form-hint">当前流程至少需要 {{ createMinAnnotators }} 名标注员（已选 {{ createForm.annotatorIds.length }} 名）</div>
      </el-form-item>
      <el-form-item label="仲裁员" required>
        <el-select v-model="createForm.arbiterId" style="width: 100%;" placeholder="选择一名仲裁员">
          <el-option v-for="a in arbiters" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="保存为草稿"><el-switch v-model="createForm.draft" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createVisible = false">取消</el-button>
      <el-button type="primary" :loading="creating" :disabled="creating" @click="onCreate">保存</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="editVisible" title="修改任务" width="620px" top="4vh">
    <el-form label-width="110px" @submit.prevent>
      <el-form-item label="任务名称" required>
        <el-input v-model="editForm.name" placeholder="任务名称" />
      </el-form-item>
      <el-form-item label="任务说明">
        <el-input v-model="editForm.description" type="textarea" :rows="3" placeholder="任务说明" />
      </el-form-item>
      <el-form-item label="流程">
        <template v-if="editCanChangeWorkflow">
          <el-radio-group v-model="editTemplate" class="workflow-radio">
            <el-radio v-for="t in WORKFLOW_TEMPLATES" :key="t.value" :value="t.value">{{ t.label }}</el-radio>
          </el-radio-group>
          <div class="form-hint">{{ templateDescription(editTemplate) }}</div>
          <el-switch
            v-model="editArbitrationRequired"
            active-text="需要仲裁"
            inactive-text="免仲裁"
            inline-prompt
            style="margin-top: 6px;"
          />
          <div class="form-hint">
            {{ editArbitrationRequired ? '需仲裁：至少 2 名标注员参与比对与裁定' : '免仲裁：至少 1 名标注员，无需冲突裁定' }}
            ；草稿可调整流程模板，发布后不可修改
          </div>
        </template>
        <template v-else>
          <div class="workflow-cell">
            <el-tag size="small" effect="plain">{{ workflowLabel(editWorkflow) }}</el-tag>
            <el-tag size="small" :type="editWorkflow.arbitrationRequired ? 'warning' : 'info'" effect="plain">
              {{ arbitrationLabel(editWorkflow) }}
            </el-tag>
          </div>
          <div class="form-hint">仅草稿可调整流程模板；任务发布后如需调整请新建任务</div>
        </template>
      </el-form-item>
      <el-form-item label="截止时间">
        <el-date-picker v-model="editForm.deadline" type="datetime" placeholder="选择截止时间" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%;" />
      </el-form-item>
      <el-form-item label="标注员">
        <el-select v-model="editForm.annotatorIds" multiple collapse-tags style="width: 100%;" :placeholder="`当前流程至少需要 ${editMinAnnotators} 名标注员`">
          <el-option v-for="a in annotators" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
        <div v-if="editHint" class="form-hint">{{ editHint }}</div>
      </el-form-item>
      <el-form-item label="仲裁员">
        <el-select v-model="editForm.arbiterId" style="width: 100%;" placeholder="选择一名仲裁员">
          <el-option v-for="a in arbiters" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="更换仲裁员原因">
        <el-input v-model="editForm.arbiterReason" placeholder="可选，更换仲裁员时建议填写" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="editVisible = false">取消</el-button>
      <el-button type="primary" :loading="editing" :disabled="editing" @click="onEdit">保存修改</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="detailVisible" title="任务详情" width="640px">
    <el-descriptions v-if="taskDetail" :column="2" border>
      <el-descriptions-item label="任务名称" :span="2">{{ taskDetail.name }}</el-descriptions-item>
      <el-descriptions-item label="任务说明" :span="2">{{ taskDetail.description || '—' }}</el-descriptions-item>
      <el-descriptions-item label="指南版本">{{ taskDetail.guideVersion || '—' }}</el-descriptions-item>
      <el-descriptions-item label="流程">
        <div class="workflow-cell">
          <el-tag size="small" effect="plain">{{ rowWorkflowLabel(taskDetail) }}</el-tag>
          <el-tag size="small" :type="taskDetail.workflow && !normalizeWorkflow(taskDetail.workflow).arbitrationRequired ? 'info' : 'warning'" effect="plain">
            {{ rowArbitrationLabel(taskDetail) }}
          </el-tag>
        </div>
      </el-descriptions-item>
      <el-descriptions-item label="截止时间">{{ taskDetail.deadline || '—' }}</el-descriptions-item>
      <el-descriptions-item label="标注员" :span="2">{{ (taskDetail.annotators || []).join('、') || '—' }}</el-descriptions-item>
      <el-descriptions-item label="仲裁员">{{ taskDetail.arbiter || '—' }}</el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag :type="TASK_STATUS_TAG[taskDetail.status]" size="small">{{ TASK_STATUS[taskDetail.status] || taskDetail.status }}</el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="创建人">{{ taskDetail.publisher || '—' }}</el-descriptions-item>
      <el-descriptions-item label="发布时间">{{ taskDetail.publishedAt || '—' }}</el-descriptions-item>
      <el-descriptions-item label="文书" :span="2">
        {{ (taskDetail.documentIds && taskDetail.documentIds.length ? taskDetail.documentIds : [taskDetail.documentId]).filter(Boolean).join('、') || '—' }}
      </el-descriptions-item>
      <el-descriptions-item label="撤回原因" :span="2">{{ taskDetail.withdrawReason || '—' }}</el-descriptions-item>
    </el-descriptions>
    <template #footer>
      <el-button @click="detailVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: center; }
.title { font-weight: 600; }
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.mobile-hint { display: none; }
.form-hint { color: #e6a23c; font-size: 12px; line-height: 1.4; margin-top: 4px; }
.workflow-cell { display: flex; gap: 6px; flex-wrap: wrap; align-items: center; }
.workflow-radio { display: flex; flex-wrap: wrap; gap: 4px 16px; }
.form-alert { margin-top: 8px; }
@media (max-width: 600px) {
  .toolbar { flex-wrap: wrap; }
  .mobile-hint { display: block; margin-bottom: 8px; color: #909399; font-size: 12px; }
  .pager { justify-content: center; }
}
</style>
