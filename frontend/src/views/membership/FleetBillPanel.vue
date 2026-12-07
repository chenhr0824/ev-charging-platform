<script setup>
import { ref, watch } from 'vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import { getFleetBill } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { payload } from '../../utils/api.js'
import { errorMessage } from '../../utils/apiError.js'
import { dateTime, money } from '../../utils/format.js'

const props = defineProps({ fleetId: String, period: String })
const page = ref(1)
const pageSize = 10
const { data: bill, error, loading, load } = useResource((id, params) => getFleetBill(id, params).then(payload))

function loadPage(next = page.value) {
  page.value = next
  load(props.fleetId, { period: props.period, page: next, pageSize })
}

watch(() => [props.fleetId, props.period], () => loadPage(1), { immediate: true })
</script>

<template>
  <section class="panel fleet-bill" aria-labelledby="fleet-bill-title">
    <div class="panel-head">
      <h2 id="fleet-bill-title" class="panel-title">月结账单</h2>
      <span class="panel-hint">{{ period }} · 按订单开始月归集</span>
    </div>
    <p v-if="loading" role="status">正在读取账单…</p>
    <StateBlock v-else-if="error" kind="error" title="账单读取失败" :message="errorMessage(error)"
      action-label="重试" @action="loadPage()" />
    <StateBlock v-else-if="!bill?.orders.items.length" title="本月暂无已出账订单" icon="wallet" />
    <template v-else>
      <dl class="bill-totals">
        <div><dt>出账订单</dt><dd>{{ bill.totals.orderCount }} 笔</dd></div>
        <div><dt>充电电量</dt><dd>{{ bill.totals.energyKwh }} kWh</dd></div>
        <div><dt>应付总额</dt><dd>¥{{ money(bill.totals.payableAmount) }}</dd></div>
        <div><dt>累计收款</dt><dd>¥{{ money(bill.totals.paidAmount) }}</dd></div>
        <div><dt>成功退款</dt><dd>¥{{ money(bill.totals.refundedAmount) }}</dd></div>
      </dl>
      <div class="table-wrap">
        <table aria-label="车队充电明细">
          <thead>
            <tr><th>订单编号</th><th>开始时间</th><th>场站</th><th>会员</th><th class="num">电量 (kWh)</th>
              <th class="num">应付</th><th class="num">已付</th><th class="num">退款</th><th>状态</th></tr>
          </thead>
          <tbody>
            <tr v-for="order in bill.orders.items" :key="order.id">
              <td class="mono">{{ order.orderNo }}</td><td>{{ dateTime(order.startTime) }}</td>
              <td>{{ order.stationName }}</td><td>#{{ order.userId }}</td>
              <td class="num mono">{{ order.energyKwh }}</td>
              <td class="num mono">¥{{ money(order.payableAmount) }}</td>
              <td class="num mono">¥{{ money(order.paidAmount) }}</td>
              <td class="num mono">¥{{ money(order.refundedAmount) }}</td>
              <td>{{ order.status === 'PAID' ? '已支付' : '待付款' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <PagerBar v-if="bill.orders.total > pageSize" :total="Number(bill.orders.total)" :page="page"
        :page-size="pageSize" @change="loadPage" />
    </template>
  </section>
</template>

<style scoped>
.fleet-bill { margin-top: 16px; min-width: 0; }
.bill-totals { display: flex; flex-wrap: wrap; gap: 12px 24px; margin: 0 0 16px; }
.bill-totals dt { color: var(--muted); }
.bill-totals dd { margin: 4px 0 0; font-variant-numeric: tabular-nums; font-weight: 600; }
</style>
