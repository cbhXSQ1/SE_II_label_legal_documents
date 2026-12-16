import { defineStore } from 'pinia'
import { authApi } from '@/api'
import { getSession, saveSession, clearSession } from '@/utils/session'

// 同一浏览器内其他标签页监听登录广播：同一账号在新页面登录后，旧页面立即退出。
const SESSION_CHANNEL = 'seii.session.single'
function announceLogin(session) {
  if (typeof BroadcastChannel === 'undefined') return
  try {
    const channel = new BroadcastChannel(SESSION_CHANNEL)
    channel.postMessage({
      type: 'login',
      accountId: session?.accountId || '',
      credential: session?.credential || ''
    })
    channel.close()
  } catch (e) {
    // 浏览器不支持或禁用 BroadcastChannel 时依赖服务端会话失效与聚焦校验
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => {
    const s = getSession() || {}
    return {
      credential: s.credential || null,
      accountId: s.accountId || null,
      name: s.name || '',
      unit: s.unit || '',
      system: s.system || null,
      identity: s.identity || null,
      systemName: s.systemName || '',
      identityName: s.identityName || ''
    }
  },
  getters: {
    loggedIn: (s) => !!s.credential
  },
  actions: {
    applySession(s) {
      this.credential = s.credential
      this.accountId = s.accountId
      this.name = s.name
      this.unit = s.unit
      this.system = s.system
      this.identity = s.identity
      this.systemName = s.systemName
      this.identityName = s.identityName
      saveSession(s)
    },
    async login(account, password) {
      const data = await authApi.login(account, password)
      this.applySession(data)
      announceLogin(data)
      return data
    },
    logoutLocal() {
      clearSession()
      this.$reset()
    },
    async select(system, identity) {
      const data = await authApi.select(system, identity)
      this.applySession(data)
      return data
    },
    async logout() {
      try { await authApi.logout() } catch (e) { /* 忽略 */ }
      clearSession()
      this.$reset()
    },
    updateLocalProfile(name, unit) {
      this.name = name
      this.unit = unit
      saveSession({ ...(getSession() || {}), name, unit })
    }
  }
})
