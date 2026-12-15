<script setup>
import { computed, ref, watch, nextTick, onMounted } from 'vue'

const props = defineProps({
  text: { type: String, default: '' },
  title: { type: String, default: '' },
  caseNo: { type: String, default: '' },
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

// 高对比度、彼此区分明显的纯色，用于原文下方的标注员色条。
const PALETTE = [
  { hex: '#2563eb', rgb: '37, 99, 235' },
  { hex: '#dc2626', rgb: '220, 38, 38' },
  { hex: '#7c3aed', rgb: '124, 58, 237' },
  { hex: '#15803d', rgb: '21, 128, 61' },
  { hex: '#c2410c', rgb: '194, 65, 12' },
  { hex: '#0f766e', rgb: '15, 118, 110' }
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
  if (!source) return []
  if (normalizedSegments.value.length) {
    return segmentedParts(source)
  }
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

function segmentedParts(source) {
  const points = new Set([0, source.length])
  for (const seg of normalizedSegments.value) {
    const start = Math.max(0, Math.min(source.length, seg.start))
    const end = Math.max(0, Math.min(source.length, seg.end))
    if (end > start) {
      points.add(start)
      points.add(end)
    }
  }
  for (const item of (props.highlights || [])) {
    const start = Math.max(0, Number(item?.start))
    const end = Math.min(source.length, Number(item?.end))
    if (Number.isFinite(start) && Number.isFinite(end) && end > start) {
      points.add(start)
      points.add(end)
    }
  }
  const sorted = [...points].sort((a, b) => a - b)
  const orderIndex = new Map(annotatorOrder.value.map((item, index) => [item.id, index]))
  const annotatorCount = new Set(normalizedSegments.value.map((seg) => seg.id)).size
  const result = []
  for (let i = 0; i < sorted.length - 1; i++) {
    const start = sorted[i]
    const end = sorted[i + 1]
    if (end <= start) continue
    const covering = []
    const seen = new Set()
    for (const seg of normalizedSegments.value) {
      if (seg.start <= start && seg.end >= end && !seen.has(seg.id)) {
        seen.add(seg.id)
        covering.push(seg)
      }
    }
    covering.sort((a, b) => (orderIndex.get(a.id) ?? 0) - (orderIndex.get(b.id) ?? 0))
    const active = activeRange.value
      ? start >= activeRange.value.start && end <= activeRange.value.end
      : false
    const text = source.slice(start, end)
    if (!covering.length) {
      if (active) {
        result.push({
          key: `seg-active-${start}`,
          text,
          style: '',
          title: '',
          classes: ['paper-seg', 'conflict-active'],
          isSegment: true
        })
      } else {
        result.push({ key: `plain-${start}`, text, highlight: null })
      }
      continue
    }
    // 所有标注员都覆盖且区间完全一致时属于“划分一致”，不着色；
    // 只有边界/覆盖不一致的冲突区间才按标注员颜色标出。
    const agreed = covering.length === annotatorCount
      && covering.every((seg) => seg.start === covering[0].start && seg.end === covering[0].end)
    if (agreed) {
      if (active) {
        result.push({
          key: `seg-active-${start}`,
          text,
          style: '',
          title: '',
          classes: ['paper-seg', 'conflict-active'],
          isSegment: true
        })
      } else {
        result.push({ key: `plain-${start}`, text, highlight: null })
      }
      continue
    }
    const colors = covering.map((seg) => colorById.value.get(seg.id) || PALETTE[0])
    // 冲突区间用纯色色条表示各标注员的划分，不铺底纹；多人覆盖时在文字下方叠放多条色条。
    const shadows = colors
      .map((color, index) => `inset 0 -${(index + 1) * 3}px 0 ${color.hex}`)
      .join(', ')
    const style = `box-shadow: ${shadows};`
    result.push({
      key: `seg-${start}-${covering.map((seg) => seg.id).join('-')}`,
      text,
      style,
      title: `标注员：${covering.map((seg) => seg.name).join(' / ')}`,
      classes: ['paper-seg', { 'seg-multi': covering.length > 1, 'conflict-active': active }],
      isSegment: true
    })
  }
  return result
}

async function scrollToActive() {
  if (!props.activeId) return
  await nextTick()
  const container = scrollRef.value
  const target = container?.querySelector('.paper-hit.active, .paper-seg.conflict-active')
  if (!container || !target) return
  const cRect = container.getBoundingClientRect()
  const tRect = target.getBoundingClientRect()
  const top = container.scrollTop + (tRect.top - cRect.top) - container.clientHeight / 2 + tRect.height / 2
  container.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
}

watch(() => props.activeId, () => { scrollToActive() })
watch(() => props.text, () => { collapsed.value = false })
onMounted(() => { scrollToActive() })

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
            <span v-if="legendItems.length > 1" class="legend-note">（仅标出划分不一致的位置，多条色条表示多位标注员在该冲突区间重叠）</span>
          </div>
        </div>
        <button v-if="collapsible" type="button" class="collapse-btn" @click="collapsed = true">« 收起</button>
      </div>
      <div ref="scrollRef" class="pdf-scroll">
        <article class="paper-sheet">
          <header class="paper-head">
            <div v-if="caseNo" class="paper-case">{{ caseNo }}</div>
            <h1 class="paper-title">{{ title || '裁判文书' }}</h1>
            <div class="paper-sub">{{ subtitle || '裁判理由原文' }}</div>
          </header>
          <div class="paper-rule"></div>
          <div class="paper-body">
            <template v-for="part in parts" :key="part.key">
              <span
                v-if="part.isSegment"
                class="paper-seg"
                :class="part.classes"
                :style="part.style"
                :title="part.title || ''"
              >{{ part.text }}</span>
              <span
                v-else-if="part.highlight"
                class="paper-hit"
                :class="{ active: part.highlight.id === activeId }"
                :title="part.highlight.label || ''"
              >{{ part.text }}</span>
              <template v-else>{{ part.text }}</template>
            </template>
            <span v-if="!parts.length" class="paper-empty">（原文为空）</span>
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
</template>

<style scoped>
.source-shell {
  --source-expanded: clamp(290px, 28vw, 430px);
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
  height: 560px;
  max-height: 64vh;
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
  padding: 32px 36px 26px;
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
.paper-hit {
  background: #f6e8d2;
  border-radius: 7px;
  padding: 2px 4px;
  box-decoration-break: clone;
  -webkit-box-decoration-break: clone;
  box-shadow: inset 0 0 0 1px rgba(185, 146, 100, .14);
  transition: background .2s ease, box-shadow .2s ease;
}
.paper-hit.active {
  background: #e7c88e;
  box-shadow: 0 0 0 1px rgba(160, 110, 55, .45);
}
.paper-seg {
  border-radius: 2px;
  padding: 0 1px 2px;
  box-decoration-break: clone;
  -webkit-box-decoration-break: clone;
  background-color: transparent;
}
.paper-seg.conflict-active {
  background-color: #fde68a;
  outline: 2px solid #b45309;
  outline-offset: 1px;
  border-radius: 3px;
  position: relative;
  z-index: 1;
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
@media (max-width: 1100px) {
  .source-shell:not(.embedded) { --source-expanded: 100%; width: 100%; height: 400px; }
  .source-shell:not(.embedded) .source-pane { width: 100%; }
  .source-shell:not(.embedded).collapsed { height: 42px; width: 100%; }
  .source-shell:not(.embedded).collapsed .source-pane { transform: translateY(-28px); }
}
</style>
