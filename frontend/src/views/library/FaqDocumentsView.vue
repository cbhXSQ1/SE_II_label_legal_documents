<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { guideApi, referenceApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { fmtDateTime } from '@/utils/format'

const auth = useAuthStore()
const isAdmin = computed(() => auth.identity === 'ADMIN')

const loading = ref(false)
const loadError = ref('')
const guides = ref([])
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const filters = reactive({ keyword: '', guideVersion: '' })

const detailVisible = ref(false)
const current = ref(null)

const editVisible = ref(false)
const editingId = ref('')
const saving = ref(false)
const form = reactive({
  title: '', guideVersion: '', problem: '', resolution: '', tags: [], status: 'PUBLISHED'
})

const STATUS_LABEL = { PUBLISHED: '已发布', DRAFT: '草稿' }
const STATUS_TAG = { PUBLISHED: 'success', DRAFT: 'info' }

function statusLabel(value) { return STATUS_LABEL[value] || value || '已发布' }
function statusTag(value) { return STATUS_TAG[value] || 'info' }

async function loadGuides() {
  try {
    const data = await guideApi.list()
    guides.value = data?.versions || []
  } catch (e) {
    guides.value = []
  }
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const params = { page: page.value, size: size.value }
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    if (filters.guideVersion) params.guideVersion = filters.guideVersion
    const data = await referenceApi.faqs(params)
    rows.value = data?.records || []
    total.value = Number(data?.total || 0)
    if (!Number.isFinite(total.value)) total.value = rows.value.length
  } catch (e) {
    loadError.value = e?.message || '疑难问题文档加载失败，请稍后重试'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function onFilterChange() {
  page.value = 1
  load()
}

function onPageChange(next) {
  page.value = next
  load()
}

function openDetail(row) {
  current.value = row
  detailVisible.value = true
}

function resetForm() {
  Object.assign(form, {
    title: '', guideVersion: '', problem: '', resolution: '', tags: [], status: 'PUBLISHED'
  })
}

function openCreate() {
  editingId.value = ''
  resetForm()
  editVisible.value = true
}

function openEdit(row) {
  editingId.value = row.faqId
  Object.assign(form, {
    title: row.title || '',
    guideVersion: row.guideVersion || '',
    problem: row.problem || '',
    resolution: row.resolution || '',
    tags: Array.isArray(row.tags) ? [...row.tags] : [],
    status: row.status || 'PUBLISHED'
  })
  detailVisible.value = false
  editVisible.value = true
}

async function onSave() {
  if (saving.value) return
  if (!form.title.trim()) { ElMessage.warning('请填写文档标题'); return }
  if (!form.problem.trim()) { ElMessage.warning('请填写遇到的问题或分歧'); return }
  if (!form.resolution.trim()) { ElMessage.warning('请填写处理办法或结论'); return }
  const payload = {
    title: form.title.trim(),
    guideVersion: form.guideVersion || '',
    problem: form.problem.trim(),
    resolution: form.resolution.trim(),
    tags: (form.tags || []).map((item) => String(item).trim()).filter(Boolean),
    status: form.status || 'PUBLISHED'
  }
  saving.value = true
  try {
    if (editingId.value) {
      await referenceApi.updateFaq(editingId.value, payload)
      ElMessage.success('文档已更新')
    } else {
      await referenceApi.createFaq(payload)
      ElMessage.success('文档已创建')
    }
    editVisible.value = false
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(
      `删除疑难问题文档“${row.title}”后不可恢复，是否继续？`,
      '删除文档',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) { return }
  try {
    await referenceApi.deleteFaq(row.faqId)
    ElMessage.success('文档已删除')
    await load()
  } catch (e) {
    // 拦截器已提示
  }
}

onMounted(() => {
  loadGuides()
  load()
})
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <div>
          <div class="title">疑难问题文档</div>
          <div class="subtitle">记录按指南处理分歧时遇到的问题与解决办法，所有身份均可阅读。</div>
        </div>
        <el-button v-if="isAdmin" type="primary" size="small" @click="openCreate">新建文档</el-button>
      </div>
    </template>

    <div class="filters">
      <el-input
        v-model="filters.keyword"
        placeholder="搜索标题 / 问题 / 处理办法 / 标签"
        clearable
        size="small"
        style="width: 280px;"
        @keyup.enter="onFilterChange"
        @clear="onFilterChange"
      />
      <el-select
        v-model="filters.guideVersion"
        placeholder="全部指南版本"
        clearable
        size="small"
        style="width: 190px;"
        @change="onFilterChange"
      >
        <el-option v-for="g in guides" :key="g.version" :label="`指南 ${g.version}`" :value="g.version" />
      </el-select>
      <el-button size="small" type="primary" plain @click="onFilterChange">查询</el-button>
      <el-button size="small" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb" />

    <el-table :data="rows" empty-text="暂无疑难问题文档" class="table">
      <el-table-column label="文档" min-width="260">
        <template #default="{ row }">
          <div class="doc-title">{{ row.title }}</div>
          <div v-if="row.tags?.length" class="tag-row">
            <el-tag v-for="tag in row.tags" :key="tag" size="small" effect="plain">{{ tag }}</el-tag>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="指南版本" width="120">
        <template #default="{ row }">
          <el-tag v-if="row.guideVersion" size="small" type="info">{{ row.guideVersion }}</el-tag>
          <span v-else class="muted">通用</span>
        </template>
      </el-table-column>
      <el-table-column v-if="isAdmin" label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="statusTag(row.status)">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="作者 / 更新人" width="150">
        <template #default="{ row }">
          <div>{{ row.authorName || '—' }}</div>
          <div class="muted small">{{ row.updatedByName || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="更新时间" width="170">
        <template #default="{ row }">{{ fmtDateTime(row.updatedAt) || row.updatedAt || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">查看</el-button>
          <template v-if="isAdmin">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="onDelete(row)">删除</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>

    <div v-if="total > size" class="pager">
      <el-pagination
        background
        layout="total, prev, pager, next"
        :total="total"
        :page-size="size"
        :current-page="page"
        @current-change="onPageChange"
      />
    </div>
  </el-card>

  <el-dialog v-model="detailVisible" :title="current?.title || '疑难问题文档'" width="min(720px, 94vw)">
    <template v-if="current">
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="指南版本">{{ current.guideVersion || '通用（未关联具体版本）' }}</el-descriptions-item>
        <el-descriptions-item v-if="isAdmin" label="状态">
          <el-tag size="small" :type="statusTag(current.status)">{{ statusLabel(current.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="作者">{{ current.authorName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="最近更新">
          {{ current.updatedByName || '—' }} · {{ fmtDateTime(current.updatedAt) || current.updatedAt || '—' }}
        </el-descriptions-item>
        <el-descriptions-item label="标签" :span="2">
          <template v-if="current.tags?.length">
            <el-tag v-for="tag in current.tags" :key="tag" size="small" effect="plain" class="tag-gap">{{ tag }}</el-tag>
          </template>
          <span v-else class="muted">无</span>
        </el-descriptions-item>
      </el-descriptions>
      <div class="section">
        <div class="section-title">遇到的问题 / 分歧</div>
        <div class="section-body">{{ current.problem }}</div>
      </div>
      <div class="section">
        <div class="section-title">处理办法 / 结论</div>
        <div class="section-body">{{ current.resolution }}</div>
      </div>
    </template>
    <template #footer>
      <el-button v-if="isAdmin && current" type="primary" plain @click="openEdit(current)">编辑</el-button>
      <el-button type="primary" @click="detailVisible = false">关闭</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="editVisible" :title="editingId ? '编辑疑难问题文档' : '新建疑难问题文档'" width="min(680px, 94vw)">
    <el-form label-width="100px">
      <el-form-item label="标题" required>
        <el-input v-model="form.title" maxlength="255" show-word-limit placeholder="例如：匹配关系 M 的命题类型如何判断" />
      </el-form-item>
      <el-form-item label="指南版本">
        <el-select v-model="form.guideVersion" clearable placeholder="可选：关联指南版本" style="width: 100%;">
          <el-option v-for="g in guides" :key="g.version" :label="`指南 ${g.version}（${g.scope || '全部任务'}）`" :value="g.version" />
        </el-select>
      </el-form-item>
      <el-form-item label="标签">
        <el-select
          v-model="form.tags"
          multiple
          filterable
          allow-create
          default-first-option
          placeholder="输入后回车添加，例如：匹配关系、图示、裁定"
          style="width: 100%;"
        >
          <el-option v-for="tag in form.tags" :key="tag" :label="tag" :value="tag" />
        </el-select>
      </el-form-item>
      <el-form-item label="问题 / 分歧" required>
        <el-input v-model="form.problem" type="textarea" :rows="4" placeholder="描述按指南处理时遇到的具体问题、分歧点或易错点" />
      </el-form-item>
      <el-form-item label="处理办法" required>
        <el-input v-model="form.resolution" type="textarea" :rows="5" placeholder="写明依据指南的处理办法、结论或操作建议" />
      </el-form-item>
      <el-form-item label="状态">
        <el-radio-group v-model="form.status">
          <el-radio value="PUBLISHED">已发布</el-radio>
          <el-radio value="DRAFT">草稿</el-radio>
        </el-radio-group>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="saving" @click="editVisible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.title { font-family: var(--font-display); font-weight: 600; font-size: 17px; }
.subtitle { color: var(--muted); font-size: 12.5px; line-height: 1.6; margin-top: 4px; }
.filters { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.mb { margin-bottom: 12px; }
.doc-title { font-weight: 600; color: var(--ink); }
.tag-row { display: flex; gap: 4px; flex-wrap: wrap; margin-top: 5px; }
.tag-gap { margin-right: 6px; margin-bottom: 4px; }
.muted { color: var(--faint); }
.small { font-size: 12px; margin-top: 2px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.section { margin-top: 14px; }
.section-title { font-weight: 600; color: var(--ink); margin-bottom: 6px; }
.section-body { white-space: pre-wrap; line-height: 1.75; color: var(--ink-2); background: #faf8f3; border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; }
</style>
