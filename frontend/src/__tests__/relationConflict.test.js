import { describe, expect, it } from 'vitest'
import {
  isRelationConflict,
  isRelationValue,
  parseRelationFormula,
  relationTypeName,
  relationVerb
} from '@/utils/relationConflict'

describe('relationConflict 辅助函数', () => {
  it('解析关系式与成员命题编号', () => {
    expect(parseRelationFormula('S(P1, P2)')).toEqual({
      formal: 'S(P1, P2)',
      code: 'S',
      members: ['P1', 'P2']
    })
    expect(parseRelationFormula({ type: '关系', value: 'J(P1, P3)' })).toEqual({
      formal: 'J(P1, P3)',
      code: 'J',
      members: ['P1', 'P3']
    })
  })

  it('识别关系值，普通要素类型与切分取值不会被误判', () => {
    expect(isRelationValue({ type: '关系', value: 'S(P1, P2)' })).toBe(true)
    expect(isRelationValue({ type: '关系', value: '' })).toBe(true)
    expect(isRelationValue({ type: 'SM', value: 'SM' })).toBe(false)
    expect(isRelationValue({ type: '切分', value: '切分 [0, 40)' })).toBe(false)
    expect(isRelationValue(null)).toBe(false)
  })

  it('识别关系冲突行', () => {
    expect(isRelationConflict({ differenceType: '关系', values: [] })).toBe(true)
    expect(isRelationConflict({
      differenceType: '区间标注',
      values: [{ type: '关系', value: 'S(P1, P2)' }, { type: '关系', value: 'J(P1, P3)' }]
    })).toBe(true)
    expect(isRelationConflict({
      differenceType: '区间标注',
      values: [{ type: 'SM', value: 'SM' }, { type: 'SF', value: 'SF' }]
    })).toBe(false)
  })

  it('关系类型名称优先取指南映射，缺失时使用内置对照与编码', () => {
    expect(relationTypeName('S', { S: '支持关系' })).toBe('支持关系')
    expect(relationTypeName('j')).toBe('组合关系')
    expect(relationTypeName('X')).toBe('X')
    expect(relationTypeName('')).toBe('关系')
    expect(relationVerb('S')).toBe('支持')
    expect(relationVerb('A', { A: '反对关系' })).toBe('反对')
  })

  it('无法解析为关系式时保留原文且成员为空', () => {
    expect(parseRelationFormula('未知格式')).toEqual({
      formal: '未知格式',
      code: '',
      members: []
    })
    expect(parseRelationFormula('')).toEqual({ formal: '', code: '', members: [] })
  })
})
