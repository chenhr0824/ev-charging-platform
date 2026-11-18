<script setup>
import { computed } from 'vue'
import { couponReasons, couponStatuses } from '../utils/labels.js'
import { date } from '../utils/format.js'

const props = defineProps({
  coupon: { type: Object, required: true }
})

function plain(value) {
  const number = Number(value)
  if (!Number.isFinite(number)) return String(value ?? '0')
  return Number.isInteger(number) ? String(number) : number.toFixed(2)
}

const face = computed(() => plain(props.coupon.faceValueSnapshot))
const threshold = computed(() => Number(props.coupon.thresholdSnapshot) || 0)
const condition = computed(() => (threshold.value > 0 ? `满 ${plain(threshold.value)} 可用` : '无门槛'))
const status = computed(() => couponStatuses[props.coupon.status] ?? { label: props.coupon.status, tone: 'b-neutral', ticket: '' })
const station = computed(() => props.coupon.applicableStationIdSnapshot
  ? `场站 #${props.coupon.applicableStationIdSnapshot}`
  : '全站通用')

const reasonText = computed(() => {
  if (props.coupon.status !== 'UNUSED') {
    return { USED: '已核销', EXPIRED: '超出有效期', REVOKED: '券已作废' }[props.coupon.status] ?? '—'
  }
  if (props.coupon.eligible === true) return '试算可用'
  if (props.coupon.eligible === false) {
    return `试算不可用 · ${couponReasons[props.coupon.reason] ?? props.coupon.reason ?? '原因未知'}`
  }
  return '未试算（未提供场站与金额）'
})

const validRange = computed(() => `${date(props.coupon.validFrom)} ~ ${date(props.coupon.validTo)}`)
</script>

<template>
  <article class="ticket" :class="status.ticket">
    <div class="ticket-stub">
      <span class="face disp"><span class="cur">¥</span>{{ face }}</span>
      <span class="cond">{{ condition }}</span>
    </div>
    <div class="ticket-perf" aria-hidden="true" />
    <div class="ticket-body">
      <div class="row"><span>适用场站</span><b>{{ station }}</b></div>
      <div class="row"><span>有效期</span><b class="mono">{{ validRange }}</b></div>
      <div class="row">
        <span>{{ coupon.status === 'UNUSED' ? '试算' : '状态' }}</span>
        <b class="truncate" :title="reasonText">{{ reasonText }}</b>
      </div>
      <div class="ticket-foot">
        <span class="badge" :class="status.tone">{{ status.label }}</span>
        <span class="ticket-code" :title="coupon.couponCode">{{ coupon.couponCode }}</span>
      </div>
    </div>
  </article>
</template>
