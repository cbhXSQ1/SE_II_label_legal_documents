import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import RelationExpression from '@/components/RelationExpression.vue'

const segments = [
  { id: 'P1', type: 'SF', text: '这是一段很长的个别事实判断原文，用来验证语法树会完整列出原文而不是截断成摘要片段。' },
  { id: 'P2', type: 'GM', text: '这是另一段很长的法律规范判断原文，同样需要完整显示在语法树的叶子节点里。' },
  { id: 'P3', type: 'GF', text: '这是一段一般事实判断原文。' }
]

describe('关系语法树', () => {
  it('以关系为根节点并完整列出成员原文，不截断', () => {
    const wrapper = mount(RelationExpression, {
      props: {
        relation: { id: 'R1', type: 'S', members: ['P1', 'P2'], formal: 'S(P1, P2)' },
        relations: [{ id: 'R1', type: 'S', members: ['P1', 'P2'] }],
        segments
      }
    })
    expect(wrapper.text()).toContain('支持关系')
    expect(wrapper.text()).toContain('S(P1, P2)')
    expect(wrapper.text()).toContain('P1')
    expect(wrapper.text()).toContain(segments[0].text)
    expect(wrapper.text()).toContain('P2')
    expect(wrapper.text()).toContain(segments[1].text)
    expect(wrapper.findAll('.rel-tree-leaf')).toHaveLength(2)
  })

  it('成员指向另一条关系时递归渲染为嵌套语法子树', () => {
    const relations = [
      { id: 'R1', type: 'J', members: ['P1', 'P3'], formal: 'J(P1, P3)' },
      { id: 'R2', type: 'M', members: ['R1', 'P2'], formal: 'M(J(P1, P3), P2)' }
    ]
    const wrapper = mount(RelationExpression, {
      props: { relation: relations[1], relations, segments }
    })
    expect(wrapper.text()).toContain('匹配关系')
    expect(wrapper.text()).toContain('组合关系')
    expect(wrapper.text()).toContain(segments[0].text)
    expect(wrapper.text()).toContain(segments[1].text)
    expect(wrapper.text()).toContain(segments[2].text)
    expect(wrapper.findAll('.rel-tree.is-nested')).toHaveLength(1)
  })

  it('点击命题叶子节点触发 pick 并高亮当前节点', async () => {
    const wrapper = mount(RelationExpression, {
      props: {
        relation: { id: 'R1', type: 'S', members: ['P1', 'P2'] },
        relations: [],
        segments,
        activeId: 'P1'
      }
    })
    expect(wrapper.find('.rel-tree-leaf.active').text()).toContain('P1')
    await wrapper.findAll('.rel-tree-leaf')[1].trigger('click')
    expect(wrapper.emitted('pick')?.[0]).toEqual(['P2'])
  })

  it('找不到原文时给出明确占位提示', () => {
    const wrapper = mount(RelationExpression, {
      props: {
        relation: { id: 'R1', type: 'A', members: ['P1', 'P9'] },
        relations: [],
        segments
      }
    })
    expect(wrapper.text()).toContain('未找到该命题原文')
  })
})
