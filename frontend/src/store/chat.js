import { defineStore } from 'pinia'
import { collabApi } from '@/api'

let chatLoadSeq = 0
let chatSendSeq = 0

export const useChatStore = defineStore('chat', {
  state: () => ({
    taskId: '',
    taskName: '',
    messages: [],
    loading: false,
    sending: false,
    error: '',
    pendingQuote: null
  }),
  actions: {
    reset() {
      chatLoadSeq += 1
      chatSendSeq += 1
      this.taskId = ''
      this.taskName = ''
      this.messages = []
      this.loading = false
      this.sending = false
      this.error = ''
      this.pendingQuote = null
    },
    async load(taskId, taskName = '') {
      if (!taskId) {
        this.reset()
        return
      }
      const changed = this.taskId !== taskId
      this.taskId = taskId
      if (taskName) this.taskName = taskName
      if (changed) {
        this.messages = []
        // 保留同一任务的待发送引用：从原文“引用到讨论”后首次打开聊天页签时会触发 load。
        if (this.pendingQuote?.taskId && this.pendingQuote.taskId !== taskId) {
          this.pendingQuote = null
        }
      }
      this.loading = true
      this.error = ''
      const seq = ++chatLoadSeq
      try {
        const list = await collabApi.chatMessages({ taskId }, { silent: true })
        if (seq !== chatLoadSeq || this.taskId !== taskId) return
        this.messages = Array.isArray(list) ? list : []
      } catch (e) {
        if (seq !== chatLoadSeq || this.taskId !== taskId) return
        this.error = e?.message || '任务讨论加载失败'
      } finally {
        if (seq === chatLoadSeq && this.taskId === taskId) this.loading = false
      }
    },
    setQuote(quote) {
      const text = String(quote?.text || '').trim()
      if (!text) return
      this.pendingQuote = {
        taskId: String(quote?.taskId || this.taskId || ''),
        documentId: quote?.documentId || '',
        start: Number.isFinite(Number(quote?.start)) ? Number(quote.start) : null,
        end: Number.isFinite(Number(quote?.end)) ? Number(quote.end) : null,
        text
      }
    },
    clearQuote() {
      this.pendingQuote = null
    },
    async send(content, files = []) {
      if (!this.taskId || this.sending) return false
      const text = String(content || '').trim()
      const list = Array.from(files || []).filter(Boolean)
      if (!text && !this.pendingQuote && !list.length) {
        this.error = '请输入消息内容或添加引用/附件'
        return false
      }
      this.sending = true
      this.error = ''
      const sentTaskId = this.taskId
      const sendSeq = ++chatSendSeq
      try {
        const form = new FormData()
        form.append('taskId', sentTaskId)
        if (text) form.append('content', text)
        if (this.pendingQuote) {
          const { documentId, start, end, text: quoteText } = this.pendingQuote
          form.append('quoteJson', JSON.stringify({ documentId, start, end, text: quoteText }))
        }
        list.forEach((file) => form.append('files', file))
        await collabApi.sendChatMessage(form, { silent: false })
        if (sendSeq !== chatSendSeq || this.taskId !== sentTaskId) return false
        this.pendingQuote = null
        const latest = await collabApi.chatMessages({ taskId: sentTaskId }, { silent: true })
        if (sendSeq !== chatSendSeq || this.taskId !== sentTaskId) return false
        this.messages = Array.isArray(latest) ? latest : []
        return true
      } catch (e) {
        if (sendSeq === chatSendSeq && this.taskId === sentTaskId) {
          this.error = e?.message || '消息发送失败'
        }
        return false
      } finally {
        if (sendSeq === chatSendSeq && this.taskId === sentTaskId) this.sending = false
      }
    }
  }
})
