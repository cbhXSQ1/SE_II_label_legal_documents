<script setup>
import { computed } from 'vue'
import {
  DEFAULT_NON_PROP_TYPES,
  DEFAULT_PROP_TYPES,
  DEFAULT_RELATION_TYPES
} from '@/utils/guide'

// 关系语法树：以关系类型为根节点，向下展开成员；命题成员列出完整原文，
// 成员若指向另一条关系则递归渲染为子树（兼容 M(J(P4,P5), P2) 这类嵌套关系）。
const props = defineProps({
  relation: { type: Object, required: true },
  relations: { type: Array, default: () => [] },
  segments: { type: Array, default: () => [] },
  word: { type: String, default: '' },
  names: { type: Object, default: () => ({}) },
  typeNames: { type: Object, default: () => ({}) },
  activeId: { type: String, default: '' },
  nested: { type: Boolean, default: false },
  path: { type: Array, default: () => [] }
})
const emit = defineEmits(['pick'])

const DEFAULT_RELATION_NAMES = Object.fromEntries(
  DEFAULT_RELATION_TYPES.map((item) => [item.code, item.name])
)
const DEFAULT_TYPE_NAMES = Object.fromEntries(
  [...DEFAULT_NON_PROP_TYPES, ...DEFAULT_PROP_TYPES].map((item) => [item.code, item.name])
)

function parseType(relation) {
  const raw = relation?.type
    || relation?.relationType
    || String(relation?.formal || relation?.formalExpression || '').match(/^\s*([A-Za-z]+)/)?.[1]
    || ''
  return String(raw).trim().toUpperCase()
}

function relationKey(relation) {
  const raw = relation?.id ?? relation?.relationNo ?? relation?.relationId ?? ''
  return String(raw || '').trim()
}

// 按顶层逗号切分成员表达式，括号内的逗号不切分
function splitOperands(text) {
  const parts = []
  let depth = 0
  let current = ''
  for (const ch of String(text || '')) {
    if (ch === '(' || ch === '（') depth += 1
    else if (ch === ')' || ch === '）') depth = Math.max(0, depth - 1)
    if (depth === 0 && (ch === ',' || ch === '，' || ch === '、')) {
      if (current.trim()) parts.push(current.trim())
      current = ''
    } else {
      current += ch
    }
  }
  if (current.trim()) parts.push(current.trim())
  return parts
}

function inlineRelationFromText(text) {
  const raw = String(text || '').trim()
  const match = raw.match(/^([A-Za-z]+)\s*[（(]([\s\S]*)[)）]\s*$/)
  if (!match) return null
  return {
    type: match[1].toUpperCase(),
    members: splitOperands(match[2]),
    formal: raw
  }
}

function parseMembers(relation) {
  const candidates = [
    relation?.members,
    relation?.elementIds,
    relation?.memberIds,
    relation?.nodeIds,
    relation?.points
  ]
  for (const value of candidates) {
    if (!Array.isArray(value)) continue
    const list = value
      .map((item) => {
        if (item && typeof item === 'object') {
          return String(item.id ?? item.nodeId ?? item.relationId ?? item.relationNo ?? '').trim()
        }
        return String(item ?? '').trim()
      })
      .filter(Boolean)
    if (list.length) return list
  }
  const formal = String(relation?.formal || relation?.formalExpression || '').trim()
  const match = formal.match(/^[A-Za-z]+\s*[（(]([\s\S]*)[)）]\s*$/)
  if (!match) return []
  return splitOperands(match[1])
}

const segmentMap = computed(() => {
  const map = new Map()
  for (const segment of props.segments || []) {
    if (!segment) continue
    for (const key of [segment.id, segment.elementId, segment.paragraph]) {
      const id = String(key ?? '').trim()
      if (id && !map.has(id)) map.set(id, segment)
    }
  }
  return map
})

function typeLabelOf(type) {
  const code = String(type || '').trim()
  if (!code) return ''
  const upper = code.toUpperCase()
  return props.typeNames?.[code]
    || props.typeNames?.[upper]
    || DEFAULT_TYPE_NAMES[code]
    || DEFAULT_TYPE_NAMES[upper]
    || ''
}

const model = computed(() => {
  const relation = props.relation || {}
  const type = parseType(relation)
  const formal = String(relation?.formal || relation?.formalExpression || '').trim()
  const rootKey = relationKey(relation)
  const nextPath = rootKey && !props.path.includes(rootKey)
    ? [...props.path, rootKey]
    : [...props.path]
  const seenKeys = new Set(nextPath.filter(Boolean))

  const members = parseMembers(relation)
  const operands = members.map((member, index) => {
    const inline = inlineRelationFromText(member)
    if (inline) {
      return { kind: 'relation', id: `inline-${index}`, relation: inline, key: `inline-${index}`, formal: member }
    }
    const target = (props.relations || []).find((item) => {
      if (!item) return false
      const keys = [item.id, item.relationNo, item.relationId]
        .map((value) => String(value ?? '').trim())
        .filter(Boolean)
      return keys.includes(member) && !keys.some((key) => seenKeys.has(key))
    })
    if (target) {
      return { kind: 'relation', id: member, relation: target, key: relationKey(target) || member }
    }
    const segment = segmentMap.value.get(member)
    const rawText = String(segment?.text ?? '').replace(/\s+/g, ' ').trim()
    const segmentType = String(segment?.type ?? '').trim()
    return {
      kind: 'prop',
      id: member,
      text: rawText || '（未找到该命题原文）',
      type: segmentType,
      typeLabel: typeLabelOf(segmentType)
    }
  })

  return {
    type,
    name: props.word || props.names?.[type] || DEFAULT_RELATION_NAMES[type] || type || '关系',
    formal,
    operands,
    nextPath
  }
})
</script>

<template>
  <div class="rel-tree" :class="[{ 'is-nested': nested }, model.type ? 'rel-op-' + model.type : '']">
    <div class="rel-tree-root">
      <span class="rel-tree-op" :class="model.type ? 'op-' + model.type : ''">{{ model.type || '?' }}</span>
      <span class="rel-tree-name">{{ model.name }}</span>
      <span v-if="model.formal" class="rel-tree-formal">{{ model.formal }}</span>
    </div>

    <ul v-if="model.operands.length" class="rel-tree-children">
      <li
        v-for="(operand, index) in model.operands"
        :key="operand.id + '-' + index"
        class="rel-tree-branch"
      >
        <template v-if="operand.kind === 'relation'">
          <RelationExpression
            :relation="operand.relation"
            :relations="relations"
            :segments="segments"
            :names="names"
            :type-names="typeNames"
            :active-id="activeId"
            :nested="true"
            :path="model.nextPath"
            @pick="emit('pick', $event)"
          />
        </template>
        <div
          v-else
          class="rel-tree-leaf"
          :class="{ active: operand.id === activeId }"
          role="button"
          tabindex="0"
          :title="`查看 ${operand.id}`"
          @click.stop="emit('pick', operand.id)"
          @keydown.enter.stop="emit('pick', operand.id)"
        >
          <span class="rel-tree-pid">{{ operand.id }}</span>
          <span v-if="operand.type" class="rel-tree-type">
            {{ operand.type }}<template v-if="operand.typeLabel"> · {{ operand.typeLabel }}</template>
          </span>
          <span class="rel-tree-quote">{{ operand.text }}</span>
        </div>
      </li>
    </ul>
    <div v-else class="rel-tree-leaf rel-tree-empty">{{ model.formal || '暂无可展示的成员原文' }}</div>
  </div>
</template>

<style scoped>
.rel-tree {
  position: relative;
  min-width: 0;
  font-size: 13px;
  line-height: 1.65;
  color: var(--ink);
}
.rel-tree.is-nested {
  margin-top: 4px;
  padding: 6px 8px;
  border: 1px dashed var(--line-strong, #ddd4c5);
  border-radius: 8px;
  background: rgba(250, 248, 243, .65);
}
.rel-tree-root {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  max-width: 100%;
  flex-wrap: wrap;
  padding: 4px 10px 4px 5px;
  border: 1px solid #e8dcc9;
  border-radius: 8px;
  background: #f7f1e7;
}
.rel-tree-op {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 22px;
  height: 22px;
  padding: 0 6px;
  border-radius: 6px;
  background: #303133;
  color: #fff;
  font-size: 12px;
  font-weight: 700;
  line-height: 1;
}
.rel-tree-op.op-A { background: #b85c4a; }
.rel-tree-op.op-M { background: #4c6fb3; }
.rel-tree-op.op-J { background: #3f7f9a; }
.rel-tree-op.op-I { background: #6b665e; }
.rel-tree-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
}
.rel-tree-formal {
  min-width: 0;
  color: var(--faint);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 11.5px;
  word-break: break-word;
}
.rel-tree-children {
  list-style: none;
  margin: 0 0 0 16px;
  padding: 0;
}
.rel-tree-branch {
  position: relative;
  margin-left: 0;
  padding: 6px 0 0 18px;
  border-left: 2px solid #cfc2ac;
}
.rel-tree-branch::before {
  content: "";
  position: absolute;
  left: 0;
  top: 19px;
  width: 16px;
  border-top: 2px solid #cfc2ac;
}
.rel-tree-branch:last-child {
  border-left-color: transparent;
}
.rel-tree-branch:last-child::after {
  content: "";
  position: absolute;
  left: -2px;
  top: 0;
  height: 19px;
  border-left: 2px solid #cfc2ac;
}
.rel-tree-leaf {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  min-width: 0;
  flex-wrap: wrap;
  padding: 6px 9px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #fffdf9;
  cursor: pointer;
  transition: background .15s ease, border-color .15s ease, box-shadow .15s ease;
}
.rel-tree-leaf:hover {
  border-color: var(--line-strong, #d6cbb8);
  background: #fff;
}
.rel-tree-leaf:focus-visible {
  outline: 2px solid rgba(160, 110, 55, .35);
  outline-offset: 1px;
}
.rel-tree-leaf.active {
  background: #f3dfbf;
  border-color: var(--accent);
  box-shadow: 0 0 0 1px rgba(160, 110, 55, .32);
}
.rel-tree-leaf.rel-tree-empty {
  cursor: default;
  color: var(--muted);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 12px;
}
.rel-tree-pid {
  flex: none;
  color: var(--accent);
  font-weight: 700;
  font-size: 12px;
  padding-top: 1px;
}
.rel-tree-type {
  flex: none;
  padding: 1px 6px;
  border-radius: 5px;
  background: #f1ece2;
  color: var(--muted);
  font-size: 11px;
  line-height: 1.55;
  white-space: nowrap;
}
.rel-tree-quote {
  flex: 1 1 220px;
  min-width: 0;
  color: var(--ink-2, var(--ink));
  font-size: 13px;
  line-height: 1.65;
  word-break: break-word;
  white-space: normal;
}
</style>
