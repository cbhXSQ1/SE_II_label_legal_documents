<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { buildDocumentParts } from '@/utils/finalEdit'

// 最终确认编辑模式下的交互式原文面板：对齐标注员工作台 doc-pane / paper-seg 风格。
// 已切分段落以圆角矩形框展示；选区外未切分的原文保持普通文本，不会自动成为要素；支持拖选文字确认切分。
const props = defineProps({
  text: { type: String, default: '' },
  title: { type: String, default: '' },
  caseNo: { type: String, default: '' },
  documentId: { type: String, default: '' },
  segments: { type: Array, default: () => [] },
  activeId: { type: String, default: '' },
  checkedIds: { type: Array, default: () => [] }
})
const emit = defineEmits(['select', 'confirm-cut'])

const pdfScrollRef = ref(null)
const paperBodyRef = ref(null)
const pendingSelection = ref(null)
let suppressPaperClick = false

const sourceText = computed(() => {
  if (props.text) return String(props.text)
  return (props.segments || [])
    .filter((seg) => seg && typeof seg === 'object')
    .map((seg) => String(seg.text ?? ''))
    .join('')
})

const parts = computed(() => buildDocumentParts(props.segments, sourceText.value))

function isChecked(id) {
  return (props.checkedIds || []).some((item) => String(item) === String(id))
}

function pointOffsetInRoot(root, node, offset) {
  if (!root) return 0
  if (node === root) {
    let sum = 0
    for (let i = 0; i < offset && i < root.childNodes.length; i += 1) {
      sum += root.childNodes[i].textContent?.length || 0
    }
    return sum
  }
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  let total = 0
  let current = walker.nextNode()
  while (current) {
    if (current === node) return total + Math.min(offset, current.textContent?.length || 0)
    total += current.textContent?.length || 0
    current = walker.nextNode()
  }
  return total
}

function clearSelection() {
  pendingSelection.value = null
  const selection = window.getSelection?.()
  if (selection) selection.removeAllRanges()
}

function capturePaperSelection() {
  const selection = window.getSelection?.()
  if (!selection || selection.rangeCount === 0 || selection.isCollapsed) {
    pendingSelection.value = null
    return
  }
  const range = selection.getRangeAt(0)
  const root = paperBodyRef.value
  if (!root || !root.contains(range.commonAncestorContainer)) {
    pendingSelection.value = null
    return
  }
  let start = pointOffsetInRoot(root, range.startContainer, range.startOffset)
  let end = pointOffsetInRoot(root, range.endContainer, range.endOffset)
  if (start > end) [start, end] = [end, start]
  const source = sourceText.value
  start = Math.max(0, Math.min(source.length, start))
  end = Math.max(0, Math.min(source.length, end))
  while (start < end && /\s/.test(source[start])) start += 1
  while (end > start && /\s/.test(source[end - 1])) end -= 1
  if (end <= start) {
    pendingSelection.value = null
    return
  }
  suppressPaperClick = true
  setTimeout(() => { suppressPaperClick = false }, 0)
  pendingSelection.value = {
    start,
    end,
    text: source.slice(start, end)
  }
}

function confirmSelection() {
  const selection = pendingSelection.value
  if (!selection) return
  emit('confirm-cut', { start: selection.start, end: selection.end, text: selection.text })
  clearSelection()
}

function onSegmentClick(part) {
  if (suppressPaperClick) {
    suppressPaperClick = false
    return
  }
  const selection = window.getSelection?.()
  if (selection && String(selection.toString() || '').trim()) return
  if (!part?.segment?.id) return
  emit('select', part.segment.id)
}

async function scrollToActive() {
  if (!props.activeId) return
  await nextTick()
  const container = pdfScrollRef.value
  if (!container) return
  const targets = Array.from(container.querySelectorAll('.paper-seg'))
  const target = targets.find((el) => el.dataset.seg === String(props.activeId))
  if (!target) return
  const cRect = container.getBoundingClientRect()
  const tRect = target.getBoundingClientRect()
  if (tRect.top < cRect.top || tRect.bottom > cRect.bottom) {
    container.scrollTo({
      top: container.scrollTop + (tRect.top - cRect.top) - container.clientHeight / 2 + tRect.height / 2,
      behavior: 'smooth'
    })
  }
}

watch(() => props.activeId, () => { scrollToActive() })
watch(() => [props.segments, props.text], () => {
  // 段落边界变化后原选区偏移可能失效，清掉待确认选区
  pendingSelection.value = null
})

defineExpose({ clearSelection })
</script>

<template>
  <aside class="source-shell edit-doc-shell">
    <div class="doc-pane">
      <div class="doc-pane-head">
        <div class="doc-pane-titles">
          <div class="doc-pane-title">裁判理由原文</div>
          <div class="doc-pane-sub">拖选文字后确认切分；选区外原文保持未切分，不会自动列为要素</div>
        </div>
      </div>
      <div ref="pdfScrollRef" class="pdf-scroll">
        <article class="paper-sheet">
          <header class="paper-head">
            <div v-if="caseNo" class="paper-case">{{ caseNo }}</div>
            <h1 class="paper-title">{{ title || '裁判文书' }}</h1>
            <div class="paper-sub">裁判理由原文</div>
          </header>
          <div class="paper-rule"></div>
          <div
            ref="paperBodyRef"
            class="paper-body selectable"
            @mouseup="capturePaperSelection"
            @keyup="capturePaperSelection"
          >
            <template v-for="part in parts" :key="part.key">
              <span
                v-if="part.segment"
                class="paper-seg"
                :class="{ active: part.segment.id === activeId, checked: isChecked(part.segment.id) }"
                :data-seg="part.segment.id"
                @click="onSegmentClick(part)"
              >{{ part.text }}</span>
              <template v-else>{{ part.text }}</template>
            </template>
            <span v-if="!sourceText" class="paper-empty">（原文为空）</span>
          </div>
          <footer class="paper-foot">— 拖选文字，确认后切分（未选中的原文保持未切分） —</footer>
        </article>
      </div>
      <div v-if="pendingSelection" class="paper-selection-bar">
        <div class="selection-info">
          <b>已选 {{ pendingSelection.text.length }} 字：</b>{{ pendingSelection.text }}
        </div>
        <div class="selection-actions">
          <el-button size="small" type="primary" @click="confirmSelection">确认切分</el-button>
          <el-button size="small" @click="clearSelection">取消</el-button>
        </div>
      </div>
    </div>
  </aside>
</template>

<style scoped>
.edit-doc-shell {
  width: clamp(360px, 34vw, 560px);
  flex: 0 0 auto;
  min-width: 0;
  min-height: 0;
  box-sizing: border-box;
}
.doc-pane {
  width: 100%;
  height: 100%;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
  overflow: hidden;
}
.doc-pane-head {
  flex: none;
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--line);
  background: #fffdf9;
}
.doc-pane-titles { min-width: 0; }
.doc-pane-title { font-weight: 600; font-size: 14px; color: var(--ink); }
.doc-pane-sub { font-size: 12px; color: var(--faint); margin-top: 2px; line-height: 1.5; }
.pdf-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  overscroll-behavior: contain;
  padding: 14px;
  background: linear-gradient(180deg, #eae4d8 0%, #f1ece2 100%);
}
.paper-sheet {
  max-width: 720px;
  margin: 0 auto;
  min-height: 100%;
  box-sizing: border-box;
  background: #fffefa;
  border: 1px solid #e7e0d2;
  border-radius: 4px;
  box-shadow: 0 10px 28px rgba(45, 36, 22, .13);
  padding: 26px clamp(18px, 3vw, 34px) 22px;
  display: flex;
  flex-direction: column;
}
.paper-head { text-align: center; }
.paper-case { font-size: 12px; letter-spacing: .14em; color: #7b7468; margin-bottom: 8px; }
.paper-title { margin: 0 0 6px; font-family: var(--font-display); font-size: 22px; font-weight: 600; line-height: 1.45; color: #171512; letter-spacing: .02em; }
.paper-sub { font-size: 12px; color: #8a8378; letter-spacing: .12em; }
.paper-rule { height: 1px; margin: 16px 0 20px; background: linear-gradient(90deg, transparent, #c9bfad, transparent); }
.paper-body {
  font-family: "Songti SC", "STSong", "SimSun", "Noto Serif SC", serif;
  font-size: 16.5px;
  line-height: 2.05;
  color: #1f1c18;
  white-space: pre-wrap;
  word-break: break-word;
  letter-spacing: .01em;
  text-align: justify;
}
.paper-body.selectable { cursor: text; }
.paper-body ::selection { background: #ecd5ac; color: #171512; }
.paper-seg {
  background: rgba(214, 178, 120, .28);
  border-radius: 5px;
  padding: 1px 3px;
  margin: 0 1px;
  box-decoration-break: clone;
  -webkit-box-decoration-break: clone;
  box-shadow: 0 0 0 1px rgba(185, 146, 100, .2);
  transition: background .15s ease, box-shadow .15s ease;
  cursor: pointer;
}
.paper-seg:hover { background: #f1dfc3; }
.paper-seg.checked { background: #e3ebf6; box-shadow: 0 0 0 1.5px rgba(56, 108, 177, .35); }
.paper-seg.active { background: #e4b97f; box-shadow: 0 0 0 2px rgba(160, 110, 55, .42); }
.paper-empty { color: var(--faint); font-family: var(--font-sans); font-size: 13px; }
.paper-foot { margin-top: auto; padding-top: 24px; text-align: center; font-size: 11.5px; color: #a29a8d; letter-spacing: .14em; }
.paper-selection-bar {
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 12px;
  border-top: 1px solid var(--line);
  background: #fffdf9;
}
.selection-info {
  flex: 1 1 220px;
  min-width: 0;
  font-size: 12px;
  color: var(--muted);
  line-height: 1.5;
  max-height: 42px;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  word-break: break-word;
}
.selection-info b { color: var(--ink); }
.selection-actions { display: flex; gap: 6px; flex: none; }
.selection-actions .el-button + .el-button { margin-left: 0; }
@media (max-width: 1150px) {
  .edit-doc-shell { width: 100%; }
}
</style>
