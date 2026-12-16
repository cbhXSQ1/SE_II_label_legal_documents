<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi, fileApi } from '@/api'
import { validateUploadFile } from '@/utils/uploadRules'
import { normalizeGuideContent, DEFAULT_PROP_TYPES, DEFAULT_RELATION_TYPES } from '@/utils/guide'
import GuideDocumentPreview from '@/components/GuideDocumentPreview.vue'
import { describeLoadError } from '@/composables/useLoadState'

const loading = ref(false)
const loadError = ref('')
const actionLoading = ref('')
const versions = ref([])
const latestVersion = computed(() => versions.value[0]?.version || '')

const importVisible = ref(false)
const form = reactive({ version: '', scope: '' })
const parsed = ref(false)
const parseResult = ref(null)
const fileId = ref('')
const fileName = ref('')
const content = ref(blankContent())
const legendText = ref('')
const parsing = ref(false)
const saving = ref(false)

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)

function blankContent() {
  // 新建指南必须从空标签开始；内置默认标签只用于展示枚举，不能当作已解析内容提交。
  return {
    nonProps: [],
    props: [],
    relations: [],
    diagramRules: { nodes: {}, edges: {}, legend: [] }
  }
}

// 解析未通过时绝不回退到内置默认标签：按后端返回的原样展示（可能为空），并禁止保存
function applyContent(raw) {
  content.value = normalizeGuideContent(raw)
  legendText.value = content.value.diagramRules.legend.join('\n')
}

function applyRawContent(raw) {
  const source = raw && typeof raw === 'object' ? raw : {}
  content.value = {
    nonProps: Array.isArray(source.nonProps) ? source.nonProps : [],
    props: Array.isArray(source.props) ? source.props : [],
    relations: Array.isArray(source.relations) ? source.relations : [],
    diagramRules: {
      nodes: source.diagramRules?.nodes || {},
      edges: source.diagramRules?.edges || {},
      legend: Array.isArray(source.diagramRules?.legend) ? source.diagramRules.legend : []
    }
  }
  legendText.value = content.value.diagramRules.legend.join('\n')
}

const labelCount = computed(() => {
  const value = content.value || {}
  return ['nonProps', 'props', 'relations']
    .reduce((sum, key) => sum + (Array.isArray(value[key]) ? value[key].length : 0), 0)
})

const saveBlocked = computed(() => {
  if (labelCount.value <= 0) return true
  if (!parseResult.value) return false
  return parseResult.value.parsedCount <= 0
    || (parseResult.value.errors || []).length > 0
    || parseResult.value.canSave === false
})

const NODE_ORDER = DEFAULT_PROP_TYPES.map((item) => item.code)
const EDGE_ORDER = DEFAULT_RELATION_TYPES.map((item) => item.code)
function orderedCodes(source, order) {
  return Object.keys(source || {}).sort((a, b) => {
    const ai = order.indexOf(a)
    const bi = order.indexOf(b)
    return (ai < 0 ? 999 : ai) - (bi < 0 ? 999 : bi)
  })
}

const nodeRuleRows = computed(() => orderedCodes(content.value.diagramRules.nodes, NODE_ORDER).map((code) => ({ code })))
const edgeRuleRows = computed(() => orderedCodes(content.value.diagramRules.edges, EDGE_ORDER).map((code) => ({ code })))
const detailNodeRows = computed(() => orderedCodes(detail.value?.diagramRules?.nodes, NODE_ORDER).map((code) => ({ code })))
const detailEdgeRows = computed(() => orderedCodes(detail.value?.diagramRules?.edges, EDGE_ORDER).map((code) => ({ code })))

async function load() {
  loading.value = true
  try {
    const r = await adminApi.guide()
    loadError.value = ''
    versions.value = r.versions || []
  } catch (e) {
    loadError.value = describeLoadError(e, '指南版本加载失败，请重试')
  } finally { loading.value = false }
}

async function deleteGuide(row) {
  if (!row?.version || actionLoading.value) return
  if (Number(row.referenceCount || 0) > 0) {
    ElMessage.warning(`该版本已被 ${row.referenceCount} 个任务/材料/练习/题目/疑难问题文档引用，不能删除`)
    return
  }
  try {
    await ElMessageBox.confirm(
      `删除指南版本 ${row.version} 后不可恢复。该版本当前没有任何引用，是否继续？`,
      '删除指南版本',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  actionLoading.value = row.version
  try {
    await adminApi.deleteGuide(row.version)
    ElMessage.success(`已删除 ${row.version}`)
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    actionLoading.value = ''
  }
}

function openImport() {
  Object.assign(form, { version: '', scope: '' })
  fileId.value = ''
  fileName.value = ''
  parsed.value = false
  parseResult.value = null
  applyRawContent(blankContent())
  importVisible.value = true
}

function onGuideExceed() {
  ElMessage.warning('一次只能上传一个指南文件，请先移除已选文件')
}

function notifyUploadError(options, message) {
  // 必须让上传组件收到 onError，否则文件会一直停留在“上传中”状态；
  // 包一层 try/catch，避免组件回调内部异常冒泡成未捕获错误。
  try {
    options.onError(new Error(message))
  } catch (e) {
    /* 忽略组件回调异常 */
  }
}

function uploadFile(options) {
  const error = validateUploadFile(options.file, ['docx'], '仅支持 Word（.docx）文件')
  if (error) {
    ElMessage.error(error)
    notifyUploadError(options, error)
    return
  }
  const formData = new FormData()
  formData.append('file', options.file)
  formData.append('type', 'docx')
  fileApi.upload(formData).then((r) => {
    fileId.value = r.fileId
    fileName.value = (options.file && options.file.name) || r.fileName
    options.onSuccess(r)
  }).catch(() => {
    ElMessage.error('上传失败')
    notifyUploadError(options, '上传失败')
  })
}

async function onParse() {
  if (!fileId.value) { ElMessage.warning('请先上传指南文件'); return }
  parsing.value = true
  try {
    const r = await adminApi.parseGuide({ fileId: fileId.value })
    const parsedCount = Number(r.parsedCount || 0)
    const errors = Array.isArray(r.errors) ? r.errors : []
    const warnings = Array.isArray(r.warnings) ? r.warnings : []
    parseResult.value = {
      parsedCount,
      warnings,
      errors,
      canSave: r.canSave !== false && parsedCount > 0 && errors.length === 0
    }
    parsed.value = true
    if (parseResult.value.canSave) {
      applyContent(r.content || r)
      ElMessage.success(`已解析 ${parsedCount} 个标签，请核对后保存`)
      if (warnings.length) ElMessage.warning(warnings.join('；'))
    } else {
      applyRawContent(r.content || r)
      ElMessage.error(errors[0] || '指南解析未通过，不能保存')
    }
    if (!form.version) form.version = nextVersion(latestVersion.value)
  } catch (e) { /* ignore */ } finally { parsing.value = false }
}

function nextVersion(version) {
  const match = String(version || '').match(/^(.*?)(\d+)$/)
  if (!match) return ''
  return match[1] + (Number(match[2]) + 1)
}

async function onSave() {
  if (!form.version || !form.scope) { ElMessage.warning('请填写版本号和适用范围'); return }
  if (labelCount.value <= 0) { ElMessage.error('指南至少需要一个标签，请解析文件或手工添加后再保存'); return }
  if (saveBlocked.value) { ElMessage.error('解析结果未通过校验，请先修正后再保存'); return }
  saving.value = true
  try {
    const payload = JSON.parse(JSON.stringify(content.value))
    payload.diagramRules.legend = legendText.value.split('\n').map((v) => v.trim()).filter(Boolean)
    await adminApi.importGuide({ fileId: fileId.value, version: form.version, scope: form.scope, content: payload })
    ElMessage.success('指南版本已保存')
    importVisible.value = false
    load()
  } catch (e) { /* ignore */ } finally { saving.value = false }
}

async function viewDetail(row) {
  detailLoading.value = true
  detailVisible.value = true
  detail.value = null
  try {
    detail.value = await adminApi.guideDetail(row.version)
  } catch (e) {
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

function lineStyleName(value) {
  return { solid: '实线', dashed: '虚线', dotted: '点线', none: '无线' }[value] || value || '实线'
}
function shapeName(value) {
  return { rect: '矩形', circle: '圆形', square: '方形' }[value] || value || '矩形'
}
function fillName(value) {
  return { solid: '实心', hollow: '空心', light: '浅色', plus: '加号', slash: '斜线', none: '无' }[value] || value || '浅色'
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <span class="title">标注指南</span>
        <div class="head-actions">
          <el-button type="primary" @click="openImport">导入指南</el-button>
        </div>
      </div>
    </template>
    <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb">
      <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>
    <el-table v-if="!loadError" :data="versions" empty-text="暂无指南版本">
      <el-table-column prop="version" label="版本号" width="80" />
      <el-table-column prop="scope" label="适用范围" min-width="110" />
      <el-table-column prop="operator" label="操作人" width="70" />
      <el-table-column prop="importedAt" label="导入时间" width="130" />
      <el-table-column label="标签数" width="210" class-name="col-tag-count">
        <template #default="{ row }">
          <div class="label-count">
            <span>{{ Number(row.nonPropCount || 0) + Number(row.propCount || 0) + Number(row.relationCount || 0) }} 个</span>
            <el-tag v-if="(Number(row.nonPropCount || 0) + Number(row.propCount || 0) + Number(row.relationCount || 0)) === 0" type="danger" size="small">零标签</el-tag>
          </div>
          <div class="sub">非命题 {{ row.nonPropCount || 0 }} · 命题 {{ row.propCount || 0 }} · 关系 {{ row.relationCount || 0 }}</div>
        </template>
      </el-table-column>
      <el-table-column label="引用" width="110">
        <template #default="{ row }">
          <el-tag v-if="Number(row.referenceCount || 0) > 0" size="small" type="warning">被引用 {{ row.referenceCount }}</el-tag>
          <el-tag v-else size="small" type="info">无引用</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="viewDetail(row)">查看</el-button>
          <el-button
            v-if="Number(row.referenceCount || 0) === 0"
            link
            type="danger"
            :loading="actionLoading === row.version"
            @click="deleteGuide(row)"
          >删除</el-button>
          <el-tooltip v-else content="已被任务/材料/练习/题目引用，不能删除" placement="top">
            <span class="delete-disabled">删除</span>
          </el-tooltip>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="importVisible" title="导入指南" width="980px" top="4vh">
    <el-form label-width="100px">
      <el-form-item label="版本号"><el-input v-model="form.version" placeholder="如 v1.3" style="max-width: 220px;" /></el-form-item>
      <el-form-item label="适用范围"><el-input v-model="form.scope" placeholder="如：全部任务 / 仅教学" style="max-width: 360px;" /></el-form-item>
      <el-form-item label="指南文件">
        <el-upload :http-request="uploadFile" :limit="1" :on-exceed="onGuideExceed" accept=".docx">
          <el-button>{{ fileName || '选择指南文件' }}</el-button>
        </el-upload>
      </el-form-item>
      <el-form-item label=" ">
        <el-button type="primary" :loading="parsing" :disabled="!fileId" @click="onParse">解析指南文件</el-button>
        <span class="tip">解析只负责读出标签与图示规则，保存前可以逐项修改；不解析也可以手工维护。</span>
      </el-form-item>
    </el-form>

    <el-alert
      v-if="parseResult"
      :type="saveBlocked ? 'error' : (parseResult.warnings.length ? 'warning' : 'success')"
      :closable="false"
      show-icon
      :title="saveBlocked ? '解析未通过，不能保存' : `解析通过：共 ${parseResult.parsedCount} 个标签`"
      class="parse-result"
    >
      <div v-for="(error, i) in parseResult.errors" :key="'e' + i">{{ error }}</div>
      <div v-for="(warning, i) in parseResult.warnings" :key="'w' + i">提示：{{ warning }}</div>
    </el-alert>

    <el-divider content-position="left">指南内容（可修改）</el-divider>
    <el-tabs>
      <el-tab-pane label="非命题要素">
        <el-table :data="content.nonProps" size="small" max-height="260">
          <el-table-column prop="code" label="代码" width="90" />
          <el-table-column label="中文名" width="150"><template #default="{ row }"><el-input v-model="row.name" size="small" /></template></el-table-column>
          <el-table-column label="分组" width="120"><template #default="{ row }"><el-input v-model="row.group" size="small" /></template></el-table-column>
          <el-table-column label="说明"><template #default="{ row }"><el-input v-model="row.description" size="small" /></template></el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane label="命题要素">
        <el-table :data="content.props" size="small" max-height="260">
          <el-table-column prop="code" label="代码" width="90" />
          <el-table-column label="中文名" width="150"><template #default="{ row }"><el-input v-model="row.name" size="small" /></template></el-table-column>
          <el-table-column label="分组" width="120"><template #default="{ row }"><el-input v-model="row.group" size="small" /></template></el-table-column>
          <el-table-column label="说明"><template #default="{ row }"><el-input v-model="row.description" size="small" /></template></el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane label="关系类型">
        <el-table :data="content.relations" size="small" max-height="260">
          <el-table-column prop="code" label="代码" width="70" />
          <el-table-column label="中文名" width="120"><template #default="{ row }"><el-input v-model="row.name" size="small" /></template></el-table-column>
          <el-table-column label="形式化" width="150"><template #default="{ row }"><el-input v-model="row.formal" size="small" /></template></el-table-column>
          <el-table-column label="连线" width="110">
            <template #default="{ row }">
              <el-select v-model="row.lineStyle" size="small">
                <el-option label="实线" value="solid" /><el-option label="虚线" value="dashed" />
                <el-option label="点线" value="dotted" /><el-option label="无线" value="none" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="箭头" width="70"><template #default="{ row }"><el-switch v-model="row.arrow" size="small" /></template></el-table-column>
          <el-table-column label="颜色" width="110"><template #default="{ row }"><el-color-picker v-model="row.color" size="small" /></template></el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane label="图示规则">
        <div class="sub-title">命题节点</div>
        <el-table :data="nodeRuleRows" size="small" max-height="220">
          <el-table-column prop="code" label="代码" width="90" />
          <el-table-column label="图例名" width="150"><template #default="{ row }"><el-input v-model="content.diagramRules.nodes[row.code].label" size="small" /></template></el-table-column>
          <el-table-column label="形状" width="110">
            <template #default="{ row }">
              <el-select v-model="content.diagramRules.nodes[row.code].shape" size="small">
                <el-option label="矩形" value="rect" /><el-option label="圆形" value="circle" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="填充" width="110">
            <template #default="{ row }">
              <el-select v-model="content.diagramRules.nodes[row.code].fill" size="small">
                <el-option label="浅色" value="light" /><el-option label="实心" value="solid" /><el-option label="空心" value="hollow" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="颜色" width="110"><template #default="{ row }"><el-color-picker v-model="content.diagramRules.nodes[row.code].color" size="small" /></template></el-table-column>
        </el-table>

        <div class="sub-title">关系节点与连线</div>
        <el-table :data="edgeRuleRows" size="small" max-height="220">
          <el-table-column prop="code" label="代码" width="70" />
          <el-table-column label="图例名" width="120"><template #default="{ row }"><el-input v-model="content.diagramRules.edges[row.code].label" size="small" /></template></el-table-column>
          <el-table-column label="节点形状" width="100">
            <template #default="{ row }">
              <el-select v-model="content.diagramRules.edges[row.code].nodeShape" size="small">
                <el-option label="圆" value="circle" /><el-option label="方形" value="square" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="节点填充" width="100">
            <template #default="{ row }">
              <el-select v-model="content.diagramRules.edges[row.code].nodeFill" size="small">
                <el-option label="实心" value="solid" /><el-option label="空心" value="hollow" />
                <el-option label="加号" value="plus" /><el-option label="斜线" value="slash" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="连线" width="100">
            <template #default="{ row }">
              <el-select v-model="content.diagramRules.edges[row.code].lineStyle" size="small">
                <el-option label="实线" value="solid" /><el-option label="虚线" value="dashed" />
                <el-option label="点线" value="dotted" /><el-option label="无线" value="none" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="箭头" width="70"><template #default="{ row }"><el-switch v-model="content.diagramRules.edges[row.code].arrow" size="small" /></template></el-table-column>
          <el-table-column label="颜色" width="110"><template #default="{ row }"><el-color-picker v-model="content.diagramRules.edges[row.code].color" size="small" /></template></el-table-column>
        </el-table>

        <div class="sub-title">图例说明（每行一条）</div>
        <el-input v-model="legendText" type="textarea" :rows="3" />
      </el-tab-pane>
    </el-tabs>

    <template #footer>
      <el-button @click="importVisible = false">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="saveBlocked" @click="onSave">保存版本</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="detailVisible" :title="`指南 ${detail?.version || ''}`" width="900px" top="5vh">
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="版本号">{{ detail.version }}</el-descriptions-item>
          <el-descriptions-item label="适用范围">{{ detail.scope }}</el-descriptions-item>
          <el-descriptions-item label="导入时间">{{ detail.importedAt }}</el-descriptions-item>
          <el-descriptions-item label="操作人">{{ detail.operator }}</el-descriptions-item>
          <el-descriptions-item label="指南文件">{{ detail.fileName || '未保存原件' }}</el-descriptions-item>
        </el-descriptions>
        <el-tabs style="margin-top: 12px;">
          <el-tab-pane label="文档预览" lazy>
            <div style="max-height: 420px; overflow: auto;">
              <GuideDocumentPreview :version="detail.version" />
            </div>
          </el-tab-pane>
          <el-tab-pane label="非命题要素">
            <el-table :data="detail.nonProps" size="small" max-height="300">
              <el-table-column prop="code" label="代码" width="90" /><el-table-column prop="name" label="中文名" width="150" />
              <el-table-column prop="group" label="分组" width="120" /><el-table-column prop="description" label="说明" />
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="命题要素">
            <el-table :data="detail.props" size="small" max-height="300">
              <el-table-column prop="code" label="代码" width="90" /><el-table-column prop="name" label="中文名" width="150" />
              <el-table-column prop="group" label="分组" width="120" /><el-table-column prop="description" label="说明" />
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="关系类型">
            <el-table :data="detail.relations" size="small" max-height="300">
              <el-table-column prop="code" label="代码" width="70" /><el-table-column prop="name" label="中文名" width="110" />
              <el-table-column prop="formal" label="形式化" width="150" />
              <el-table-column label="连线" width="80"><template #default="{ row }">{{ lineStyleName(row.lineStyle) }}</template></el-table-column>
              <el-table-column label="箭头" width="70"><template #default="{ row }">{{ row.arrow ? '有' : '无' }}</template></el-table-column>
              <el-table-column label="颜色" width="110">
                <template #default="{ row }">
                  <span :style="{ display: 'inline-block', width: '12px', height: '12px', borderRadius: '3px', marginRight: '6px', verticalAlign: '-1px', background: row.color || '#303133' }" />
                  {{ row.color || '—' }}
                </template>
              </el-table-column>
              <el-table-column prop="description" label="说明" />
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="图示规则">
            <div class="sub-title">命题节点</div>
            <el-table :data="detailNodeRows" size="small" max-height="200">
              <el-table-column prop="code" label="代码" width="90" />
              <el-table-column label="图例名"><template #default="{ row }">{{ detail.diagramRules?.nodes?.[row.code]?.label }}</template></el-table-column>
              <el-table-column label="形状" width="80"><template #default="{ row }">{{ shapeName(detail.diagramRules?.nodes?.[row.code]?.shape) }}</template></el-table-column>
              <el-table-column label="填充" width="80"><template #default="{ row }">{{ fillName(detail.diagramRules?.nodes?.[row.code]?.fill) }}</template></el-table-column>
              <el-table-column label="颜色" width="120">
                <template #default="{ row }">
                  <span :style="{ display: 'inline-block', width: '12px', height: '12px', borderRadius: '3px', marginRight: '6px', verticalAlign: '-1px', background: detail.diagramRules?.nodes?.[row.code]?.color || '#409eff' }" />
                  {{ detail.diagramRules?.nodes?.[row.code]?.color || '—' }}
                </template>
              </el-table-column>
            </el-table>
            <div class="sub-title">关系节点与连线</div>
            <el-table :data="detailEdgeRows" size="small" max-height="200">
              <el-table-column prop="code" label="代码" width="70" />
              <el-table-column label="图例名"><template #default="{ row }">{{ detail.diagramRules?.edges?.[row.code]?.label }}</template></el-table-column>
              <el-table-column label="节点" width="120"><template #default="{ row }">{{ shapeName(detail.diagramRules?.edges?.[row.code]?.nodeShape) }} / {{ fillName(detail.diagramRules?.edges?.[row.code]?.nodeFill) }}</template></el-table-column>
              <el-table-column label="连线" width="80"><template #default="{ row }">{{ lineStyleName(detail.diagramRules?.edges?.[row.code]?.lineStyle) }}</template></el-table-column>
              <el-table-column label="箭头" width="70"><template #default="{ row }">{{ detail.diagramRules?.edges?.[row.code]?.arrow ? '有' : '无' }}</template></el-table-column>
              <el-table-column label="颜色" width="120">
                <template #default="{ row }">
                  <span :style="{ display: 'inline-block', width: '12px', height: '12px', borderRadius: '3px', marginRight: '6px', verticalAlign: '-1px', background: detail.diagramRules?.edges?.[row.code]?.color || '#303133' }" />
                  {{ detail.diagramRules?.edges?.[row.code]?.color || '—' }}
                </template>
              </el-table-column>
            </el-table>
            <div class="sub-title">图例</div>
            <div v-for="(line, i) in detail.diagramRules?.legend || []" :key="i" class="legend-line">{{ line }}</div>
          </el-tab-pane>
        </el-tabs>
      </template>
    </div>
    <template #footer><el-button @click="detailVisible = false">关闭</el-button></template>
  </el-dialog>
</template>

<style scoped>
.title { font-weight: 600; }
.mb { margin-bottom: 12px; }
.label-count { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.sub { color: var(--faint); font-size: 12px; margin-top: 2px; white-space: nowrap; }
:deep(.col-tag-count .cell) { white-space: nowrap; }
.delete-disabled { color: var(--faint); font-size: 13px; margin-left: 12px; }
.head { display: flex; justify-content: space-between; align-items: center; }
.head-actions { display: flex; align-items: center; gap: 12px; }
.current-tip { color: #67c23a; font-size: 13px; }
.parse-result { margin-bottom: 8px; }
.tip { margin-left: 12px; color: var(--faint); font-size: 12px; }
.sub-title { font-weight: 600; margin: 12px 0 6px; }
.legend-line { color: var(--muted); font-size: 13px; line-height: 1.8; }
</style>
