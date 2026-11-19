<script setup>
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import RechargeDrawer from '../../components/RechargeDrawer.vue'
import SocMeter from '../../components/SocMeter.vue'
import StateBlock from '../../components/StateBlock.vue'
import TrendChart from '../../components/TrendChart.vue'
import VehicleCard from '../../components/VehicleCard.vue'
import { getCoupons, getProfile, getVehicles, getWallet, getWalletTransactions } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData, payload } from '../../utils/api.js'
import { errorMessage, errorTitle } from '../../utils/apiError.js'
import { bizTypeMeta, memberLevels } from '../../utils/labels.js'
import { dateTime, dayKey, money, monthKey, percent, signedMoney } from '../../utils/format.js'

const rechargeOpen = ref(false)
const detailOpen = ref(false)
const selectedTx = ref(null)

const { data: profileData, load: loadProfile } = useResource(() => getProfile().then(payload))
const { data: walletData, loading: walletLoading, error: walletError, load: loadWallet } = useResource(() => getWallet().then(payload))
const { data: vehiclesData, loading: vehiclesLoading, error: vehiclesError, load: loadVehicles } = useResource(() => getVehicles({ page: 1, pageSize: 20 }).then(pageData))
const { data: couponsData, loading: couponsLoading, error: couponsError, load: loadCoupons } = useResource(() => getCoupons({ page: 1, pageSize: 100 }).then(pageData))
const { data: txData, loading: txLoading, error: txError, load: loadTransactions } = useResource(() => getWalletTransactions({ page: 1, pageSize: 100 }).then(pageData))

const balance = computed(() => Number(walletData.value?.balance ?? 0))
const frozen = computed(() => Number(walletData.value?.frozenAmount ?? 0))
const available = computed(() => Number(walletData.value?.availableAmount ?? 0))
const socPercent = computed(() => percent(available.value, balance.value))
const walletStatusColor = computed(() => walletData.value?.status === 'ACTIVE' ? 'var(--ok)' : walletData.value?.status === 'FROZEN' ? 'var(--warn)' : 'var(--muted)')

const levelMeta = computed(() => memberLevels[profileData.value?.memberLevel] ?? { label: profileData.value?.memberLevel ?? '会员', tone: 'b-neutral' })

const greeting = computed(() => {
  const hour = Number(new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hour12: false, timeZone: 'Asia/Shanghai' }).format(new Date()))
  if (hour < 6) return '凌晨好'
  if (hour < 12) return '上午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const todayLabel = computed(() => {
  const datePart = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit'
  }).format(new Date())
  const weekday = new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Shanghai', weekday: 'short' }).format(new Date()).toUpperCase()
  return `${datePart} ${weekday}`
})
const subtitle = computed(() => {
  const member = profileData.value?.id ? `会员 #${profileData.value.id}` : '会员'
  const status = walletData.value?.status === 'ACTIVE' ? '状态正常' : `状态 ${walletData.value?.status ?? '未知'}`
  return `${greeting.value}，${member} · ${levelMeta.value.label} · 账户${status}，余额与额度实时核算。`
})

const txItems = computed(() => [...(txData.value?.items ?? [])].sort((left, right) => new Date(right.createdAt) - new Date(left.createdAt)))
const dataEnd = computed(() => {
  const latest = txItems.value[0]?.createdAt ? new Date(txItems.value[0].createdAt) : null
  const now = new Date()
  return latest && latest.getTime() > now.getTime() ? latest : now
})

function shiftMonth(key, delta) {
  const [year, month] = key.split('-').map(Number)
  const total = year * 12 + (month - 1) + delta
  return `${Math.floor(total / 12)}-${String((total % 12) + 1).padStart(2, '0')}`
}

const paymentItems = computed(() => txItems.value.filter((item) => item.bizType === 'PAYMENT'))
const chargingEnd = computed(() => {
  const latest = paymentItems.value[0]?.createdAt ? new Date(paymentItems.value[0].createdAt) : null
  const now = new Date()
  return latest && latest.getTime() > now.getTime() ? latest : now
})
const chargingMonthKey = computed(() => monthKey(chargingEnd.value))
const previousMonthKey = computed(() => shiftMonth(chargingMonthKey.value, -1))
const monthPaid = computed(() => paymentItems.value
  .filter((item) => monthKey(item.createdAt) === chargingMonthKey.value)
  .reduce((sum, item) => sum + Math.abs(Number(item.amount) || 0), 0))
const monthOrders = computed(() => paymentItems.value.filter((item) => monthKey(item.createdAt) === chargingMonthKey.value).length)
const previousMonthPaid = computed(() => paymentItems.value
  .filter((item) => monthKey(item.createdAt) === previousMonthKey.value)
  .reduce((sum, item) => sum + Math.abs(Number(item.amount) || 0), 0))
const monthDelta = computed(() => {
  if (!previousMonthPaid.value) return null
  return Math.round(((monthPaid.value - previousMonthPaid.value) / previousMonthPaid.value) * 1000) / 10
})
const monthDeltaText = computed(() => {
  if (monthDelta.value === null) return '—'
  return `${monthDelta.value >= 0 ? '▲' : '▼'} ${Math.abs(monthDelta.value)}%`
})
const monthDeltaClass = computed(() => monthDelta.value === null ? '' : monthDelta.value >= 0 ? 'up' : 'down')

const monthWindows = computed(() => {
  const endKey = chargingMonthKey.value
  return Array.from({ length: 6 }, (_, index) => {
    const key = shiftMonth(endKey, index - 5)
    return { key, label: `${Number(key.slice(5))} 月`, current: key === chargingMonthKey.value }
  })
})
const monthPaymentMap = computed(() => {
  const map = new Map()
  paymentItems.value.forEach((item) => {
    const key = monthKey(item.createdAt)
    map.set(key, (map.get(key) ?? 0) + Math.abs(Number(item.amount) || 0))
  })
  return map
})
const monthBars = computed(() => {
  const values = monthWindows.value.map((window) => monthPaymentMap.value.get(window.key) ?? 0)
  const peak = Math.max(1, ...values)
  return monthWindows.value.map((window, index) => ({
    ...window,
    value: values[index],
    height: `${Math.round((values[index] / peak) * 100)}%`
  }))
})

const trendPoints = computed(() => {
  const map = new Map()
  paymentItems.value.forEach((item) => {
    const key = dayKey(item.createdAt)
    map.set(key, (map.get(key) ?? 0) + Math.abs(Number(item.amount) || 0))
  })
  const end = chargingEnd.value
  return Array.from({ length: 30 }, (_, index) => {
    const date = new Date(end.getTime() - (29 - index) * 86400000)
    const key = dayKey(date)
    return { key, label: key.slice(5).replace('-', '/'), value: map.get(key) ?? 0 }
  })
})
const trendTotal = computed(() => trendPoints.value.reduce((sum, point) => sum + point.value, 0))
const trendHasData = computed(() => trendPoints.value.some((point) => point.value > 0))
const trendRangeLabel = computed(() => {
  const first = trendPoints.value[0]?.label ?? ''
  const last = trendPoints.value[trendPoints.value.length - 1]?.label ?? ''
  return `${first} ~ ${last}`
})

const compositionTypes = [
  { type: 'RECHARGE', color: 'var(--charge)' },
  { type: 'PAYMENT', color: 'var(--ion)' },
  { type: 'REFUND', color: 'var(--amber)' },
  { type: 'ADJUST', color: 'var(--perilla)' }
]
const composition = computed(() => {
  const end = dataEnd.value.getTime()
  const start = end - 90 * 86400000
  const totals = new Map(compositionTypes.map((item) => [item.type, 0]))
  txItems.value.forEach((item) => {
    const time = new Date(item.createdAt).getTime()
    if (!Number.isFinite(time) || time < start || time > end) return
    if (!totals.has(item.bizType)) return
    totals.set(item.bizType, totals.get(item.bizType) + Math.abs(Number(item.amount) || 0))
  })
  const total = [...totals.values()].reduce((sum, value) => sum + value, 0)
  return {
    total,
    items: compositionTypes.map((item) => {
      const value = totals.get(item.type)
      return {
        ...item,
        label: bizTypeMeta(item.type).label,
        value,
        percent: total ? (value / total) * 100 : 0
      }
    })
  }
})

const recentTx = computed(() => txItems.value.slice(0, 5))
const activeVehicles = computed(() => (vehiclesData.value?.items ?? []).filter((vehicle) => vehicle.status === 'ACTIVE').slice(0, 3))

const couponSummary = computed(() => {
  const items = couponsData.value?.items ?? []
  return {
    usable: items.filter((item) => item.status === 'UNUSED').length,
    used: items.filter((item) => item.status === 'USED').length,
    partial: (couponsData.value?.total ?? 0) > items.length
  }
})

function relatedText(item) {
  if (!item.orderId && !item.paymentId) return '—'
  const parts = []
  if (item.orderId) parts.push(`订单 ${item.orderId}`)
  if (item.paymentId) parts.push(`支付 ${item.paymentId}`)
  return parts.join(' / ')
}

function openDetail(item) {
  selectedTx.value = item
  detailOpen.value = true
}

function loadAll() {
  loadProfile()
  loadWallet()
  loadVehicles()
  loadCoupons()
  loadTransactions()
}

function onRecharged() {
  loadWallet()
  loadTransactions()
  loadCoupons()
}

onMounted(loadAll)
</script>

<template>
  <div class="page-head">
    <div>
      <h1>控制台</h1>
      <p class="page-sub">{{ subtitle }}</p>
    </div>
    <div class="page-actions">
      <span class="today">{{ todayLabel }}</span>
      <button class="btn btn-amber" type="button" @click="rechargeOpen = true">
        <AppIcon name="plus" :size="16" />演示充值
      </button>
    </div>
  </div>

  <div class="grid">
    <div class="panel s7">
      <div class="panel-head">
        <span class="panel-title">钱包能量 · 可用占比</span>
        <span class="lamp" :style="{ color: walletStatusColor }"><i />账户 {{ walletData?.status ?? '…' }}</span>
      </div>
      <div v-if="walletLoading" class="skeleton">
        <div class="sk lg w100" />
        <div class="sk w60" />
        <div class="sk w80" />
      </div>
      <StateBlock v-else-if="walletError" kind="error" :title="errorTitle(walletError)" :message="errorMessage(walletError)"
        action-label="重试" @action="loadWallet" />
      <div v-else class="energy">
        <SocMeter :percent="socPercent" />
        <div class="ledger">
          <div>
            <div class="ll">账户余额</div>
            <div class="lv">¥{{ money(balance) }}</div>
          </div>
          <div>
            <div class="ll">冻结金额</div>
            <div class="lv warn">¥{{ money(frozen) }}</div>
          </div>
          <div>
            <div class="ll">可用金额</div>
            <div class="lv pos">¥{{ money(available) }}</div>
          </div>
        </div>
      </div>
    </div>

    <div class="panel s5">
      <div class="panel-head">
        <span class="panel-title">本月充电</span>
        <span class="panel-hint">{{ chargingMonthKey }}</span>
      </div>
      <div v-if="txLoading" class="skeleton">
        <div class="sk lg w40" />
        <div class="sk w80" />
        <div class="sk lg w100" />
      </div>
      <StateBlock v-else-if="txError" kind="error" :title="errorTitle(txError)" :message="errorMessage(txError)"
        action-label="重试" @action="loadTransactions" />
      <template v-else>
        <div class="metric disp">¥{{ money(monthPaid) }}</div>
        <div class="metric-row">
          <div class="m">
            <div class="ml">近 30 天</div>
            <div class="mv">¥{{ money(trendTotal) }}</div>
          </div>
          <div class="m">
            <div class="ml">环比</div>
            <div class="mv delta" :class="monthDeltaClass">{{ monthDeltaText }}</div>
          </div>
          <div class="m">
            <div class="ml">订单</div>
            <div class="mv">{{ monthOrders }} 笔</div>
          </div>
        </div>
        <div class="bars">
          <div v-for="bar in monthBars" :key="bar.key" class="bar" :class="{ cur: bar.current }"
            :style="{ height: bar.height }" :title="`${bar.label} ¥${money(bar.value)}`" />
        </div>
        <div class="bar-axis">
          <span v-for="bar in monthBars" :key="`axis-${bar.key}`" :class="{ cur: bar.current }">{{ bar.label }}</span>
        </div>
      </template>
    </div>

    <div class="panel s8">
      <div class="panel-head">
        <span class="panel-title">近 30 天充电金额</span>
        <span class="panel-hint">单位 元 · 截至 {{ trendRangeLabel.split(' ~ ')[1] }}</span>
      </div>
      <div v-if="txLoading" class="skeleton">
        <div class="sk lg w100" />
        <div class="sk w80" />
      </div>
      <StateBlock v-else-if="txError" kind="error" :title="errorTitle(txError)" :message="errorMessage(txError)"
        action-label="重试" @action="loadTransactions" />
      <StateBlock v-else-if="!trendHasData" title="该区间暂无付款流水"
        message="完成充电付款后，这里会显示每日金额趋势。" icon="wallet" />
      <template v-else>
        <TrendChart :points="trendPoints" />
        <div class="chart-meta">
          <span>{{ trendRangeLabel }}</span>
          <span>合计 ¥{{ money(trendTotal) }}</span>
        </div>
      </template>
    </div>

    <div class="panel s4">
      <div class="panel-head">
        <span class="panel-title">流水构成</span>
        <span class="panel-hint">近 90 天 · 绝对值</span>
      </div>
      <div v-if="txLoading" class="skeleton">
        <div class="sk lg w100" />
        <div class="sk w80" />
        <div class="sk w60" />
      </div>
      <StateBlock v-else-if="txError" kind="error" :title="errorTitle(txError)" :message="errorMessage(txError)"
        action-label="重试" @action="loadTransactions" />
      <template v-else>
        <div class="flowbar">
          <span v-for="item in composition.items" :key="item.type"
            :style="{ width: `${composition.total ? item.percent : 0}%`, background: item.color }" />
        </div>
        <div class="legend">
          <div v-for="item in composition.items" :key="`legend-${item.type}`" class="legend-row">
            <span class="legend-dot" :style="{ background: item.color }" />{{ item.label }}
            <span class="lv" :class="{ zero: !item.value }">¥{{ money(item.value) }}</span>
            <span class="lp">{{ Math.round(item.percent) }}%</span>
          </div>
        </div>
        <p v-if="!composition.total" class="mini-note" style="margin-top: 10px">该区间暂无流水，暂无法计算构成。</p>
      </template>
      <div style="margin-top: 18px; padding-top: 16px; border-top: 1px solid var(--rule)">
        <div class="metric-label">优惠券</div>
        <div v-if="couponsLoading" class="skeleton" style="margin-top: 8px">
          <div class="sk lg w40" />
        </div>
        <div v-else-if="couponsError" class="mini-note" style="margin-top: 6px">优惠券统计暂不可用。</div>
        <div v-else style="display: flex; align-items: baseline; gap: .5rem; margin-top: 6px">
          <span class="metric disp" style="font-size: 26px">{{ couponSummary.usable }}{{ couponSummary.partial ? '+' : '' }}</span>
          <span class="muted" style="font-size: 12.5px">张可用 · 已用 {{ couponSummary.used }} 张</span>
        </div>
      </div>
    </div>

    <div class="panel s7">
      <div class="panel-head">
        <span class="panel-title">最近流水</span>
        <RouterLink class="link-btn" :to="{ name: 'wallet' }">查看全部 →</RouterLink>
      </div>
      <div v-if="txLoading" class="skeleton">
        <div class="sk w100" />
        <div class="sk w100" />
        <div class="sk w100" />
        <div class="sk w80" />
      </div>
      <StateBlock v-else-if="txError" kind="error" :title="errorTitle(txError)" :message="errorMessage(txError)"
        action-label="重试" @action="loadTransactions" />
      <StateBlock v-else-if="!recentTx.length" title="暂无流水"
        message="演示充值或完成充电后产生流水，这里按创建时间倒序显示。" icon="wallet" />
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr><th>时间</th><th>类型</th><th class="num">金额</th><th class="num">余额后</th><th>关联</th><th></th></tr>
          </thead>
          <tbody>
            <tr v-for="item in recentTx" :key="item.id">
              <td class="mono cell-sub">{{ dateTime(item.createdAt) }}</td>
              <td><span class="badge" :class="bizTypeMeta(item.bizType).tone">{{ bizTypeMeta(item.bizType).label }}</span></td>
              <td class="num mono" :class="Number(item.amount) > 0 ? 'amt-pos' : 'amt-neg'">{{ signedMoney(item.amount) }}</td>
              <td class="num mono">¥{{ money(item.balanceAfter) }}</td>
              <td class="mono cell-sub">{{ relatedText(item) }}</td>
              <td class="cell-actions"><button class="link-btn" type="button" @click="openDetail(item)">详情</button></td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="panel s5">
      <div class="panel-head">
        <span class="panel-title">我的车辆</span>
        <RouterLink class="link-btn" :to="{ name: 'vehicles' }">管理 →</RouterLink>
      </div>
      <div v-if="vehiclesLoading" class="skeleton">
        <div class="sk lg w100" />
        <div class="sk lg w100" />
      </div>
      <StateBlock v-else-if="vehiclesError" kind="error" :title="errorTitle(vehiclesError)" :message="errorMessage(vehiclesError)"
        action-label="重试" @action="loadVehicles" />
      <StateBlock v-else-if="!activeVehicles.length" title="暂无绑定中的车辆"
        message="绑定车辆后可查看电池容量与充电接口信息。" icon="vehicles" />
      <div v-else class="veh-list">
        <VehicleCard v-for="vehicle in activeVehicles" :key="vehicle.bindingId ?? vehicle.id" :vehicle="vehicle" />
      </div>
    </div>
  </div>

  <BaseDrawer :open="detailOpen" title="流水详情" @close="detailOpen = false">
    <template v-if="selectedTx">
      <dl class="kv">
        <dt>流水号</dt>
        <dd class="mono">{{ selectedTx.id }}</dd>
        <dt>业务类型</dt>
        <dd>
          <span class="badge" :class="bizTypeMeta(selectedTx.bizType).tone">
            {{ bizTypeMeta(selectedTx.bizType).label }} {{ selectedTx.bizType }}
          </span>
        </dd>
        <dt>金额</dt>
        <dd class="mono" :class="Number(selectedTx.amount) > 0 ? 'amt-pos' : 'amt-neg'">{{ signedMoney(selectedTx.amount) }}</dd>
        <dt>变动后余额</dt>
        <dd class="mono">¥{{ money(selectedTx.balanceAfter) }}</dd>
        <dt>关联订单</dt>
        <dd class="mono">{{ selectedTx.orderId ?? '—' }}</dd>
        <dt>关联支付</dt>
        <dd class="mono">{{ selectedTx.paymentId ?? '—' }}</dd>
        <dt>退款记录</dt>
        <dd class="mono">{{ selectedTx.paymentRefundId ?? '—' }}</dd>
        <dt>外部交易号</dt>
        <dd class="mono">{{ selectedTx.externalTxnNo || '—' }}</dd>
        <dt>幂等键</dt>
        <dd class="mono">{{ selectedTx.idempotencyKey }}</dd>
        <dt>创建时间</dt>
        <dd class="mono">{{ dateTime(selectedTx.createdAt) }}</dd>
        <dt>备注</dt>
        <dd>{{ selectedTx.remark || '—' }}</dd>
      </dl>
      <p class="form-hint" style="margin-top: 18px">流水为追加式幂等记录，不允许覆盖余额；余额以服务端最新核算为准。</p>
    </template>
    <template #foot>
      <button class="btn" type="button" @click="detailOpen = false">关闭</button>
    </template>
  </BaseDrawer>

  <RechargeDrawer :open="rechargeOpen" @close="rechargeOpen = false" @committed="onRecharged" />
</template>
