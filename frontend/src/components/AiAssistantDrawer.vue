<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useAiStore } from '@/store/ai'
import { useChatStore } from '@/store/chat'
import { useAuthStore } from '@/store/auth'
import { collabApi } from '@/api'
import { fmtDateTime } from '@/utils/format'

const ai = useAiStore()
const chat = useChatStore()
const auth = useAuthStore()
const chatInput = ref('')
const files = ref([])
const fileInput = ref(null)
const chatScrollRef = ref(null)
const attachmentUrls = reactive({})
let pollTimer = null

const isTaskScope = computed(() => ai.scope.type === 'TASK' && !!ai.scope.id)
const visibleMessages = computed(() => (ai.messages || []).filter((m) => m.role !== 'system'))
const title = computed(() => ai.scope.name || (ai.scope.type === 'EXERCISE' ? '练习 AI 对话' : 'AI 对话'))
const chatTitle = computed(() => ai.scope.name || chat.taskName || '任务讨论')

function currentTab() {
  return isTaskScope.value ? ai.drawerTab : 'ai'
}

async function sendMessage() {
  const text = ai.inputDraft.trim()
  if (!text || ai.sending) return
  ai.inputDraft = ''
  await ai.send({ message: text })
}

function onKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    sendMessage()
  }
}

async function loadChat() {
  if (!isTaskScope.value) return
  await chat.load(ai.scope.id, ai.scope.name || '')
  await loadAttachmentUrls()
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
  if (chat.sending) return
  const ok = await chat.send(chatInput.value, files.value)
  if (ok) {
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

function onSelectTab(tab) {
  ai.drawerTab = tab
  if (tab === 'chat') {
    loadChat().then(scrollChatToBottom)
  }
}

watch(
  () => [ai.open, ai.drawerTab, ai.scope.type, ai.scope.id],
  ([open, tab]) => {
    if (open && tab === 'chat' && isTaskScope.value) {
      loadChat().then(() => nextTick(scrollChatToBottom))
    }
  }
)

watch(
  () => chat.messages,
  async () => {
    await loadAttachmentUrls()
    await nextTick()
    scrollChatToBottom()
  },
  { deep: true }
)

onMounted(() => {
  pollTimer = setInterval(() => {
    if (ai.open && currentTab() === 'chat' && isTaskScope.value && !chat.sending) {
      chat.load(ai.scope.id, ai.scope.name || '').catch(() => {})
    }
  }, 5000)
})

onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
  for (const url of Object.values(attachmentUrls)) {
    try { URL.revokeObjectURL(url) } catch (e) { /* ignore */ }
  }
})
</script>

<template>
  <div v-if="ai.scope.id">
    <el-button v-if="!ai.open" class="ai-fab" type="primary" circle @click="ai.openDrawer()">AI</el-button>
    <el-drawer v-model="ai.open" direction="rtl" size="min(440px, 100vw)" :with-header="false" class="ai-drawer">
      <div class="ai-panel">
        <div class="ai-head">
          <div class="ai-title-wrap">
            <div class="ai-title">{{ currentTab() === 'chat' ? '任务讨论' : 'AI 助手' }}</div>
            <div class="ai-sub">{{ (currentTab() === 'chat' ? chatTitle : title) }} · {{ auth.identityName }}</div>
          </div>
          <el-button text circle @click="ai.open = false">×</el-button>
        </div>

        <div v-if="isTaskScope" class="drawer-tabs">
          <button type="button" class="drawer-tab" :class="{ active: currentTab() === 'ai' }" @click="onSelectTab('ai')">AI 助手</button>
          <button type="button" class="drawer-tab" :class="{ active: currentTab() === 'chat' }" @click="onSelectTab('chat')">
            任务讨论
            <span v-if="chat.pendingQuote && currentTab() !== 'chat'" class="tab-dot"></span>
          </button>
        </div>

        <template v-if="currentTab() === 'ai'">
          <div class="ai-scope">
            <el-tag size="small" type="info">{{ ai.scope.type === 'EXERCISE' ? '练习' : '任务' }}</el-tag>
            <el-select
              :model-value="ai.conversationId"
              size="small"
              placeholder="新对话"
              clearable
              style="flex: 1;"
              @change="ai.selectConversation"
            >
              <el-option
                v-for="item in ai.conversations"
                :key="item.conversationId"
                :label="item.title"
                :value="item.conversationId"
              />
            </el-select>
            <el-button size="small" @click="ai.startNewConversation">新对话</el-button>
          </div>
          <div v-if="ai.lastAction" class="ai-action">执行动作：{{ ai.lastAction }}</div>

          <div class="ai-messages">
            <el-empty v-if="!visibleMessages.length" :image-size="50" description="向 AI 提问，或使用页面上的 AI 按钮" />
            <div v-for="message in visibleMessages" :key="message.messageId" class="ai-message" :class="message.role">
              <div class="ai-role">{{ message.role === 'user' ? '我' : message.role === 'tool' ? '工具' : 'AI' }}</div>
              <div class="ai-content">{{ message.content || (message.toolCalls?.length ? '已生成建议，请查看页面…' : '') }}</div>
              <div v-if="message.toolCalls?.length" class="ai-tools">
                <div v-for="call in message.toolCalls" :key="call.id" class="ai-tool-line">工具：{{ call.name }}</div>
              </div>
            </div>
            <div v-if="ai.sending" class="ai-thinking">AI 正在思考…</div>
          </div>

          <el-alert v-if="ai.error" type="error" :closable="false" show-icon :title="ai.error" class="ai-error" />
          <div class="ai-input">
            <el-input
              v-model="ai.inputDraft"
              type="textarea"
              :rows="3"
              resize="none"
              placeholder="基于当前任务、指南和页面内容提问。Enter 发送，Shift+Enter 换行"
              @keydown="onKeydown"
            />
            <div class="ai-input-bar">
              <span class="ai-hint">AI 结果需人工确认后保存</span>
              <el-button type="primary" size="small" :loading="ai.sending" :disabled="!ai.inputDraft.trim()" @click="sendMessage">发送</el-button>
            </div>
          </div>
        </template>

        <template v-else>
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
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.ai-fab { position: fixed; right: 22px; bottom: 26px; z-index: 2200; width: 46px; height: 46px; font-weight: 700; box-shadow: 0 6px 20px rgba(0, 0, 0, .18); }
:deep(.el-drawer__body) { padding: 0; overflow: hidden; overscroll-behavior: contain; }
.ai-panel { height: 100%; min-height: 0; display: flex; flex-direction: column; gap: 10px; padding: 18px; overflow: hidden; }
.ai-head { display: flex; justify-content: space-between; align-items: flex-start; }
.ai-title { font-family: var(--font-display); font-size: 18px; font-weight: 600; }
.ai-sub { margin-top: 3px; color: var(--faint); font-size: 12px; }
.drawer-tabs { display: flex; gap: 6px; border-bottom: 1px solid var(--line); padding-bottom: 8px; }
.drawer-tab { position: relative; flex: 1; border: 1px solid var(--line); background: #faf8f3; color: var(--muted); border-radius: 7px; padding: 6px 0; font-size: 13px; cursor: pointer; transition: all .15s ease; }
.drawer-tab.active { background: var(--ink); border-color: var(--ink); color: #fff; font-weight: 600; }
.tab-dot { display: inline-block; width: 6px; height: 6px; border-radius: 50%; background: #e6a23c; margin-left: 4px; vertical-align: middle; }
.ai-scope { display: flex; gap: 6px; align-items: center; }
.ai-action { font-size: 12px; color: var(--accent); background: #f7f1e7; border-radius: 6px; padding: 5px 8px; }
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
.ai-content { white-space: pre-wrap; line-height: 1.7; font-size: 13px; background: #faf8f3; border-radius: 8px; padding: 9px 11px; color: var(--ink); }
.ai-message.user .ai-content { background: #f0f5ff; }
.ai-message.tool .ai-content { color: var(--muted); font-size: 12px; }
.ai-tools { margin-top: 4px; }
.ai-tool-line { font-size: 11px; color: var(--faint); }
.ai-thinking { color: var(--muted); font-size: 12px; padding: 6px 2px; }
.ai-error { margin: 0; }
.ai-input { flex: none; }
.ai-input-bar { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-top: 6px; flex-wrap: wrap; }
.ai-hint { color: var(--faint); font-size: 11px; }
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
