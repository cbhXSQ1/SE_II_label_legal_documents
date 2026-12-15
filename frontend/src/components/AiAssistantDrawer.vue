<script setup>
import { ref, computed } from 'vue'
import { useAiStore } from '@/store/ai'
import { useAuthStore } from '@/store/auth'

const ai = useAiStore()
const auth = useAuthStore()
const input = ref('')

const visibleMessages = computed(() => (ai.messages || []).filter((m) => m.role !== 'system'))
const title = computed(() => ai.scope.name || (ai.scope.type === 'EXERCISE' ? '练习 AI 对话' : 'AI 对话'))

async function sendMessage() {
  const text = input.value.trim()
  if (!text || ai.sending) return
  input.value = ''
  await ai.send({ message: text })
}

function onKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    sendMessage()
  }
}
</script>

<template>
  <div v-if="ai.scope.id">
    <el-button v-if="!ai.open" class="ai-fab" type="primary" circle @click="ai.openDrawer()">AI</el-button>
    <el-drawer v-model="ai.open" direction="rtl" size="420px" :with-header="false" class="ai-drawer">
      <div class="ai-panel">
        <div class="ai-head">
          <div class="ai-title-wrap">
            <div class="ai-title">AI 助手</div>
            <div class="ai-sub">{{ title }} · {{ auth.identityName }}</div>
          </div>
          <el-button text circle @click="ai.open = false">✕</el-button>
        </div>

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
        <div v-if="ai.lastAction" class="ai-action">本轮动作：{{ ai.lastAction }}</div>

        <div class="ai-messages">
          <el-empty v-if="!visibleMessages.length" :image-size="50" description="向 AI 提问，或使用页面上的 AI 按钮" />
          <div v-for="message in visibleMessages" :key="message.messageId" class="ai-message" :class="message.role">
            <div class="ai-role">{{ message.role === 'user' ? '你' : message.role === 'tool' ? '工具' : 'AI' }}</div>
            <div class="ai-content">{{ message.content || (message.toolCalls?.length ? '已生成建议，正在填写页面…' : '') }}</div>
            <div v-if="message.toolCalls?.length" class="ai-tools">
              <div v-for="call in message.toolCalls" :key="call.id" class="ai-tool-line">工具：{{ call.name }}</div>
            </div>
          </div>
          <div v-if="ai.sending" class="ai-thinking">AI 正在思考…</div>
        </div>

        <el-alert v-if="ai.error" type="error" :closable="false" show-icon :title="ai.error" class="ai-error" />
        <div class="ai-input">
          <el-input
            v-model="input"
            type="textarea"
            :rows="3"
            resize="none"
            placeholder="基于当前任务指南和页面上下文提问…（Enter 发送，Shift+Enter 换行）"
            @keydown="onKeydown"
          />
          <div class="ai-input-bar">
            <span class="ai-hint">AI 建议需人工确认后保存</span>
            <el-button type="primary" size="small" :loading="ai.sending" :disabled="!input.trim()" @click="sendMessage">发送</el-button>
          </div>
        </div>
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
.ai-scope { display: flex; gap: 6px; align-items: center; }
.ai-action { font-size: 12px; color: var(--accent); background: #f7f1e7; border-radius: 6px; padding: 5px 8px; }
.ai-messages {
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
.ai-input-bar { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-top: 6px; }
.ai-hint { color: var(--faint); font-size: 11px; }
</style>
