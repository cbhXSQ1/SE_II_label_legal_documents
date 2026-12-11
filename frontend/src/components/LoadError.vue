<script setup>
// 统一的加载/刷新错误提示条：Element Plus alert + 重试按钮。
// variant=error：首次加载失败（列表无可用数据，页面用 v-if 隐藏“暂无数据”）；
// variant=warning：刷新失败（保留旧数据，只做页面内提示）。
const props = defineProps({
  message: { type: String, default: '' },
  variant: { type: String, default: 'error' },
  retrying: { type: Boolean, default: false },
  retryText: { type: String, default: '重试' },
  showRetry: { type: Boolean, default: true },
  title: { type: String, default: '' }
})

defineEmits(['retry'])

function defaultTitle() {
  return props.variant === 'warning' ? '数据可能不是最新' : '数据加载失败'
}
</script>

<template>
  <el-alert
    class="load-error"
    :type="variant === 'warning' ? 'warning' : 'error'"
    :closable="false"
    show-icon
    :title="title || defaultTitle()"
  >
    <div class="load-error__body">
      <span class="load-error__text">{{ message }}</span>
      <el-button
        v-if="showRetry"
        class="load-error__retry"
        link
        :type="variant === 'warning' ? 'warning' : 'primary'"
        :loading="retrying"
        @click="$emit('retry')"
      >{{ retryText }}</el-button>
    </div>
  </el-alert>
</template>

<style scoped>
.load-error { margin-bottom: 12px; }
.load-error__body { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.load-error__text { word-break: break-word; }
.load-error__retry { padding: 0; }
</style>
