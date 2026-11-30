<script setup>
import { computed } from 'vue'

const props = defineProps({
  percent: { type: Number, default: 0 }
})

const value = computed(() => {
  const number = Number(props.percent)
  return Number.isFinite(number) ? Math.min(100, Math.max(0, number)) : 0
})

const segments = computed(() => {
  const total = 12
  const lit = Math.min(total, Math.max(value.value > 0 ? 1 : 0, Math.round((value.value / 100) * total)))
  return Array.from({ length: total }, (_, index) => {
    if (index >= lit) return ''
    return index === lit - 1 ? 'tip' : 'on'
  })
})

const display = computed(() => {
  const rounded = Math.round(value.value * 10) / 10
  return `${Number.isInteger(rounded) ? rounded : rounded.toFixed(1)}%`
})
</script>

<template>
  <div class="soc">
    <div class="soc-cell" role="img" :aria-label="`可用余额占比 ${display}`">
      <span v-for="(state, index) in segments" :key="index" class="seg" :class="state" />
    </div>
    <div class="soc-read">
      <div class="soc-pct disp">{{ display }}</div>
      <div class="soc-cap">可用 / 余额</div>
    </div>
  </div>
</template>
