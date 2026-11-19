<script setup>
import { ref, watch } from 'vue'
import BaseDrawer from './BaseDrawer.vue'
import { createDemoRecharge } from '../api/membership.js'
import { dismissToast, showToast } from '../composables/useToast.js'
import { errorMessage } from '../utils/apiError.js'
import { idempotencyKey, money, moneyInput } from '../utils/format.js'

const props = defineProps({
  open: { type: Boolean, default: false }
})
const emit = defineEmits(['close', 'pending', 'committed', 'cancelled'])

const amount = ref('200.00')
const key = ref(idempotencyKey('rc-demo'))
const error = ref('')
let timer = null
let pendingPayload = null

watch(() => props.open, (open) => {
  if (open) {
    amount.value = '200.00'
    key.value = idempotencyKey('rc-demo')
    error.value = ''
  }
})

function cancelWindow() {
  if (!timer) return
  clearTimeout(timer)
  timer = null
  if (pendingPayload) emit('cancelled', pendingPayload)
  pendingPayload = null
  showToast('已撤销本次演示充值（未提交）')
}

async function commit(payload, toastId) {
  timer = null
  dismissToast(toastId)
  try {
    const { data } = await createDemoRecharge({
      idempotencyKey: payload.idempotencyKey,
      amount: payload.amount
    })
    emit('committed', data.data)
    showToast(`演示充值 ¥${money(payload.amount)} 已入账（模拟）`)
  } catch (caught) {
    emit('cancelled', payload)
    showToast(`演示充值失败：${errorMessage(caught)}`)
  } finally {
    pendingPayload = null
  }
}

function submit() {
  error.value = ''
  const value = moneyInput(amount.value)
  if (!value) {
    error.value = '请输入大于 0 且最多两位小数的金额。'
    return
  }
  const keyValue = String(key.value ?? '').trim()
  if (!keyValue || keyValue.length > 80) {
    error.value = '幂等键须为 1–80 个字符。'
    return
  }
  const payload = {
    amount: value,
    idempotencyKey: keyValue,
    createdAt: new Date().toISOString(),
    pending: true
  }
  emit('pending', payload)
  emit('close')
  pendingPayload = payload
  const toastId = showToast(`演示充值 ¥${money(value)} 待入账（模拟），4 秒内可撤销`, {
    actionLabel: '撤销',
    duration: 9000,
    onAction: cancelWindow
  })
  timer = setTimeout(() => commit(payload, toastId), 4000)
}
</script>

<template>
  <BaseDrawer :open="open" title="演示充值 · 模拟入账" @close="emit('close')">
    <p class="recharge-note">仅用于隔离演示库，不涉及真实收款。提交后 4 秒内可撤销，随后追加一条幂等 RECHARGE 流水。</p>
    <div class="form-grid">
      <div class="field">
        <label for="recharge-amount">充值金额（元）</label>
        <input id="recharge-amount" v-model="amount" class="control mono" inputmode="decimal" data-autofocus
          autocomplete="off" />
      </div>
      <div class="field">
        <label for="recharge-key">幂等键</label>
        <input id="recharge-key" v-model="key" class="control mono" maxlength="80" autocomplete="off" />
      </div>
      <p class="form-hint">同一幂等键与金额重复提交只会入账一次；同键不同金额会被服务端拒绝。</p>
      <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="emit('close')">取消</button>
      <button class="btn btn-amber" type="button" @click="submit">确认充值</button>
    </template>
  </BaseDrawer>
</template>
