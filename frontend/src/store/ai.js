import { defineStore } from 'pinia'
import { aiApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import {
  actionLabel,
  actionPendingText,
  compactContext,
  conversationDisplayTitle,
  readableErrorMessage
} from '@/utils/ai'

export const SITE_SCOPE = Object.freeze({
  type: 'SITE',
  id: 'site',
  name: '网站介绍与法律咨询'
})

export const AI_TOOL_LIMITS = Object.freeze({
  maxRounds: 4,
  maxCalls: 10
})

let conversationsRequestSeq = 0
let messagesRequestSeq = 0
let sendSeq = 0

function parseArgs(value) {
  if (value == null) return {}
  if (typeof value === 'object') return value
  try { return JSON.parse(value) } catch (e) { return {} }
}

function contextMatches(store, ctx) {
  if (!store || !ctx) return false
  const auth = useAuthStore()
  if (store.accountId !== ctx.accountId || store.identity !== ctx.identity) return false
  if (String(auth.accountId || '') !== ctx.accountId || String(auth.identity || '') !== ctx.identity) return false
  if (store.scope.type !== ctx.scopeType || store.scope.id !== ctx.scopeId) return false
  if (ctx.conversationId && store.conversationId !== ctx.conversationId) return false
  return true
}

function requestActive(store, ctx, requestId) {
  return !!requestId && store.activeRequestId === requestId && contextMatches(store, ctx)
}

export const useAiStore = defineStore('ai', {
  state: () => ({
    open: false,
    drawerTab: 'ai',
    inputDraft: '',
    scope: { ...SITE_SCOPE },
    accountId: '',
    identity: '',
    conversations: [],
    conversationsLoading: false,
    conversationsLoaded: false,
    conversationsError: '',
    conversationId: '',
    conversationTitle: '',
    messages: [],
    loading: false,
    sending: false,
    error: '',
    notice: '',
    lastAction: '',
    pending: null,
    unread: false,
    activeRequestId: 0,
    toolHandlers: {},
    pageContextProviders: {}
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
    },
    lastActionLabel(state) {
      return actionLabel(state.lastAction)
    }
  },
  actions: {
    async setScope(type, id, name = '') {
      const normalizedType = String(type || '').trim().toUpperCase()
      const normalizedId = String(id || '').trim()
      const next = normalizedId
        ? { type: normalizedType, id: normalizedId, name: name || '' }
        : { ...SITE_SCOPE }
      const auth = useAuthStore()
      const nextAccountId = String(auth.accountId || '')
      const nextIdentity = String(auth.identity || '')
      const sameScope = this.scope.type === next.type && this.scope.id === next.id
      const sameOwner = this.accountId === nextAccountId && this.identity === nextIdentity
      if (sameScope && sameOwner) {
        if (next.type !== 'SITE' && name) this.scope.name = name
        return
      }
      // 作用域或账号/身份变化都必须强制清空旧会话状态，禁止沿用上一个上下文的 conversationId/消息
      sendSeq += 1
      conversationsRequestSeq += 1
      messagesRequestSeq += 1
      this.activeRequestId = 0
      this.scope = next
      this.accountId = nextAccountId
      this.identity = nextIdentity
      this.conversations = []
      this.conversationsLoading = false
      this.conversationsLoaded = false
      this.conversationsError = ''
      this.conversationId = ''
      this.conversationTitle = ''
      this.messages = []
      this.loading = false
      this.sending = false
      this.error = ''
      this.notice = ''
      this.lastAction = ''
      this.pending = null
      this.unread = false
      this.inputDraft = ''
      if (!sameOwner) {
        this.open = false
        this.drawerTab = 'ai'
        this.toolHandlers = {}
        this.pageContextProviders = {}
      }
      if (next.id && nextAccountId) await this.loadConversations()
    },
    // 离开任务/练习工作页时回到“网站介绍与法律咨询”上下文，不保留上一个任务的对话与语境。
    async resetToSite() {
      const auth = useAuthStore()
      const nextAccountId = String(auth.accountId || '')
      const nextIdentity = String(auth.identity || '')
      const same = this.scope.type === SITE_SCOPE.type && this.scope.id === SITE_SCOPE.id
        && this.accountId === nextAccountId && this.identity === nextIdentity
      if (same) return
      sendSeq += 1
      conversationsRequestSeq += 1
      messagesRequestSeq += 1
      this.activeRequestId = 0
      this.scope = { ...SITE_SCOPE }
      this.accountId = nextAccountId
      this.identity = nextIdentity
      this.conversations = []
      this.conversationsLoading = false
      this.conversationsLoaded = false
      this.conversationsError = ''
      this.conversationId = ''
      this.conversationTitle = ''
      this.messages = []
      this.loading = false
      this.sending = false
      this.error = ''
      this.notice = ''
      this.lastAction = ''
      this.pending = null
      this.unread = false
      this.inputDraft = ''
      if (nextAccountId) await this.loadConversations()
    },
    // AppLayout 挂载时调用：新登录/切换身份后重置会话状态，默认使用网站介绍上下文。
    async resetForLayout() {
      sendSeq += 1
      conversationsRequestSeq += 1
      messagesRequestSeq += 1
      const auth = useAuthStore()
      this.open = false
      this.drawerTab = 'ai'
      this.inputDraft = ''
      this.scope = { ...SITE_SCOPE }
      this.accountId = String(auth.accountId || '')
      this.identity = String(auth.identity || '')
      this.conversations = []
      this.conversationsLoading = false
      this.conversationsLoaded = false
      this.conversationsError = ''
      this.conversationId = ''
      this.conversationTitle = ''
      this.messages = []
      this.loading = false
      this.sending = false
      this.error = ''
      this.notice = ''
      this.lastAction = ''
      this.pending = null
      this.unread = false
      this.activeRequestId = 0
      this.toolHandlers = {}
      this.pageContextProviders = {}
      if (this.accountId) await this.loadConversations()
    },
    // 登出/切换账号/切换身份时彻底清空，并让所有进行中的异步请求失效
    clearScope() {
      sendSeq += 1
      conversationsRequestSeq += 1
      messagesRequestSeq += 1
      this.scope = { ...SITE_SCOPE }
      this.accountId = ''
      this.identity = ''
      this.conversations = []
      this.conversationsLoading = false
      this.conversationsLoaded = false
      this.conversationsError = ''
      this.conversationId = ''
      this.conversationTitle = ''
      this.messages = []
      this.loading = false
      this.sending = false
      this.error = ''
      this.notice = ''
      this.lastAction = ''
      this.pending = null
      this.unread = false
      this.activeRequestId = 0
      this.open = false
      this.drawerTab = 'ai'
      this.inputDraft = ''
      this.toolHandlers = {}
      this.pageContextProviders = {}
    },
    openDrawer(tab = 'ai') {
      this.open = true
      if (tab === 'ai' || tab === 'chat') this.drawerTab = tab
      if (this.drawerTab === 'ai') this.unread = false
      if (this.scope.id && this.accountId && !this.conversationsLoaded
          && !this.conversationsLoading && !this.conversationsError) {
        this.loadConversations()
      }
    },
    setDrawerTab(tab) {
      if (tab !== 'ai' && tab !== 'chat') return
      this.drawerTab = tab
      if (tab === 'ai' && this.open) this.unread = false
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
      if (!name || typeof handler !== 'function') return
      this.toolHandlers = { ...this.toolHandlers, [name]: handler }
    },
    removeToolHandler(name) {
      if (!name || !(name in this.toolHandlers)) return
      const next = { ...this.toolHandlers }
      delete next[name]
      this.toolHandlers = next
    },
    registerPageContextProvider(key, provider) {
      if (!key || typeof provider !== 'function') return
      this.pageContextProviders = { ...this.pageContextProviders, [key]: provider }
    },
    removePageContextProvider(key) {
      if (!key || !(key in this.pageContextProviders)) return
      const next = { ...this.pageContextProviders }
      delete next[key]
      this.pageContextProviders = next
    },
    resolvePageContext() {
      const merged = {}
      for (const provider of Object.values(this.pageContextProviders || {})) {
        if (typeof provider !== 'function') continue
        try {
          const value = provider()
          if (value && typeof value === 'object' && !Array.isArray(value)) {
            Object.assign(merged, compactContext(value))
          }
        } catch (e) {
          // 单个页面上下文提供器异常不影响正常提问
        }
      }
      return merged
    },
    async loadConversations() {
      if (!this.scope.id || !this.accountId) return false
      const auth = useAuthStore()
      if (this.accountId !== String(auth.accountId || '') || this.identity !== String(auth.identity || '')) return false
      const requestScope = { type: this.scope.type, id: this.scope.id }
      const ctx = {
        accountId: this.accountId,
        identity: this.identity,
        scopeType: requestScope.type,
        scopeId: requestScope.id
      }
      const seq = ++conversationsRequestSeq
      this.conversationsLoading = true
      this.conversationsError = ''
      try {
        const data = await aiApi.conversations({
          identity: this.identity,
          scopeType: requestScope.type,
          scopeId: requestScope.id,
          page: 1,
          size: 50
        }, { silent: true })
        if (seq !== conversationsRequestSeq || !contextMatches(this, ctx)) return false
        const records = Array.isArray(data?.records) ? data.records : []
        this.conversations = records
        this.conversationsLoaded = true
        const hit = records.find((item) => item.conversationId === this.conversationId)
        if (hit) {
          const label = conversationDisplayTitle(hit, '')
          if (label) this.conversationTitle = label
        }
        return true
      } catch (e) {
        if (seq !== conversationsRequestSeq || !contextMatches(this, ctx)) return false
        this.conversations = []
        this.conversationsLoaded = true
        this.conversationsError = readableErrorMessage(e, '对话列表加载失败，请点击重试')
        return false
      } finally {
        if (seq === conversationsRequestSeq && contextMatches(this, ctx)) {
          this.conversationsLoading = false
        }
      }
    },
    async loadMessages() {
      if (!this.conversationId) {
        this.messages = []
        return false
      }
      const conversationId = this.conversationId
      const ctx = {
        accountId: this.accountId,
        identity: this.identity,
        scopeType: this.scope.type,
        scopeId: this.scope.id
      }
      const seq = ++messagesRequestSeq
      this.loading = true
      try {
        const data = await aiApi.conversation(conversationId)
        if (seq !== messagesRequestSeq || this.conversationId !== conversationId || !contextMatches(this, ctx)) return false
        const previousLast = (this.messages || []).length
          ? this.messages[this.messages.length - 1]?.messageId : ''
        const list = Array.isArray(data?.messages) ? data.messages : []
        this.messages = list
        const latestAssistant = [...list].reverse().find((item) =>
          item?.role === 'assistant' && String(item?.content || '').trim() !== '')
        const viewingAi = this.open && this.drawerTab === 'ai'
        if (latestAssistant && !viewingAi && latestAssistant.messageId !== previousLast) {
          this.unread = true
        }
        const summaryTitle = conversationDisplayTitle(data?.summary, '')
        if (summaryTitle) this.conversationTitle = summaryTitle
        return true
      } catch (e) {
        if (seq !== messagesRequestSeq || this.conversationId !== conversationId || !contextMatches(this, ctx)) return false
        this.messages = []
        return false
      } finally {
        if (seq === messagesRequestSeq && this.conversationId === conversationId && contextMatches(this, ctx)) {
          this.loading = false
        }
      }
    },
    startNewConversation() {
      sendSeq += 1
      messagesRequestSeq += 1
      this.activeRequestId = 0
      this.conversationId = ''
      this.conversationTitle = ''
      this.messages = []
      this.lastAction = ''
      this.error = ''
      this.notice = ''
      this.pending = null
      this.unread = false
      this.sending = false
      this.loading = false
    },
    async selectConversation(id) {
      if (!id) {
        this.startNewConversation()
        return
      }
      if (id === this.conversationId) return
      sendSeq += 1
      messagesRequestSeq += 1
      this.activeRequestId = 0
      this.sending = false
      this.pending = null
      this.notice = ''
      this.error = ''
      this.lastAction = ''
      this.conversationId = id
      const hit = this.conversations.find((item) => item.conversationId === id)
      this.conversationTitle = hit ? conversationDisplayTitle(hit, '') : ''
      this.messages = []
      await this.loadMessages()
    },
    cancelSend(showNotice = true) {
      const hadPending = this.sending || !!this.pending
      sendSeq += 1
      this.activeRequestId = 0
      this.sending = false
      this.pending = null
      this.error = ''
      if (hadPending && showNotice) this.notice = '已取消本次 AI 请求'
    },
    async executeToolCalls(toolCalls, requestContext = null, requestId = null, round = 1) {
      const calls = Array.isArray(toolCalls) ? toolCalls.filter(Boolean) : []
      if (!calls.length) return true
      const ctx = requestContext || {
        accountId: this.accountId,
        identity: this.identity,
        scopeType: this.scope.type,
        scopeId: this.scope.id,
        conversationId: this.conversationId
      }
      const activeId = requestId == null ? this.activeRequestId : requestId
      if (!requestActive(this, ctx, activeId)) return false
      if (round > AI_TOOL_LIMITS.maxRounds) {
        this.error = `AI 工具调用超过 ${AI_TOOL_LIMITS.maxRounds} 轮上限，已停止继续执行`
        return false
      }
      for (const call of calls) {
        if (!requestActive(this, ctx, activeId)) return false
        ctx.toolCallCount = (ctx.toolCallCount || 0) + 1
        if (ctx.toolCallCount > AI_TOOL_LIMITS.maxCalls) {
          this.error = `AI 工具调用超过 ${AI_TOOL_LIMITS.maxCalls} 次上限，已停止继续执行`
          return false
        }
        const handler = this.toolHandlers[call?.name]
        // 页面已离开/上下文已切换或 handler 缺失时直接丢弃，不继续执行工具也不回传模型
        if (typeof handler !== 'function') return false
        let result
        try {
          result = await handler(parseArgs(call.arguments))
          if (result === undefined) result = { ok: true }
        } catch (e) {
          result = { ok: false, error: e?.message || String(e) }
        }
        if (!requestActive(this, ctx, activeId)) return false
        const response = await aiApi.toolResult({
          conversationId: this.conversationId,
          toolCallId: call.id,
          name: call.name,
          result
        })
        if (!requestActive(this, ctx, activeId)) return false
        await this.loadMessages()
        if (!requestActive(this, ctx, activeId)) return false
        if (Array.isArray(response?.toolCalls) && response.toolCalls.length) {
          const nextRound = round + 1
          if (nextRound > AI_TOOL_LIMITS.maxRounds) {
            this.error = `AI 工具调用超过 ${AI_TOOL_LIMITS.maxRounds} 轮上限，已停止继续执行`
            return false
          }
          const ok = await this.executeToolCalls(response.toolCalls, ctx, activeId, nextRound)
          if (!ok) return false
        }
      }
      return true
    },
    async send({ action = '', message = '', targetId = '', pageContext = null } = {}) {
      if (this.sending || !this.scope.id) return false
      const auth = useAuthStore()
      if (!this.accountId
          || this.accountId !== String(auth.accountId || '')
          || this.identity !== String(auth.identity || '')) {
        return false
      }
      const requestId = ++sendSeq
      this.activeRequestId = requestId
      this.open = true
      this.sending = true
      this.error = ''
      this.notice = ''
      this.lastAction = action || ''
      const requestScope = { type: this.scope.type, id: this.scope.id }
      const ctx = {
        accountId: this.accountId,
        identity: this.identity,
        scopeType: requestScope.type,
        scopeId: requestScope.id,
        conversationId: ''
      }
      const textMessage = String(message || '').trim()
      const pendingId = `local-pending-${requestId}`
      this.pending = {
        messageId: pendingId,
        role: 'user',
        content: action && !textMessage ? actionPendingText(action) : (textMessage || actionPendingText(action)),
        action: action || '',
        actionLabel: actionLabel(action),
        progress: action ? actionPendingText(action) : '正在结合当前页面上下文思考…',
        local: true
      }
      const providerContext = this.resolvePageContext()
      const explicit = pageContext && typeof pageContext === 'object' && !Array.isArray(pageContext) ? pageContext : {}
      const mergedContext = compactContext({ ...providerContext, ...explicit })
      const hasContext = Object.keys(mergedContext).length > 0
      try {
        const response = await aiApi.chat({
          conversationId: this.conversationId || null,
          scopeType: requestScope.type,
          scopeId: requestScope.id,
          action: action || null,
          targetId: targetId || null,
          message: message || null,
          pageContext: hasContext ? mergedContext : null
        })
        if (!requestActive(this, ctx, requestId)) return false
        if (!response?.conversationId) {
          this.error = 'AI 返回内容为空或对话创建失败'
          return false
        }
        const conversationId = String(response.conversationId || '').trim()
        this.conversationId = conversationId
        if (response.title) {
          const label = conversationDisplayTitle({ title: response.title, conversationId }, '')
          if (label) this.conversationTitle = label
        }
        ctx.conversationId = conversationId
        await this.loadMessages()
        if (!requestActive(this, ctx, requestId)) return false
        if (this.pending && this.pending.messageId === pendingId) this.pending = null
        await this.loadConversations()
        if (!requestActive(this, ctx, requestId)) return false
        if (Array.isArray(response.toolCalls) && response.toolCalls.length) {
          await this.executeToolCalls(response.toolCalls, ctx, requestId, 1)
          if (!requestActive(this, ctx, requestId)) return false
          await this.loadConversations()
        }
        return true
      } catch (e) {
        if (!requestActive(this, ctx, requestId)) return false
        this.error = readableErrorMessage(e, 'AI 调用失败，请检查供应商配置')
        return false
      } finally {
        if (this.activeRequestId === requestId) {
          this.sending = false
          this.pending = null
          this.activeRequestId = 0
        }
      }
    }
  }
})
