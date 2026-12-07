import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getCredential, clearSession } from '@/utils/session'
import { createMockAdapter } from '@/mock/adapter'
import { getDb } from '@/mock/db'

const USE_MOCK = import.meta.env.VITE_USE_MOCK !== 'false'

const instance = axios.create({
  baseURL: '/app',
  timeout: 10000
})

// 内置 Mock：用一个自定义 adapter 拦截请求，返回统一 AppResult
if (USE_MOCK) {
  instance.defaults.adapter = createMockAdapter(getDb())
}

let lastAuthExpiredAt = 0
function handleAuthExpired(message) {
  clearSession()
  const now = Date.now()
  if (now - lastAuthExpiredAt > 3000) {
    lastAuthExpiredAt = now
    ElMessage.error(message || '登录已失效，请重新登录')
  }
  if (!location.pathname.startsWith('/login')) {
    // 保留当前页面路径，登录后可回到原页面
    const current = location.pathname + location.search + location.hash
    location.replace('/login?redirect=' + encodeURIComponent(current))
  }
}

// 把 Axios/网络层错误统一转成中文，避免把 "Network Error" 之类英文透出给用户
function chineseErrorMessage(err) {
  const data = err?.response?.data
  const raw = (data && typeof data === 'object' ? data.message : data)
    || (typeof err?.message === 'string' ? err.message : '')
    || ''
  // 业务错误通常已是中文，可直接展示；其余一律使用中文兜底文案
  if (typeof raw === 'string' && /[\u4e00-\u9fa5]/.test(raw)) {
    return raw
  }
  if (!err?.response) {
    if (err?.code === 'ECONNABORTED' || /timeout/i.test(String(err?.message || ''))) {
      return '请求超时，请重试'
    }
    return '网络连接失败，请重试'
  }
  return '请求失败，请重试'
}

// 请求拦截：带上登录凭证
instance.interceptors.request.use((config) => {
  const cred = getCredential()
  if (cred) {
    config.headers = config.headers || {}
    config.headers.Authorization = cred
  }
  return config
})

// 响应拦截：解包统一 AppResult { success, message, data, allowedActions }
instance.interceptors.response.use(
  (res) => {
    const r = res.data
    if (r && typeof r.success === 'boolean') {
      if (!r.success) {
        if (String(r.message || '').includes('登录已失效')) {
          handleAuthExpired(r.message)
          return Promise.reject(new Error(r.message))
        }
        // 轮询类请求可传 silent: true，失败时不打扰用户，由页面自行展示空状态
        if (!res.config?.silent) ElMessage.error(r.message || '操作失败')
        return Promise.reject(new Error(r.message || '操作失败'))
      }
      // 保留后端 allowedActions 供页面判断按钮可用性；设为不可枚举，
      // 避免参与 JSON 序列化或混入业务数据。
      if (r.data && typeof r.data === 'object' && Array.isArray(r.allowedActions) && r.allowedActions.length) {
        Object.defineProperty(r.data, 'allowedActions', {
          value: r.allowedActions,
          enumerable: false,
          configurable: true,
          writable: true
        })
      }
      return r.data
    }
    return res.data
  },
  (err) => {
    const msg = chineseErrorMessage(err)
    if (err?.response?.status === 401 || String(err?.response?.data?.message || err?.message || '').includes('登录已失效')) {
      handleAuthExpired(msg)
      return Promise.reject(err)
    }
    if (!err?.config?.silent) ElMessage.error(msg)
    return Promise.reject(err)
  }
)

export default instance
