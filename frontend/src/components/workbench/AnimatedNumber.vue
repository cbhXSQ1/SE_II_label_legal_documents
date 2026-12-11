<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps({
  value: { type: [Number, String], default: 0 },
  duration: { type: Number, default: 900 }
})

const numeric = computed(() => {
  if (typeof props.value === 'number') return Number.isFinite(props.value)
  return /^-?\d+(\.\d+)?$/.test(String(props.value).trim())
})

function format(value) {
  const number = Number(value)
  if (!Number.isFinite(number)) return String(value)
  if (Number.isInteger(number)) return number.toLocaleString('zh-CN')
  return String(Number(number.toFixed(2)))
}

const reduced = typeof window !== 'undefined'
  && typeof window.matchMedia === 'function'
  && window.matchMedia('(prefers-reduced-motion: reduce)').matches

const display = ref(numeric.value && !reduced ? format(0) : format(props.value))
let frame = 0

function animate(to) {
  cancelAnimationFrame(frame)
  if (!numeric.value) {
    display.value = String(to)
    return
  }
  const target = Number(to)
  if (reduced || !Number.isFinite(target)) {
    display.value = format(to)
    return
  }
  const from = Number(String(display.value).replace(/,/g, '')) || 0
  const start = performance.now()
  const integerTarget = Number.isInteger(target)
  const tick = (now) => {
    const progress = Math.min(1, (now - start) / Math.max(120, props.duration))
    const eased = 1 - Math.pow(1 - progress, 3)
    const current = from + (target - from) * eased
    // 人数、任务数这类整数指标不能在中途显示 3.7；小数指标才保留小数。
    display.value = format(integerTarget ? Math.round(current) : current)
    if (progress < 1) frame = requestAnimationFrame(tick)
    else display.value = format(target)
  }
  frame = requestAnimationFrame(tick)
}

watch(() => props.value, (value) => animate(value))
onMounted(() => animate(props.value))
onBeforeUnmount(() => cancelAnimationFrame(frame))
</script>

<template>
  <span class="animated-number">{{ display }}</span>
</template>

<style scoped>
.animated-number { font-variant-numeric: tabular-nums; }
</style>
