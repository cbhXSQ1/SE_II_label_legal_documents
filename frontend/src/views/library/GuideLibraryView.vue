<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { guideApi } from '@/api'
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
    if (route.query.version !== version) {
      router.replace({ query: { ...route.query, version } }).catch(() => {})
    }
  } catch (e) {
    contentError.value = e?.message || '指南内容加载失败，请稍后重试'
    content.value = normalizeGuideContent(null)
  } finally {
    contentLoading.value = false
  }
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await guideApi.list()
    versions.value = data?.versions || []
    const wanted = typeof route.query.version === 'string' ? route.query.version : ''
    const initial = versions.value.find((item) => item.version === wanted)?.version
      || versions.value[0]?.version || ''
    if (initial) {
      await selectVersion(initial)
    } else {
      selectedVersion.value = ''
      selectedMeta.value = null
    }
  } catch (e) {
    loadError.value = e?.message || '指南版本加载失败，请稍后重试'
    ElMessage.error(loadError.value)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <div>
          <div class="title">资料阅读</div>
          <div class="subtitle">全部已导入的指南版本，所有身份均可阅读；任务、练习、题目仍按各自绑定的版本读取规则。</div>
        </div>
        <el-button v-if="isAdmin" size="small" @click="router.push('/admin/guide')">管理指南版本</el-button>
      </div>
    </template>

    <el-alert
      v-if="loadError"
      type="error"
      :closable="false"
      show-icon
      :title="loadError"
      class="mb"
    />

    <div class="library-layout">
      <aside class="version-side">
        <el-input v-model="keyword" placeholder="搜索版本号 / 适用范围" clearable size="small" class="mb-sm" />
        <div class="version-list">
          <button
            v-for="item in filteredVersions"
            :key="item.version"
            type="button"
            class="version-item"
            :class="{ active: item.version === selectedVersion }"
            @click="selectVersion(item.version)"
          >
            <div class="version-title">指南 {{ item.version }}</div>
            <div class="version-sub">{{ item.scope || '未填写适用范围' }}</div>
            <div class="version-sub">导入：{{ fmtDateTime(item.importedAt) || item.importedAt || '—' }}</div>
          </button>
          <el-empty v-if="!filteredVersions.length" :image-size="50" description="暂无指南版本" />
        </div>
      </aside>

      <section class="version-main" v-loading="contentLoading">
        <el-alert
          v-if="contentError"
          type="error"
          :closable="false"
          show-icon
          :title="contentError"
          class="mb"
        />
        <template v-else-if="selectedVersion">
          <div class="detail-head">
            <div>
              <div class="detail-title">指南 {{ selectedVersion }}</div>
              <div class="detail-sub">
                适用范围：{{ selectedMeta?.scope || '—' }} · 只读内容
              </div>
            </div>
          </div>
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
        </template>
        <el-empty v-else description="请选择左侧指南版本" />
      </section>
    </div>
  </el-card>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.title { font-family: var(--font-display); font-weight: 600; font-size: 17px; }
.subtitle { color: var(--muted); font-size: 12.5px; line-height: 1.6; margin-top: 4px; }
.mb { margin-bottom: 12px; }
.mb-sm { margin-bottom: 8px; }
.library-layout { display: grid; grid-template-columns: 280px minmax(0, 1fr); gap: 16px; align-items: start; }
.version-side { border: 1px solid var(--line); border-radius: var(--radius); padding: 12px; background: var(--surface); }
.version-list { display: flex; flex-direction: column; gap: 8px; max-height: 620px; overflow: auto; }
.version-item {
  width: 100%; text-align: left; border: 1px solid var(--line); border-radius: 10px;
  background: #fff; padding: 10px 12px; cursor: pointer; transition: border-color .2s ease, background .2s ease;
}
.version-item:hover { border-color: var(--accent); background: #fffdfa; }
.version-item.active { border-color: var(--accent); background: #f7f1e7; box-shadow: 0 0 0 2px rgba(138, 90, 59, .08); }
.version-title { font-weight: 600; font-size: 14px; color: var(--ink); }
.version-sub { margin-top: 4px; font-size: 12px; color: var(--muted); line-height: 1.5; word-break: break-word; }
.version-main { min-width: 0; }
.detail-head { display: flex; justify-content: space-between; align-items: flex-end; gap: 10px; margin-bottom: 8px; }
.detail-title { font-weight: 600; font-size: 16px; }
.detail-sub { color: var(--muted); font-size: 12.5px; margin-top: 3px; }
.rules-scroll { max-height: 520px; overflow: auto; padding-right: 4px; }
@media (max-width: 860px) {
  .library-layout { grid-template-columns: 1fr; }
  .version-list { max-height: 260px; }
}
</style>
