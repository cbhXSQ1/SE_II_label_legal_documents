import { computed, ref } from 'vue'

// 统一加载态口径：
// - 首次加载失败：error 有值，页面展示“加载失败 + 重试”，不再把空列表当成“暂无数据”；
// - 已有数据后刷新失败：保留旧数据，只给页面内 warning（不弹全局错误、不覆盖成功提示）。
export const LOAD_ERROR_TEXT = '加载失败，点击重试'
export const REFRESH_ERROR_TEXT = '刷新失败，显示的是上次数据'

// 把 Axios / 业务错误转成中文提示；与请求层保持一致，但这里只用于页面内错误态。
export function describeLoadError(error, fallback = LOAD_ERROR_TEXT) {
  const data = error?.response?.data
  const raw = (data && typeof data === 'object' ? data.message : data)
    || (typeof error?.message === 'string' ? error.message : '')
    || ''
  if (typeof raw === 'string' && /[\u4e00-\u9fa5]/.test(raw)) return raw
  if (!error?.response) {
    if (error?.code === 'ECONNABORTED' || /timeout/i.test(String(error?.message || ''))) {
      return '请求超时，请重试'
    }
    return '网络连接失败，请重试'
  }
  return fallback
}

/**
 * 列表/详情页统一加载状态。
 *
 * @param {*} initialData 首次渲染用的初始数据（通常是 [] 或 { records: [], total: 0 }）
 * @returns {{
 *   data: import('vue').Ref,
 *   loading: import('vue').Ref<boolean>,
 *   error: import('vue').Ref<string>,
 *   warning: import('vue').Ref<string>,
 *   loaded: import('vue').Ref<boolean>,
 *   hasData: import('vue').ComputedRef<boolean>,
 *   run: (loader: Function, options?: { silent?: boolean }) => Promise<{ ok: boolean, data?: *, error?: Error, message?: string, stale?: boolean }>,
 *   reload: (options?: { silent?: boolean }) => Promise<*>,
 *   reloadAfter: (action: Function, options?: { silent?: boolean }) => Promise<*>,
 *   clearError: () => void
 * }}
 */
export function useLoadState(initialData = null) {
  const data = ref(initialData)
  const loading = ref(false)
  const error = ref('')
  const warning = ref('')
  // 是否成功加载过：决定失败是“加载失败”还是“刷新失败”
  const loaded = ref(false)
  const hasData = computed(() => loaded.value)

  let lastLoader = null
  let requestSeq = 0

  function clearError() {
    error.value = ''
    warning.value = ''
  }

  /**
   * 执行一次加载。
   * loader 会收到 { silent }：页面把它透传给接口，失败时由页面错误态负责提示，
   * 因此默认 silent=true，避免拦截器再弹一次全局错误（双提示）。
   */
  async function run(loader, { silent = true } = {}) {
    if (typeof loader !== 'function') {
      throw new TypeError('useLoadState.run 需要传入加载函数')
    }
    lastLoader = loader
    const token = ++requestSeq
    loading.value = true
    try {
      const result = await loader({ silent })
      // 并发场景只认最后一次请求，避免旧响应覆盖新数据
      if (token !== requestSeq) return { ok: true, stale: true, data: result }
      data.value = result
      loaded.value = true
      error.value = ''
      warning.value = ''
      return { ok: true, data: result }
    } catch (err) {
      if (token !== requestSeq) return { ok: false, stale: true, error: err }
      const message = describeLoadError(err)
      if (loaded.value) {
        // 有旧数据：保留列表，只提示“显示的是上次数据”
        warning.value = REFRESH_ERROR_TEXT
        error.value = ''
      } else {
        error.value = message
        warning.value = ''
      }
      return { ok: false, error: err, message }
    } finally {
      if (token === requestSeq) loading.value = false
    }
  }

  // 用最近一次 loader 重新加载（重试按钮 / 手动刷新都走这里）
  function reload(options) {
    if (!lastLoader) return Promise.resolve(null)
    return run(lastLoader, options)
  }

  /**
   * 操作成功后刷新列表。
   * 操作本身的失败照常抛出（由调用方/拦截器提示）；刷新失败只落到页面内 warning，
   * 这样保存成功的提示不会被“系统繁忙”覆盖，旧列表也不会被清空。
   */
  async function reloadAfter(action, options = {}) {
    const result = await action()
    if (lastLoader) await run(lastLoader, { ...options, silent: true })
    return result
  }

  return {
    data,
    loading,
    error,
    warning,
    loaded,
    hasData,
    run,
    reload,
    reloadAfter,
    clearError
  }
}

export default useLoadState
