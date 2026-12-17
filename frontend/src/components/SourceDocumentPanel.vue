<script setup>
import { computed, ref, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { useAiStore } from '@/store/ai'
import { useChatStore } from '@/store/chat'

const props = defineProps({
  text: { type: String, default: '' },
  title: { type: String, default: '' },
  caseNo: { type: String, default: '' },
  documentId: { type: String, default: '' },
  subtitle: { type: String, default: '裁判理由原文' },
  highlights: { type: Array, default: () => [] },
  segments: { type: Array, default: () => [] },
  annotators: { type: Array, default: () => [] },
  activeId: { type: String, default: '' },
  collapsible: { type: Boolean, default: true },
  embedded: { type: Boolean, default: false }
})

const collapsed = ref(false)
const scrollRef = ref(null)
const sheetRef = ref(null)
const paperBodyRef = ref(null)
const segHostRef = ref(null)
const textRef = ref(null)
const boxes = ref([])
const quoteSelection = ref(null)
const ai = useAiStore()
const chat = useChatStore()
let resizeObserver = null

// 高对比度、彼此区分明显的纯色，用于原文区域标注员的圆角框（支持多标注员）。
const PALETTE = [
  { hex: '#2563eb', rgb: '37, 99, 235' },
  { hex: '#dc2626', rgb: '220, 38, 38' },
  { hex: '#7c3aed', rgb: '124, 58, 237' },
  { hex: '#15803d', rgb: '21, 128, 61' },
  { hex: '#c2410c', rgb: '194, 65, 12' },
  { hex: '#0f766e', rgb: '15, 118, 110' },
  { hex: '#be185d', rgb: '190, 24, 93' },
  { hex: '#4d7c0f', rgb: '77, 124, 15' }
]

const normalizedSegments = computed(() => {
  const source = String(props.text || '')
  if (!source) return []
  return (props.segments || [])
    .map((item, index) => ({
      id: String(item?.annotatorId ?? item?.id ?? index),
      name: String(item?.annotatorName || item?.name || item?.annotatorId || '标注员'),
      start: Math.max(0, Number(item?.start)),
      end: Math.min(source.length, Number(item?.end))
    }))
    .filter((item) => Number.isFinite(item.start) && Number.isFinite(item.end)
      && item.end > item.start && item.start < source.length)
})

const segmented = computed(() => normalizedSegments.value.length > 0)

const annotatorOrder = computed(() => {
  const order = []
  const seen = new Set()
  for (const item of (props.annotators || [])) {
    const id = String(item?.id ?? item?.annotatorId ?? '')
    if (!id || seen.has(id)) continue
    seen.add(id)
    order.push({ id, name: String(item?.name || item?.annotatorName || id) })
  }
  for (const seg of normalizedSegments.value) {
    if (seen.has(seg.id)) continue
    seen.add(seg.id)
    order.push({ id: seg.id, name: seg.name })
  }
  return order
})

const colorById = computed(() => {
  const map = new Map()
  annotatorOrder.value.forEach((item, index) => {
    map.set(item.id, PALETTE[index % PALETTE.length])
  })
  return map
})

const legendItems = computed(() => {
  if (!normalizedSegments.value.length) return []
  const used = new Set(normalizedSegments.value.map((item) => item.id))
  return annotatorOrder.value
    .filter((item) => used.has(item.id))
    .map((item) => {
      const color = colorById.value.get(item.id) || PALETTE[0]
      return { ...item, hex: color.hex, rgb: color.rgb }
    })
})

function normalizeConflictRanges() {
  const source = String(props.text || '')
  return (props.highlights || [])
    .map((item) => ({
      start: Math.max(0, Number(item?.start)),
      end: Math.min(source.length, Number(item?.end))
    }))
    .filter((item) => Number.isFinite(item.start) && Number.isFinite(item.end) && item.end > item.start)
}

const activeRange = computed(() => {
  const list = props.highlights || []
  if (!props.activeId) return null
  const hit = list.find((item) => String(item?.id ?? '') === props.activeId)
  if (!hit) return null
  const start = Math.max(0, Number(hit.start))
  const end = Math.min(String(props.text || '').length, Number(hit.end))
  if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) return null
  return { start, end }
})

const parts = computed(() => {
  const source = String(props.text || '')
  if (!source || segmented.value) return []
  const ranges = (props.highlights || [])
    .map((item, index) => ({
      id: String(item?.id ?? index),
      start: Math.max(0, Number(item?.start)),
      end: Math.min(source.length, Number(item?.end)),
      label: String(item?.label || '')
    }))
    .filter((item) => Number.isFinite(item.start) && Number.isFinite(item.end)
      && item.end > item.start && item.start < source.length)
    .sort((a, b) => a.start - b.start)
  const result = []
  let cursor = 0
  for (const range of ranges) {
    const start = Math.max(cursor, range.start)
    const end = Math.min(source.length, range.end)
    if (start >= end) continue
    if (start > cursor) {
      result.push({ key: `plain-${cursor}`, text: source.slice(cursor, start), highlight: null })
    }
    result.push({
      key: `hit-${range.id}-${start}`,
      text: source.slice(start, end),
      highlight: range
    })
    cursor = end
  }
  if (cursor < source.length) {
    result.push({ key: `plain-end-${cursor}`, text: source.slice(cursor), highlight: null })
  }
  return result
})

function locateOffset(root, offset) {
  if (!root) return null
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  let remaining = Math.max(0, offset)
  let last = null
  let node = walker.nextNode()
  while (node) {
    const length = (node.nodeValue || '').length
    if (remaining <= length) return { node, offset: remaining }
    remaining -= length
    last = { node, offset: length }
    node = walker.nextNode()
  }
  return last
}

// 同一标注员的多个片段/多行框不能互相重叠：按标注员分组后分别做水平与垂直边界收敛。
function resolveSameAnnotatorOverlaps(rawBoxes) {
  const groups = new Map()
  for (const box of rawBoxes) {
    if (!groups.has(box.annotatorId)) groups.set(box.annotatorId, [])
    groups.get(box.annotatorId).push(box)
  }
  for (const group of groups.values()) {
    // 1) 同一行内的相邻/相近片段：在两者边界处切开，保证框不重叠。
    const lines = []
    const sortedByTop = group.slice().sort((a, b) => a.rawTop - b.rawTop || a.rawLeft - b.rawLeft)
    for (const box of sortedByTop) {
      const center = (box.rawTop + box.rawBottom) / 2
      let line = lines.find((item) => Math.abs(item.center - center) <= 4)
      if (!line) {
        line = { center, items: [] }
        lines.push(line)
      }
      line.items.push(box)
    }
    for (const line of lines) {
      line.items.sort((a, b) => a.rawLeft - b.rawLeft)
      for (let i = 0; i < line.items.length - 1; i++) {
        const left = line.items[i]
        const right = line.items[i + 1]
        if (left.right <= right.left) continue
        const boundary = (left.rawRight + right.rawLeft) / 2
        left.right = Math.min(left.right, boundary)
        right.left = Math.max(right.left, boundary)
      }
    }
    // 2) 不同行但水平范围重叠的框：在行间边界处切开，避免跨行重叠。
    const sortedByLine = group.slice().sort((a, b) => a.rawTop - b.rawTop || a.rawLeft - b.rawLeft)
    for (let i = 0; i < sortedByLine.length; i++) {
      const upper = sortedByLine[i]
      for (let j = i + 1; j < sortedByLine.length; j++) {
        const lower = sortedByLine[j]
        if (Math.abs(lower.rawTop - upper.rawTop) <= 4) continue
        const xOverlap = Math.min(upper.right, lower.right) - Math.max(upper.left, lower.left)
        if (xOverlap <= 0.5) continue
        if (upper.bottom <= lower.top) continue
        const boundary = (upper.rawBottom + lower.rawTop) / 2
        upper.bottom = Math.min(upper.bottom, boundary)
        lower.top = Math.max(lower.top, boundary)
      }
    }
  }
  return rawBoxes.map((box) => {
    const left = Math.min(box.left, box.right)
    const top = Math.min(box.top, box.bottom)
    return {
      key: box.key,
      annotatorId: box.annotatorId,
      rangeStart: box.rangeStart,
      rangeEnd: box.rangeEnd,
      style: {
        left: `${left}px`,
        top: `${top}px`,
        width: `${Math.max(1, box.right - box.left)}px`,
        height: `${Math.max(1, box.bottom - box.top)}px`,
        '--seg-rgb': box.rgb,
        '--seg-hex': box.hex
      }
    }
  })
}

function measureBoxes() {
  const host = segHostRef.value
  const textEl = textRef.value
  if (!host || !textEl || !segmented.value) {
    boxes.value = []
    return
  }
  const conflicts = normalizeConflictRanges()
  const hasConflictRanges = conflicts.length > 0
  const orderIndex = new Map(annotatorOrder.value.map((item, index) => [item.id, index]))
  const hostRect = host.getBoundingClientRect()
  const raw = []
  let seq = 0
  for (const seg of normalizedSegments.value) {
    // 只绘制差异区间涉及的标注段；共同一致的部分保持纯正文。
    const involved = !hasConflictRanges
      || conflicts.some((range) => seg.start < range.end && seg.end > range.start)
    if (!involved) continue
    const from = locateOffset(textEl, seg.start)
    const to = locateOffset(textEl, seg.end)
    if (!from || !to) continue
    const range = document.createRange()
    range.setStart(from.node, from.offset)
    range.setEnd(to.node, to.offset)
    const rects = Array.from(range.getClientRects())
      .filter((rect) => rect.width > 0.5 && rect.height > 0.5)
    const idx = orderIndex.get(seg.id) ?? 0
    const color = colorById.value.get(seg.id) || PALETTE[0]
    // 多标注员嵌套偏移有上限：水平最多 8 级，垂直最多 8px，避免跨行挤压与溢出。
    const extra = Math.min(idx, 7) * 3
    const padX = 2 + extra
    const padY = Math.min(1 + extra, 8)
    for (const rect of rects) {
      seq += 1
      const rawLeft = rect.left - hostRect.left
      const rawRight = rect.right - hostRect.left
      const rawTop = rect.top - hostRect.top
      const rawBottom = rect.bottom - hostRect.top
      raw.push({
        key: `${seg.id}-${seg.start}-${seg.end}-${seq}`,
        annotatorId: seg.id,
        rangeStart: seg.start,
        rangeEnd: seg.end,
        rgb: color.rgb,
        hex: color.hex,
        rawLeft,
        rawRight,
        rawTop,
        rawBottom,
        left: rawLeft - padX,
        right: rawRight + padX,
        top: rawTop - padY,
        bottom: rawBottom + padY
      })
    }
  }
  boxes.value = resolveSameAnnotatorOverlaps(raw)
}

function isBoxActive(box) {
  const range = activeRange.value
  if (!range) return false
  return box.rangeStart < range.end && box.rangeEnd > range.start
}

async function scrollToActive() {
  if (!props.activeId) return
  await nextTick()
  if (segmented.value) measureBoxes()
  await nextTick()
  const container = scrollRef.value
  if (!container) return
  const target = container.querySelector('.seg-rect.active, .paper-hit.active')
  if (target) {
    const cRect = container.getBoundingClientRect()
    const tRect = target.getBoundingClientRect()
    const top = container.scrollTop + (tRect.top - cRect.top) - container.clientHeight / 2 + tRect.height / 2
    container.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
    return
  }
  if (segmented.value && activeRange.value && textRef.value) {
    const from = locateOffset(textRef.value, activeRange.value.start)
    const to = locateOffset(textRef.value, activeRange.value.end)
    if (!from || !to) return
    const range = document.createRange()
    range.setStart(from.node, from.offset)
    range.setEnd(to.node, to.offset)
    const rect = range.getClientRects()[0]
    if (!rect) return
    const cRect = container.getBoundingClientRect()
    const top = container.scrollTop + (rect.top - cRect.top) - container.clientHeight / 2 + rect.height / 2
    container.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
  }
}

watch(() => props.activeId, () => { scrollToActive() })
watch(() => props.text, () => { collapsed.value = false })
watch(
  () => [props.text, props.segments, props.highlights, props.annotators],
  () => { nextTick(() => measureBoxes()) }
)
onMounted(() => {
  nextTick(() => measureBoxes())
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(() => measureBoxes())
  }
  if (typeof ResizeObserver !== 'undefined' && sheetRef.value) {
    resizeObserver = new ResizeObserver(() => measureBoxes())
    resizeObserver.observe(sheetRef.value)
  }
  scrollToActive()
})
onBeforeUnmount(() => {
  if (resizeObserver) resizeObserver.disconnect()
})

function offsetAt(root, container, offset) {
  try {
    const range = document.createRange()
    range.selectNodeContents(root)
    range.setEnd(container, offset)
    return range.toString().length
  } catch (e) {
    return 0
  }
}

function captureQuoteSelection() {
  const selection = window.getSelection?.()
  if (!selection || selection.rangeCount === 0 || selection.isCollapsed) {
    quoteSelection.value = null
    return
  }
  const root = paperBodyRef.value
  const range = selection.getRangeAt(0)
  if (!root || !root.contains(range.commonAncestorContainer)) {
    quoteSelection.value = null
    return
  }
  let start = offsetAt(root, range.startContainer, range.startOffset)
  let end = offsetAt(root, range.endContainer, range.endOffset)
  if (start > end) [start, end] = [end, start]
  const text = String(selection.toString() || '').replace(/^\s+|\s+$/g, '')
  if (!text) {
    quoteSelection.value = null
    return
  }
  const rect = range.getBoundingClientRect()
  const left = Math.min(Math.max(8, rect.left + rect.width / 2 - 108), Math.max(8, window.innerWidth - 232))
  const top = Math.max(8, rect.top - 46)
  quoteSelection.value = {
    start,
    end,
    text,
    style: { top: `${top}px`, left: `${left}px` }
  }
}

function clearQuoteSelection() {
  quoteSelection.value = null
}

function quoteToAi() {
  const quote = quoteSelection.value
  if (!quote) return
  ai.quoteToAi({ text: quote.text, title: props.title || '' })
  clearQuoteSelection()
}

function quoteToChat() {
  const quote = quoteSelection.value
  if (!quote) return
  if (ai.scope.type !== 'TASK' || !ai.scope.id) {
    ElMessage.warning('请先进入具体任务后再引用到任务讨论')
    return
  }
  chat.setQuote({
    taskId: ai.scope.id,
    documentId: props.documentId || '',
    start: quote.start,
    end: quote.end,
    text: quote.text
  })
  ai.openTab('chat')
  clearQuoteSelection()
}

function expand() {
  if (props.collapsible) collapsed.value = false
}
</script>

<template>
  <aside class="source-shell" :class="{ collapsed, embedded, 'no-collapse': !collapsible }">
    <div class="source-pane">
      <div class="source-head">
        <div class="source-head-titles">
          <div class="source-title">裁判理由原文</div>
          <div class="source-sub">{{ subtitle || '文书原文' }}</div>
          <div v-if="legendItems.length" class="seg-legend">
            <span class="legend-title">标注员划分</span>
            <span v-for="item in legendItems" :key="item.id" class="legend-item">
              <i class="legend-swatch" :style="{ backgroundColor: item.hex }"></i>
              {{ item.name }}
            </span>
            <span v-if="legendItems.length > 1" class="legend-note">（仅标出划分不一致的位置，点击差异高亮相关标注框）</span>
          </div>
        </div>
        <button v-if="collapsible" type="button" class="collapse-btn" @click="collapsed = true">« 收起</button>
      </div>
      <div ref="scrollRef" class="pdf-scroll" @scroll="clearQuoteSelection">
        <article ref="sheetRef" class="paper-sheet">
          <header class="paper-head">
            <div v-if="caseNo" class="paper-case">{{ caseNo }}</div>
            <h1 class="paper-title">{{ title || '裁判文书' }}</h1>
            <div class="paper-sub">{{ subtitle || '裁判理由原文' }}</div>
          </header>
          <div class="paper-rule"></div>
          <div ref="paperBodyRef" class="paper-body" @mouseup="captureQuoteSelection" @keyup="captureQuoteSelection">
            <div v-if="segmented" ref="segHostRef" class="seg-body">
              <div
                v-for="box in boxes"
                :key="box.key"
                class="seg-rect"
                :class="{ active: isBoxActive(box) }"
                :style="box.style"
                :data-annotator="box.annotatorId"
              ></div>
              <span ref="textRef" class="paper-text">{{ text }}</span>
            </div>
            <template v-else>
              <template v-for="part in parts" :key="part.key">
                <span
                  v-if="part.highlight"
                  class="paper-hit"
                  :class="{ active: part.highlight.id === activeId }"
                  :title="part.highlight.label || ''"
                >{{ part.text }}</span>
                <template v-else>{{ part.text }}</template>
              </template>
              <span v-if="!parts.length" class="paper-empty">（原文为空）</span>
            </template>
          </div>
          <footer class="paper-foot">— 裁判理由原文 —</footer>
        </article>
      </div>
    </div>
    <button
      v-if="collapsible"
      type="button"
      class="source-rail"
      title="展开裁判理由原文"
      @click="expand"
    >
      <span class="rail-arrow">»</span>
      <span class="rail-text">裁判理由原文</span>
    </button>
  </aside>
  <div
    v-if="quoteSelection"
    class="quote-pop"
    :style="quoteSelection.style"
    @mousedown.prevent
  >
    <button type="button" @click="quoteToAi">引用到 AI</button>
    <span class="quote-sep"></span>
    <button type="button" @click="quoteToChat">引用到讨论</button>
  </div>
</template>

<style scoped>
.source-shell {
  --source-expanded: clamp(360px, 34vw, 560px);
  position: relative;
  flex: 0 0 auto;
  width: var(--source-expanded);
  min-width: 0;
  min-height: 0;
  height: 100%;
  overflow: hidden;
  transition: width .34s cubic-bezier(.4, 0, .2, 1);
}
.source-shell.collapsed { width: 42px; }
.source-pane {
  width: var(--source-expanded);
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
  overflow: hidden;
  transform: translateX(0);
  opacity: 1;
  transition: transform .34s cubic-bezier(.4, 0, .2, 1), opacity .22s ease;
}
.source-shell.collapsed .source-pane {
  transform: translateX(-56px);
  opacity: .08;
  pointer-events: none;
}
.source-shell.embedded {
  width: 100%;
  height: min(72vh, 760px);
  max-height: none;
}
.source-shell.embedded .source-pane { width: 100%; }
.source-head {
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
.source-head-titles { min-width: 0; }
.source-title { font-weight: 600; font-size: 14px; color: var(--ink); }
.source-sub { font-size: 12px; color: var(--faint); margin-top: 2px; line-height: 1.5; }
.seg-legend { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 10px; margin-top: 7px; }
.legend-title { font-size: 11px; color: var(--faint); }
.legend-item { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; font-weight: 600; color: var(--ink); }
.legend-swatch { display: inline-block; width: 16px; height: 4px; border-radius: 2px; }
.legend-note { font-size: 11px; color: var(--faint); }
.collapse-btn {
  flex: none;
  border: none;
  background: transparent;
  color: var(--muted);
  font-size: 12px;
  cursor: pointer;
  padding: 0;
}
.collapse-btn:hover { color: var(--ink); }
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
.seg-body { position: relative; }
.paper-text { position: relative; z-index: 5; display: inline; }
.seg-rect {
  position: absolute;
  box-sizing: border-box;
  z-index: 1;
  border: 1.5px solid rgba(var(--seg-rgb), .48);
  background-color: rgba(var(--seg-rgb), .06);
  border-radius: 9px;
  pointer-events: none;
  transition: background-color .18s ease, border-color .18s ease, box-shadow .18s ease;
}
.seg-rect.active {
  z-index: 2;
  border-width: 2px;
  border-color: rgb(var(--seg-rgb));
  background-color: rgba(var(--seg-rgb), .18);
  box-shadow: inset 0 0 0 1px rgba(var(--seg-rgb), .25);
}
/* 高亮不使用 padding / border / margin，避免切换高亮区间时改变文字宽度和换行；
   圆角与描边全部通过 background + box-shadow 绘制。 */
.paper-hit {
  background: rgba(214, 178, 120, .32);
  border-radius: 4px;
  padding: 0;
  margin: 0;
  box-decoration-break: clone;
  -webkit-box-decoration-break: clone;
  box-shadow: 0 0 0 1px rgba(185, 146, 100, .26);
  transition: background .2s ease, box-shadow .2s ease;
}
.paper-hit.active {
  background: rgba(224, 178, 100, .46);
  box-shadow: 0 0 0 1.5px rgba(160, 110, 55, .6);
}
.paper-empty { color: var(--faint); font-family: var(--font-sans); font-size: 13px; }
.paper-foot { margin-top: auto; padding-top: 24px; text-align: center; font-size: 11.5px; color: #a29a8d; letter-spacing: .14em; }
.source-rail {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 42px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fffdf9;
  color: var(--ink);
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 12px 0;
  opacity: 0;
  transform: translateX(-14px);
  pointer-events: none;
  transition: opacity .18s ease .1s, transform .34s cubic-bezier(.4, 0, .2, 1), background .15s ease;
}
.source-shell.collapsed .source-rail { opacity: 1; transform: translateX(0); pointer-events: auto; }
.source-rail:hover { background: #f7f1e6; }
.rail-arrow { font-size: 16px; color: var(--accent); line-height: 1; }
.rail-text { writing-mode: vertical-rl; letter-spacing: .28em; font-size: 13px; color: var(--muted); }
.quote-pop {
  position: fixed;
  z-index: 2600;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 4px 6px;
  border-radius: 8px;
  background: #1f1d1a;
  color: #fff;
  box-shadow: 0 6px 20px rgba(0, 0, 0, .22);
  white-space: nowrap;
}
.quote-pop button {
  border: none;
  background: transparent;
  color: #f7f4ed;
  font-size: 12px;
  padding: 4px 7px;
  cursor: pointer;
  border-radius: 5px;
}
.quote-pop button:hover { background: rgba(255, 255, 255, .14); }
.quote-sep { width: 1px; height: 14px; background: rgba(255, 255, 255, .22); }
@media (max-width: 1100px) {
  .source-shell:not(.embedded) { --source-expanded: 100%; width: 100%; height: 400px; }
  .source-shell:not(.embedded) .source-pane { width: 100%; }
  .source-shell:not(.embedded).collapsed { height: 42px; width: 100%; }
  .source-shell:not(.embedded).collapsed .source-pane { transform: translateY(-28px); }
}
</style>
