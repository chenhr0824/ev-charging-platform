<template>
  <section class="billing-page">
    <BillingNav />
    <el-card v-loading="loading" shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <h2>订单 {{ order?.orderNo || '' }}</h2>
            <p class="subtitle">
              <el-tag :type="statusType[order?.status] || 'info'" size="small">
                {{ statusText[order?.status] || order?.status || '-' }}
              </el-tag>
              <span class="gap">创建于 {{ formatTime(order?.createdAt) }}</span>
            </p>
          </div>
          <div class="actions">
            <template v-if="canManage && order?.status === 'CHARGING'">
              <el-button @click="recordMeter">录入累计电量</el-button>
              <el-button @click="disconnect">报告断连</el-button>
            </template>
            <el-button v-if="order?.status === 'CHARGING'" type="warning" @click="stop">结束充电</el-button>
            <el-button v-if="order?.status === 'CHARGING'" @click="cancelVisible = true">取消订单</el-button>
            <el-button v-if="order?.status === 'PENDING_PAYMENT'" type="primary" @click="openPay">
              {{ canManage ? '订单收款' : '余额支付' }}
            </el-button>
            <template v-if="canManage && order?.status === 'REVIEWING'">
              <el-button type="success" @click="review('APPROVE')">复核通过</el-button>
              <el-button type="danger" @click="review('REJECT')">驳回</el-button>
            </template>
            <el-button @click="$router.push('/orders')">返回列表</el-button>
          </div>
        </div>
      </template>

      <el-descriptions :column="3" border>
        <el-descriptions-item label="订单号">{{ order?.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="用户 ID">{{ order?.userId }}</el-descriptions-item>
        <el-descriptions-item label="车辆 ID">{{ order?.vehicleId }}</el-descriptions-item>
        <el-descriptions-item label="充电枪 ID">{{ order?.gunId }}</el-descriptions-item>
        <el-descriptions-item label="场站 ID">{{ order?.stationIdSnapshot }}</el-descriptions-item>
        <el-descriptions-item label="运营商 ID">{{ order?.operatorIdSnapshot }}</el-descriptions-item>
        <el-descriptions-item label="开始时间">{{ formatTime(order?.startTime) }}</el-descriptions-item>
        <el-descriptions-item label="结束时间">{{ formatTime(order?.endTime) }}</el-descriptions-item>
        <el-descriptions-item label="充电电量">{{ order?.energyKwh }} kWh</el-descriptions-item>
        <el-descriptions-item label="订单金额">{{ order?.totalAmount }}</el-descriptions-item>
        <el-descriptions-item label="优惠金额">{{ order?.discountAmount }}</el-descriptions-item>
        <el-descriptions-item label="应付金额">{{ order?.payableAmount }}</el-descriptions-item>
        <el-descriptions-item label="已付金额">{{ order?.paidAmount }}</el-descriptions-item>
        <el-descriptions-item label="退款金额">{{ order?.refundAmount }}</el-descriptions-item>
        <el-descriptions-item label="待付金额">{{ order?.remainingPayableAmount }}</el-descriptions-item>
      </el-descriptions>

      <el-alert
        v-if="order?.status === 'REVIEWING'"
        class="notice"
        type="warning"
        :closable="false"
        title="缺少有效计费规则或计费异常，已转入待复核"
        description="复核通过时后端会重新按当前规则计价并生成分段明细。"
      />
      <el-alert
        v-if="order?.status === 'PENDING_PAYMENT'"
        class="notice"
        type="info"
        :closable="false"
        title="待支付"
        :description="`当前待付 ${order?.remainingPayableAmount} 元，支持余额分次支付，付清后订单自动转为已支付。`"
      />
    </el-card>

    <el-card shadow="never" class="block">
      <template #header><h3>分段计费明细</h3></template>
      <el-table :data="details" border stripe empty-text="暂无计费明细">
        <el-table-column prop="segmentNo" label="段" width="60" />
        <el-table-column label="时段" width="90">
          <template #default="{ row }">{{ periodText[row.timeType] || row.timeType }}</template>
        </el-table-column>
        <el-table-column label="开始" min-width="160">
          <template #default="{ row }">{{ formatTime(row.segmentStartAt) }}</template>
        </el-table-column>
        <el-table-column label="结束" min-width="160">
          <template #default="{ row }">{{ formatTime(row.segmentEndAt) }}</template>
        </el-table-column>
        <el-table-column prop="energyKwh" label="电量 kWh" width="100" />
        <el-table-column prop="electricityPriceSnapshot" label="电价" width="90" />
        <el-table-column prop="serviceFeeModeSnapshot" label="服务费方式" width="110" />
        <el-table-column prop="serviceFeePriceSnapshot" label="服务费单价" width="110" />
        <el-table-column prop="electricityAmount" label="电费" width="90" />
        <el-table-column prop="serviceFeeAmount" label="服务费" width="90" />
        <el-table-column prop="totalAmount" label="小计" width="90" />
      </el-table>
    </el-card>

    <el-card shadow="never" class="block">
      <template #header><h3>支付记录</h3></template>
      <el-table :data="payments" border stripe empty-text="暂无支付记录">
        <el-table-column prop="paymentNo" label="支付流水号" min-width="170" />
        <el-table-column prop="channel" label="渠道" width="110" />
        <el-table-column prop="transactionNo" label="交易号" min-width="160" />
        <el-table-column prop="amount" label="金额" width="100" />
        <el-table-column label="支付时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.paidAt) }}</template>
        </el-table-column>
        <el-table-column v-if="canManage" label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="danger" @click="openRefund(row)">退款</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="block">
      <template #header><h3>退款记录</h3></template>
      <el-table :data="refunds" border stripe empty-text="暂无退款记录">
        <el-table-column prop="refundNo" label="退款单号" min-width="170" />
        <el-table-column prop="paymentId" label="支付 ID" width="100" />
        <el-table-column prop="amount" label="金额" width="100" />
        <el-table-column prop="status" label="状态" width="110" />
        <el-table-column label="完成时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.completedAt) }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="原因" min-width="160" />
      </el-table>
    </el-card>

    <el-dialog v-model="payVisible" :title="canManage ? '订单收款' : '余额支付'" width="26rem">
      <el-form label-width="6rem">
        <el-form-item label="支付流水号">
          <el-input v-model="payForm.paymentNo" />
        </el-form-item>
        <el-form-item v-if="canManage" label="收款渠道">
          <el-select v-model="payForm.channel" style="width: 100%">
            <el-option label="现金" value="CASH" />
            <el-option label="余额" value="BALANCE" />
          </el-select>
        </el-form-item>
        <el-form-item label="支付金额">
          <el-input-number v-model="payForm.amount" :min="0.01" :precision="2" :step="1" />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">
        {{ canManage ? '员工可登记现金或余额收款；余额渠道会扣减车主钱包。' : '支付成功后可在会员钱包中查看此次扣款。' }}
      </p>
      <template #footer>
        <el-button @click="payVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="pay">确认支付</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="refundVisible" title="订单退款" width="26rem">
      <el-form label-width="6rem">
        <el-form-item label="退款金额">
          <el-input-number v-model="refundForm.amount" :min="0.01" :precision="2" :step="1" />
        </el-form-item>
        <el-form-item label="退款原因">
          <el-input v-model="refundForm.reason" maxlength="255" placeholder="选填" />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">退款以幂等键保证重复提交不会重复退款；退款后不恢复欠费。</p>
      <template #footer>
        <el-button @click="refundVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="refund">确认退款</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="cancelVisible" title="取消订单" width="26rem">
      <el-form label-width="6rem">
        <el-form-item label="取消原因">
          <el-input v-model="cancelReason" maxlength="255" placeholder="请填写取消原因" />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">仅充电中、无电量且无支付记录的订单可以取消。</p>
      <template #footer>
        <el-button @click="cancelVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="cancel">确认取消</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ElAlert, ElButton, ElCard, ElDescriptions, ElDescriptionsItem, ElDialog, ElForm,
  ElFormItem, ElInput, ElInputNumber, ElMessage, ElMessageBox, ElOption, ElSelect,
  ElTable, ElTableColumn, ElTag
} from 'element-plus'
import { actor } from '../../session'
import BillingNav from '../../components/billing/BillingNav.vue'
import {
  cancelOrder, getOrder, listBillingDetails, listPayments, listRefunds,
  payOrder, refundPayment, reviewOrder, stopOrder, reportMeter, disconnectOrder
} from '../../api/billing'

const canManage = computed(() => actor.value?.permissions?.includes('billing:manage'))
const route = useRoute()
const router = useRouter()
const orderId = computed(() => route.params.orderId)
const statusText = {
  CHARGING: '充电中',
  PENDING_PAYMENT: '待支付',
  PAID: '已支付',
  CANCELLED: '已取消',
  REVIEWING: '待复核'
}
const statusType = {
  CHARGING: 'warning',
  PENDING_PAYMENT: 'danger',
  PAID: 'success',
  CANCELLED: 'info',
  REVIEWING: 'warning'
}
const periodText = { PEAK: '峰', VALLEY: '谷', FLAT: '平' }

const order = ref(null)
const details = ref([])
const payments = ref([])
const refunds = ref([])
const loading = ref(false)
const submitting = ref(false)
const payVisible = ref(false)
const refundVisible = ref(false)
const cancelVisible = ref(false)
const cancelReason = ref('用户取消')
const payForm = reactive({ paymentNo: '', channel: 'BALANCE', amount: 0.01 })
const refundForm = reactive({ paymentId: null, idempotencyKey: '', amount: 0.01, reason: '' })

function formatTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '-'
}

function newPaymentNo() {
  return `UI-${Date.now()}-${Math.random().toString(36).slice(2, 6).toUpperCase()}`
}

async function load() {
  loading.value = true
  try {
    const [detail, segments, pays, refundRows] = await Promise.all([
      getOrder(orderId.value),
      listBillingDetails(orderId.value, { page: 1, pageSize: 100 }),
      listPayments(orderId.value, { page: 1, pageSize: 100 }),
      listRefunds(orderId.value, { page: 1, pageSize: 100 })
    ])
    order.value = detail
    details.value = segments.items
    payments.value = pays.items
    refunds.value = refundRows.items
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

function openPay() {
  payForm.paymentNo = newPaymentNo()
  payForm.channel = canManage.value ? 'CASH' : 'BALANCE'
  payForm.amount = Number(order.value.remainingPayableAmount || 0) || 0.01
  payVisible.value = true
}

async function pay() {
  submitting.value = true
  try {
    await payOrder(orderId.value, {
      paymentNo: payForm.paymentNo,
      channel: payForm.channel,
      amount: payForm.amount
    })
    ElMessage.success('支付成功')
    payVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

function openRefund(row) {
  refundForm.paymentId = row.id
  refundForm.amount = Number(row.amount || 0)
  refundForm.reason = ''
  refundForm.idempotencyKey = `UIREF-${row.id}-${Date.now()}`
  refundVisible.value = true
}

async function refund() {
  submitting.value = true
  try {
    await refundPayment(refundForm.paymentId, {
      idempotencyKey: refundForm.idempotencyKey,
      amount: refundForm.amount,
      reason: refundForm.reason || undefined
    })
    ElMessage.success('退款已受理')
    refundVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

async function recordMeter() {
  try {
    const { value } = await ElMessageBox.prompt('本次充电累计电量（kWh）', '录入电表读数', {
      inputPattern: /^\d{1,7}(\.\d{1,3})?$/, inputErrorMessage: '请输入非负电量，最多保留三位小数'
    })
    await reportMeter(orderId.value, { energyKwh: value, collectedAt: new Date().toISOString() })
    await load()
  } catch (error) { if (error instanceof Error) ElMessage.error(error.message) }
}

async function disconnect() {
  try {
    await ElMessageBox.confirm('结束本次充电，并将末次电量与费用送交复核？', '报告设备断连')
    await disconnectOrder(orderId.value)
    await load()
  } catch (error) { if (error instanceof Error) ElMessage.error(error.message) }
}

async function stop() {
  try {
    await ElMessageBox.confirm('结束充电后将按实际时长与当前规则生成计费明细，确定继续？', '结束充电')
  } catch {
    return
  }
  submitting.value = true
  try {
    await stopOrder(orderId.value, {})
    ElMessage.success('已结束充电并完成计价')
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

async function cancel() {
  submitting.value = true
  try {
    await cancelOrder(orderId.value, { reason: cancelReason.value })
    ElMessage.success('订单已取消')
    cancelVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

async function review(decision) {
  let comment = ''
  try {
    const result = await ElMessageBox.prompt(
      decision === 'APPROVE' ? '复核通过后将按当前规则重新计价。' : '请填写驳回原因。',
      decision === 'APPROVE' ? '复核通过' : '驳回订单',
      { inputPlaceholder: '备注（选填）', inputValue: '' }
    )
    comment = result.value || ''
  } catch {
    return
  }
  submitting.value = true
  try {
    await reviewOrder(orderId.value, { decision, comment })
    ElMessage.success('复核已处理')
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.billing-page { margin: 0 auto; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; }
h2 { margin: 0 0 0.35rem; }
h3 { margin: 0; font-size: 1rem; }
.subtitle { margin: 0; color: #667; font-size: 0.85rem; }
.gap { margin-left: 0.6rem; }
.actions { display: flex; gap: 0.5rem; flex-wrap: wrap; justify-content: flex-end; }
.block { margin-top: 1rem; }
.notice { margin-top: 1rem; }
.dialog-hint { color: #667; font-size: 0.8rem; line-height: 1.6; }
</style>
