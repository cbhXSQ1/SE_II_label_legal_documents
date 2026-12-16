// 任务讨论群未读状态：以“最后已读消息 ID”判断是否存在其他成员的新消息。
// 状态保存在 localStorage，按账号 + 身份隔离；不依赖后端额外建表。

export function chatSeenStorageKey(accountId, identity) {
  return `seii.chatSeen.${String(accountId || 'anon')}.${String(identity || 'anon')}`
}

export function loadChatSeen(accountId, identity) {
  try {
    const raw = localStorage.getItem(chatSeenStorageKey(accountId, identity))
    const parsed = raw ? JSON.parse(raw) : {}
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {}
  } catch (e) {
    return {}
  }
}

export function saveChatSeen(accountId, identity, seen) {
  try {
    localStorage.setItem(chatSeenStorageKey(accountId, identity), JSON.stringify(seen || {}))
  } catch (e) {
    // localStorage 不可用时仅本次会话内生效
  }
}

export function isGroupUnread(group, seenMap, currentAccountId) {
  if (!group || !group.latestMessageId) return false
  if (String(group.latestSenderId || '') === String(currentAccountId || '')) return false
  const lastSeen = String(seenMap?.[group.taskId] || '')
  return lastSeen !== String(group.latestMessageId)
}

export function unreadGroupIds(groups, seenMap, currentAccountId) {
  const ids = []
  for (const group of Array.isArray(groups) ? groups : []) {
    if (group && group.taskId && isGroupUnread(group, seenMap, currentAccountId)) {
      ids.push(String(group.taskId))
    }
  }
  return ids
}
