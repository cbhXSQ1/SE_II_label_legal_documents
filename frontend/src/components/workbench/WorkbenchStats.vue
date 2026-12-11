<script setup>
import { useRouter } from 'vue-router'

const props = defineProps({
  items: { type: Array, default: () => [] }
})
const router = useRouter()

function open(item) {
  if (item?.to) router.push({ path: item.to, query: item.query || {} })
}
</script>

<template>
  <div class="stat-grid">
    <div
      v-for="item in props.items"
      :key="item.key || item.label"
      class="stat-card"
      :class="[item.tone || 'default', { clickable: !!item.to }]"
      @click="open(item)"
    >
      <div class="stat-value">{{ item.value }}</div>
      <div class="stat-label">{{ item.label }}</div>
      <div v-if="item.hint" class="stat-hint">{{ item.hint }}</div>
    </div>
  </div>
</template>

<style scoped>
.stat-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 12px; }
.stat-card { background: #fff; border-radius: 8px; padding: 16px 18px; border-left: 4px solid #dcdfe6; box-shadow: 0 1px 2px rgba(0, 21, 41, .04); }
.stat-card.clickable { cursor: pointer; transition: transform .15s ease, box-shadow .15s ease; }
.stat-card.clickable:hover { transform: translateY(-2px); box-shadow: 0 6px 16px rgba(0, 21, 41, .08); }
.stat-card.primary { border-left-color: #409eff; }
.stat-card.warning { border-left-color: #e6a23c; }
.stat-card.danger { border-left-color: #f56c6c; }
.stat-card.success { border-left-color: #67c23a; }
.stat-value { font-size: 26px; font-weight: 700; color: #303133; line-height: 1.2; }
.stat-label { margin-top: 4px; font-size: 13px; color: #606266; }
.stat-hint { margin-top: 4px; font-size: 12px; color: #909399; }
</style>
