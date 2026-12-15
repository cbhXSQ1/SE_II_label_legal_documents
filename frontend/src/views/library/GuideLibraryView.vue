<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { guideApi, referenceApi } from '@/api'
import { normalizeGuideContent } from '@/utils/guide'
import { fmtDateTime } from '@/utils/format'
import { useAuthStore } from '@/store/auth'
import GuideDiagramRulesPanel from '@/components/GuideDiagramRulesPanel.vue'
import GuideDocumentPreview from '@/components/GuideDocumentPreview.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const isAdmin = computed(() => auth.identity === 'ADMIN')

const loading = ref(false)
const loadError = ref('')
const versions = ref([])
const keyword = ref('')
const thumbnails = ref({})

const selectedVersion = ref('')
const selectedMeta = ref(null)
const contentLoading = ref(false)
const contentError = ref('')
const content = ref(normalizeGuideContent(null))
const activeTab = ref('doc')

const filteredVersions = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  if (!q) return versions.value
  return versions.value.filter((item) =>
    String(item.version || '').toLowerCase().includes(q)
    || String(item.scope || '').toLowerCase().includes(q))
})

function thumbState(version) {
  return thumbnails.value[version] || { loading: true, html: '', fileName: '', format: '', loaded: false }
}

function setThumb(version, state) {
  thumbnails.value = { ...thumbnails.value, [version]: state }
}

async function loadThumbnail(version) {
  const existing = thumbnails.value[version]
  if (existing?.loaded) return
  setThumb(version, { ...(existing || {}), loading: true })
  try {
    const data = await referenceApi.guideThumbnail(version)
    setThumb(version, {
      loading: false,
      loaded: true,
      html: data?.html || '',
      fileName: data?.fileName || '',
      format: data?.format || '',
      hasHtml: !!data?.hasHtml
    })
  } catch (e) {
    setThumb(version, {
      loading: false,
      loaded: true,
      html: '',
      fileName: '',
      format: '',
      hasHtml: false
    })
  }
}

async function loadThumbnails() {
  if (!versions.value.length) return
  await Promise.all(versions.value.map((item) => loadThumbnail(item.version)))
}

function lineStyleText(value) {
  return { solid: '实线', dashed: '虚线', dotted: '点线', none: '无' }[value] || value || '实线'
}

async function selectVersion(version) {
  if (!version) return
  selectedVersion.value = version
  selectedMeta.value = versions.value.find((item) => item.version === version) || { version }
  activeTab.value = 'doc'
  contentLoading.value = true
  contentError.value = ''
  try {
    const data = await guideApi.content(version)
    content.value = normalizeGuideContent(data)
    selectedMeta.value = {
      ...(selectedMeta.value || {}),
      version: data?.version || version,
      scope: data?.scope || selectedMeta.value?.scope || ''
    }
  } catch (e) {
    contentError.value = e?.message || '指南内容加载失败，请稍后重试'
    content.value = normalizeGuideContent(null)
  } finally {
    contentLoading.value = false
  }
}

function openGuide(version) {
  if (!version) return
  selectVersion(version)
  if (route.query.version !== version) {
    router.push({ query: { ...route.query, version } }).catch(() => {})
  }
}

function backToList() {
  const query = { ...route.query }
  delete query.version
  router.push({ query }).catch(() => {})
}

async function showList() {
  selectedVersion.value = ''
  selectedMeta.value = null
  activeTab.value = 'doc'
  await loadThumbnails()
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await guideApi.list()
    versions.value = data?.versions || []
    const wanted = typeof route.query.version === 'string' ? route.query.version : ''
    if (wanted && versions.value.some((item) => item.version === wanted)) {
      await selectVersion(wanted)
    } else {
      await showList()
    }
  } catch (e) {
    loadError.value = e?.message || '指南版本加载失败，请稍后重试'
    ElMessage.error(loadError.value)
  } finally {
    loading.value = false
  }
}

watch(() => route.query.version, async (value) => {
  const version = typeof value === 'string' ? value : ''
  if (version) {
    if (version !== selectedVersion.value && versions.value.some((item) => item.version === version)) {
      await selectVersion(version)
    }
  } else if (selectedVersion.value) {
    await showList()
  }
})

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <div>
          <div class="title">资料阅读</div>
          <div class="subtitle">全部已导入的指南版本，所有身份均可阅读；点击指南卡片查看完整文档网页预览。</div>
        </div>
        <el-button v-if="isAdmin" size="small" @click="router.push('/admin/guide')">管理指南版本</el-button>
      </div>
    </template>

    <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb" />

    <!-- 指南卡片列表 -->
    <template v-if="!selectedVersion">
      <div class="list-toolbar">
        <el-input v-model="keyword" placeholder="搜索版本号 / 适用范围" clearable size="small" style="width: 260px;" />
        <span class="count">共 {{ filteredVersions.length }} 个指南版本</span>
      </div>

      <div v-if="filteredVersions.length" class="guide-grid">
        <button
          v-for="item in filteredVersions"
          :key="item.version"
          type="button"
          class="guide-card"
          @click="openGuide(item.version)"
        >
          <div class="thumb-page">
            <div v-if="thumbState(item.version).loading" class="thumb-loading">预览生成中…</div>
            <div
              v-else-if="thumbState(item.version).html"
              class="thumb-html"
              v-html="thumbState(item.version).html"
            />
            <div v-else class="thumb-fallback">
              <div class="thumb-file-type">{{ (thumbState(item.version).format || 'DOC').toUpperCase() }}</div>
              <div class="thumb-file-name">{{ thumbState(item.version).fileName || `${item.version} 指南` }}</div>
              <div class="thumb-file-hint">该格式暂不支持缩略预览</div>
            </div>
            <div class="thumb-shade" />
            <span class="thumb-action">查看完整指南 →</span>
          </div>
          <div class="card-info">
            <div class="card-title-row">
              <span class="card-title">指南 {{ item.version }}</span>
              <el-tag v-if="item.status" size="small" effect="plain">{{ item.status }}</el-tag>
            </div>
            <div class="card-scope">{{ item.scope || '未填写适用范围' }}</div>
            <div class="card-meta">导入：{{ fmtDateTime(item.importedAt) || item.importedAt || '—' }}</div>
          </div>
        </button>
      </div>
      <el-empty v-else-if="!loading" :image-size="60" :description="keyword ? '没有匹配的指南版本' : '暂无指南版本'" />
    </template>

    <!-- 指南完整预览 -->
    <template v-else>
      <div class="detail-nav">
        <el-button link type="primary" @click="backToList">← 返回资料列表</el-button>
      </div>
      <el-alert
        v-if="contentError"
        type="error"
        :closable="false"
        show-icon
        :title="contentError"
        class="mb"
      />
      <div class="detail-head">
        <div>
          <div class="detail-title">指南 {{ selectedVersion }}</div>
          <div class="detail-sub">适用范围：{{ selectedMeta?.scope || '—' }} · 只读内容</div>
        </div>
      </div>
      <div v-loading="contentLoading">
        <el-tabs v-model="activeTab">
          <el-tab-pane label="指南全文" name="doc">
            <GuideDocumentPreview :version="selectedVersion" />
          </el-tab-pane>
          <el-tab-pane :label="`非命题要素（${content.nonProps.length}）`">
            <el-table :data="content.nonProps" size="small" max-height="380" empty-text="暂无内容">
              <el-table-column prop="code" label="代码" width="90" />
              <el-table-column prop="name" label="名称" width="150" />
              <el-table-column prop="group" label="分组" width="110" />
              <el-table-column prop="description" label="说明" min-width="300" />
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="`命题要素（${content.props.length}）`">
            <el-table :data="content.props" size="small" max-height="380" empty-text="暂无内容">
              <el-table-column prop="code" label="代码" width="90" />
              <el-table-column prop="name" label="名称" width="170" />
              <el-table-column prop="group" label="分组" width="110" />
              <el-table-column prop="description" label="说明" min-width="300" />
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="`关系（${content.relations.length}）`">
            <el-table :data="content.relations" size="small" max-height="380" empty-text="暂无内容">
              <el-table-column prop="code" label="代码" width="70" />
              <el-table-column prop="name" label="名称" width="120" />
              <el-table-column prop="formal" label="形式" width="160" />
              <el-table-column label="连线" width="80">
                <template #default="{ row }">{{ lineStyleText(row.lineStyle) }}</template>
              </el-table-column>
              <el-table-column label="方向" width="90">
                <template #default="{ row }">{{ row.arrow ? '有箭头' : '无箭头' }}</template>
              </el-table-column>
              <el-table-column label="说明" min-width="300">
                <template #default="{ row }">{{ row.description }}（{{ row.arrow ? '箭头指向被作用命题' : '无箭头' }}）</template>
              </el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="图示规则">
            <div class="rules-scroll">
              <GuideDiagramRulesPanel :rules="content.diagramRules" />
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </template>
  </el-card>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.title { font-family: var(--font-display); font-weight: 600; font-size: 17px; }
.subtitle { color: var(--muted); font-size: 12.5px; line-height: 1.6; margin-top: 4px; }
.mb { margin-bottom: 12px; }
.list-toolbar { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 14px; }
.count { color: var(--muted); font-size: 12.5px; }

.guide-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  gap: 16px;
}
.guide-card {
  display: flex;
  flex-direction: column;
  text-align: left;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--surface);
  cursor: pointer;
  overflow: hidden;
  transition: transform .18s ease, box-shadow .18s ease, border-color .18s ease;
}
.guide-card:hover {
  transform: translateY(-2px);
  border-color: var(--accent);
  box-shadow: 0 8px 24px rgba(61, 45, 24, .10);
}
.thumb-page {
  position: relative;
  margin: 12px 12px 0;
  height: 230px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
  box-shadow: 0 2px 8px rgba(0, 0, 0, .05);
}
.thumb-html {
  width: 250%;
  height: 250%;
  transform: scale(.4);
  transform-origin: top left;
  padding: 16px 20px;
  box-sizing: border-box;
  pointer-events: none;
  color: #1b1a17;
  font-size: 15px;
  line-height: 1.75;
}
.thumb-html :deep(h1) {
  font-family: var(--font-display);
  font-size: 22px;
  text-align: center;
  margin: 0 0 10px;
  line-height: 1.4;
}
.thumb-html :deep(h2) {
  font-size: 17px;
  margin: 14px 0 8px;
  border-bottom: 1px solid #e6e0d5;
  padding-bottom: 4px;
}
.thumb-html :deep(h3) { font-size: 15px; margin: 10px 0 6px; }
.thumb-html :deep(p) { margin: 5px 0; text-align: justify; }
.thumb-html :deep(table) { width: 100%; border-collapse: collapse; font-size: 12px; margin: 8px 0; }
.thumb-html :deep(th),
.thumb-html :deep(td) { border: 1px solid #d8d2c6; padding: 4px 6px; vertical-align: top; }
.thumb-html :deep(th) { background: #f5f1e8; }
.thumb-html :deep(img) { display: none; }
.thumb-shade {
  position: absolute;
  left: 0; right: 0; bottom: 0;
  height: 56px;
  background: linear-gradient(to bottom, rgba(255, 255, 255, 0), #fff 85%);
  pointer-events: none;
}
.thumb-action {
  position: absolute;
  right: 10px;
  bottom: 10px;
  padding: 3px 9px;
  border-radius: 999px;
  background: rgba(247, 244, 237, .95);
  border: 1px solid var(--line);
  color: var(--accent);
  font-size: 11px;
  font-weight: 500;
}
.thumb-loading {
  height: 100%;
  display: grid;
  place-items: center;
  color: var(--muted);
  font-size: 12.5px;
}
.thumb-fallback {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 18px;
  text-align: center;
  background: repeating-linear-gradient(0deg, #fff, #fff 26px, #faf8f3 26px, #faf8f3 27px);
}
.thumb-file-type {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: 600;
  color: var(--accent);
  letter-spacing: .06em;
}
.thumb-file-name { font-size: 12px; color: var(--ink-2); word-break: break-all; line-height: 1.5; }
.thumb-file-hint { font-size: 11px; color: var(--faint); }
.card-info { padding: 12px 14px 14px; }
.card-title-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.card-title { font-weight: 600; font-size: 15px; color: var(--ink); }
.card-scope { margin-top: 5px; font-size: 12.5px; color: var(--muted); line-height: 1.5; word-break: break-word; }
.card-meta { margin-top: 5px; font-size: 12px; color: var(--faint); }

.detail-nav { margin-bottom: 8px; }
.detail-head { display: flex; justify-content: space-between; align-items: flex-end; gap: 10px; margin-bottom: 10px; }
.detail-title { font-weight: 600; font-size: 16px; }
.detail-sub { color: var(--muted); font-size: 12.5px; margin-top: 3px; }
.rules-scroll { max-height: 520px; overflow: auto; padding-right: 4px; }
@media (max-width: 620px) {
  .guide-grid { grid-template-columns: 1fr; }
}
</style>
