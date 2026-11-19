<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import RechargeDrawer from '../../components/RechargeDrawer.vue'
import StateBlock from '../../components/StateBlock.vue'
import { getWallet, getWalletTransactions } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData, payload } from '../../utils/api.js'
import { errorMessage, errorTitle } from '../../utils/apiError.js'
import { bizTypeMeta, bizTypeOptions } from '../../utils/labels.js'
import { dateTime, fromShanghaiInput, money, signedMoney } from '../../utils/format.js'

const page = ref(1)
const pageSize = 10
const filters = reactive({ bizType: '', from: '', to: '' })
const applied = ref({ bizType: '', from: '', to: '' })
const filterError = ref('')
const pendingRows = ref([])
const rechargeOpen = ref(false)
const detailOpen = ref(false)
const selectedTx = ref(null)

const { data: walletData, loading: walletLoading, error: walletError, load: loadWallet } = useResource(() => getWallet().then(payload))
const { data: listData, loading: listLoading, error: listError, load: loadList } = useResource((params) => getWalletTransactions(params).then(pageData))

const balance = computed(() => Number(walletData.value?.balance ?? 0))
const frozen = computed(() => Number(walletData.value?.frozenAmount ?? 0))
const available = computed(() => Number(walletData.value?.availableAmount ?? 0))
const total = computed(() => listData.value?.total ?? 0)
const items = computed(() => listData.value?.items ?? [])
const displayItems = computed(() => (page.value === 1 ? [...pendingRows.value, ...items.value] : items.value))

function startIso(value) {
  return value ? fromShanghaiInput(`${value}T00:00`) : undefined
}

function endIso(value) {
  if (!value) return undefined
  const date = new Date(`${value}T00:00:00+08:00`)
  if (Number.isNaN(date.getTime())) return undefined
  date.setUTCDate(date.getUTCDate() + 1)
  return date.toISOString()
}

function loadPage() {
  const params = { page: page.value, pageSize }
  if (applied.value.bizType) params.bizType = applied.value.bizType
  const from = startIso(applied.value.from)
  const to = endIso(applied.value.to)
  if (from) params.from = from
  if (to) params.to = to
  loadList(params)
}

function query() {
  filterError.value = ''
  if (filters.from && filters.to && filters.from > filters.to) {
    filterError.value = '起始日期不能晚于结束日期。'
    return
  }
  applied.value = { bizType: filters.bizType, from: filters.from, to: filters.to }
  page.value = 1
  loadPage()
}

function reset() {
  filters.bizType = ''
  filters.from = ''
  filters.to = ''
  filterError.value = ''
  applied.value = { bizType: '', from: '', to: '' }
  page.value = 1
  loadPage()
}

function changePage(next) {
  page.value = next
  loadPage()
}

function openDetail(item) {
  selectedTx.value = item
  detailOpen.value = true
}

function relatedText(item) {
  if (!item.orderId && !item.paymentId) return '—'
  const parts = []
  if (item.orderId) parts.push(`订单 ${item.orderId}`)
  if (item.paymentId) parts.push(`支付 ${item.paymentId}`)
  return parts.join(' / ')
}

function onPending(recharge) {
  pendingRows.value = pendingRows.value.filter((row) => row.idempotencyKey !== recharge.idempotencyKey)
  pendingRows.value.unshift({
    ...recharge,
    id: `pending-${recharge.idempotencyKey}`,
    bizType: 'RECHARGE',
    balanceAfter: null,
    orderId: null,
    paymentId: null,
    paymentRefundId: null,
    externalTxnNo: null,
    remark: '演示充值（模拟）'
  })
}

function onCancelled(recharge) {
  pendingRows.value = pendingRows.value.filter((row) => row.idempotencyKey !== recharge.idempotencyKey)
}

function onCommitted() {
  pendingRows.value = []
  page.value = 1
  loadWallet()
  loadPage()
}

onMounted(() => {
  loadWallet()
  loadPage()
})
</script>

<template>
  <div class="page-head">
    <div>
      <h1>我的钱包</h1>
      <p class="page-sub">流水按创建时间倒序、带符号金额；充值/退款为正、付款为负，追加式幂等记录不可覆盖余额。</p>
    </div>
    <div class="page-actions">
      <button class="btn btn-amber" type="button" @click="rechargeOpen = true">
        <AppIcon name="plus" :size="16" />演示充值 · 模拟入账
      </button>
    </div>
  </div>

  <div class="grid" style="margin-bottom: 18px">
    <div v-if="walletError" class="panel s12">
      <StateBlock kind="error" :title="errorTitle(walletError)" :message="errorMessage(walletError)"
        action-label="重试" @action="loadWallet" />
    </div>
    <template v-else>
      <div class="panel s4">
        <div class="metric-label">账户余额</div>
        <div v-if="walletLoading" class="skeleton" style="margin-top: 8px"><div class="sk lg w60" /></div>
        <div v-else class="metric disp" style="margin-top: 6px">¥{{ money(balance) }}</div>
      </div>
      <div class="panel s4">
        <div class="metric-label">冻结金额</div>
        <div v-if="walletLoading" class="skeleton" style="margin-top: 8px"><div class="sk lg w60" /></div>
        <div v-else class="metric disp" style="margin-top: 6px; color: var(--warn)">¥{{ money(frozen) }}</div>
      </div>
      <div class="panel s4">
        <div class="metric-label">可用金额</div>
        <div v-if="walletLoading" class="skeleton" style="margin-top: 8px"><div class="sk lg w60" /></div>
        <div v-else class="metric disp" style="margin-top: 6px; color: var(--charge-600)">¥{{ money(available) }}</div>
      </div>
    </template>
  </div>

  <div class="panel">
    <div class="panel-head">
      <span class="panel-title">流水明细</span>
      <span class="panel-hint">追加式幂等记录 · 按 createdAt 倒序</span>
    </div>
    <div class="toolbar">
      <div class="field">
        <label for="tx-type">业务类型</label>
        <select id="tx-type" v-model="filters.bizType" class="control">
          <option v-for="option in bizTypeOptions" :key="option.value" :value="option.value">{{ option.label }}</option>
        </select>
      </div>
      <div class="field">
        <label for="tx-from">起始日期</label>
        <input id="tx-from" v-model="filters.from" class="control" type="date" />
      </div>
      <div class="field">
        <label for="tx-to">结束日期</label>
        <input id="tx-to" v-model="filters.to" class="control" type="date" />
      </div>
      <div class="grow" />
      <button class="btn btn-primary" type="button" @click="query"><AppIcon name="search" :size="15" />查询</button>
      <button class="btn" type="button" @click="reset">重置</button>
      <p v-if="filterError" class="form-error toolbar-error" role="alert">{{ filterError }}</p>
    </div>

    <div v-if="listLoading" class="skeleton sk-rows">
      <div class="sk" />
      <div class="sk" />
      <div class="sk" />
      <div class="sk" />
      <div class="sk" />
    </div>
    <StateBlock v-else-if="listError" kind="error" :title="errorTitle(listError)" :message="errorMessage(listError)"
      action-label="重试" @action="loadPage" />
    <template v-else>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>时间</th>
              <th>类型</th>
              <th class="num">金额</th>
              <th class="num">余额后</th>
              <th>关联订单 / 支付</th>
              <th>幂等键</th>
              <th>备注</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in displayItems" :key="item.id" :class="{ 'is-pending-row': item.pending }">
              <td class="mono cell-sub">{{ dateTime(item.createdAt) }}</td>
              <td>
                <span class="badge" :class="bizTypeMeta(item.bizType).tone">{{ bizTypeMeta(item.bizType).label }}</span>
                <span v-if="item.pending" class="badge b-warn" style="margin-left: 4px">待入账</span>
              </td>
              <td class="num mono" :class="Number(item.amount) > 0 ? 'amt-pos' : 'amt-neg'">{{ signedMoney(item.amount) }}</td>
              <td class="num mono">{{ item.balanceAfter === null ? '—' : `¥${money(item.balanceAfter)}` }}</td>
              <td class="mono cell-sub">{{ relatedText(item) }}</td>
              <td class="mono cell-sub"><span class="truncate" :title="item.idempotencyKey">{{ item.idempotencyKey }}</span></td>
              <td class="cell-sub">{{ item.remark || '—' }}</td>
              <td class="cell-actions">
                <button class="link-btn" type="button" :disabled="item.pending" @click="openDetail(item)">详情</button>
              </td>
            </tr>
            <tr v-if="!displayItems.length" class="table-empty">
              <td colspan="8">
                <StateBlock title="没有匹配的流水" message="调整业务类型或日期区间后重试。" icon="wallet" />
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <PagerBar :total="total" :page="page" :page-size="pageSize" @change="changePage" />
    </template>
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

  <RechargeDrawer :open="rechargeOpen" @close="rechargeOpen = false" @pending="onPending"
    @cancelled="onCancelled" @committed="onCommitted" />
</template>
