<script setup>
import { computed } from 'vue'
import { assetLabels } from './assetTools.js'

const props = defineProps({
  value: { type: [String, Boolean, Number], default: null },
  kind: { type: String, default: 'device' }
})
const entry = computed(() => assetLabels[props.kind]?.[String(props.value)]
  ?? [props.value ?? '—', 'neutral'])
</script>

<template>
  <span class="badge" :class="'b-' + entry[1]">{{ entry[0] }}</span>
</template>
