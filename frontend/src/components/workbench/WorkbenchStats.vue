<script setup>
import { useRouter } from 'vue-router'
import AnimatedNumber from './AnimatedNumber.vue'

const props = defineProps({
  items: { type: Array, default: () => [] }
})
const router = useRouter()

function open(item) {
  if (item?.to) router.push({ path: item.to, query: item.query || {} })
}
function isNumeric(value) {
  if (typeof value === 'number') return Number.isFinite(value)
  return /^-?\d+(\.\d+)?$/.test(String(value).trim())
}
</script>

<template>
  <div class="stat-grid stagger">
    <div
      v-for="(item, index) in props.items"
      :key="item.key || item.label"
      class="stat-card"
      :class="[item.tone || 'default', { clickable: !!item.to }]"
      :style="{ '--i': index }"
      @click="open(item)"
    >
      <div class="stat-label">
        <span class="stat-dot" />
        {{ item.label }}
      </div>
      <div class="stat-value">
        <AnimatedNumber v-if="isNumeric(item.value)" :value="item.value" />
        <template v-else>{{ item.value }}</template>
      </div>
      <div v-if="item.hint" class="stat-hint">{{ item.hint }}</div>
    </div>
  </div>
</template>

<style scoped>
.stat-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(160px, 1fr)); gap: 14px; }
.stat-card {
  position: relative;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  padding: 18px 20px 16px;
  box-shadow: var(--shadow-sm);
  transition: transform var(--dur) var(--ease-out), box-shadow var(--dur) var(--ease-out), border-color var(--dur) ease;
  overflow: hidden;
}
.stat-card::after {
  content: "";
  position: absolute;
  left: 20px;
  right: 20px;
  bottom: 0;
  height: 2px;
  background: var(--accent);
  transform: scaleX(0);
  transform-origin: left;
  transition: transform var(--dur) var(--ease-out);
  opacity: .55;
}
.stat-card.clickable { cursor: pointer; }
.stat-card.clickable:hover { transform: translateY(-3px); box-shadow: var(--shadow-md); border-color: var(--line-strong); }
.stat-card.clickable:hover::after { transform: scaleX(1); }
.stat-card.clickable:active { transform: translateY(-1px) scale(.995); }
.stat-label { display: flex; align-items: center; gap: 7px; font-size: 12px; letter-spacing: .07em; color: var(--muted); font-weight: 500; }
.stat-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--faint); flex: none; }
.stat-card.primary .stat-dot { background: var(--ink); }
.stat-card.warning .stat-dot { background: var(--warning); }
.stat-card.danger .stat-dot { background: var(--danger); }
.stat-card.success .stat-dot { background: var(--success); }
.stat-value { margin-top: 10px; font-family: var(--font-display); font-size: 34px; line-height: 1.1; font-weight: 600; color: var(--ink); letter-spacing: -.01em; }
.stat-hint { margin-top: 6px; font-size: 12px; color: var(--faint); }
</style>
