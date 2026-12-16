import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const mocks = vi.hoisted(() => ({
  conversations: vi.fn(),
  conversation: vi.fn(),
  chat: vi.fn(),
  toolResult: vi.fn(),
  login: vi.fn(),
  logout: vi.fn(),
  select: vi.fn()
}))

vi.mock('@/api', () => ({
  aiApi: {
    conversations: mocks.conversations,
    conversation: mocks.conversation,
    chat: mocks.chat,
    toolResult: mocks.toolResult,
    saveWorkspace: vi.fn(),
    workspace: vi.fn(),
    providers: vi.fn(),
    saveProvider: vi.fn(),
    deleteProvider: vi.fn(),
    testProvider: vi.fn(),
    savePreference: vi.fn(),
    exportConversation: vi.fn(),
    exercisePolicy: vi.fn()
  },
  authApi: {
    login: mocks.login,
    select: mocks.select,
    logout: mocks.logout,
    options: vi.fn(),
    apply: vi.fn(),
    applicationStatus: vi.fn(),
    units: vi.fn()
  },
  collabApi: {
    chatMessages: vi.fn(),
    sendChatMessage: vi.fn(),
    chatGroups: vi.fn(),
    chatAttachment: vi.fn()
  }
}))

import { useAiStore, AI_TOOL_LIMITS, SITE_SCOPE } from '@/store/ai'
import { useAuthStore } from '@/store/auth'
import { useChatStore } from '@/store/chat'

function deferred() {
  let resolve
  let reject
  const promise = new Promise((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function setAuth(overrides = {}) {
  const auth = useAuthStore()
  auth.$patch({
    credential: 'cred-1',
    accountId: 'u1',
    name: '用户一',
    unit: '单位',
    system: 'ANNOTATION',
    systemName: '普通标注系统',
    identity: 'ANNOTATOR',
    identityName: '标注员',
    ...overrides
  })
  return auth
}

beforeEach(() => {
  setActivePinia(createPinia())
  sessionStorage.clear()
  vi.resetAllMocks()
  mocks.conversations.mockResolvedValue({ records: [] })
  mocks.conversation.mockResolvedValue({ summary: { title: '对话标题' }, messages: [] })
  mocks.toolResult.mockResolvedValue({})
  mocks.logout.mockResolvedValue({})
})

describe('AI store scope 与账号/身份隔离', () => {
  it('相同 type/id 但账号或身份变化时强制清空会话并重新加载', async () => {
    const auth = setAuth()
    const ai = useAiStore()
    await ai.setScope('TASK', 'task-1', '任务一')
    expect(ai.scope).toMatchObject({ type: 'TASK', id: 'task-1', name: '任务一' })
    expect(ai.accountId).toBe('u1')
    expect(ai.identity).toBe('ANNOTATOR')
    expect(mocks.conversations).toHaveBeenCalledTimes(1)

    ai.conversations = [{ conversationId: 'conv-old', title: '旧会话' }]
    ai.conversationId = 'conv-old'
    ai.conversationTitle = '旧会话'
    ai.messages = [{ messageId: 'm1', role: 'user', content: '旧消息' }]
    ai.lastAction = 'STRUCTURED_ANNOTATE'
    ai.open = true
    ai.inputDraft = '旧草稿'

    // 相同账号/身份/作用域：只更新名称，不清空也不重复请求
    await ai.setScope('TASK', 'task-1', '任务一（改名）')
    expect(mocks.conversations).toHaveBeenCalledTimes(1)
    expect(ai.scope.name).toBe('任务一（改名）')
    expect(ai.conversationId).toBe('conv-old')

    // 同一账号切换身份：type/id 相同也必须强制清空并刷新
    auth.$patch({ identity: 'ARBITER', identityName: '仲裁员' })
    ai.conversations = [{ conversationId: 'conv-old', title: '旧会话' }]
    ai.conversationId = 'conv-old'
    ai.messages = [{ messageId: 'm1', role: 'user', content: '旧消息' }]
    ai.lastAction = 'ARBITRATION_REASON'
    ai.inputDraft = '旧草稿'
    ai.open = true

    await ai.setScope('TASK', 'task-1', '任务一（改名）')
    expect(ai.identity).toBe('ARBITER')
    expect(ai.conversations).toEqual([])
    expect(ai.conversationId).toBe('')
    expect(ai.conversationTitle).toBe('')
    expect(ai.messages).toEqual([])
    expect(ai.lastAction).toBe('')
    expect(ai.inputDraft).toBe('')
    expect(ai.open).toBe(false)
    expect(mocks.conversations).toHaveBeenCalledTimes(2)
  })

  it('clearScope 清空全部会话/草稿/工具与上下文提供器', async () => {
    setAuth()
    const ai = useAiStore()
    await ai.setScope('TASK', 'task-2', '任务二')
    ai.open = true
    ai.drawerTab = 'chat'
    ai.inputDraft = '草稿'
    ai.conversationId = 'conv-1'
    ai.messages = [{ messageId: 'm1' }]
    ai.conversations = [{ conversationId: 'conv-1' }]
    ai.pending = { messageId: 'p1', content: '等待' }
    ai.sending = true
    ai.registerToolHandler('fill_decision_draft', () => ({ ok: true }))
    ai.registerPageContextProvider('decide', () => ({ taskId: 'task-2' }))

    ai.clearScope()
    expect(ai.scope).toEqual({ ...SITE_SCOPE })
    expect(ai.accountId).toBe('')
    expect(ai.identity).toBe('')
    expect(ai.open).toBe(false)
    expect(ai.drawerTab).toBe('ai')
    expect(ai.inputDraft).toBe('')
    expect(ai.conversationId).toBe('')
    expect(ai.messages).toEqual([])
    expect(ai.conversations).toEqual([])
    expect(ai.pending).toBeNull()
    expect(ai.sending).toBe(false)
    expect(ai.toolHandlers).toEqual({})
    expect(ai.pageContextProviders).toEqual({})
  })

  it('model 对话列表加载失败给出可读错误，重试后恢复', async () => {
    setAuth()
    const ai = useAiStore()
    mocks.conversations.mockRejectedValueOnce(new Error('网络连接失败，请重试'))
    await ai.setScope('TASK', 'task-3', '任务三')
    expect(ai.conversationsError).toBe('网络连接失败，请重试')
    expect(ai.conversations).toEqual([])
    expect(ai.conversationsLoaded).toBe(true)

    mocks.conversations.mockResolvedValueOnce({
      records: [{ conversationId: 'conv-restored', title: '恢复的对话' }]
    })
    const ok = await ai.loadConversations()
    expect(ok).toBe(true)
    expect(ai.conversationsError).toBe('')
    expect(ai.conversations).toEqual([{ conversationId: 'conv-restored', title: '恢复的对话' }])
  })
})

describe('AI store 发送、上下文合并与过期请求丢弃', () => {
  it('发送前插入 pending 指令气泡，合并页面 provider 与显式 pageContext，成功后替换为真实消息', async () => {
    setAuth()
    const ai = useAiStore()
    await ai.setScope('TASK', 'task-4', '任务四')
    mocks.conversations.mockClear()
    const d = deferred()
    mocks.chat.mockReturnValueOnce(d.promise)
    mocks.conversation.mockResolvedValueOnce({
      summary: { title: '新对话标题' },
      messages: [
        { messageId: 'm-user', role: 'user', content: '请总结当前标注' },
        { messageId: 'm-ai', role: 'assistant', content: '回答内容' }
      ]
    })
    ai.registerPageContextProvider('annotate', () => ({
      page: 'annotate',
      documentId: 'doc-provider',
      filledElementCount: 3,
      currentRound: 'STRUCTURED'
    }))

    const sendPromise = ai.send({
      message: '请总结当前标注',
      pageContext: { documentId: 'doc-explicit', explicit: 'yes' }
    })
    expect(ai.sending).toBe(true)
    expect(ai.pending).toMatchObject({
      role: 'user',
      content: '请总结当前标注',
      local: true
    })
    expect(mocks.chat).toHaveBeenCalledTimes(1)
    const payload = mocks.chat.mock.calls[0][0]
    expect(payload.scopeType).toBe('TASK')
    expect(payload.scopeId).toBe('task-4')
    expect(payload.pageContext).toEqual({
      page: 'annotate',
      documentId: 'doc-explicit',
      filledElementCount: 3,
      currentRound: 'STRUCTURED',
      explicit: 'yes'
    })

    d.resolve({ conversationId: 'conv-new', title: '新对话标题', toolCalls: [] })
    const ok = await sendPromise
    expect(ok).toBe(true)
    expect(ai.sending).toBe(false)
    expect(ai.pending).toBeNull()
    expect(ai.conversationId).toBe('conv-new')
    expect(ai.conversationTitle).toBe('新对话标题')
    expect(ai.messages).toHaveLength(2)
  })

  it('动作发送的 pending 气泡使用中文指令摘要而不是内部编码', async () => {
    setAuth()
    const ai = useAiStore()
    await ai.setScope('TASK', 'task-5', '任务五')
    const d = deferred()
    mocks.chat.mockReturnValueOnce(d.promise)
    const sendPromise = ai.send({ action: 'ELEMENT_ANNOTATE' })
    expect(ai.lastAction).toBe('ELEMENT_ANNOTATE')
    expect(ai.lastActionLabel).toBe('要素 AI 标注')
    expect(ai.pending).toMatchObject({
      local: true,
      actionLabel: '要素 AI 标注',
      content: '正在根据当前原文与统一切分生成要素标注…'
    })
    expect(ai.pending.content).not.toContain('ELEMENT_ANNOTATE')
    d.resolve({ conversationId: 'conv-element' })
    await sendPromise
  })

  it('离开页面/作用域变化后旧响应被丢弃，不写 conversationId 也不执行工具', async () => {
    setAuth()
    const ai = useAiStore()
    await ai.setScope('TASK', 'task-6', '任务六')
    const d = deferred()
    mocks.chat.mockReturnValueOnce(d.promise)
    const handler = vi.fn(() => ({ ok: true }))
    ai.registerToolHandler('fill_decision_draft', handler)

    const sendPromise = ai.send({ action: 'ARBITRATION_REASON' })
    expect(ai.pending).toBeTruthy()
    await ai.resetToSite()
    expect(ai.scope.type).toBe('SITE')
    expect(ai.sending).toBe(false)
    expect(ai.pending).toBeNull()

    d.resolve({
      conversationId: 'conv-stale',
      title: '过期会话',
      toolCalls: [{ id: 'tc-1', name: 'fill_decision_draft', arguments: '{"reason":"旧"}' }]
    })
    const ok = await sendPromise
    expect(ok).toBe(false)
    expect(ai.conversationId).toBe('')
    expect(ai.messages).toEqual([])
    expect(ai.lastAction).toBe('')
    expect(handler).not.toHaveBeenCalled()
    expect(mocks.toolResult).not.toHaveBeenCalled()
  })

  it('工具 handler 已移除时不调用 toolResult；工具递归轮次有上限', async () => {
    setAuth()
    const ai = useAiStore()
    await ai.setScope('TASK', 'task-7', '任务七')
    mocks.chat.mockResolvedValueOnce({
      conversationId: 'conv-missing',
      toolCalls: [{ id: 'tc-1', name: 'set_ai_element_column', arguments: '{}' }]
    })
    await ai.send({ action: 'ELEMENT_ANNOTATE' })
    expect(mocks.toolResult).not.toHaveBeenCalled()

    // 存在 handler 但模型持续返回 toolCalls，应在轮次上限内停止
    const handler = vi.fn(() => ({ ok: true }))
    ai.registerToolHandler('fill_decision_draft', handler)
    let nextId = 0
    mocks.toolResult.mockImplementation(async () => {
      nextId += 1
      return { toolCalls: [{ id: `tc-${nextId}`, name: 'fill_decision_draft', arguments: '{}' }] }
    })
    mocks.chat.mockResolvedValueOnce({
      conversationId: 'conv-loop',
      toolCalls: [{ id: 'tc-root', name: 'fill_decision_draft', arguments: '{}' }]
    })
    await ai.send({ action: 'ARBITRATION_REASON' })
    expect(mocks.toolResult.mock.calls.length).toBeLessThanOrEqual(AI_TOOL_LIMITS.maxRounds)
    expect(mocks.toolResult.mock.calls.length).toBeGreaterThan(0)
    expect(handler.mock.calls.length).toBeLessThanOrEqual(AI_TOOL_LIMITS.maxRounds)
    expect(ai.error).toContain('上限')
  })

  it('取消发送清空 pending 并忽略后续旧响应', async () => {
    setAuth()
    const ai = useAiStore()
    await ai.setScope('TASK', 'task-8', '任务八')
    const d = deferred()
    mocks.chat.mockReturnValueOnce(d.promise)
    const sendPromise = ai.send({ message: '测试取消' })
    ai.cancelSend()
    expect(ai.sending).toBe(false)
    expect(ai.pending).toBeNull()
    expect(ai.notice).toBe('已取消本次 AI 请求')
    d.resolve({ conversationId: 'conv-cancelled' })
    await sendPromise
    expect(ai.conversationId).toBe('')
    expect(ai.notice).toBe('已取消本次 AI 请求')
  })
})

describe('认证状态变化同步清空 AI/chat store', () => {
  it('logout 清空 AI 会话、草稿与任务讨论残留', async () => {
    setAuth()
    const auth = useAuthStore()
    const ai = useAiStore()
    const chat = useChatStore()
    await ai.setScope('TASK', 'task-9', '任务九')
    ai.open = true
    ai.inputDraft = '残留草稿'
    ai.conversationId = 'conv-stale'
    ai.messages = [{ messageId: 'm1' }]
    ai.conversations = [{ conversationId: 'conv-stale' }]
    ai.lastAction = 'STRUCTURED_ANNOTATE'
    chat.taskId = 'task-9'
    chat.messages = [{ messageId: 'chat-1' }]
    chat.pendingQuote = { taskId: 'task-9', text: '引用' }

    await auth.logout()
    expect(ai.scope.type).toBe('SITE')
    expect(ai.accountId).toBe('')
    expect(ai.identity).toBe('')
    expect(ai.open).toBe(false)
    expect(ai.inputDraft).toBe('')
    expect(ai.conversationId).toBe('')
    expect(ai.messages).toEqual([])
    expect(ai.conversations).toEqual([])
    expect(ai.lastAction).toBe('')
    expect(chat.taskId).toBe('')
    expect(chat.messages).toEqual([])
    expect(chat.pendingQuote).toBeNull()
  })

  it('select 切换身份时清空此前账号/身份的 AI 与讨论状态', async () => {
    setAuth()
    const auth = useAuthStore()
    const ai = useAiStore()
    const chat = useChatStore()
    await ai.setScope('TASK', 'task-10', '任务十')
    ai.conversationId = 'conv-u1'
    ai.messages = [{ messageId: 'm1' }]
    ai.open = true
    ai.inputDraft = '旧草稿'
    chat.taskId = 'task-10'
    chat.messages = [{ messageId: 'chat-1' }]

    mocks.select.mockResolvedValueOnce({
      credential: 'cred-2',
      accountId: 'u2',
      name: '用户二',
      unit: '单位',
      system: 'ANNOTATION',
      systemName: '普通标注系统',
      identity: 'ARBITER',
      identityName: '仲裁员'
    })
    await auth.select('ANNOTATION', 'ARBITER')
    expect(auth.accountId).toBe('u2')
    expect(ai.scope.type).toBe('SITE')
    expect(ai.conversationId).toBe('')
    expect(ai.messages).toEqual([])
    expect(ai.open).toBe(false)
    expect(ai.inputDraft).toBe('')
    expect(chat.taskId).toBe('')
    expect(chat.messages).toEqual([])
  })
})
