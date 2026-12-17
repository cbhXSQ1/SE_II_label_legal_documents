import { matchRoute } from './handlers'
import { saveDbState } from './db'

// 把 axios 的 config.data 转成 mock handler 可读的对象。
// - JSON 字符串：解析
// - FormData：转成普通对象（文件字段保留文件名），不能 JSON.parse
// - 普通对象：原样返回
function parseBody(data) {
  if (data == null || data === '') return {}
  if (typeof data === 'string') {
    try {
      return JSON.parse(data)
    } catch (e) {
      return {}
    }
  }
  if (typeof FormData !== 'undefined' && data instanceof FormData) {
    const body = {}
    data.forEach((value, key) => {
      // File/Blob 需要保留原始内容，Mock 层才能解析上传的 XLSX / ZIP；
      // 其余对象（例如 { name } 形式）仍降级为文件名，保持旧契约。
      if (typeof Blob !== 'undefined' && value instanceof Blob) {
        body[key] = value
      } else {
        body[key] = value && typeof value === 'object' && 'name' in value ? value.name : value
      }
    })
    return body
  }
  if (typeof data === 'object') return data
  return {}
}

// 自定义 axios adapter：拦截请求、路由到 mock handler、返回统一 AppResult
export function createMockAdapter(db) {
  return function adapter(config) {
    return new Promise((resolve, reject) => {
      // 模拟网络延迟
      setTimeout(async () => {
        try {
          const method = (config.method || 'get').toLowerCase()
          const url = (config.url || '').split('?')[0]
          const body = parseBody(config.data)
          const params = config.params || {}
          const ctx = {
            method,
            url,
            body,
            params,
            // 兼容 handler 里使用 ctx.query 读取查询参数
            query: params,
            headers: config.headers || {},
            db
          }
          const handler = matchRoute(method, url)
          let result
          if (!handler) {
            result = { success: false, message: `接口不存在：${method.toUpperCase()} ${url}`, data: null, allowedActions: [] }
          } else {
            result = await handler(ctx)
          }
          // 每次请求后持久化 mock 数据，刷新页面后新建/修改的数据不丢失
          saveDbState(db)
          // 文件下载等接口需要返回原始内容（Blob/文本），不能包装成 AppResult 后被拦截器解包。
          if (result && result.__mockRaw) {
            resolve({
              data: result.body,
              status: result.status || 200,
              statusText: 'OK',
              headers: result.headers || {},
              config
            })
            return
          }
          resolve({ data: result, status: 200, statusText: 'OK', headers: {}, config })
        } catch (e) {
          reject(e)
        }
      }, 180)
    })
  }
}
