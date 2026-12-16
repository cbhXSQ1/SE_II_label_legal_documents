<script setup>
import { useRouter } from 'vue-router'

const props = defineProps({
  title: { type: String, default: '' },
  actionText: { type: String, default: '' },
  actionTo: { type: String, default: '' },
  actionQuery: { type: Object, default: () => ({}) },
  loading: { type: Boolean, default: false },
  empty: { type: Boolean, default: false },
  emptyText: { type: String, default: '暂无数据' },
  emptyActionText: { type: String, default: '' },
  emptyActionTo: { type: String, default: '' },
  emptyActionQuery: { type: Object, default: () => ({}) },
  moreText: { type: String, default: '' },
  moreTo: { type: String, default: '' },
  moreQuery: { type: Object, default: () => ({}) }
})
const router = useRouter()

function goAction() {
  if (props.actionTo) router.push({ path: props.actionTo, query: props.actionQuery })
}
function goEmpty() {
  if (props.emptyActionTo) router.push({ path: props.emptyActionTo, query: props.emptyActionQuery })
}
function goMore() {
  const target = props.moreTo || props.actionTo
  if (!target) return
  const query = props.moreTo ? props.moreQuery : (Object.keys(props.moreQuery || {}).length ? props.moreQuery : props.actionQuery)
  router.push({ path: target, query })
}
</script>

<template>
  <el-card shadow="never" class="panel" v-loading="props.loading">
    <template #header>
      <div class="panel-head">
        <span class="panel-title">{{ props.title }}</span>
        <el-button v-if="props.actionText && props.actionTo" link type="primary" @click="goAction">
          {{ props.actionText }}
        </el-button>
      </div>
    </template>
    <div v-if="props.empty" class="panel-empty">
      <span>{{ props.emptyText }}</span>
      <el-button v-if="props.emptyActionText && props.emptyActionTo" type="primary" plain size="small" @click="goEmpty">
        {{ props.emptyActionText }}
      </el-button>
    </div>
    <slot v-else />
    <div v-if="!props.empty && props.moreText" class="panel-more">
      <el-button v-if="props.moreTo || props.actionTo" link type="primary" @click="goMore">{{ props.moreText }}</el-button>
      <span v-else>{{ props.moreText }}</span>
    </div>
  </el-card>
</template>

<style scoped>
.panel { height: 100%; transition: border-color var(--dur) ease, box-shadow var(--dur) ease; }
.panel:hover { border-color: var(--line-strong); }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.panel-title { font-family: var(--font-display); font-size: 17px; font-weight: 600; letter-spacing: .02em; }
.panel-head :deep(.el-button) { transition: transform var(--dur) var(--ease-out), color var(--dur) ease; }
.panel-head :deep(.el-button:hover) { transform: translateX(2px); }
.panel-empty { display: flex; flex-direction: column; align-items: flex-start; gap: 10px; color: var(--faint); font-size: 13px; padding: 8px 0; animation: fade-in var(--dur-slow) var(--ease-out) both; }
.panel-more { margin-top: 10px; padding-top: 8px; border-top: 1px dashed var(--line); font-size: 12px; color: var(--faint); }
</style>
