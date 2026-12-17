import { describe, it, expect, beforeEach } from 'vitest'
import {
  loadLoginHistory,
  saveLoginRecord,
  removeLoginRecord,
  clearLoginHistory
} from '@/utils/loginHistory'

describe('loginHistory', () => {
  beforeEach(() => {
    localStorage.clear()
  })

  it('returns empty array when storage is empty or corrupted', () => {
    expect(loadLoginHistory()).toEqual([])
    localStorage.setItem('seii_login_history_v1', '{bad-json')
    expect(loadLoginHistory()).toEqual([])
  })

  it('saves account only by default and clears old password when unchecked', () => {
    saveLoginRecord({
      account: 'liubz',
      meta: '刘标注 · 标注员',
      password: 'Secret@123',
      rememberPassword: true
    })
    let list = loadLoginHistory()
    expect(list).toHaveLength(1)
    expect(list[0].account).toBe('liubz')
    expect(list[0].savedPwd).toBe(true)
    expect(list[0].password).toBe('Secret@123')

    // 取消勾选再次登录后，不保留旧密码
    saveLoginRecord({
      account: 'liubz',
      meta: '刘标注 · 标注员',
      password: 'Secret@123',
      rememberPassword: false
    })
    list = loadLoginHistory()
    expect(list).toHaveLength(1)
    expect(list[0].savedPwd).toBe(false)
    expect(list[0].password).toBe('')
  })

  it('keeps most recent account first and caps at 12 records', () => {
    for (let i = 1; i <= 14; i++) {
      saveLoginRecord({ account: `user${i}`, meta: '', password: '', rememberPassword: false })
    }
    const list = loadLoginHistory()
    expect(list).toHaveLength(12)
    expect(list[0].account).toBe('user14')
    expect(list[11].account).toBe('user3')
  })

  it('removes a single record and clears all records', () => {
    saveLoginRecord({ account: 'a1', meta: '甲', password: 'p1', rememberPassword: true })
    saveLoginRecord({ account: 'a2', meta: '乙', password: 'p2', rememberPassword: true })

    const afterRemove = removeLoginRecord('a1')
    expect(afterRemove).toHaveLength(1)
    expect(afterRemove[0].account).toBe('a2')

    const afterClear = clearLoginHistory()
    expect(afterClear).toEqual([])
    expect(loadLoginHistory()).toEqual([])
  })
})
