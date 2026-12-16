import { defineStore } from 'pinia'
import { aiApi } from '@/api'
import { useAuthStore } from '@/store/auth'

export const SITE_SCOPE = Object.freeze({
  type: 'SITE',
  id: 'site',
  name: '网站介绍与法律咨询'
})

let conversationsRequestSeq = 0
let messagesRequestSeq = 0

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
    scope: { ...SITE_SCOPE },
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
    },
    isTaskScope(state) {
      return state.scope.type === 'TASK' && !!state.scope.id
    },
    isSiteScope(state) {
      return state.scope.type === 'SITE'
    }
  },
  actions: {
    async setScope(type, id, name = '') {
      const normalizedType = String(type || '').trim().toUpperCase()
      const normalizedId = String(id || '').trim()
      const next = normalizedId
        ? { type: normalizedType, id: normalizedId, name: name || '' }
        : { ...SITE_SCOPE }
      if (this.scope.type === next.type && this.scope.id === next.id) {
        if (name && next.type !== 'SITE') this.scope.name = name
        return
      }
      this.scope = next
      this.conversationId = ''
      this.messages = []
      this.conversations = []
      this.lastAction = ''
      this.error = ''
      if (next.id) await this.loadConversations()
    },
    // 离开任务/练习工作页时回到“网站介绍与法律咨询”上下文，不保留上一个任务的对话与语境。
    async resetToSite() {
      if (this.scope.type === SITE_SCOPE.type && this.scope.id === SITE_SCOPE.id) {
        return
      }
      this.scope = { ...SITE_SCOPE }
      this.conversationId = ''
      this.messages = []
      this.conversations = []
      this.lastAction = ''
      this.error = ''
      await this.loadConversations()
    },
    // AppLayout 挂载时调用：新登录/切换身份后重置会话状态，默认使用网站介绍上下文。
    resetForLayout() {
      conversationsRequestSeq += 1
      messagesRequestSeq += 1
      this.open = false
      this.drawerTab = 'ai'
      this.inputDraft = ''
      this.scope = { ...SITE_SCOPE }
      this.conversations = []
      this.conversationId = ''
      this.messages = []
      this.loading = false
      this.sending = false
      this.error = ''
      this.lastAction = ''
      this.loadConversations()
    },
    clearScope() {
      this.scope = { ...SITE_SCOPE }
      this.conversationId = ''
      this.messages = []
      this.conversations = []
      this.open = false
      this.drawerTab = 'ai'
      this.inputDraft = ''
    },
    openDrawer(tab = 'ai') {
      this.open = true
      if (tab === 'ai' || tab === 'chat') this.drawerTab = tab
      if (this.scope.id && !this.conversations.length) {
        this.loadConversations()
      }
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
      const requestScope = { type: this.scope.type, id: this.scope.id }
      const seq = ++conversationsRequestSeq
      const auth = useAuthStore()
      try {
        const data = await aiApi.conversations({
          identity: auth.identity || '',
          scopeType: requestScope.type,
          scopeId: requestScope.id,
          page: 1,
          size: 50
        }, { silent: true })
        if (seq !== conversationsRequestSeq) return
        if (this.scope.type !== requestScope.type || this.scope.id !== requestScope.id) return
        this.conversations = data?.records || []
      } catch (e) {
        if (seq !== conversationsRequestSeq) return
        if (this.scope.type !== requestScope.type || this.scope.id !== requestScope.id) return
        this.conversations = []
      }
    },
    async loadMessages() {
      if (!this.conversationId) {
        this.messages = []
        return
      }
      const conversationId = this.conversationId
      const seq = ++messagesRequestSeq
      try {
        const data = await aiApi.conversation(conversationId)
        if (seq !== messagesRequestSeq || this.conversationId !== conversationId) return
        this.messages = data?.messages || []
      } catch (e) {
        if (seq !== messagesRequestSeq || this.conversationId !== conversationId) return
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
      const requestScope = { type: this.scope.type, id: this.scope.id }
      try {
        const response = await aiApi.chat({
          conversationId: this.conversationId || null,
          scopeType: requestScope.type,
          scopeId: requestScope.id,
          action: action || null,
          targetId: targetId || null,
          message: message || null,
          pageContext: pageContext || null
        })
        if (!response?.conversationId) {
          this.error = 'AI 返回内容为空或对话创建失败'
          return
        }
        // 请求期间如果已切换任务/回到网站上下文，不要把这轮响应写进新上下文
        if (this.scope.type !== requestScope.type || this.scope.id !== requestScope.id) {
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
