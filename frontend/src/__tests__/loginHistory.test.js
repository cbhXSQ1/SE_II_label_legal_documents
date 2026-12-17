import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  loadLoginHistory,
  saveLoginRecord,
  removeLoginRecord,
  clearLoginHistory
} from '@/utils/loginHistory'

const STORAGE_KEY = 'seii_login_history_v1'

const memoryStorage = () => {
  const store = new Map()
  return {
    getItem: (key) => (store.has(key) ? store.get(key) : null),
    setItem: (key, value) => { store.set(key, String(value)) },
    removeItem: (key) => { store.delete(key) },
    clear: () => { store.clear() }
  }
}

const readStoredRecords = () => {
  const raw = localStorage.getItem(STORAGE_KEY)
  return raw ? JSON.parse(raw) : null
}

beforeEach(() => {
  vi.stubGlobal('localStorage', memoryStorage())
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('loginHistory', () => {
  it('空存储返回空数组', () => {
    expect(loadLoginHistory()).toEqual([])
  })

  it('损坏 JSON 或非数组 JSON 时回退为空数组', () => {
    localStorage.setItem(STORAGE_KEY, '{bad-json')
    expect(loadLoginHistory()).toEqual([])

    localStorage.setItem(STORAGE_KEY, '{"account":"alice"}')
    expect(loadLoginHistory()).toEqual([])

    localStorage.setItem(STORAGE_KEY, '"not-an-array"')
    expect(loadLoginHistory()).toEqual([])
  })

  it('过滤无效记录与空账号记录，并规范化有效记录', () => {
    localStorage.setItem(STORAGE_KEY, JSON.stringify([
      null,
      42,
      'invalid',
      { meta: '缺少账号' },
      { account: 123 },
      { account: '   ' },
      {
        account: '  alice  ',
        meta: '  标注员  ',
        savedPwd: true,
        secret: 'c2VjcmV0',
        lastLoginAt: '1700000000000'
      },
      { account: 'no-secret', meta: '无密码', savedPwd: true, secret: '', lastLoginAt: 'bad' }
    ]))

    const list = loadLoginHistory()
    expect(list).toEqual([
      {
        account: 'alice',
        meta: '标注员',
        password: 'secret',
        savedPwd: true,
        lastLoginAt: 1700000000000
      },
      {
        account: 'no-secret',
        meta: '无密码',
        password: '',
        savedPwd: false,
        lastLoginAt: 0
      }
    ])
  })

  it('默认未勾选记住密码时只保存账号不保存密码', () => {
    const list = saveLoginRecord({
      account: 'liubz',
      meta: '刘标注 · 标注员',
      password: 'Secret@123'
    })

    expect(list).toHaveLength(1)
    expect(list[0]).toMatchObject({
      account: 'liubz',
      meta: '刘标注 · 标注员',
      password: '',
      savedPwd: false
    })

    const stored = readStoredRecords()
    expect(stored).toHaveLength(1)
    expect(stored[0]).toMatchObject({
      account: 'liubz',
      meta: '刘标注 · 标注员',
      savedPwd: false,
      secret: ''
    })
    expect(stored[0].password).toBeUndefined()
    expect(localStorage.getItem(STORAGE_KEY)).not.toContain('Secret@123')
  })

  it('同一账号取消勾选记住密码再次登录时清除旧缓存密码', () => {
    saveLoginRecord({
      account: 'liubz',
      meta: '刘标注 · 标注员',
      password: 'Secret@123',
      rememberPassword: true
    })
    expect(loadLoginHistory()[0].password).toBe('Secret@123')

    saveLoginRecord({
      account: 'liubz',
      meta: '刘标注 · 标注员',
      password: 'Secret@123',
      rememberPassword: false
    })

    const list = loadLoginHistory()
    expect(list).toHaveLength(1)
    expect(list[0].savedPwd).toBe(false)
    expect(list[0].password).toBe('')

    const stored = readStoredRecords()
    expect(stored[0].savedPwd).toBe(false)
    expect(stored[0].secret).toBe('')
    expect(localStorage.getItem(STORAGE_KEY)).not.toContain('Secret@123')
  })

  it('勾选记住密码时保存并还原 ASCII 与中文密码，且不以明文存储', () => {
    saveLoginRecord({
      account: 'ascii-user',
      meta: '英文密码',
      password: 'Secret@123',
      rememberPassword: true
    })
    saveLoginRecord({
      account: 'cn-user',
      meta: '中文密码',
      password: '中文密码@123',
      rememberPassword: true
    })

    const stored = readStoredRecords()
    const asciiStored = stored.find((item) => item.account === 'ascii-user')
    const cnStored = stored.find((item) => item.account === 'cn-user')

    expect(asciiStored.savedPwd).toBe(true)
    expect(asciiStored.secret).toBeTruthy()
    expect(asciiStored.secret).not.toBe('Secret@123')
    expect(asciiStored.secret).not.toContain('Secret@123')
    expect(asciiStored.secret).toMatch(/^[A-Za-z0-9+/]+={0,2}$/)
    expect(asciiStored.password).toBeUndefined()

    expect(cnStored.savedPwd).toBe(true)
    expect(cnStored.secret).toBeTruthy()
    expect(cnStored.secret).not.toContain('中文密码')
    expect(cnStored.secret).toMatch(/^[A-Za-z0-9+/]+={0,2}$/)
    expect(cnStored.password).toBeUndefined()

    const list = loadLoginHistory()
    const asciiLoaded = list.find((item) => item.account === 'ascii-user')
    const cnLoaded = list.find((item) => item.account === 'cn-user')
    expect(asciiLoaded).toMatchObject({
      savedPwd: true,
      password: 'Secret@123',
      meta: '英文密码'
    })
    expect(cnLoaded).toMatchObject({
      savedPwd: true,
      password: '中文密码@123',
      meta: '中文密码'
    })
  })

  it('同一账号去重并移到最前，不同账号按最近登录倒序排列', () => {
    saveLoginRecord({ account: 'a1', meta: '甲' })
    saveLoginRecord({ account: 'a2', meta: '乙' })
    saveLoginRecord({ account: 'a3', meta: '丙' })

    expect(loadLoginHistory().map((item) => item.account)).toEqual(['a3', 'a2', 'a1'])

    saveLoginRecord({ account: 'a2', meta: '乙-更新', password: 'p2', rememberPassword: true })

    const list = loadLoginHistory()
    expect(list.map((item) => item.account)).toEqual(['a2', 'a3', 'a1'])
    expect(list).toHaveLength(3)
    expect(list[0]).toMatchObject({
      account: 'a2',
      meta: '乙-更新',
      password: 'p2',
      savedPwd: true
    })
  })

  it('最多保留 12 条最新登录记录', () => {
    for (let i = 1; i <= 14; i++) {
      saveLoginRecord({ account: `user${i}`, meta: '', password: '', rememberPassword: false })
    }

    const list = loadLoginHistory()
    expect(list).toHaveLength(12)
    expect(list.map((item) => item.account)).toEqual([
      'user14',
      'user13',
      'user12',
      'user11',
      'user10',
      'user9',
      'user8',
      'user7',
      'user6',
      'user5',
      'user4',
      'user3'
    ])
    expect(readStoredRecords()).toHaveLength(12)
  })

  it('removeLoginRecord 只删除指定账号，clearLoginHistory 清空全部并返回空数组', () => {
    saveLoginRecord({ account: 'a1', meta: '甲', password: 'p1', rememberPassword: true })
    saveLoginRecord({ account: 'a2', meta: '乙', password: 'p2', rememberPassword: true })
    saveLoginRecord({ account: 'a3', meta: '丙' })

    const afterRemove = removeLoginRecord('  a1  ')
    expect(afterRemove.map((item) => item.account)).toEqual(['a3', 'a2'])
    expect(loadLoginHistory().map((item) => item.account)).toEqual(['a3', 'a2'])

    const afterRemoveMissing = removeLoginRecord('not-exist')
    expect(afterRemoveMissing.map((item) => item.account)).toEqual(['a3', 'a2'])

    const afterClear = clearLoginHistory()
    expect(afterClear).toEqual([])
    expect(loadLoginHistory()).toEqual([])
    expect(localStorage.getItem(STORAGE_KEY)).toBeNull()
  })

  it('账号与备注前后空白会被裁剪，空账号保存不会写入存储', () => {
    const emptySaved = saveLoginRecord({
      account: '   ',
      meta: '   ',
      password: 'should-not-save',
      rememberPassword: true
    })
    expect(emptySaved).toEqual([])
    expect(localStorage.getItem(STORAGE_KEY)).toBeNull()

    const saved = saveLoginRecord({
      account: '  alice  ',
      meta: '  标注员 · 一组  ',
      password: 'pw',
      rememberPassword: true
    })
    expect(saved[0]).toMatchObject({
      account: 'alice',
      meta: '标注员 · 一组',
      password: 'pw',
      savedPwd: true
    })
    expect(readStoredRecords()[0]).toMatchObject({
      account: 'alice',
      meta: '标注员 · 一组'
    })

    const rawBefore = localStorage.getItem(STORAGE_KEY)
    const afterEmptySave = saveLoginRecord({ account: '  ', password: 'pw', rememberPassword: true })
    expect(afterEmptySave.map((item) => item.account)).toEqual(['alice'])
    expect(localStorage.getItem(STORAGE_KEY)).toBe(rawBefore)

    const noMeta = saveLoginRecord({ account: 'bob' })
    expect(noMeta[0]).toMatchObject({ account: 'bob', meta: '', password: '', savedPwd: false })
  })

  it('localStorage 读写抛异常时各函数安全降级不崩溃', () => {
    vi.stubGlobal('localStorage', {
      getItem: () => { throw new Error('storage blocked') },
      setItem: () => { throw new Error('storage blocked') },
      removeItem: () => { throw new Error('storage blocked') },
      clear: () => { throw new Error('storage blocked') }
    })

    expect(loadLoginHistory()).toEqual([])
    expect(() => saveLoginRecord({ account: 'alice', password: 'pw', rememberPassword: true })).not.toThrow()
    expect(() => removeLoginRecord('alice')).not.toThrow()
    expect(clearLoginHistory()).toEqual([])
  })
})
