<script setup>
import { computed } from 'vue'
import ConflictContextBody from './ConflictContextBody.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  documentText: { type: String, default: '' },
  segmentsA: { type: Array, default: () => [] },
  segmentsB: { type: Array, default: () => [] },
  nameA: { type: String, default: '标注员一' },
  nameB: { type: String, default: '标注员二' },
  highlightA: { type: Array, default: () => [] },
  highlightB: { type: Array, default: () => [] },
  row: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue'])

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value)
})
</script>

<template>
  <el-dialog v-model="visible" title="原文与切分对照" width="920px" top="5vh">
    <ConflictContextBody
      :document-text="documentText"
      :segments-a="segmentsA"
      :segments-b="segmentsB"
      :name-a="nameA"
      :name-b="nameB"
      :highlight-a="highlightA"
      :highlight-b="highlightB"
      :row="row"
    />
    <template #footer><el-button @click="visible = false">关闭</el-button></template>
  </el-dialog>
</template>
