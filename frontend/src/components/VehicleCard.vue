<script setup>
import { computed, useSlots } from 'vue'
import AppIcon from './AppIcon.vue'
import { dateTime } from '../utils/format.js'

const props = defineProps({
  vehicle: { type: Object, required: true }
})
const slots = useSlots()

const capacity = computed(() => {
  const number = Number(props.vehicle.batteryCapacityKwh)
  return Number.isFinite(number) ? number : 0
})
const capacityWidth = computed(() => Math.min(100, Math.max(0, capacity.value)))
const power = computed(() => {
  const number = Number(props.vehicle.maxChargePowerKw)
  return Number.isFinite(number) ? number : 0
})
const pending = computed(() => Boolean(props.vehicle.pending))
const badge = computed(() => {
  if (pending.value) return { tone: 'b-warn', label: '解绑中' }
  if (props.vehicle.status === 'ACTIVE') return { tone: 'b-ok', label: '绑定中' }
  return { tone: 'b-neutral', label: '已解绑' }
})

function decimal(value, digits = 2) {
  return Number(value).toLocaleString('zh-CN', { maximumFractionDigits: digits })
}
</script>

<template>
  <div class="veh" :class="{ 'is-pending': pending }">
    <div class="plate">{{ vehicle.plateMask }}</div>
    <div class="veh-info">
      <div class="veh-model">
        {{ vehicle.model }}
        <span class="conn" :class="{ slow: !vehicle.fastChargeSupported }">
          <AppIcon name="plug" :size="11" />{{ vehicle.fastChargeSupported ? 'GB/T 快充' : '交流慢充' }}
        </span>
      </div>
      <div class="veh-spec">
        <span class="batt" :title="`电池容量 ${decimal(capacity)} kWh（容量条满标 100 kWh）`">
          <span class="batt-bar"><i :style="{ width: `${capacityWidth}%` }" /></span>
          {{ decimal(capacity) }} kWh
        </span>
        <span>最大 {{ decimal(power) }} kW</span>
        <span v-if="vehicle.boundAt" class="veh-bound">绑定于 {{ dateTime(vehicle.boundAt) }}</span>
      </div>
    </div>
    <span class="badge" :class="badge.tone">{{ badge.label }}</span>
    <div v-if="slots.actions" class="veh-actions"><slot name="actions" /></div>
  </div>
</template>
