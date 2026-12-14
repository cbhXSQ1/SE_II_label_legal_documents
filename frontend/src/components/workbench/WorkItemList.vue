<script setup>
import { useRouter } from 'vue-router'

const props = defineProps({
  items: { type: Array, default: () => [] },
  emptyText: { type: String, default: '暂无待办' }
})
const emit = defineEmits(['action'])
const router = useRouter()

function run(item) {
  if (item?.to) {
    router.push({ path: item.to, query: item.query || {} })
    return
  }
  if (item?.action) {
    emit('action', item)
  }
}
</script>

<template>
  <div v-if="props.items.length" class="item-list stagger-fast">
    <div
      v-for="(item, index) in props.items"
      :key="item.key"
      class="item-row"
      :class="{ clickable: !!(item.to || item.action) }"
      :style="{ '--i': index }"
      @click="run(item)"
    >
      <div class="item-main">
        <div class="item-title">
          <span>{{ item.title }}</span>
          <el-tag v-if="item.tag?.text" size="small" :type="item.tag.type || 'info'">{{ item.tag.text }}</el-tag>
        </div>
        <div v-if="item.meta" class="item-meta" :title="item.meta">{{ item.meta }}</div>
      </div>
      <el-button v-if="item.actionLabel && (item.to || item.action)" size="small" :type="item.tone || 'primary'" :plain="item.plain !== false" @click.stop="run(item)">
        {{ item.actionLabel }}
      </el-button>
    </div>
  </div>
  <div v-else class="empty-text">{{ props.emptyText }}</div>
</template>

<style scoped>
.item-list { display: flex; flex-direction: column; }
.item-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 10px;
  margin: 0 -10px;
  border-radius: 10px;
  border-bottom: 1px solid #f2eee6;
  transition: background var(--dur) ease, transform var(--dur) var(--ease-out), border-color var(--dur) ease;
}
.item-row:last-child { border-bottom-color: transparent; }
.item-row.clickable { cursor: pointer; }
.item-row.clickable:hover { background: #faf7f1; transform: translateX(2px); border-bottom-color: transparent; }
.item-row.clickable:hover .item-title { color: var(--ink); }
.item-main { min-width: 0; }
.item-title { display: flex; align-items: center; gap: 8px; font-size: 14px; color: var(--ink-2); font-weight: 500; transition: color var(--dur) ease; overflow-wrap: anywhere; }
.item-meta { margin-top: 3px; font-size: 12px; color: var(--faint); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.item-row :deep(.el-button) { transition: transform var(--dur) var(--ease-out), background var(--dur) ease; flex: none; }
.item-row:hover :deep(.el-button) { transform: translateX(2px); }
.empty-text { color: var(--faint); font-size: 13px; padding: 6px 0; animation: fade-in var(--dur-slow) var(--ease-out) both; }
</style>
