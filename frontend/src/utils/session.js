// 会话凭证保存在当前标签页的 sessionStorage：同一浏览器可开多个标签页分别登录不同账号，
// 新开标签页不会自动带入已登录账号。旧版本 localStorage 会话不再读取并顺手清理。
const KEY = 'seii.session'

function tabStorage() {
  return window.sessionStorage
}

function cleanupLegacy() {
  try {
    if (window.localStorage.getItem(KEY)) window.localStorage.removeItem(KEY)
  } catch (e) {
    // 隐私模式等场景忽略存储异常
  }
}

export function getSession() {
  cleanupLegacy()
  try {
    const v = tabStorage().getItem(KEY)
    return v ? JSON.parse(v) : null
  } catch (e) {
    return null
  }
}

export function saveSession(s) {
  cleanupLegacy()
  try {
    tabStorage().setItem(KEY, JSON.stringify(s))
  } catch (e) {
    // ignore quota/privacy errors
  }
}

export function clearSession() {
  try {
    tabStorage().removeItem(KEY)
  } catch (e) {
    // ignore
  }
  cleanupLegacy()
}

export function getCredential() {
  const s = getSession()
  return s ? s.credential || null : null
}
