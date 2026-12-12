<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { notificationApi } from '@/api'
import {
  normalizeNotificationPage,
  notificationTypeMeta,
  fetchUnreadCount,
  markAllNotificationsRead
} from '@/utils/notification'

const PAGE_SIZE = 10
const router = useRouter()
// 后端通知表没有深链列，专家回复会在文案末尾附带一条可定位的裁定页链接。
const LINK_PATTERN = /定位：(\/[^\s]+)/

const filter = ref('all') // all | unread
const page = ref(1)
const items = ref([])
const total = ref(0)
const unreadCount = ref(0)
const loading = ref(false)
const markingAll = ref(false)
const loadFailed = ref(false)

const hasUnread = computed(() => unreadCount.value > 0)
const showPagination = computed(() => total.value > PAGE_SIZE)

function notificationLink(content) {
  const matched = LINK_PATTERN.exec(String(content || ''))
  return matched ? matched[1] : ''
}

function notificationText(content) {
  return String(content || '').replace(LINK_PATTERN, '').trim()
}

function openNotificationLink(content) {
  const link = notificationLink(content)
  if (link) router.push(link)
}

// 旧版通知没有“定位：”链接时，按类型给一个最相关的入口。
const TYPE_FALLBACK = {
  EXPERT_REPLY: { path: '/arbiter/decide', label: '去裁定' },
  TEACHER_FEEDBACK: { path: '/student/records', label: '查看反馈' },
  AUTO_COMPARE_FAILED: { path: '/teacher/feedback', label: '去批改' }
}
function notificationFallback(item) {
  return TYPE_FALLBACK[item?.type] || null
}
async function openFallback(item) {
  const fallback = notificationFallback(item)
  if (!fallback) return
  await onMarkOne(item)
  router.push(fallback.path)
}

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const params = { page: page.value, size: PAGE_SIZE }
    if (filter.value === 'unread') params.read = false
    const data = await notificationApi.list(params, { silent: true })
    const result = normalizeNotificationPage(data)
    items.value = result.records
    total.value = result.total
  } catch (e) {
    items.value = []
    total.value = 0
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function loadCount() {
  try {
    unreadCount.value = await fetchUnreadCount(notificationApi)
  } catch (e) {
    unreadCount.value = 0
  }
}

function refresh() {
  load()
  loadCount()
}

function onFilterChange() {
  page.value = 1
  load()
}

function onPageChange(p) {
  page.value = p
  load()
}

async function onMarkOne(item) {
  if (item.read || !item.id) return
  try {
    await notificationApi.read(item.id)
    item.read = true
    unreadCount.value = Math.max(0, unreadCount.value - 1)
    window.dispatchEvent(new Event('notifications-updated'))
    if (filter.value === 'unread') {
      // 未读列表中移除后补齐当前页
      load()
      loadCount()
    }
  } catch (e) {
    /* 错误提示已由请求层统一处理 */
  }
}

async function onMarkAll() {
  if (markingAll.value || !hasUnread.value) return
  markingAll.value = true
  try {
    const marked = await markAllNotificationsRead(notificationApi)
    if (marked > 0) {
      ElMessage.success('已将全部通知标记为已读')
    } else {
      ElMessage.info('暂无未读通知')
    }
    if (filter.value === 'unread') page.value = 1
    refresh()
    window.dispatchEvent(new Event('notifications-updated'))
  } catch (e) {
    ElMessage.error('操作失败，请稍后重试')
  } finally {
    markingAll.value = false
  }
}

onMounted(() => {
  load()
  loadCount()
})
</script>

<template>
  <el-card shadow="never">
    <template #header>
      <div class="page-head">
        <span class="title">
          我的通知
          <el-tag v-if="hasUnread" type="danger" size="small" effect="light" class="unread-tag">
            {{ unreadCount }} 条未读
          </el-tag>
        </span>
        <div class="head-actions">
          <el-radio-group v-model="filter" size="small" @change="onFilterChange">
            <el-radio-button value="all">全部</el-radio-button>
            <el-radio-button value="unread">仅未读</el-radio-button>
          </el-radio-group>
          <el-button size="small" :loading="loading" @click="refresh">
            <el-icon><Refresh /></el-icon>
            <span>刷新</span>
          </el-button>
          <el-button type="primary" size="small" :disabled="!hasUnread" :loading="markingAll" @click="onMarkAll">
            全部已读
          </el-button>
        </div>
      </div>
    </template>

    <div v-loading="loading" class="noti-list">
      <el-empty
        v-if="!loading && loadFailed"
        description="通知加载失败，请稍后重试"
      >
        <el-button size="small" @click="refresh">重新加载</el-button>
      </el-empty>
      <el-empty
        v-else-if="!loading && !items.length"
        :description="filter === 'unread' ? '没有未读通知' : '暂无通知'"
      >
        <el-button type="primary" plain @click="router.push('/')">返回工作台</el-button>
      </el-empty>

      <div
        v-for="item in items"
        :key="item.id"
        class="noti-row"
        :class="{ unread: !item.read }"
      >
        <span class="dot" :class="{ on: !item.read }" />
        <div class="row-main">
          <div class="row-top">
            <el-tag size="small" effect="light" :type="notificationTypeMeta(item.type).tag">
              {{ notificationTypeMeta(item.type).label }}
            </el-tag>
            <span class="time">{{ item.time }}</span>
            <el-tag v-if="!item.read" size="small" type="danger" effect="plain">未读</el-tag>
          </div>
          <div class="content">{{ notificationText(item.content) }}</div>
          <el-button
            v-if="notificationLink(item.content)"
            class="link-btn"
            size="small"
            text
            type="primary"
            @click="openNotificationLink(item.content)"
          >
            去处理
          </el-button>
          <el-button
            v-else-if="notificationFallback(item)"
            class="link-btn"
            size="small"
            text
            type="primary"
            @click="openFallback(item)"
          >
            {{ notificationFallback(item).label }}
          </el-button>
        </div>
        <el-button
          v-if="!item.read"
          class="read-btn"
          size="small"
          text
          type="primary"
          @click="onMarkOne(item)"
        >
          标记已读
        </el-button>
      </div>
    </div>

    <div v-if="showPagination" class="pager">
      <el-pagination
        background
        layout="prev, pager, next"
        :current-page="page"
        :page-size="PAGE_SIZE"
        :total="total"
        @current-change="onPageChange"
      />
    </div>
  </el-card>
</template>

<style scoped>
.page-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.title { font-weight: 600; display: inline-flex; align-items: center; gap: 8px; }
.unread-tag { font-weight: 400; }
.head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.noti-list { min-height: 120px; }
.noti-row { display: flex; align-items: flex-start; gap: 10px; padding: 12px 6px; border-bottom: 1px solid #f2f3f5; }
.noti-row:last-child { border-bottom: none; }
.dot { width: 8px; height: 8px; margin-top: 6px; border-radius: 50%; background: transparent; flex: none; }
.dot.on { background: #f56c6c; }
.row-main { flex: 1; min-width: 0; }
.row-top { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.time { font-size: 12px; color: #a8abb2; }
.content { margin-top: 4px; line-height: 1.6; word-break: break-word; white-space: pre-wrap; }
.noti-row.unread .content { font-weight: 600; }
.read-btn { flex: none; }
.link-btn { padding: 0; height: auto; margin-top: 4px; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; overflow-x: auto; }
@media (max-width: 600px) {
  .head-actions { width: 100%; }
  .noti-row { flex-wrap: wrap; }
  .read-btn { margin-left: 18px; }
  .pager { justify-content: center; }
}
</style>
