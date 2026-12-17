const STORAGE_KEY = 'seii_login_history_v1'
const MAX_RECORDS = 12

function encodeSecret(raw) {
  if (!raw) return ''
  try {
    const bytes = new TextEncoder().encode(String(raw))
    let bin = ''
    for (const b of bytes) bin += String.fromCharCode(b)
    return btoa(bin)
  } catch (e) {
    return ''
  }
}

function decodeSecret(encoded) {
  if (!encoded) return ''
  try {
    const bin = atob(String(encoded))
    const bytes = new Uint8Array(bin.length)
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i)
    return new TextDecoder().decode(bytes)
  } catch (e) {
    return ''
  }
}

function normalizeRecord(raw) {
  if (!raw || typeof raw.account !== 'string') return null
  const account = raw.account.trim()
  if (!account) return null
  const savedPwd = Boolean(raw.savedPwd && raw.secret)
  return {
    account,
    meta: typeof raw.meta === 'string' ? raw.meta.trim() : '',
    password: savedPwd ? decodeSecret(raw.secret) : '',
    savedPwd,
    lastLoginAt: Number(raw.lastLoginAt) || 0
  }
}

/**
 * 读取本地保存的登录记录列表（按最近登录倒序）。
 */
export function loadLoginHistory() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) return []
    return parsed.map(normalizeRecord).filter(Boolean)
  } catch (e) {
    return []
  }
}

function persistRaw(records) {
  try {
    const serialized = records.slice(0, MAX_RECORDS).map((item) => ({
      account: item.account,
      meta: item.meta || '',
      savedPwd: Boolean(item.savedPwd && item.password),
      secret: item.savedPwd && item.password ? encodeSecret(item.password) : '',
      lastLoginAt: item.lastLoginAt || Date.now()
    }))
    localStorage.setItem(STORAGE_KEY, JSON.stringify(serialized))
  } catch (e) {
    // 存储配额满或隐私模式禁用时静默降级
  }
}

/**
 * 登录成功后写入或更新历史记录；未勾选记住密码时会清除旧密码仅保留账号。
 */
export function saveLoginRecord({ account, meta = '', password = '', rememberPassword = false }) {
  const cleanAccount = String(account || '').trim()
  if (!cleanAccount) return loadLoginHistory()

  const list = loadLoginHistory().filter((item) => item.account !== cleanAccount)
  const nextItem = {
    account: cleanAccount,
    meta: String(meta || '').trim(),
    password: rememberPassword && password ? String(password) : '',
    savedPwd: Boolean(rememberPassword && password),
    lastLoginAt: Date.now()
  }
  const updated = [nextItem, ...list].slice(0, MAX_RECORDS)
  persistRaw(updated)
  return updated
}

/**
 * 从本地历史记录中删除指定账号。
 */
export function removeLoginRecord(account) {
  const cleanAccount = String(account || '').trim()
  const updated = loadLoginHistory().filter((item) => item.account !== cleanAccount)
  persistRaw(updated)
  return updated
}

/**
 * 清空全部本地登录历史记录。
 */
export function clearLoginHistory() {
  try {
    localStorage.removeItem(STORAGE_KEY)
  } catch (e) {
    // 忽略清理异常
  }
  return []
}
