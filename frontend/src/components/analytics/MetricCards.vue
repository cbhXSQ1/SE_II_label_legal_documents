<script setup>
// 分析中心 KPI 卡片网格：统一暖纸/墨色风格，窄屏自动换行。
defineProps({
  items: { type: Array, default: () => [] }
})
</script>

<template>
  <div v-if="items && items.length" class="metric-grid">
    <div
      v-for="(item, index) in items"
      :key="item.key || item.label"
      class="metric-card"
      :class="'tone-' + (item.tone || 'primary')"
    >
      <div class="metric-label"><span class="metric-dot" />{{ item.label }}</div>
      <div class="metric-value">
        <span class="metric-number">{{ item.value }}</span>
        <span v-if="item.unit" class="metric-unit">{{ item.unit }}</span>
      </div>
      <div v-if="item.hint" class="metric-hint">{{ item.hint }}</div>
    </div>
  </div>
</template>

<style scoped>
.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 12px;
}
.metric-card {
  position: relative;
  min-width: 0;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  padding: 16px 18px 14px;
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}
.metric-card::after {
  content: "";
  position: absolute;
  left: 18px;
  right: 18px;
  bottom: 0;
  height: 2px;
  background: var(--accent);
  opacity: .55;
}
.metric-card.tone-success::after { background: var(--success); }
.metric-card.tone-warning::after { background: var(--warning); }
.metric-card.tone-danger::after { background: var(--danger); }
.metric-card.tone-info::after { background: var(--info); }
.metric-label {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  letter-spacing: .05em;
  color: var(--muted);
  font-weight: 500;
}
.metric-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ink);
  flex: none;
}
.metric-card.tone-accent .metric-dot { background: var(--accent); }
.metric-card.tone-success .metric-dot { background: var(--success); }
.metric-card.tone-warning .metric-dot { background: var(--warning); }
.metric-card.tone-danger .metric-dot { background: var(--danger); }
.metric-card.tone-info .metric-dot { background: var(--info); }
.metric-value {
  display: flex;
  align-items: baseline;
  gap: 5px;
  margin-top: 8px;
  min-width: 0;
}
.metric-number {
  font-family: var(--font-display);
  font-size: 30px;
  line-height: 1.12;
  font-weight: 600;
  color: var(--ink);
  letter-spacing: -.01em;
  font-variant-numeric: tabular-nums;
}
.metric-unit { font-size: 12px; color: var(--muted); }
.metric-hint { margin-top: 5px; font-size: 12px; color: var(--faint); line-height: 1.45; }
</style>
