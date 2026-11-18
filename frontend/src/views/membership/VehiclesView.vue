<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import VehicleCard from '../../components/VehicleCard.vue'
import { bindVehicle, getVehicles, unbindVehicle } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData } from '../../utils/api.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { dismissToast, showToast } from '../../composables/useToast.js'

const page = ref(1)
const pageSize = 10
const { data, loading, error, load } = useResource((params) => getVehicles(params).then(pageData))
const vehicles = computed(() => data.value?.items ?? [])
const total = computed(() => data.value?.total ?? 0)

const bindOpen = ref(false)
const bindError = ref('')
const binding = ref(false)
const form = reactive({
  plateNo: '',
  model: '',
  batteryCapacityKwh: '',
  maxChargePowerKw: '',
  fastChargeSupported: true
})

const confirmOpen = ref(false)
const target = ref(null)
const timers = new Map()

function loadPage() {
  load({ page: page.value, pageSize })
}

function changePage(next) {
  page.value = next
  loadPage()
}

function openBind() {
  form.plateNo = ''
  form.model = ''
  form.batteryCapacityKwh = ''
  form.maxChargePowerKw = ''
  form.fastChargeSupported = true
  bindError.value = ''
  bindOpen.value = true
}

function positiveDecimal(value) {
  const text = String(value ?? '').trim()
  if (!/^\d+(\.\d{1,2})?$/.test(text)) return null
  const number = Number(text)
  return number > 0 ? number.toFixed(2) : null
}

async function submitBind() {
  if (binding.value) return
  bindError.value = ''
  const plateNo = form.plateNo.trim()
  const model = form.model.trim()
  if (!plateNo || plateNo.length > 20) {
    bindError.value = '车牌号不能为空，且不超过 20 个字符。'
    return
  }
  if (!model || model.length > 50) {
    bindError.value = '车型不能为空，且不超过 50 个字符。'
    return
  }
  const capacity = positiveDecimal(form.batteryCapacityKwh)
  const power = positiveDecimal(form.maxChargePowerKw)
  if (!capacity) {
    bindError.value = '电池容量须为大于 0、最多两位小数的数字。'
    return
  }
  if (!power) {
    bindError.value = '最大充电功率须为大于 0、最多两位小数的数字。'
    return
  }
  binding.value = true
  try {
    await bindVehicle({
      plateNo,
      model,
      batteryCapacityKwh: capacity,
      maxChargePowerKw: power,
      fastChargeSupported: form.fastChargeSupported
    })
    bindOpen.value = false
    page.value = 1
    loadPage()
    showToast(`车辆 ${plateNo.toUpperCase()} 绑定成功`)
  } catch (caught) {
    bindError.value = fieldError(caught)
  } finally {
    binding.value = false
  }
}

function openUnbind(vehicle) {
  target.value = vehicle
  confirmOpen.value = true
}

function undoUnbind(vehicle) {
  const entry = timers.get(vehicle.bindingId)
  if (!entry) return
  clearTimeout(entry.timer)
  timers.delete(vehicle.bindingId)
  vehicle.status = 'ACTIVE'
  vehicle.pending = false
  showToast(`已撤销解绑 ${vehicle.plateMask}`)
}

async function commitUnbind(vehicle, toastId, previousStatus) {
  timers.delete(vehicle.bindingId)
  dismissToast(toastId)
  try {
    await unbindVehicle(vehicle.bindingId)
    vehicle.pending = false
    vehicle.status = 'ENDED'
    showToast(`解绑已生效：${vehicle.plateMask}`)
    loadPage()
  } catch (caught) {
    vehicle.pending = false
    vehicle.status = previousStatus
    showToast(`解绑失败：${errorMessage(caught)}`)
    loadPage()
  }
}

function confirmUnbind() {
  const vehicle = target.value
  if (!vehicle) return
  confirmOpen.value = false
  const previousStatus = vehicle.status
  vehicle.status = 'ENDED'
  vehicle.pending = true
  const toastId = showToast(`已解绑 ${vehicle.plateMask}，5 秒内可撤销`, {
    actionLabel: '撤销',
    duration: 9000,
    onAction: () => undoUnbind(vehicle)
  })
  const timer = setTimeout(() => commitUnbind(vehicle, toastId, previousStatus), 5000)
  timers.set(vehicle.bindingId, { timer })
}

onMounted(loadPage)
</script>

<template>
  <div class="page-head">
    <div>
      <h1>我的车辆</h1>
      <p class="page-sub">一个用户可绑定多辆车；每辆车最多一个有效绑定，有活动订单时禁止解绑。车牌加密入库、脱敏展示。</p>
    </div>
    <div class="page-actions">
      <button class="btn btn-primary" type="button" @click="openBind"><AppIcon name="plus" :size="16" />绑定车辆</button>
    </div>
  </div>

  <div class="panel">
    <div v-if="loading" class="skeleton">
      <div class="sk lg w100" />
      <div class="sk lg w100" />
      <div class="sk lg w80" />
    </div>
    <StateBlock v-else-if="error" kind="error" :title="errorTitle(error)" :message="errorMessage(error)"
      action-label="重试" @action="loadPage" />
    <StateBlock v-else-if="!vehicles.length" title="尚未绑定车辆"
      message="绑定后可查看车牌、车型、电池容量与充电接口；车牌将以密文入库、脱敏展示。" icon="vehicles"
      action-label="绑定车辆" @action="openBind" />
    <template v-else>
      <div class="veh-list">
        <VehicleCard v-for="vehicle in vehicles" :key="vehicle.bindingId ?? vehicle.id" :vehicle="vehicle">
          <template #actions>
            <button v-if="vehicle.status === 'ACTIVE'" class="btn btn-sm btn-danger" type="button"
              :disabled="vehicle.pending" @click="openUnbind(vehicle)">
              {{ vehicle.pending ? '解绑中…' : '解绑' }}
            </button>
          </template>
        </VehicleCard>
      </div>
      <PagerBar v-if="total > pageSize" :total="total" :page="page" :page-size="pageSize" @change="changePage" />
    </template>
  </div>

  <BaseDrawer :open="bindOpen" title="绑定车辆" @close="bindOpen = false">
    <div class="form-grid">
      <div class="field">
        <label for="vehicle-plate">车牌号</label>
        <input id="vehicle-plate" v-model="form.plateNo" class="control mono" maxlength="20" placeholder="如 京A·D12345"
          data-autofocus autocomplete="off" />
      </div>
      <div class="field">
        <label for="vehicle-model">车型</label>
        <input id="vehicle-model" v-model="form.model" class="control" maxlength="50" placeholder="如 比亚迪 汉EV"
          autocomplete="off" />
      </div>
      <div class="field-row">
        <div class="field">
          <label for="vehicle-capacity">电池容量（kWh）</label>
          <input id="vehicle-capacity" v-model="form.batteryCapacityKwh" class="control mono" inputmode="decimal"
            placeholder="85.40" autocomplete="off" />
        </div>
        <div class="field">
          <label for="vehicle-power">最大充电功率（kW）</label>
          <input id="vehicle-power" v-model="form.maxChargePowerKw" class="control mono" inputmode="decimal"
            placeholder="120.00" autocomplete="off" />
        </div>
      </div>
      <label class="switch">
        <input v-model="form.fastChargeSupported" type="checkbox" />
        <span class="track" />
        <span style="font-size: 13px; font-weight: 600">支持快充（GB/T）</span>
      </label>
      <p class="form-hint">车牌以 AES-GCM 加密入库、HMAC 检索去重；若该车牌已有有效绑定，服务端将返回冲突。</p>
      <p v-if="bindError" class="form-error" role="alert">{{ bindError }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="bindOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="binding" @click="submitBind">
        {{ binding ? '绑定中…' : '确认绑定' }}
      </button>
    </template>
  </BaseDrawer>

  <BaseDrawer :open="confirmOpen" title="解绑车辆" @close="confirmOpen = false">
    <p style="font-size: 13.5px; line-height: 1.75">
      确认解绑 <b class="mono">{{ target?.plateMask }}</b>？确认后车辆先置为已解绑，5 秒内可撤销，随后提交服务端。
    </p>
    <div class="notice warn" style="margin-top: 16px">
      <AppIcon name="alert" :size="16" />
      <span>若该车辆存在进行中订单，服务端会拒绝解绑；失败时界面将自动恢复绑定状态。</span>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="confirmOpen = false">取消</button>
      <button class="btn btn-danger" type="button" @click="confirmUnbind">确认解绑</button>
    </template>
  </BaseDrawer>
</template>
