<script setup>
import { computed } from 'vue'

const props = defineProps({
  relation: { type: Object, required: true },
  segments: { type: Array, default: () => [] },
  word: { type: String, default: '' },
  activeId: { type: String, default: '' }
})
const emit = defineEmits(['pick'])

function parseType(relation) {
  const raw = relation?.type
    || String(relation?.formal || '').match(/^\s*([A-Za-z]+)/)?.[1]
    || ''
  return String(raw).trim().toUpperCase()
}

function parseMembers(relation) {
  if (Array.isArray(relation?.members)) {
    const list = relation.members.map((item) => String(item || '').trim()).filter(Boolean)
    if (list.length) return list
  }
  const match = String(relation?.formal || '').match(/\(([^)]*)\)/)
  if (!match) return []
  return match[1].split(/[,，、\s]+/).map((item) => item.trim()).filter(Boolean)
}

function briefText(id) {
  const segment = (props.segments || []).find((item) => item.id === id)
  const text = String(segment?.text || '').replace(/\s+/g, ' ').trim()
  if (!text) return '（未找到该命题原文）'
  if (text.length <= 18) return text
  return `${text.slice(0, 10)}…${text.slice(-7)}`
}

const type = computed(() => parseType(props.relation))
const operands = computed(() => parseMembers(props.relation).map((id) => ({ id, brief: briefText(id) })))
const binary = computed(() => ['S', 'A', 'M'].includes(type.value) && operands.value.length === 2)
const operatorWord = computed(() => props.word || props.relation?.name || type.value)
</script>

<template>
  <div v-if="operands.length" class="rel-expression" :class="binary ? 'is-binary' : 'is-nary'">
    <template v-if="binary">
      <span class="rel-operand" :class="{ active: operands[0].id === activeId }" @click.stop="emit('pick', operands[0].id)">
        <b class="rel-pid">{{ operands[0].id }}</b>
        <span class="rel-quote">「{{ operands[0].brief }}」</span>
      </span>
      <span class="rel-operator" :class="'op-' + type">
        {{ operatorWord }}<span class="rel-arrow">→</span>
      </span>
      <span class="rel-operand" :class="{ active: operands[1].id === activeId }" @click.stop="emit('pick', operands[1].id)">
        <b class="rel-pid">{{ operands[1].id }}</b>
        <span class="rel-quote">「{{ operands[1].brief }}」</span>
      </span>
    </template>
    <template v-else>
      <span class="rel-operator rel-op-prefix" :class="'op-' + type">{{ operatorWord }}</span>
      <span class="rel-paren">(</span>
      <template v-for="(operand, index) in operands" :key="operand.id + '-' + index">
        <span class="rel-operand" :class="{ active: operand.id === activeId }" @click.stop="emit('pick', operand.id)">
          <b class="rel-pid">{{ operand.id }}</b>
          <span class="rel-quote">「{{ operand.brief }}」</span>
        </span>
        <span v-if="index < operands.length - 1" class="rel-punct">,</span>
      </template>
      <span class="rel-paren">)</span>
    </template>
  </div>
  <div v-else class="rel-expression rel-expression-raw">{{ relation.formal || relation.type || '—' }}</div>
</template>

<style scoped>
.rel-expression {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13px;
  line-height: 1.65;
  color: var(--ink);
  min-width: 0;
}
.rel-expression-raw { color: var(--muted); font-family: ui-monospace, Consolas, monospace; }
.rel-operand {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  min-width: 0;
  max-width: 100%;
  padding: 2px 8px;
  border: 1px solid var(--line);
  border-radius: 7px;
  background: #fffdf9;
  cursor: pointer;
  transition: background .15s ease, border-color .15s ease, box-shadow .15s ease;
}
.rel-operand.active {
  background: #f3dfbf;
  border-color: var(--accent);
  box-shadow: 0 0 0 1px rgba(160, 110, 55, .32);
}
.rel-pid { flex: none; color: var(--accent); font-weight: 700; font-size: 12px; }
.rel-quote { min-width: 0; color: var(--ink-2); font-size: 12.5px; word-break: break-word; }
.rel-operator {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex: none;
  padding: 2px 9px;
  border-radius: 999px;
  background: #303133;
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.rel-operator.op-A { background: #b85c4a; }
.rel-operator.op-M { background: #4c6fb3; }
.rel-operator.op-J { background: #3f7f9a; }
.rel-operator.op-I { background: #6b665e; }
.rel-arrow { font-size: 13px; line-height: 1; }
.rel-paren, .rel-punct { color: var(--muted); font-weight: 700; }
</style>
