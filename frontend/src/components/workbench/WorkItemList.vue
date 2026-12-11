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
  <div v-if="props.items.length" class="item-list">
    <div v-for="item in props.items" :key="item.key" class="item-row" :class="{ clickable: !!(item.to || item.action) }" @click="run(item)">
      <div class="item-main">
        <div class="item-title">
          <span>{{ item.title }}</span>
          <el-tag v-if="item.tag?.text" size="small" :type="item.tag.type || 'info'">{{ item.tag.text }}</el-tag>
        </div>
        <div v-if="item.meta" class="item-meta">{{ item.meta }}</div>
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
.item-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 10px 0; border-bottom: 1px solid #f2f3f5; }
.item-row:last-child { border-bottom: none; }
.item-row.clickable { cursor: pointer; }
.item-row.clickable:hover .item-title { color: #409eff; }
.item-main { min-width: 0; }
.item-title { display: flex; align-items: center; gap: 8px; font-size: 14px; color: #303133; font-weight: 500; }
.item-meta { margin-top: 3px; font-size: 12px; color: #909399; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.empty-text { color: #909399; font-size: 13px; padding: 6px 0; }
</style>
