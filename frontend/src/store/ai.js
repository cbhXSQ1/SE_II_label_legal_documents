import { defineStore } from 'pinia'
import { aiApi } from '@/api'
import { useAuthStore } from '@/store/auth'

function parseArgs(value) {
  if (value == null) return {}
  if (typeof value === 'object') return value
  try { return JSON.parse(value) } catch (e) { return {} }
}

export const useAiStore = defineStore('ai', {
  state: () => ({
    open: false,
    drawerTab: 'ai',
    inputDraft: '',
    scope: { type: '', id: '', name: '' },
    conversations: [],
    conversationId: '',
    messages: [],
    loading: false,
    sending: false,
    error: '',
    lastAction: '',
    toolHandlers: {}
  }),
  getters: {
    activeConversation(state) {
      return state.conversations.find((item) => item.conversationId === state.conversationId) || null
    }
  },
  actions: {
    async setScope(type, id, name = '') {
      const next = { type: type || '', id: id || '', name: name || '' }
      if (this.scope.type === next.type && this.scope.id === next.id) {
        if (name) this.scope.name = name
        return
      }
      this.scope = next
      this.conversationId = ''
      this.messages = []
      this.lastAction = ''
      if (next.id) await this.loadConversations()
    },
    clearScope() {
      this.scope = { type: '', id: '', name: '' }
      this.conversationId = ''
      this.messages = []
      this.open = false
      this.drawerTab = 'ai'
      this.inputDraft = ''
    },
    openDrawer(tab = 'ai') {
      if (!this.scope.id) return
      this.open = true
      if (tab === 'ai' || tab === 'chat') this.drawerTab = tab
    },
    openTab(tab = 'ai') {
      this.openDrawer(tab)
    },
    quoteToAi(quote) {
      const text = String(quote?.text || '').trim()
      if (!text) return
      const title = String(quote?.title || '').trim()
      const prefix = `【引用原文${title ? '·' + title : ''}】\n> ${text.replace(/\r?\n/g, '\n> ')}\n\n`
      this.inputDraft = prefix + String(this.inputDraft || '')
      this.drawerTab = 'ai'
      this.open = true
    },
    registerToolHandler(name, handler) {
      this.toolHandlers = { ...this.toolHandlers, [name]: handler }
    },
    removeToolHandler(name) {
      const next = { ...this.toolHandlers }
      delete next[name]
      this.toolHandlers = next
    },
    async loadConversations() {
      if (!this.scope.id) return
      const auth = useAuthStore()
      try {
        const data = await aiApi.conversations({
          identity: auth.identity || '',
          scopeType: this.scope.type,
          scopeId: this.scope.id,
          page: 1,
          size: 50
        }, { silent: true })
        this.conversations = data?.records || []
      } catch (e) {
        this.conversations = []
      }
    },
    async loadMessages() {
      if (!this.conversationId) {
        this.messages = []
        return
      }
      try {
        const data = await aiApi.conversation(this.conversationId)
        this.messages = data?.messages || []
      } catch (e) {
        this.messages = []
      }
    },
    startNewConversation() {
      this.conversationId = ''
      this.messages = []
      this.lastAction = ''
      this.error = ''
    },
    async selectConversation(id) {
      if (!id || id === this.conversationId) return
      this.conversationId = id
      this.messages = []
      await this.loadMessages()
    },
    async executeToolCalls(toolCalls) {
      for (const call of toolCalls || []) {
        const handler = this.toolHandlers[call.name]
        let result
        if (!handler) {
          result = { ok: false, error: `当前页面不支持工具 ${call.name}` }
        } else {
          try {
            result = await handler(parseArgs(call.arguments))
            if (result === undefined) result = { ok: true }
          } catch (e) {
            result = { ok: false, error: e?.message || String(e) }
          }
        }
        const response = await aiApi.toolResult({
          conversationId: this.conversationId,
          toolCallId: call.id,
          name: call.name,
          result
        })
        await this.loadMessages()
        if (response?.toolCalls?.length) {
          await this.executeToolCalls(response.toolCalls)
        }
      }
    },
    async send({ action = '', message = '', targetId = '', pageContext = null } = {}) {
      if (this.sending || !this.scope.id) return
      this.open = true
      this.sending = true
      this.error = ''
      this.lastAction = action || ''
      try {
        const response = await aiApi.chat({
          conversationId: this.conversationId || null,
          scopeType: this.scope.type,
          scopeId: this.scope.id,
          action: action || null,
          targetId: targetId || null,
          message: message || null,
          pageContext: pageContext || null
        })
        if (!response?.conversationId) {
          this.error = 'AI 返回内容为空或对话创建失败'
          return
        }
        this.conversationId = response.conversationId || this.conversationId
        await this.loadMessages()
        await this.loadConversations()
        if (response.toolCalls?.length) {
          await this.executeToolCalls(response.toolCalls)
          await this.loadConversations()
        }
      } catch (e) {
        this.error = e?.message || 'AI 调用失败，请检查供应商配置'
      } finally {
        this.sending = false
      }
    }
  }
})
