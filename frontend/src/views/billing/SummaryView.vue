<template>
  <section class="billing-page">
    <BillingNav />
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <h2>账单汇总</h2>
            <p class="subtitle">车主可查看本人的订单与收退款汇总</p>
          </div>
        </div>
      </template>

      <el-form :inline="true" class="filters">
        <el-form-item label="场站">
          <el-input v-model="stationId" clearable placeholder="全部场站" style="width: 8rem" />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker
            v-model="range"
            type="datetimerange"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            start-placeholder="开始"
            end-placeholder="结束"
            style="width: 22rem"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="load">查询</el-button>
        </el-form-item>
      </el-form>

      <div v-loading="loading" class="stats">
        <div class="stat">
          <span class="stat-label">订单数</span>
          <strong class="stat-value">{{ summary.orderCount ?? '-' }}</strong>
        </div>
        <div class="stat">
          <span class="stat-label">充电电量</span>
          <strong class="stat-value">{{ energyText }} <small>kWh</small></strong>
        </div>
        <div class="stat">
          <span class="stat-label">优惠前金额</span>
          <strong class="stat-value">{{ moneyText(summary.totalAmount) }}</strong>
        </div>
        <div class="stat">
          <span class="stat-label">优惠金额</span>
          <strong class="stat-value">{{ moneyText(summary.discountAmount) }}</strong>
        </div>
        <div class="stat">
          <span class="stat-label">应付金额</span>
          <strong class="stat-value">{{ moneyText(summary.payableAmount) }}</strong>
        </div>
        <div class="stat">
          <span class="stat-label">成功支付</span>
          <strong class="stat-value">{{ moneyText(summary.paidAmount) }}</strong>
        </div>
        <div class="stat">
          <span class="stat-label">成功退款</span>
          <strong class="stat-value">{{ moneyText(summary.refundAmount) }}</strong>
        </div>
        <div class="stat highlight">
          <span class="stat-label">净收金额</span>
          <strong class="stat-value">{{ moneyText(summary.netPaidAmount) }}</strong>
        </div>
      </div>

      <p class="hint">
        电量和应收按停充时间，收款按支付成功时间，退款按退款完成时间。净收为成功收款减成功退款。
      </p>
    </el-card>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import {
  ElButton, ElCard, ElDatePicker, ElForm, ElFormItem, ElInput, ElMessage
} from 'element-plus'
import BillingNav from '../../components/billing/BillingNav.vue'
import { getBillingSummary } from '../../api/billing'

const stationId = ref('')
const range = ref(defaultRange())
const summary = ref({})
const loading = ref(false)

const energyText = computed(() => Number(summary.value.energyKwh ?? 0).toFixed(3))

function pad(value) {
  return String(value).padStart(2, '0')
}

function localIso(date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
    + `${date.getTimezoneOffset() > 0 ? '-' : '+'}`
    + `${pad(Math.floor(Math.abs(date.getTimezoneOffset()) / 60))}:`
    + `${pad(Math.abs(date.getTimezoneOffset()) % 60)}`
}

function defaultRange() {
  const now = new Date()
  return [
    localIso(new Date(now.getFullYear(), now.getMonth(), 1)),
    localIso(new Date(now.getFullYear(), now.getMonth() + 1, 0, 23, 59, 59))
  ]
}

function moneyText(value) {
  return value == null ? '-' : `¥${Number(value).toFixed(2)}`
}

async function load() {
  if (!range.value?.length) {
    ElMessage.warning('请选择统计时间范围')
    return
  }
  loading.value = true
  try {
    const params = { from: range.value[0], to: range.value[1] }
    if (stationId.value) params.stationId = stationId.value
    summary.value = await getBillingSummary(params)
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.billing-page { margin: 0 auto; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; }
h2 { margin: 0 0 0.35rem; }
.subtitle { margin: 0; color: #667; font-size: 0.85rem; }
.filters { margin-bottom: 0.5rem; }
.stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 0.75rem;
  min-height: 6rem;
}
.stat {
  display: flex;
  flex-direction: column;
  gap: 0.4rem;
  padding: 1rem;
  background: #f7faf9;
  border: 1px solid #dbe7e3;
  border-radius: 10px;
}
.stat.highlight { background: #ecfdf5; border-color: #a7f3d0; }
.stat-label { color: #667; font-size: 0.8rem; }
.stat-value { font-size: 1.35rem; color: #193641; }
.stat-value small { font-size: 0.75rem; font-weight: 400; color: #667; }
.hint { margin: 1rem 0 0; color: #667; font-size: 0.8rem; }
@media (max-width: 960px) {
  .stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
