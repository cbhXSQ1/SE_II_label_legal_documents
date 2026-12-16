import { describe, expect, it } from 'vitest'
import { canAccessPath } from '@/utils/nav'

describe('登录后 redirect 权限校验', () => {
  it('允许当前身份可访问的页面和公共页面', () => {
    expect(canAccessPath('ARBITER', '/arbiter/decide?taskId=t1&documentId=d1')).toBe(true)
    expect(canAccessPath('ARBITER', '/task/progress?taskId=t1')).toBe(true)
    expect(canAccessPath('ARBITER', '/')).toBe(true)
    expect(canAccessPath('ARBITER', '/notifications')).toBe(true)
    expect(canAccessPath('ARBITER', '/profile')).toBe(true)
    expect(canAccessPath('ARBITER', '/library/guides')).toBe(true)
    expect(canAccessPath('ADMIN', '/admin/accounts')).toBe(true)
  })

  it('拒绝其他身份的页面，避免 wang 登录后带着旧 redirect 弹无权访问', () => {
    expect(canAccessPath('ARBITER', '/annotate?taskId=t1')).toBe(false)
    expect(canAccessPath('ARBITER', '/expert/questions')).toBe(false)
    expect(canAccessPath('ARBITER', '/admin/accounts')).toBe(false)
    expect(canAccessPath('ARBITER', '/task/list')).toBe(false)
    expect(canAccessPath('TEACHING_ADMIN', '/admin/accounts')).toBe(false)
  })

  it('拒绝非法或站外重定向地址', () => {
    expect(canAccessPath('ARBITER', '')).toBe(false)
    expect(canAccessPath('ARBITER', '//evil.example.com')).toBe(false)
    expect(canAccessPath('ARBITER', 'https://evil.example.com/arbiter/decide')).toBe(false)
    expect(canAccessPath('', '/arbiter/decide')).toBe(false)
    expect(canAccessPath('ARBITER', '/select')).toBe(false)
  })
})
