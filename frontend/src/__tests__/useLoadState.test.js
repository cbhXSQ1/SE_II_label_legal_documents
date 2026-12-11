import { describe, expect, it, vi } from 'vitest'
import {
  LOAD_ERROR_TEXT,
  REFRESH_ERROR_TEXT,
  describeLoadError,
  useLoadState
} from '@/composables/useLoadState'

describe('useLoadState', () => {
  it('加载成功后写入数据并清空错误态', async () => {
    const state = useLoadState([])

    const result = await state.run(async () => [{ id: 'doc-1' }])

    expect(result.ok).toBe(true)
    expect(state.data.value).toEqual([{ id: 'doc-1' }])
    expect(state.loaded.value).toBe(true)
    expect(state.hasData.value).toBe(true)
    expect(state.error.value).toBe('')
    expect(state.warning.value).toBe('')
    expect(state.loading.value).toBe(false)
  })

  it('首次加载失败只设置 error，不把数据置空成“暂无数据”', async () => {
    const state = useLoadState([])

    const result = await state.run(async () => {
      throw new Error('Network Error')
    })

    expect(result.ok).toBe(false)
    expect(state.error.value).toBe('网络连接失败，请重试')
    expect(state.warning.value).toBe('')
    expect(state.loaded.value).toBe(false)
    // 数据仍是初始值，页面据 error 展示错误态而不是空列表
    expect(state.data.value).toEqual([])
    expect(state.loading.value).toBe(false)
  })

  it('加载器默认收到 silent=true，失败提示由页面错误态负责', async () => {
    const state = useLoadState([])
    const loader = vi.fn(async () => [])

    await state.run(loader)

    expect(loader).toHaveBeenCalledTimes(1)
    expect(loader).toHaveBeenCalledWith({ silent: true })
  })

  it('已有数据后刷新失败保留旧数据，只提示“刷新失败，显示的是上次数据”', async () => {
    const state = useLoadState([])
    let attempt = 0
    const loader = vi.fn(async () => {
      attempt += 1
      if (attempt === 1) return [{ id: 'kept' }]
      throw new Error('boom')
    })

    await state.run(loader)
    const result = await state.run(loader)

    expect(result.ok).toBe(false)
    expect(state.data.value).toEqual([{ id: 'kept' }])
    expect(state.error.value).toBe('')
    expect(state.warning.value).toBe(REFRESH_ERROR_TEXT)
    expect(state.loaded.value).toBe(true)
  })

  it('重试成功后清除错误态并展示新数据', async () => {
    const state = useLoadState([])
    let attempt = 0
    const loader = async () => {
      attempt += 1
      if (attempt === 1) throw new Error('网络连接失败')
      return [{ id: 'retried' }]
    }

    await state.run(loader)
    expect(state.error.value).not.toBe('')

    const retried = await state.reload()

    expect(retried.ok).toBe(true)
    expect(state.error.value).toBe('')
    expect(state.warning.value).toBe('')
    expect(state.data.value).toEqual([{ id: 'retried' }])
    expect(state.loaded.value).toBe(true)
  })

  it('reloadAfter：操作成功但刷新失败时保留数据、只给页面内警告', async () => {
    const state = useLoadState([])
    let attempt = 0
    const loader = vi.fn(async () => {
      attempt += 1
      if (attempt === 1) return [{ id: 'old' }]
      throw new Error('boom')
    })
    await state.run(loader)

    const saved = await state.reloadAfter(async () => ({ id: 'new' }))

    // 操作结果原样返回，调用方的成功提示不会被覆盖
    expect(saved).toEqual({ id: 'new' })
    expect(state.data.value).toEqual([{ id: 'old' }])
    expect(state.error.value).toBe('')
    expect(state.warning.value).toBe(REFRESH_ERROR_TEXT)
  })

  it('reloadAfter：操作本身失败时继续抛出，且不触发刷新', async () => {
    const state = useLoadState([])
    const loader = vi.fn(async () => [])
    await state.run(loader)

    await expect(state.reloadAfter(async () => {
      throw new Error('保存失败')
    })).rejects.toThrow('保存失败')

    expect(loader).toHaveBeenCalledTimes(1)
    expect(state.error.value).toBe('')
  })

  it('并发加载只接受最后一次请求的结果', async () => {
    const state = useLoadState([])
    let resolveSlow
    const slow = new Promise((resolve) => { resolveSlow = resolve })

    const first = state.run(() => slow)
    const second = state.run(async () => ['newest'])
    await second
    resolveSlow(['stale'])
    await first

    expect(state.data.value).toEqual(['newest'])
    expect(state.loading.value).toBe(false)
  })

  it('describeLoadError 优先展示中文业务错误', () => {
    expect(describeLoadError(new Error('该账号已被停用'))).toBe('该账号已被停用')
    expect(describeLoadError({
      response: { status: 500, data: { message: '服务器内部错误' } }
    })).toBe('服务器内部错误')
    expect(describeLoadError({ code: 'ECONNABORTED', message: 'timeout of 10000ms exceeded' }))
      .toBe('请求超时，请重试')
    expect(describeLoadError({ response: { status: 500 } })).toBe(LOAD_ERROR_TEXT)
  })
})
