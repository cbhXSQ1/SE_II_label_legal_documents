import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  chatSeenStorageKey,
  isGroupUnread,
  loadChatSeen,
  saveChatSeen,
  unreadGroupIds
} from '@/utils/chatUnread'

const memoryStorage = () => {
  const store = new Map()
  return {
    getItem: (key) => (store.has(key) ? store.get(key) : null),
    setItem: (key, value) => { store.set(key, String(value)) },
    removeItem: (key) => { store.delete(key) }
  }
}

const groups = [
  { taskId: 't1', latestMessageId: 'm1', latestSenderId: 'u2' },
  { taskId: 't2', latestMessageId: 'm2', latestSenderId: 'u1' },
  { taskId: 't3', latestMessageId: null, latestSenderId: null }
]

beforeEach(() => {
  vi.stubGlobal('localStorage', memoryStorage())
})

describe('任务讨论群未读判断', () => {
  it('他人发送且与已读消息 ID 不同才算未读，自己的消息不算未读', () => {
    expect(isGroupUnread(groups[0], {}, 'u1')).toBe(true)
    expect(isGroupUnread(groups[0], { t1: 'm1' }, 'u1')).toBe(false)
    expect(isGroupUnread(groups[1], {}, 'u1')).toBe(false)
    expect(isGroupUnread(groups[2], {}, 'u1')).toBe(false)
    expect(isGroupUnread(null, {}, 'u1')).toBe(false)
  })

  it('unreadGroupIds 只返回有未读消息的任务群', () => {
    expect(unreadGroupIds(groups, {}, 'u1')).toEqual(['t1'])
    expect(unreadGroupIds(groups, { t1: 'm1' }, 'u1')).toEqual([])
  })

  it('已读状态按账号 + 身份隔离保存与读取', () => {
    expect(chatSeenStorageKey('u1', 'ARBITER')).toContain('u1')
    saveChatSeen('u1', 'ARBITER', { t1: 'm1' })
    expect(loadChatSeen('u1', 'ARBITER')).toEqual({ t1: 'm1' })
    expect(loadChatSeen('u2', 'ARBITER')).toEqual({})
    expect(loadChatSeen('u1', 'ANNOTATOR')).toEqual({})
  })

  it('损坏的 localStorage 内容回退为空对象', () => {
    localStorage.setItem(chatSeenStorageKey('u1', 'ARBITER'), '{not-json')
    expect(loadChatSeen('u1', 'ARBITER')).toEqual({})
  })
})
