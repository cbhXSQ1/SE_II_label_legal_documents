<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { notificationApi } from '@/api'
import {
  normalizeNotificationPage,
  notificationTypeMeta,
  fetchUnreadCount,
  markAllNotificationsRead
} from '@/utils/notification'

const RECENT_SIZE = 8
const POLL_INTERVAL = 60 * 1000

const visible = ref(false)
const items = ref([])
const unreadCount = ref(0)
const loading = ref(false)
const countLoading = ref(false)
const markingAll = ref(false)
const loadFailed = ref(false)

let timer = null

const hasUnread = computed(() => unreadCount.value > 0)

async function loadCount() {
  if (countLoading.value) return
  countLoading.value = true
  try {
    unreadCount.value = await fetchUnreadCount(notificationApi)
  } catch (e) {
    unreadCount.value = 0
  } finally {
    countLoading.value = false
  }
}

async function loadRecent() {
  if (loading.value) return
  loading.value = true
  loadFailed.value = false
  try {
    const data = await notificationApi.list(
      { page: 1, size: RECENT_SIZE },
      { silent: true }
    )
    items.value = normalizeNotificationPage(data).records
  } catch (e) {
    items.value = []
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function refreshAll() {
  await Promise.all([loadRecent(), loadCount()])
}

async function onShow() {
  await refreshAll()
}

async function onMarkOne(item) {
  if (item.read || !item.id) return
  try {
    await notificationApi.read(item.id)
    item.read = true
    unreadCount.value = Math.max(0, unreadCount.value - 1)
    window.dispatchEvent(new Event('notifications-updated'))
  } catch (e) {
    /* 错误提示已由请求层统一处理 */
  }
}

async function onMarkAll() {
  if (markingAll.value || !hasUnread.value) return
  markingAll.value = true
  try {
    const marked = await markAllNotificationsRead(notificationApi)
    await refreshAll()
    window.dispatchEvent(new Event('notifications-updated'))
    if (marked > 0) ElMessage.success('已将全部通知标记为已读')
  } catch (e) {
    ElMessage.error('操作失败，请稍后重试')
  } finally {
    markingAll.value = false
  }
}

function onFocus() {
  if (!document.hidden) loadCount()
}

onMounted(() => {
  loadCount()
  timer = setInterval(() => {
    if (!document.hidden) loadCount()
  }, POLL_INTERVAL)
  window.addEventListener('focus', onFocus)
  window.addEventListener('notifications-updated', onFocus)
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
  window.removeEventListener('focus', onFocus)
  window.removeEventListener('notifications-updated', onFocus)
})
</script>

<template>
  <el-popover
    v-model:visible="visible"
    trigger="click"
    placement="bottom-end"
    :width="360"
    popper-class="notification-popper"
    @show="onShow"
  >
    <template #reference>
      <span class="bell-trigger" title="通知">
        <el-badge :value="unreadCount" :max="99" :hidden="!hasUnread" class="bell-badge">
          <el-icon class="bell-icon"><Bell /></el-icon>
        </el-badge>
      </span>
    </template>

    <div class="noti-panel">
      <div class="noti-head">
        <span class="noti-title">通知<span v-if="hasUnread" class="noti-count">{{ unreadCount }} 条未读</span></span>
        <el-button link :loading="loading" title="刷新" @click="refreshAll">
          <el-icon><Refresh /></el-icon>
        </el-button>
      </div>

      <div v-loading="loading" class="noti-body">
        <el-empty
          v-if="!loading && loadFailed"
          description="通知加载失败，请稍后重试"
          :image-size="56"
        />
        <el-empty
          v-else-if="!loading && !items.length"
          description="暂无通知"
          :image-size="56"
        />
        <div
          v-for="item in items"
          :key="item.id"
          class="noti-item"
          :class="{ unread: !item.read }"
          role="button"
          tabindex="0"
          @click="onMarkOne(item)"
          @keyup.enter="onMarkOne(item)"
        >
          <div class="noti-content">{{ item.content }}</div>
          <div class="noti-meta">
            <el-tag size="small" effect="light" :type="notificationTypeMeta(item.type).tag">
              {{ notificationTypeMeta(item.type).label }}
            </el-tag>
            <span class="noti-time">{{ item.time }}</span>
            <span v-if="!item.read" class="noti-dot" title="未读" />
          </div>
        </div>
      </div>

      <div class="noti-foot">
        <el-button link type="primary" :disabled="!hasUnread" :loading="markingAll" @click="onMarkAll">
          全部已读
        </el-button>
        <router-link class="noti-more" to="/notifications" @click="visible = false">
          查看全部 <el-icon><ArrowRight /></el-icon>
        </router-link>
      </div>
    </div>
  </el-popover>
</template>

<style scoped>
.bell-trigger { display: inline-flex; align-items: center; justify-content: center; cursor: pointer; padding: 6px; border-radius: 6px; color: #606266; transition: background .15s, color .15s; }
.bell-trigger:hover { background: #f2f6fc; color: #409eff; }
.bell-icon { font-size: 19px; }
.bell-badge :deep(.el-badge__content) { font-size: 11px; }
.noti-head { display: flex; align-items: center; justify-content: space-between; padding-bottom: 8px; border-bottom: 1px solid #ebeef5; }
.noti-title { font-weight: 600; font-size: 15px; }
.noti-count { margin-left: 8px; font-weight: 400; font-size: 12px; color: #909399; }
.noti-body { max-height: 360px; overflow-y: auto; margin: 0 -4px; padding: 4px; }
.noti-item { padding: 9px 10px; border-radius: 8px; cursor: default; transition: background .15s; }
.noti-item.unread { cursor: pointer; }
.noti-item.unread:hover { background: #f5f9ff; }
.noti-item + .noti-item { border-top: 1px solid #f2f3f5; }
.noti-content { font-size: 13px; line-height: 1.55; color: #303133; word-break: break-word; white-space: pre-wrap; }
.noti-item.unread .noti-content { font-weight: 600; }
.noti-meta { display: flex; align-items: center; gap: 8px; margin-top: 5px; }
.noti-time { font-size: 12px; color: #a8abb2; }
.noti-dot { width: 7px; height: 7px; margin-left: auto; border-radius: 50%; background: #f56c6c; flex: none; }
.noti-foot { display: flex; align-items: center; justify-content: space-between; padding-top: 8px; border-top: 1px solid #ebeef5; }
.noti-more { display: inline-flex; align-items: center; gap: 2px; font-size: 13px; color: #409eff; }
.noti-more:hover { text-decoration: underline; }
</style>
