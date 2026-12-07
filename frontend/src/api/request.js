import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getCredential } from '@/utils/session'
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
    const silent = !!(res.config && res.config.silentError)
    if (r && typeof r.success === 'boolean') {
      if (!r.success) {
        if (!silent) ElMessage.error(r.message || '操作失败')
        return Promise.reject(new Error(r.message || '操作失败'))
      }
      // 保留后端 allowedActions（包括空数组）供页面判断按钮可用性；
      // 设为不可枚举，避免参与 JSON 序列化或混入业务数据。
      if (r.data && typeof r.data === 'object' && Array.isArray(r.allowedActions)) {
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
    const msg = err?.response?.data?.message || err?.message || '网络连接失败，请重试'
    if (!err?.config?.silentError) ElMessage.error(msg)
    return Promise.reject(err)
  }
)

export default instance
