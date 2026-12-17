<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useAiStore } from '@/store/ai'
import { useChatStore } from '@/store/chat'
import { useAuthStore } from '@/store/auth'
import { collabApi } from '@/api'
import { fmtDateTime } from '@/utils/format'
import {
  actionPendingText,
  conversationDisplayTitle
} from '@/utils/ai'
import { loadChatSeen, saveChatSeen, unreadGroupIds } from '@/utils/chatUnread'

const ai = useAiStore()
const chat = useChatStore()
const auth = useAuthStore()
// 重新登录/切换身份后清理上一个会话残留的任务群讨论状态
chat.reset()

const CHAT_GROUPS_POLL_INTERVAL = 12000

const chatInput = ref('')
const files = ref([])
const fileInput = ref(null)
const chatScrollRef = ref(null)
const attachmentUrls = reactive({})
let pollTimer = null
let chatGroupsPollTimer = null

const selectedGroupId = ref('')
const chatGroups = ref([])
const chatGroupsLoading = ref(false)
const chatGroupsError = ref('')
const chatSeen = ref(loadChatSeen(auth.accountId, auth.identity))
let chatGroupsLoadedKey = ''
let groupsRequestSeq = 0

// 对话区只展示用户与 AI 的可见内容；工具调用、工具结果与内部中间消息不作为对话内容展示。
const visibleMessages = computed(() => {
  const list = (ai.messages || []).filter((m) => {
    if (!m || m.role === 'system' || m.role === 'tool') return false
    if (m.role === 'assistant' && !String(m.content || '').trim()) return false
    return true
  })
  if (ai.pending) {
    return [...list, { ...ai.pending, messageId: ai.pending.messageId || 'local-pending' }]
  }
  return list
})
const chatUnreadTaskIds = computed(() => unreadGroupIds(chatGroups.value, chatSeen.value, auth.accountId))
const chatHasUnread = computed(() => chatUnreadTaskIds.value.length > 0)
const hasAnyUnread = computed(() => !!ai.unread || chatHasUnread.value)
const fabTitle = computed(() => {
  const notes = []
  if (ai.unread) notes.push('AI 问答有新回复')
  if (chatHasUnread.value) notes.push(`${chatUnreadTaskIds.value.length} 个任务群有新消息`)
  return `${notes.length ? notes.join('，') : '打开问答与讨论'}（可拖拽移动位置）`
})

const FAB_POS_KEY = 'legal_ai_fab_pos'
const fabRef = ref(null)
const fabDragging = ref(false)
const fabPos = ref(loadSavedFabPos())
let dragState = null
let suppressNextClick = false

function loadSavedFabPos() {
  try {
    const raw = localStorage.getItem(FAB_POS_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw)
    if (Number.isFinite(parsed?.left) && Number.isFinite(parsed?.top)) {
      return { left: parsed.left, top: parsed.top }
    }
  } catch (e) { /* ignore */ }
  return null
}

function saveFabPos(pos) {
  try {
    if (pos) localStorage.setItem(FAB_POS_KEY, JSON.stringify(pos))
  } catch (e) { /* ignore */ }
}

function clampFabPos(left, top, width, height) {
  const vw = typeof window !== 'undefined' ? window.innerWidth : 1280
  const vh = typeof window !== 'undefined' ? window.innerHeight : 720
  const w = width || fabRef.value?.offsetWidth || 180
  const h = height || fabRef.value?.offsetHeight || 54
  const pad = 8
  return {
    left: Math.round(Math.min(Math.max(pad, left), Math.max(pad, vw - w - pad))),
    top: Math.round(Math.min(Math.max(pad, top), Math.max(pad, vh - h - pad)))
  }
}

const fabStyle = computed(() => {
  if (!fabPos.value) return undefined
  return {
    left: `${fabPos.value.left}px`,
    top: `${fabPos.value.top}px`,
    right: 'auto',
    bottom: 'auto'
  }
})

function onFabPointerMove(event) {
  if (!dragState) return
  const dx = event.clientX - dragState.startX
  const dy = event.clientY - dragState.startY
  if (!dragState.moved && Math.hypot(dx, dy) < 5) return
  dragState.moved = true
  fabDragging.value = true
  fabPos.value = clampFabPos(
    dragState.originLeft + dx,
    dragState.originTop + dy,
    dragState.width,
    dragState.height
  )
}

function stopFabDrag() {
  if (!dragState) return
  const moved = dragState.moved
  dragState = null
  fabDragging.value = false
  window.removeEventListener('pointermove', onFabPointerMove)
  window.removeEventListener('pointerup', stopFabDrag)
  window.removeEventListener('pointercancel', stopFabDrag)
  if (moved) {
    suppressNextClick = true
    saveFabPos(fabPos.value)
    setTimeout(() => { suppressNextClick = false }, 0)
  }
}

function onFabPointerDown(event) {
  if (event.button !== 0 && event.pointerType === 'mouse') return
  const el = fabRef.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  dragState = {
    startX: event.clientX,
    startY: event.clientY,
    originLeft: rect.left,
    originTop: rect.top,
    width: rect.width,
    height: rect.height,
    moved: false
  }
  window.addEventListener('pointermove', onFabPointerMove)
  window.addEventListener('pointerup', stopFabDrag)
  window.addEventListener('pointercancel', stopFabDrag)
}

function onWindowResize() {
  if (!fabPos.value) return
  fabPos.value = clampFabPos(fabPos.value.left, fabPos.value.top)
}

function markGroupSeen(taskId, messageId) {
  if (!taskId || !messageId) return
  const key = String(taskId)
  if (chatSeen.value[key] === messageId) return
  chatSeen.value = { ...chatSeen.value, [key]: String(messageId) }
  saveChatSeen(auth.accountId, auth.identity, chatSeen.value)
}

function syncChatSeen() {
  chatSeen.value = loadChatSeen(auth.accountId, auth.identity)
}

function openFromFab() {
  if (suppressNextClick) {
    suppressNextClick = false
    return
  }
  if (ai.unread) {
    ai.openDrawer('ai')
  } else if (chatHasUnread.value) {
    const current = selectedGroupId.value
    const target = chatUnreadTaskIds.value.includes(current)
      ? current
      : chatUnreadTaskIds.value[0]
    if (target) selectedGroupId.value = target
    ai.openDrawer('chat')
  } else {
    ai.openDrawer('ai')
  }
}
const pendingProgress = computed(() => ai.pending?.progress
  || actionPendingText(ai.lastAction, 'AI 正在思考…'))
const conversationOptions = computed(() => {
  const list = (ai.conversations || []).map((item) => ({
    conversationId: item.conversationId,
    label: conversationDisplayTitle(item, '未命名对话')
  }))
  if (ai.conversationId && !list.some((item) => item.conversationId === ai.conversationId)) {
    const cached = String(ai.conversationTitle || '').trim()
    const fallback = cached && cached !== ai.conversationId && !/^aiconv_/i.test(cached)
      ? cached : '当前对话'
    list.unshift({ conversationId: ai.conversationId, label: fallback })
  }
  return list
})
const scopeLabel = computed(() => {
  if (ai.scope.type === 'TASK') return '任务'
  if (ai.scope.type === 'EXERCISE') return '练习'
  return '网站介绍'
})
const aiSubTitle = computed(() => {
  if (ai.scope.type === 'SITE') return `网站介绍与法律咨询 · ${auth.identityName}`
  if (ai.scope.type === 'EXERCISE') return `${ai.scope.name || '练习 AI 对话'} · ${auth.identityName}`
  return `${ai.scope.name || '当前任务'} · ${auth.identityName}`
})
const aiContextHint = computed(() => {
  if (ai.scope.type === 'TASK') {
    return '已接入当前任务上下文：任务信息、绑定指南、文书原文与当前页面状态（轮次、标签页、已填内容等）'
  }
  if (ai.scope.type === 'EXERCISE') {
    return '已接入当前练习、绑定指南与当前作答状态'
  }
  return '当前以网站介绍为上下文，不读取任何任务数据；可了解系统功能或进行一般法律咨询讨论'
})
const aiEmptyText = computed(() => {
  if (ai.scope.type === 'TASK') return '向 AI 提问，或使用页面上的 AI 按钮（会自动带入当前页面状态）'
  if (ai.scope.type === 'EXERCISE') return '向 AI 提问'
  return '可以问我系统角色、功能入口和操作流程，也可以咨询或讨论法律问题'
})
const aiPlaceholder = computed(() => {
  if (ai.scope.type === 'TASK') return '基于当前任务、指南、原文与页面状态提问。Enter 发送，Shift+Enter 换行'
  if (ai.scope.type === 'EXERCISE') return '基于当前练习、指南与作答状态提问。Enter 发送，Shift+Enter 换行'
  return '询问系统功能与使用方式，或进行一般法律问题咨询与讨论。Enter 发送，Shift+Enter 换行'
})

const chatGroupOptions = computed(() => {
  const list = (chatGroups.value || []).map((item) => ({
    taskId: item.taskId,
    taskName: item.taskName || item.taskId,
    role: item.role || ''
  }))
  if (ai.scope.type === 'TASK' && ai.scope.id && !list.some((item) => item.taskId === ai.scope.id)) {
    list.unshift({ taskId: ai.scope.id, taskName: ai.scope.name || '当前任务群', role: '' })
  }
  return list
})
function groupLabel(group) {
  if (!group) return ''
  return group.role ? `${group.taskName} · ${group.role}` : `${group.taskName} · 任务群`
}
function groupName(taskId) {
  if (!taskId) return ''
  const found = chatGroupOptions.value.find((item) => item.taskId === taskId)
  if (found?.taskName) return found.taskName
  if (ai.scope.type === 'TASK' && ai.scope.id === taskId) return ai.scope.name || '当前任务群'
  return ''
}
const chatTitle = computed(() => (selectedGroupId.value ? (groupName(selectedGroupId.value) || '任务讨论') : '未选择任务群'))

function currentTab() {
  return ai.drawerTab === 'chat' ? 'chat' : 'ai'
}

async function sendMessage() {
  const text = ai.inputDraft.trim()
  if (!text || ai.sending) return
  ai.inputDraft = ''
  await ai.send({ message: text })
}

function onConversationChange(value) {
  if (!value) {
    ai.startNewConversation()
    return
  }
  ai.selectConversation(value)
}

function onKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    sendMessage()
  }
}

async function loadChatGroups(force = false) {
  const key = `${auth.accountId || auth.name || ''}:${auth.identity || ''}`
  if (!key || key === ':') return
  if (!force && chatGroupsLoadedKey === key) return
  const seq = ++groupsRequestSeq
  chatGroupsLoading.value = true
  chatGroupsError.value = ''
  try {
    const list = await collabApi.chatGroups()
    if (seq !== groupsRequestSeq) return
    chatGroups.value = Array.isArray(list) ? list : []
    syncChatSeen()
    if (ai.open && currentTab() === 'chat' && selectedGroupId.value) {
      const active = chatGroups.value.find((item) => item.taskId === selectedGroupId.value)
      if (active?.latestMessageId) markGroupSeen(active.taskId, active.latestMessageId)
    }
    chatGroupsLoadedKey = key
  } catch (e) {
    if (seq !== groupsRequestSeq) return
    chatGroups.value = []
    chatGroupsError.value = e?.message || '任务群加载失败'
  } finally {
    if (seq === groupsRequestSeq) chatGroupsLoading.value = false
  }
}

async function loadChat() {
  const id = selectedGroupId.value
  if (!id) {
    if (chat.taskId) chat.reset()
    return
  }
  await chat.load(id, groupName(id))
  if (ai.open && currentTab() === 'chat' && selectedGroupId.value === id) {
    const list = chat.messages || []
    const latest = list.length ? list[list.length - 1]?.messageId : ''
    const group = (chatGroups.value || []).find((item) => item.taskId === id)
    markGroupSeen(id, latest || group?.latestMessageId)
  }
  await loadAttachmentUrls()
}

// 轮询所有任务群的最新消息标识，用于在抽屉收起时点亮未读小红点。
async function refreshChatGroupsForUnread() {
  const key = `${auth.accountId || ''}:${auth.identity || ''}`
  if (!key || key === ':' || !auth.accountId) return
  if (chatGroupsLoading.value) return
  try {
    const list = await collabApi.chatGroups()
    if (!Array.isArray(list)) return
    if (`${auth.accountId || ''}:${auth.identity || ''}` !== key) return
    chatGroups.value = list
    if (ai.open && currentTab() === 'chat' && selectedGroupId.value) {
      const active = list.find((item) => item.taskId === selectedGroupId.value)
      if (active?.latestMessageId) markGroupSeen(active.taskId, active.latestMessageId)
    }
  } catch (e) {
    // 轮询失败保留上一次结果
  }
}

function onFocusPoll() {
  if (document.hidden) return
  refreshChatGroupsForUnread()
}

async function loadAttachmentUrls() {
  const pending = []
  for (const message of chat.messages || []) {
    for (const attachment of message.attachments || []) {
      const id = attachment.attachmentId
      if (!id || attachmentUrls[id]) continue
      pending.push((async () => {
        try {
          const blob = await collabApi.chatAttachment(id)
          if (!attachmentUrls[id]) attachmentUrls[id] = URL.createObjectURL(blob)
        } catch (e) {
          // 附件暂时无法预览时保留文件名下载入口
        }
      })())
    }
  }
  await Promise.all(pending)
}

function isImage(attachment) {
  return String(attachment?.contentType || '').toLowerCase().startsWith('image/')
}

function formatSize(size) {
  const value = Number(size || 0)
  if (value >= 1024 * 1024) return (value / 1024 / 1024).toFixed(1) + ' MB'
  if (value >= 1024) return Math.round(value / 1024) + ' KB'
  return value + ' B'
}

function triggerFilePick() {
  fileInput.value?.click()
}

function onFilesPicked(event) {
  const picked = Array.from(event.target?.files || [])
  const next = [...files.value]
  for (const file of picked) {
    if (next.length >= 5) break
    if (file.size > 8 * 1024 * 1024) {
      chat.error = '单个附件不能超过 8MB'
      continue
    }
    next.push(file)
  }
  files.value = next
  if (event.target) event.target.value = ''
}

function removeFile(index) {
  files.value = files.value.filter((_, i) => i !== index)
}

async function sendChat() {
  if (chat.sending || !selectedGroupId.value) return
  if (chat.taskId !== selectedGroupId.value) {
    await loadChat()
  }
  const content = chatInput.value
  const pendingFiles = files.value
  const ok = await chat.send(content, pendingFiles)
  if (ok) {
    const list = chat.messages || []
    const latest = list.length ? list[list.length - 1]?.messageId : ''
    if (latest) markGroupSeen(selectedGroupId.value, latest)
    chatInput.value = ''
    files.value = []
    await nextTick()
    scrollChatToBottom()
  }
}

function onChatKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    sendChat()
  }
}

function scrollChatToBottom() {
  const el = chatScrollRef.value
  if (el) el.scrollTop = el.scrollHeight
}

// 切换账号/身份后任务群列表与讨论状态全部失效，重新加载当前身份可见的任务群
watch(
  () => [auth.accountId, auth.identity],
  (next, prev) => {
    if (!prev) return
    if (next[0] === prev[0] && next[1] === prev[1]) return
    selectedGroupId.value = ''
    chatGroups.value = []
    chatGroupsLoadedKey = ''
    chatGroupsError.value = ''
    groupsRequestSeq += 1
    chat.reset()
    syncChatSeen()
    if (auth.accountId) loadChatGroups(true)
  }
)

// 当前 AI 上下文变化：进入任务时默认选中当前任务群；离开任务/练习后不保留任何任务群选择。
watch(
  () => [ai.scope.type, ai.scope.id],
  ([type, id]) => {
    loadChatGroups()
    if (type === 'TASK' && id) {
      if (selectedGroupId.value !== id) selectedGroupId.value = id
    } else if (selectedGroupId.value) {
      selectedGroupId.value = ''
    } else if (chat.taskId) {
      chat.reset()
    }
  },
  { immediate: true }
)

// 手动切换任务群或作用域自动切换后，只有在讨论页签打开时才加载消息；
// 未打开时清空旧群消息，避免把上一个任务群的讨论内容展示成当前群的讨论。
watch(selectedGroupId, async (id, oldId) => {
  if (!id) {
    if (chat.taskId || chat.messages.length) chat.reset()
    return
  }
  if (ai.open && currentTab() === 'chat') {
    await loadChat()
    await nextTick()
    scrollChatToBottom()
  } else if (chat.taskId !== id) {
    if (chat.taskId || chat.messages.length) chat.reset()
  }
})

// 通过页面“引用到讨论”打开时，待发送引用带有明确 taskId，自动切换到对应任务群。
watch(
  () => chat.pendingQuote?.taskId,
  (taskId) => {
    if (taskId && taskId !== selectedGroupId.value) {
      selectedGroupId.value = taskId
    }
  }
)

watch(
  () => [ai.open, ai.drawerTab],
  ([open, tab]) => {
    if (!open || tab !== 'chat') return
    const quoteTaskId = chat.pendingQuote?.taskId
    if (quoteTaskId && quoteTaskId !== selectedGroupId.value) {
      selectedGroupId.value = quoteTaskId
      return
    }
    if (selectedGroupId.value) {
      loadChat().then(() => nextTick(scrollChatToBottom))
    }
  }
)

watch(
  () => chat.messages,
  async () => {
    if (ai.open && currentTab() === 'chat' && chat.taskId && chat.taskId === selectedGroupId.value && chat.messages.length) {
      const latest = chat.messages[chat.messages.length - 1]?.messageId
      if (latest) markGroupSeen(chat.taskId, latest)
    }
    await loadAttachmentUrls()
    await nextTick()
    scrollChatToBottom()
  },
  { deep: true }
)

onMounted(() => {
  pollTimer = setInterval(() => {
    if (!ai.open || currentTab() !== 'chat' || !selectedGroupId.value || chat.sending) return
    if (chat.taskId !== selectedGroupId.value) return
    chat.load(selectedGroupId.value, groupName(selectedGroupId.value)).catch(() => {})
  }, 5000)
  chatGroupsPollTimer = setInterval(() => {
    if (!document.hidden) refreshChatGroupsForUnread()
  }, CHAT_GROUPS_POLL_INTERVAL)
  window.addEventListener('focus', onFocusPoll)
  window.addEventListener('resize', onWindowResize)
  if (fabPos.value) {
    nextTick(() => {
      if (fabPos.value) fabPos.value = clampFabPos(fabPos.value.left, fabPos.value.top)
    })
  }
  refreshChatGroupsForUnread()
})

onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
  if (chatGroupsPollTimer) clearInterval(chatGroupsPollTimer)
  window.removeEventListener('focus', onFocusPoll)
  window.removeEventListener('resize', onWindowResize)
  window.removeEventListener('pointermove', onFabPointerMove)
  window.removeEventListener('pointerup', stopFabDrag)
  window.removeEventListener('pointercancel', stopFabDrag)
  for (const url of Object.values(attachmentUrls)) {
    try { URL.revokeObjectURL(url) } catch (e) { /* ignore */ }
  }
})
</script>

<template>
  <div v-if="ai.scope.id">
    <button
      v-if="!ai.open"
      ref="fabRef"
      class="ai-fab"
      :class="{ 'has-unread': hasAnyUnread, 'is-dragging': fabDragging }"
      :style="fabStyle"
      type="button"
      :title="fabTitle"
      :aria-label="fabTitle"
      @pointerdown="onFabPointerDown"
      @click="openFromFab"
    >
      <span class="ai-fab-grip" aria-hidden="true">
        <svg viewBox="0 0 10 16" width="10" height="16" fill="currentColor">
          <circle cx="2.5" cy="3" r="1.2" />
          <circle cx="7.5" cy="3" r="1.2" />
          <circle cx="2.5" cy="8" r="1.2" />
          <circle cx="7.5" cy="8" r="1.2" />
          <circle cx="2.5" cy="13" r="1.2" />
          <circle cx="7.5" cy="13" r="1.2" />
        </svg>
      </span>
      <span class="ai-fab-icon" aria-hidden="true">
        <svg viewBox="0 0 24 24" width="21" height="21" fill="none">
          <path d="M4.2 6.2A2.7 2.7 0 0 1 6.9 3.5h10.2a2.7 2.7 0 0 1 2.7 2.7v6.4a2.7 2.7 0 0 1-2.7 2.7h-5.6L7.4 19v-3.7h-.5a2.7 2.7 0 0 1-2.7-2.7V6.2Z" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" />
          <path d="M15.6 2.6l.85 2.05L18.5 5.5l-2.05.85-.85 2.05-.85-2.05L12.7 5.5l2.05-.85.85-2.05Z" fill="currentColor" />
        </svg>
      </span>
      <span class="ai-fab-copy">
        <span class="ai-fab-label">问答与讨论</span>
        <span class="ai-fab-sub">AI 答疑 · 任务群聊</span>
      </span>
      <span v-if="hasAnyUnread" class="ai-fab-dot" aria-hidden="true"></span>
    </button>
    <el-drawer v-model="ai.open" direction="rtl" size="min(440px, 100vw)" :with-header="false" class="ai-drawer">
      <div class="ai-panel">
        <div class="ai-head">
          <div class="ai-title-wrap">
            <div class="ai-title">{{ currentTab() === 'chat' ? '任务讨论' : 'AI 助手' }}</div>
            <div class="ai-sub">{{ currentTab() === 'chat' ? `${chatTitle} · ${auth.identityName}` : aiSubTitle }}</div>
          </div>
          <el-button text circle @click="ai.open = false">×</el-button>
        </div>

        <div class="drawer-tabs">
          <button type="button" class="drawer-tab" :class="{ active: currentTab() === 'ai' }" @click="ai.setDrawerTab('ai')">
            AI 助手
            <span v-if="ai.unread" class="tab-dot tab-dot-red"></span>
          </button>
          <button type="button" class="drawer-tab" :class="{ active: currentTab() === 'chat' }" @click="ai.setDrawerTab('chat')">
            任务讨论
            <span v-if="chatHasUnread" class="tab-dot tab-dot-red"></span>
            <span v-if="chat.pendingQuote && currentTab() !== 'chat'" class="tab-dot"></span>
          </button>
        </div>

        <template v-if="currentTab() === 'ai'">
          <div class="ai-scope">
            <el-tag size="small" :type="ai.scope.type === 'SITE' ? 'success' : 'info'">{{ scopeLabel }}</el-tag>
            <el-select
              :model-value="ai.conversationId"
              size="small"
              :placeholder="ai.sending && !ai.conversationId ? '正在创建对话…' : '新对话'"
              clearable
              :loading="ai.conversationsLoading"
              style="flex: 1; min-width: 0;"
              @change="onConversationChange"
              @clear="ai.startNewConversation"
            >
              <el-option
                v-for="item in conversationOptions"
                :key="item.conversationId"
                :label="item.label"
                :value="item.conversationId"
              />
            </el-select>
            <el-button size="small" @click="ai.startNewConversation">新对话</el-button>
          </div>
          <div v-if="ai.conversationsError" class="ai-conv-error">
            <span class="ai-conv-error-text">{{ ai.conversationsError }}</span>
            <el-button link type="primary" size="small" :loading="ai.conversationsLoading" @click="ai.loadConversations()">重试</el-button>
          </div>
          <div class="ai-context-note" :class="'ctx-' + ai.scope.type.toLowerCase()">
            <span class="ctx-dot"></span>
            <span>{{ aiContextHint }}</span>
          </div>
          <div class="ai-messages">
            <el-empty v-if="!visibleMessages.length && !ai.sending" :image-size="50" :description="aiEmptyText" />
            <div
              v-for="message in visibleMessages"
              :key="message.messageId || message.localId"
              class="ai-message"
              :class="[message.role, { pending: message.local }]"
            >
              <div class="ai-role">{{ message.local ? '我 · 发送中' : message.role === 'user' ? '我' : 'AI' }}</div>
              <div class="ai-content">{{ message.content }}</div>
            </div>
            <div v-if="ai.sending" class="ai-thinking">
              <span class="ai-thinking-dot"></span>{{ pendingProgress }}
            </div>
          </div>

          <el-alert v-if="ai.error" type="error" :closable="false" show-icon :title="ai.error" class="ai-error" />
          <el-alert v-if="ai.notice && !ai.sending" type="info" :closable="false" show-icon :title="ai.notice" class="ai-error" />
          <div class="ai-input">
            <el-input
              v-model="ai.inputDraft"
              type="textarea"
              :rows="3"
              resize="none"
              :placeholder="aiPlaceholder"
              @keydown="onKeydown"
            />
            <div class="ai-input-bar">
              <span class="ai-hint">AI 结果需人工确认后保存</span>
              <div class="ai-send-actions">
                <el-button v-if="ai.sending" size="small" @click="ai.cancelSend()">取消</el-button>
                <el-button type="primary" size="small" :loading="ai.sending" :disabled="!ai.inputDraft.trim()" @click="sendMessage">发送</el-button>
              </div>
            </div>
          </div>
        </template>

        <template v-else>
          <div class="chat-group-bar">
            <span class="chat-group-label">任务群</span>
            <el-select
              v-model="selectedGroupId"
              size="small"
              filterable
              placeholder="选择要进入的任务群"
              style="flex: 1;"
              :loading="chatGroupsLoading"
            >
              <el-option
                v-for="group in chatGroupOptions"
                :key="group.taskId"
                :label="groupLabel(group)"
                :value="group.taskId"
              />
            </el-select>
          </div>
          <el-alert v-if="chatGroupsError" type="error" :closable="false" show-icon :title="chatGroupsError" class="ai-error" />

          <template v-if="selectedGroupId">
            <div class="chat-messages" ref="chatScrollRef">
              <el-empty v-if="!chat.loading && !chat.messages.length" :image-size="50" description="暂无讨论消息，发一条消息开始交流" />
              <div v-for="message in chat.messages" :key="message.messageId" class="chat-item" :class="{ mine: message.senderId === auth.accountId }">
                <div class="chat-head">
                  <span class="chat-sender">{{ message.senderName || message.senderId }}</span>
                  <span v-if="message.senderRole" class="chat-role">{{ message.senderRole }}</span>
                  <span class="chat-time">{{ fmtDateTime(message.createdAt) || '' }}</span>
                </div>
                <div class="chat-bubble">
                  <div v-if="message.quote?.text" class="chat-quote">
                    <div class="chat-quote-label">引用原文</div>
                    {{ message.quote.text }}
                  </div>
                  <div v-if="message.content" class="chat-text">{{ message.content }}</div>
                  <div v-if="message.attachments?.length" class="chat-attachments">
                    <template v-for="attachment in message.attachments" :key="attachment.attachmentId">
                      <a
                        v-if="isImage(attachment) && attachmentUrls[attachment.attachmentId]"
                        class="chat-image-link"
                        :href="attachmentUrls[attachment.attachmentId]"
                        target="_blank"
                        rel="noopener"
                      >
                        <img :src="attachmentUrls[attachment.attachmentId]" :alt="attachment.fileName" class="chat-image" />
                      </a>
                      <a
                        v-else
                        class="chat-file"
                        :href="attachmentUrls[attachment.attachmentId] || '#'"
                        :download="attachment.fileName"
                        @click="!attachmentUrls[attachment.attachmentId] && $event.preventDefault()"
                      >
                        {{ attachment.fileName }}
                        <span class="file-size">{{ formatSize(attachment.fileSize) }}</span>
                      </a>
                    </template>
                  </div>
                </div>
              </div>
              <div v-if="chat.loading && !chat.messages.length" class="ai-thinking">正在加载讨论…</div>
            </div>

            <el-alert v-if="chat.error" type="error" :closable="false" show-icon :title="chat.error" class="ai-error" />
            <div class="chat-compose">
              <div v-if="chat.pendingQuote" class="pending-quote">
                <div class="pending-label">引用原文</div>
                <div class="pending-text">{{ chat.pendingQuote.text }}</div>
                <button type="button" class="pending-remove" @click="chat.clearQuote()">移除</button>
              </div>
              <div v-if="files.length" class="pending-files">
                <span v-for="(file, index) in files" :key="index" class="file-chip">
                  {{ file.name }}
                  <button type="button" @click="removeFile(index)">×</button>
                </span>
              </div>
              <el-input
                v-model="chatInput"
                type="textarea"
                :rows="3"
                resize="none"
                placeholder="输入讨论内容。Enter 发送，Shift+Enter 换行"
                @keydown="onChatKeydown"
              />
              <div class="ai-input-bar">
                <div class="chat-tools">
                  <input ref="fileInput" type="file" multiple class="file-input" @change="onFilesPicked" />
                  <el-button size="small" @click="triggerFilePick">图片 / 文件</el-button>
                  <span class="ai-hint">最多 5 个，单文件 8MB</span>
                </div>
                <el-button
                  type="primary"
                  size="small"
                  :loading="chat.sending"
                  :disabled="!chatInput.trim() && !chat.pendingQuote && !files.length"
                  @click="sendChat"
                >发送</el-button>
              </div>
            </div>
          </template>

          <div v-else class="chat-no-group">
            <el-empty
              :image-size="58"
              :description="chatGroupsLoading
                ? '正在加载任务群…'
                : (chatGroupOptions.length ? '请先选择一个任务群' : '你当前还没有可参与的任务群')"
            />
            <div v-if="!chatGroupsLoading && chatGroupOptions.length" class="chat-group-hint">
              只有选择了具体任务群，才会加载并允许发送该任务的讨论消息。
            </div>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.ai-fab {
  position: fixed;
  right: 22px;
  bottom: 24px;
  z-index: 2200;
  display: inline-flex;
  align-items: center;
  gap: 9px;
  height: 54px;
  padding: 0 16px 0 12px;
  border: 1px solid rgba(255, 255, 255, .14);
  border-radius: 999px;
  background: linear-gradient(135deg, #1e1c18 0%, #2f2a22 100%);
  color: #f7f4ed;
  cursor: grab;
  touch-action: none;
  user-select: none;
  box-shadow: 0 10px 26px rgba(21, 20, 18, .28), 0 2px 6px rgba(21, 20, 18, .18);
  transition: transform .18s ease, box-shadow .18s ease, background .18s ease;
}
.ai-fab:hover { transform: translateY(-2px); box-shadow: 0 14px 32px rgba(21, 20, 18, .34), 0 3px 8px rgba(21, 20, 18, .2); }
.ai-fab.is-dragging { cursor: grabbing; transform: none; transition: none; box-shadow: 0 16px 36px rgba(21, 20, 18, .4), 0 4px 10px rgba(21, 20, 18, .24); }
.ai-fab:focus-visible { outline: 2px solid rgba(160, 110, 55, .55); outline-offset: 3px; }
.ai-fab-grip {
  display: inline-flex;
  align-items: center;
  color: rgba(247, 244, 237, .42);
  flex: none;
  transition: color .15s ease;
}
.ai-fab:hover .ai-fab-grip,
.ai-fab.is-dragging .ai-fab-grip { color: rgba(247, 244, 237, .85); }
.ai-fab-icon {
  width: 34px;
  height: 34px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: rgba(255, 255, 255, .1);
  color: #f3dfbf;
}
.ai-fab.has-unread .ai-fab-icon { background: rgba(243, 223, 191, .18); color: #fff4dd; }
.ai-fab-copy { display: flex; flex-direction: column; align-items: flex-start; gap: 1px; line-height: 1.25; text-align: left; }
.ai-fab-label { font-size: 13.5px; font-weight: 600; letter-spacing: .02em; }
.ai-fab-sub { font-size: 10.5px; color: #cbc2b4; letter-spacing: .02em; white-space: nowrap; }
.ai-fab-dot {
  position: absolute;
  top: 9px;
  right: 10px;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #e5484d;
  box-shadow: 0 0 0 2px #1e1c18, 0 0 8px rgba(229, 72, 77, .9);
  animation: aiUnreadBlink 1.1s ease-in-out infinite;
}
@keyframes aiUnreadBlink {
  0%, 100% { opacity: 1; transform: scale(1); box-shadow: 0 0 0 2px #1e1c18, 0 0 0 0 rgba(229, 72, 77, .7); }
  50% { opacity: .32; transform: scale(.72); box-shadow: 0 0 0 2px #1e1c18, 0 0 0 7px rgba(229, 72, 77, 0); }
}
@media (max-width: 560px) {
  .ai-fab { height: 48px; padding: 0 14px 0 9px; right: 14px; bottom: 16px; }
  .ai-fab-icon { width: 30px; height: 30px; }
  .ai-fab-sub { display: none; }
}
:deep(.el-drawer__body) { padding: 0; overflow: hidden; overscroll-behavior: contain; }
.ai-panel { height: 100%; min-height: 0; display: flex; flex-direction: column; gap: 10px; padding: 18px; overflow: hidden; }
.ai-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 8px; }
.ai-title-wrap { min-width: 0; }
.ai-title { font-family: var(--font-display); font-size: 18px; font-weight: 600; }
.ai-sub { margin-top: 3px; color: var(--faint); font-size: 12px; word-break: break-word; }
.drawer-tabs { display: flex; gap: 6px; border-bottom: 1px solid var(--line); padding-bottom: 8px; }
.drawer-tab { position: relative; flex: 1; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); border-radius: 7px; padding: 6px 0; font-size: 13px; cursor: pointer; transition: all .15s ease; }
.drawer-tab.active { background: var(--ink); border-color: var(--ink); color: #fff; font-weight: 600; }
.tab-dot { display: inline-block; width: 6px; height: 6px; border-radius: 50%; background: #e6a23c; margin-left: 4px; vertical-align: middle; }
.tab-dot-red { width: 7px; height: 7px; background: #e5484d; animation: tabUnreadBlink 1.1s ease-in-out infinite; }
@keyframes tabUnreadBlink { 0%, 100% { opacity: 1; transform: scale(1); } 50% { opacity: .3; transform: scale(.7); } }
.ai-scope { display: flex; gap: 6px; align-items: center; }
.ai-conv-error { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 5px 8px; border-radius: 7px; background: #fff4f2; border: 1px solid #f3d3cc; color: #a34737; font-size: 12px; line-height: 1.5; }
.ai-conv-error-text { min-width: 0; word-break: break-word; }
.ai-context-note { display: flex; align-items: flex-start; gap: 6px; padding: 7px 9px; border-radius: 7px; font-size: 12px; line-height: 1.55; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); }
.ai-context-note .ctx-dot { width: 6px; height: 6px; border-radius: 50%; flex: none; margin-top: 5px; background: var(--accent); }
.ai-context-note.ctx-site { background: #f2f8f3; border-color: #dbe9dd; color: #4b6b52; }
.ai-context-note.ctx-site .ctx-dot { background: #6f9f79; }
.ai-context-note.ctx-exercise { background: #f2f6fb; border-color: #dbe5f2; color: #4b6482; }
.ai-context-note.ctx-exercise .ctx-dot { background: #6f8fb5; }
.ai-messages, .chat-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  overscroll-behavior-y: contain;
  border-top: 1px solid var(--line);
  border-bottom: 1px solid var(--line);
  padding: 10px 2px;
}
.ai-message { margin-bottom: 12px; }
.ai-role { font-size: 11px; color: var(--faint); margin-bottom: 4px; }
.ai-content { white-space: pre-wrap; word-break: break-word; line-height: 1.7; font-size: 13px; background: #faf8f3; border-radius: 8px; padding: 9px 11px; color: var(--ink); }
.ai-message.user .ai-content { background: #f0f5ff; }
.ai-message.user.pending .ai-content { background: #eef4ff; border: 1px dashed #b9cff3; color: #3d5b86; }
.ai-thinking { display: flex; align-items: center; gap: 7px; color: var(--muted); font-size: 12px; padding: 6px 2px; line-height: 1.5; }
.ai-thinking-dot { width: 7px; height: 7px; border-radius: 50%; flex: none; background: var(--accent); animation: aiPulse 1s ease-in-out infinite; }
@keyframes aiPulse { 0%, 100% { opacity: .35; transform: scale(.85); } 50% { opacity: 1; transform: scale(1.05); } }
.ai-error { margin: 0; }
.ai-input { flex: none; }
.ai-input-bar { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-top: 6px; flex-wrap: wrap; }
.ai-send-actions { display: flex; align-items: center; gap: 6px; margin-left: auto; }
.ai-hint { color: var(--faint); font-size: 11px; }
.chat-group-bar { display: flex; align-items: center; gap: 8px; flex: none; }
.chat-group-label { flex: none; font-size: 12px; color: var(--muted); font-weight: 600; }
.chat-group-hint { font-size: 12px; line-height: 1.6; color: var(--faint); padding: 2px 4px 0; }
.chat-no-group { flex: 1; min-height: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; border-top: 1px solid var(--line); border-bottom: 1px solid var(--line); padding: 12px 8px; text-align: center; }
.chat-no-group :deep(.el-empty) { padding: 12px 0 6px; }
.chat-item { margin-bottom: 12px; display: flex; flex-direction: column; }
.chat-item.mine { align-items: flex-end; }
.chat-head { display: flex; align-items: center; gap: 6px; margin-bottom: 4px; flex-wrap: wrap; }
.chat-sender { font-size: 12px; font-weight: 600; color: var(--ink-2); }
.chat-role { font-size: 11px; color: var(--faint); background: #f4f1ea; border-radius: 4px; padding: 0 4px; }
.chat-time { font-size: 11px; color: var(--faint); }
.chat-bubble { max-width: 94%; background: #faf8f3; border: 1px solid var(--line); border-radius: 9px; padding: 8px 10px; }
.chat-item.mine .chat-bubble { background: #f0f5ff; border-color: #dce8fb; }
.chat-text { white-space: pre-wrap; word-break: break-word; font-size: 13px; line-height: 1.7; color: var(--ink); }
.chat-quote { border-left: 3px solid #c9a46b; background: #f7f0e2; border-radius: 4px; padding: 6px 8px; margin-bottom: 6px; font-size: 12px; line-height: 1.65; color: var(--ink-2); white-space: pre-wrap; word-break: break-word; }
.chat-quote-label { font-size: 11px; color: #9a7b4f; margin-bottom: 2px; }
.chat-attachments { margin-top: 6px; display: flex; flex-direction: column; gap: 6px; }
.chat-image-link { display: inline-block; max-width: 100%; }
.chat-image { max-width: 100%; max-height: 220px; border-radius: 6px; border: 1px solid var(--line); display: block; }
.chat-file { display: inline-flex; align-items: center; gap: 6px; font-size: 12px; color: var(--accent); text-decoration: none; word-break: break-all; }
.chat-file:hover { text-decoration: underline; }
.file-size { color: var(--faint); font-size: 11px; }
.chat-compose { flex: none; }
.pending-label { font-size: 11px; color: #9a7b4f; margin-bottom: 2px; }
.pending-quote { position: relative; margin-bottom: 6px; border-left: 3px solid #c9a46b; background: #f7f0e2; border-radius: 4px; padding: 6px 52px 6px 8px; font-size: 12px; color: var(--ink-2); max-height: 88px; overflow: auto; }
.pending-text { white-space: pre-wrap; word-break: break-word; line-height: 1.6; }
.pending-remove { position: absolute; right: 6px; top: 4px; border: none; background: transparent; color: var(--muted); font-size: 12px; cursor: pointer; }
.pending-files { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 6px; }
.file-chip { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; background: #f4f1ea; border-radius: 5px; padding: 2px 6px; max-width: 100%; word-break: break-all; }
.file-chip button { border: none; background: transparent; cursor: pointer; color: var(--muted); padding: 0 2px; }
.file-input { display: none; }
.chat-tools { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
</style>
