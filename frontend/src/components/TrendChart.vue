<script setup>
import { computed } from 'vue'

const props = defineProps({
  points: { type: Array, default: () => [] },
  height: { type: Number, default: 210 },
  unit: { type: String, default: '元' }
})

const box = computed(() => ({ width: 660, height: props.height, pad: 36 }))

const maxValue = computed(() => {
  const values = props.points.map((point) => Number(point.value) || 0)
  const peak = Math.max(0, ...values)
  if (peak <= 0) return 100
  const power = Math.pow(10, Math.floor(Math.log10(peak)))
  const normalized = peak / power
  const step = normalized <= 1 ? 1 : normalized <= 2 ? 2 : normalized <= 5 ? 5 : 10
  return step * power
})

const geometry = computed(() => {
  const { width, height, pad } = box.value
  const points = props.points
  if (!points.length) return { line: '', area: '', dots: [], last: null, grid: [], labels: [] }
  const usableX = width - pad * 2
  const usableY = height - pad * 2
  const coords = points.map((point, index) => ({
    x: pad + (points.length === 1 ? usableX / 2 : (index * usableX) / (points.length - 1)),
    y: height - pad - ((Number(point.value) || 0) / maxValue.value) * usableY,
    value: Number(point.value) || 0,
    label: point.label
  }))
  const line = coords.map((point, index) => `${index ? 'L' : 'M'}${point.x.toFixed(1)} ${point.y.toFixed(1)}`).join(' ')
  const area = `${line} L${coords[coords.length - 1].x.toFixed(1)} ${height - pad} L${coords[0].x.toFixed(1)} ${height - pad} Z`
  const dots = coords.filter((_, index) => index % 6 === 0)
  const grid = [0, 1, 2, 3, 4].map((index) => {
    const fraction = index / 4
    return {
      y: height - pad - fraction * usableY,
      label: Math.round(maxValue.value * fraction)
    }
  }).reverse()
  return { line, area, dots, last: coords[coords.length - 1], coords, grid }
})

const summary = computed(() => {
  const total = props.points.reduce((sum, point) => sum + (Number(point.value) || 0), 0)
  return `区间合计 ${total.toFixed(0)} ${props.unit}，共 ${props.points.length} 个数据点`
})
</script>

<template>
  <div class="chart" role="img" :aria-label="summary">
    <svg :viewBox="`0 0 ${box.width} ${box.height}`" width="100%" preserveAspectRatio="xMidYMid meet">
      <line v-for="line in geometry.grid" :key="line.y" :x1="box.pad" :x2="box.width - box.pad" :y1="line.y"
        :y2="line.y" stroke="#d7e2da" stroke-width="1" />
      <text v-for="line in geometry.grid" :key="`t-${line.y}`" :x="box.pad - 9" :y="line.y + 4" text-anchor="end"
        font-family="Cascadia Mono, Consolas, monospace" font-size="10" fill="#8a9b91">{{ line.label }}</text>
      <path :d="geometry.area" fill="#1f8a5b" fill-opacity=".08" />
      <path :d="geometry.line" fill="none" stroke="#1f8a5b" stroke-width="2.4" stroke-linecap="round"
        stroke-linejoin="round" />
      <circle v-for="(point, index) in geometry.dots" :key="`dot-${index}`" :cx="point.x.toFixed(1)"
        :cy="point.y.toFixed(1)" r="3" fill="#fff" stroke="#1f8a5b" stroke-width="2" />
      <template v-if="geometry.last">
        <circle :cx="geometry.last.x.toFixed(1)" :cy="geometry.last.y.toFixed(1)" r="4" fill="#e0912f" />
        <text :x="(geometry.last.x - 6).toFixed(1)" :y="(geometry.last.y - 10).toFixed(1)" text-anchor="end"
          font-family="Cascadia Mono, Consolas, monospace" font-size="11" font-weight="700" fill="#122a22">
          ¥{{ Math.round(geometry.last.value) }}
        </text>
        <text :x="box.pad" :y="box.height - 9" font-family="Cascadia Mono, Consolas, monospace" font-size="10"
          fill="#8a9b91">{{ points[0]?.label }}</text>
        <text :x="box.width - box.pad" :y="box.height - 9" text-anchor="end"
          font-family="Cascadia Mono, Consolas, monospace" font-size="10" fill="#8a9b91">{{ geometry.last.label }}</text>
      </template>
    </svg>
  </div>
</template>
