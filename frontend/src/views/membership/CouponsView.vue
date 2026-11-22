<script setup>
import { computed, onMounted, ref } from 'vue'
import { actor } from '../../session.js'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import TicketCard from '../../components/TicketCard.vue'
import { getCoupons } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData } from '../../utils/api.js'
import { errorMessage, errorTitle } from '../../utils/apiError.js'
import { couponStatusOptions } from '../../utils/labels.js'

const page = ref(1)
const pageSize = 12
const status = ref('')
const stationId = ref('')
const orderAmount = ref('')
const { data, loading, error, load } = useResource((params) => getCoupons(params).then(response => {
  const result = pageData(response)
  const ids = result.items.filter(c => c.status === 'UNUSED').map(c => BigInt(c.id))
  if (ids.length && params.page === 1 && (!params.status || params.status === 'UNUSED')) {
    const key = 'ev:last-seen-coupon:' + actor.value.accountId
    const newest = ids.reduce((a,b) => a > b ? a : b, BigInt(localStorage.getItem(key) || 0))
    localStorage.setItem(key, String(newest))
    window.dispatchEvent(new Event('ev:coupons-viewed'))
  }
  return result
}))
const coupons = computed(() => data.value?.items ?? [])
const total = computed(() => data.value?.total ?? 0)

function loadPage() {
  const params = { page: page.value, pageSize }
  if (status.value) params.status = status.value
  if (stationId.value && orderAmount.value !== '') Object.assign(params, { stationId: stationId.value, orderAmount: orderAmount.value })
  load(params)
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
</script>

<template>
  <div class="page-head">
    <div>
      <h1>我的优惠券</h1>
      <p class="page-sub">可用性仅为试算；核销复核持有人、场站、等级、时效与门槛，一单一券，发放时冻结规则快照。</p>
    </div>
  </div>

  <form class="chips" @submit.prevent="page = 1; loadPage()">
    <label>试算场站 <input v-model="stationId" type="number" min="1" required /></label>
    <label>订单金额（元） <input v-model="orderAmount" type="number" min="0" step="0.01" required /></label>
    <button class="chip">试算</button>
    <button class="chip" type="button" @click="stationId = ''; orderAmount = ''; page = 1; loadPage()">清除</button>
  </form>
  <div class="chips" style="margin-bottom: 18px">
    <button v-for="option in couponStatusOptions" :key="option.value" class="chip"
      :class="{ active: status === option.value }" type="button" @click="selectStatus(option.value)">
      {{ option.label }}
    </button>
  </div>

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
