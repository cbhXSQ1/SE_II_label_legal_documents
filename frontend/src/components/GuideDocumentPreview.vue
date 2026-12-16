<script setup>
import { ref, computed, watch, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { referenceApi } from '@/api'

const props = defineProps({
  version: { type: String, required: true },
  fill: { type: Boolean, default: false }
})

const loading = ref(false)
const error = ref('')
const html = ref('')
const fileName = ref('')
const format = ref('')
const hasFile = ref(false)
const fileBlobUrl = ref('')
const fileLoading = ref(false)
let loadSeq = 0

const normalizedFormat = computed(() => String(format.value || '').toLowerCase())
const isPdf = computed(() => normalizedFormat.value === 'pdf')
const isImage = computed(() => ['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'svg'].includes(normalizedFormat.value))
const canPreviewFile = computed(() => (isPdf.value || isImage.value) && !!fileBlobUrl.value)
const emptyDescription = computed(() => (hasFile.value
  ? `该指南原件为 ${normalizedFormat.value || '未知'} 格式，暂不支持网页内转换预览，请下载原件查看`
  : '该指南没有保存可预览的文档原件'))

function revokeBlob() {
  if (fileBlobUrl.value) {
    URL.revokeObjectURL(fileBlobUrl.value)
    fileBlobUrl.value = ''
  }
}

async function loadFileBlob(version, seq) {
  fileLoading.value = true
  try {
    const blob = await referenceApi.guideFile(version)
    if (seq !== loadSeq) return
    revokeBlob()
    fileBlobUrl.value = URL.createObjectURL(blob)
  } catch (e) {
    if (seq === loadSeq) error.value = e?.message || '指南原件加载失败'
  } finally {
    if (seq === loadSeq) fileLoading.value = false
  }
}

async function load() {
  const version = props.version
  const seq = ++loadSeq
  revokeBlob()
  html.value = ''
  fileName.value = ''
  format.value = ''
  hasFile.value = false
  error.value = ''
  if (!version) {
    loading.value = false
    return
  }
  loading.value = true
  try {
    const data = await referenceApi.guideDocument(version)
    if (seq !== loadSeq) return
    html.value = data?.html || ''
    fileName.value = data?.fileName || ''
    format.value = data?.format || ''
    hasFile.value = !!data?.hasFile
    if (!html.value && hasFile.value && (isPdf.value || isImage.value)) {
      await loadFileBlob(version, seq)
    }
  } catch (e) {
    if (seq === loadSeq) error.value = e?.message || '指南文档加载失败，请稍后重试'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

async function downloadOriginal() {
  try {
    const blob = await referenceApi.guideFile(props.version)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = fileName.value || `指南-${props.version}`
    document.body.appendChild(link)
    link.click()
    link.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (e) {
    ElMessage.error(e?.message || '指南原件下载失败')
  }
}

watch(() => props.version, load, { immediate: true })
onBeforeUnmount(() => {
  loadSeq++
  revokeBlob()
})
</script>

<template>
  <div class="guide-document-preview" :class="{ fill }" v-loading="loading || fileLoading">
    <el-alert v-if="error" type="error" :closable="false" show-icon :title="error" class="mb" />

    <template v-if="!error && html">
      <div v-if="fileName || hasFile" class="doc-meta">
        <span>{{ fileName ? `原件：${fileName}` : '' }}</span>
        <el-button v-if="hasFile" link type="primary" size="small" @click="downloadOriginal">下载原件</el-button>
      </div>
      <article class="guide-doc-content" v-html="html" />
    </template>

    <template v-else-if="!error && canPreviewFile">
      <div v-if="fileName || hasFile" class="doc-meta">
        <span>{{ fileName ? `原件：${fileName}` : '' }}</span>
        <el-button v-if="hasFile" link type="primary" size="small" @click="downloadOriginal">下载原件</el-button>
      </div>
      <iframe v-if="isPdf" :src="fileBlobUrl" class="doc-frame" title="指南 PDF 预览" />
      <img v-else :src="fileBlobUrl" class="doc-image" alt="指南图片预览" />
    </template>

    <el-empty v-else-if="!error && !loading" :image-size="60" :description="emptyDescription">
      <el-button v-if="hasFile" type="primary" plain @click="downloadOriginal">下载原件</el-button>
    </el-empty>
  </div>
</template>

<style scoped>
.guide-document-preview { min-height: 220px; }
.guide-document-preview.fill {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  height: 100%;
}
.guide-document-preview.fill :deep(.el-alert) { flex: none; }
.guide-document-preview.fill :deep(.el-empty) {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
}
.guide-document-preview.fill .doc-frame {
  flex: 1;
  min-height: 360px;
  height: auto;
}
.mb { margin-bottom: 12px; }
.doc-meta {
  display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap;
  margin-bottom: 8px; font-size: 12px; color: var(--muted);
}
.guide-document-preview.fill .doc-meta { flex: none; }
.guide-doc-content {
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
  padding: 28px clamp(16px, 4vw, 48px);
  max-height: 74vh;
  overflow: auto;
  line-height: 1.85;
  color: var(--ink);
  font-size: 14px;
}
.guide-document-preview.fill .guide-doc-content {
  flex: 1;
  min-height: 0;
  max-height: none;
  height: auto;
}
.guide-doc-content :deep(h1) {
  font-family: var(--font-display);
  font-size: 24px;
  text-align: center;
  margin: 0 0 18px;
  line-height: 1.45;
}
.guide-doc-content :deep(h2) {
  font-family: var(--font-display);
  font-size: 20px;
  margin: 28px 0 12px;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--line);
  line-height: 1.5;
}
.guide-doc-content :deep(h3) {
  font-size: 17px;
  margin: 22px 0 10px;
  line-height: 1.55;
}
.guide-doc-content :deep(h4) {
  font-size: 15px;
  margin: 18px 0 8px;
}
.guide-doc-content :deep(p) {
  margin: 8px 0;
  text-align: justify;
  line-height: 1.9;
}
.guide-doc-content :deep(table) {
  width: 100%;
  min-width: 1000px;
  table-layout: auto;
  border-collapse: collapse;
  margin: 12px 0 18px;
  font-size: 13px;
  display: table;
}
.guide-doc-content :deep(th),
.guide-doc-content :deep(td) {
  border: 1px solid #d8d2c6;
  padding: 7px 10px;
  min-width: 80px;
  vertical-align: top;
  text-align: left;
  word-break: normal;
  overflow-wrap: break-word;
  line-height: 1.7;
}
.guide-doc-content :deep(th) {
  background: #f5f1e8;
  font-weight: 600;
  white-space: nowrap;
}
.guide-doc-content :deep(td p),
.guide-doc-content :deep(th p) {
  margin: 0 0 4px;
  text-align: left;
}
.guide-doc-content :deep(img) {
  max-width: 100%;
  height: auto;
  display: inline-block;
  vertical-align: middle;
  margin: 4px 0;
}
.guide-doc-content :deep(strong) { font-weight: 600; }
.doc-frame {
  width: 100%;
  height: 74vh;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
}
.doc-image {
  max-width: 100%;
  border: 1px solid var(--line);
  border-radius: 10px;
}
</style>
