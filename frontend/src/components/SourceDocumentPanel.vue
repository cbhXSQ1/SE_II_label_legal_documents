<script setup>
import { computed, ref, watch, nextTick, onMounted } from 'vue'

const props = defineProps({
  text: { type: String, default: '' },
  title: { type: String, default: '' },
  caseNo: { type: String, default: '' },
  subtitle: { type: String, default: '裁判理由原文' },
  highlights: { type: Array, default: () => [] },
  activeId: { type: String, default: '' },
  collapsible: { type: Boolean, default: true },
  embedded: { type: Boolean, default: false }
})

const collapsed = ref(false)
const scrollRef = ref(null)

const parts = computed(() => {
  const source = String(props.text || '')
  if (!source) return []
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

async function scrollToActive() {
  if (!props.activeId) return
  await nextTick()
  const container = scrollRef.value
  const target = container?.querySelector('.paper-hit.active')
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
                v-if="part.highlight"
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
.source-title { font-weight: 600; font-size: 14px; color: var(--ink); }
.source-sub { font-size: 12px; color: var(--faint); margin-top: 2px; line-height: 1.5; }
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
