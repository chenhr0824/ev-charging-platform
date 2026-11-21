<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import TicketCard from '../../components/TicketCard.vue'
import { getCoupons } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData } from '../../utils/api.js'
import { errorMessage, errorTitle } from '../../utils/apiError.js'
import { couponStatusOptions } from '../../utils/labels.js'
import { actor } from '../../session.js'
import { markCouponsSeen } from '../../utils/couponSeen.js'

const page = ref(1)
const pageSize = 12
const status = ref('')
const stationId = ref('')
const orderAmount = ref('')
const preview = ref(null)
const previewError = ref('')
let loadSequence = 0
let active = true
const { data, loading, error, load } = useResource((params) => getCoupons(params).then(pageData))
const coupons = computed(() => data.value?.items ?? [])
const total = computed(() => data.value?.total ?? 0)

async function loadPage() {
  const sequence = ++loadSequence
  const accountId = actor.value?.accountId
  const params = { page: page.value, pageSize }
  if (status.value) params.status = status.value
  if (preview.value) Object.assign(params, preview.value)
  const result = await load(params)
  if (result && active && sequence === loadSequence && accountId === actor.value?.accountId) {
    await nextTick()
    if (active && sequence === loadSequence && accountId === actor.value?.accountId) markCouponsSeen(accountId, result.items)
  }
}

function applyPreview() {
  const station = stationId.value.trim(), amount = orderAmount.value.trim()
  if (!station && !amount) { preview.value = null; previewError.value = ''; page.value = 1; loadPage(); return }
  if (!/^[1-9]\d{0,18}$/.test(station) || !/^\d{1,10}(\.\d{1,2})?$/.test(amount)) {
    previewError.value = '请填写有效的场站编号和非负订单金额（最多两位小数）。'; return
  }
  previewError.value = ''
  preview.value = { stationId: station, orderAmount: amount }
  page.value = 1
  loadPage()
}

function selectStatus(value) {
  if (status.value === value) return
  status.value = value
  page.value = 1
  loadPage()
}

function changePage(next) {
  page.value = next
  loadPage()
}

onMounted(loadPage)
onBeforeUnmount(() => { active = false; loadSequence += 1 })
</script>

<template>
  <div class="page-head">
    <div>
      <h1>我的优惠券</h1>
      <p class="page-sub">可用性仅为试算；核销复核持有人、场站、等级、时效与门槛，一单一券，发放时冻结规则快照。</p>
    </div>
  </div>

  <div class="chips" style="margin-bottom: 18px">
    <button v-for="option in couponStatusOptions" :key="option.value" class="chip"
      :class="{ active: status === option.value }" type="button" @click="selectStatus(option.value)">
      {{ option.label }}
    </button>
  </div>

  <form class="panel" style="margin-bottom: 18px" @submit.prevent="applyPreview">
    <div class="field-row">
      <div class="field"><label for="coupon-station">场站编号</label><input id="coupon-station" v-model="stationId" class="control" inputmode="numeric" placeholder="输入场站编号" /></div>
      <div class="field"><label for="coupon-amount">订单优惠前金额（元）</label><input id="coupon-amount" v-model="orderAmount" class="control" inputmode="decimal" placeholder="输入金额" /></div>
    </div>
    <p class="form-hint">填写两项进行试算；实际结算时仍会再次核验。</p>
    <p v-if="previewError" class="form-error" role="alert">{{ previewError }}</p>
    <button class="btn btn-primary" type="submit">试算优惠券</button>
  </form>

  <div v-if="loading" class="coupon-grid">
    <div v-for="index in 4" :key="index" class="skeleton" style="padding: 20px">
      <div class="sk lg w60" />
      <div class="sk w100" />
      <div class="sk w80" />
    </div>
  </div>
  <div v-else-if="error" class="coupon-grid">
    <StateBlock kind="error" :title="errorTitle(error)" :message="errorMessage(error)" action-label="重试" @action="loadPage" />
  </div>
  <div v-else-if="!coupons.length" class="coupon-grid">
    <StateBlock title="该状态下暂无优惠券" message="切换上方状态筛选，或留意平台发放的新券。" icon="ticket" />
  </div>
  <template v-else>
    <div class="coupon-grid">
      <TicketCard v-for="coupon in coupons" :key="coupon.id" :coupon="coupon" />
    </div>
    <PagerBar v-if="total > pageSize" :total="total" :page="page" :page-size="pageSize" @change="changePage" />
  </template>
</template>
