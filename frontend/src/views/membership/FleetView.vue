<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import {
  getFleet, getFleetMembers, getFleetUsage, updateFleetLimit, updateFleetMemberLimit,
  getFleets, createFleet, openFleetCards, inviteFleetMember, removeFleetMember, transferFleetMember,
  getFleetDriverVehicles, bindFleetDriverVehicle, unbindFleetDriverVehicle, transferFleetDriverVehicle
} from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData, payload } from '../../utils/api.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { commonStatuses } from '../../utils/labels.js'
import { currentPeriod, lastMonths, money, optionalMoneyInput, percent } from '../../utils/format.js'
import { showToast } from '../../composables/useToast.js'
import { actor } from '../../session.js'

const route = useRoute()
const router = useRouter()
const fleetId = computed(() => route.params.fleetId ? String(route.params.fleetId) : '')
const lookup = ref('')
const lookupError = ref('')
const period = ref(currentPeriod())
const periods = lastMonths(6)
const currentPeriodKey = currentPeriod()
const currentUsage = ref(null)
const currentUsageLoading = ref(false)
const currentUsageError = ref(null)
const memberPage = ref(1)
const memberPageSize = 10
const fleetDirectory = ref([])
const lifecycleError = ref('')
const lifecycleBusy = ref(false)
const createName = ref(''), createAccount = ref(''), createLimit = ref('0.00')
const inviteUser = ref(''), cardNames = ref(''), cardPassword = ref('')
const lifecycleOpen = ref(false), lifecycleMode = ref('')
const driver = ref(null), driverVehicles = ref([])
const vehicleForm = reactive({ plateNo: '', model: '', batteryCapacityKwh: '', maxChargePowerKw: '', fastChargeSupported: true })
const platformAdmin = computed(() => actor.value?.roles?.includes('ADMIN') && actor.value?.allOperators)

async function loadDirectory() {
  try { fleetDirectory.value = pageData(await getFleets({ page: 1, pageSize: 100 })).items }
  catch (e) { lifecycleError.value = fieldError(e) }
}
onMounted(loadDirectory)

async function createTeam() {
  const creditLimit = optionalMoneyInput(createLimit.value)
  if (!createName.value.trim() || creditLimit === null || creditLimit === undefined) { lifecycleError.value = '请填写车队名称及非负额度。'; return }
  const body = { fleetName: createName.value.trim(), creditLimit }
  if (platformAdmin.value) body.accountId = createAccount.value.trim()
  lifecycleBusy.value = true; lifecycleError.value = ''
  try { const fleet = payload(await createFleet(body)); await loadDirectory(); await router.push({ name: 'fleet', params: { fleetId: fleet.id } }) }
  catch (e) { lifecycleError.value = fieldError(e) } finally { lifecycleBusy.value = false }
}

function openLifecycle(mode) { lifecycleMode.value = mode; lifecycleError.value = ''; inviteUser.value = ''; cardNames.value = ''; cardPassword.value = ''; lifecycleOpen.value = true }
async function submitLifecycle() {
  if (lifecycleBusy.value) return
  lifecycleBusy.value = true; lifecycleError.value = ''
  try {
    if (lifecycleMode.value === 'invite') {
      await inviteFleetMember(fleetId.value, inviteUser.value.trim()); showToast('邀请已发送，等待会员确认')
    } else {
      const names = cardNames.value.split(/[\s,，]+/).filter(Boolean)
      if (!names.length || names.length > 100 || !cardPassword.value) { lifecycleError.value = '请输入 1–100 个账号和初始密码。'; return }
      await openFleetCards(fleetId.value, names.map(username => ({ username, password: cardPassword.value })))
      cardPassword.value = ''; loadMembersPage(); showToast(`已为 ${names.length} 名成员开卡`)
    }
    lifecycleOpen.value = false
  } catch (e) { lifecycleError.value = fieldError(e) }
  finally { lifecycleBusy.value = false }
}
async function removeMember(member) {
  if (!window.confirm(`确认移除会员 #${member.id}？存在活动订单时不能移除。`)) return
  try { await removeFleetMember(fleetId.value, member.id); loadMembersPage(); loadUsagePeriod(); showToast('成员已移除') }
  catch (e) { showToast(fieldError(e)) }
}
async function transferMember(member) {
  const target = window.prompt('请输入目标车队 ID：')
  if (!target) return
  if (!/^[1-9]\d{0,18}$/.test(target)) { showToast('车队 ID 无效'); return }
  try { await transferFleetMember(fleetId.value, member.id, target); loadMembersPage(); loadUsagePeriod(); showToast('成员已转队') }
  catch (e) { showToast(fieldError(e)) }
}
async function loadDriverVehicles() {
  if (!driver.value) return
  try { driverVehicles.value = pageData(await getFleetDriverVehicles(fleetId.value, driver.value.id, { page: 1, pageSize: 100 })).items }
  catch (e) { lifecycleError.value = fieldError(e) }
}
async function manageVehicles(member) {
  driver.value = member; driverVehicles.value = []; Object.assign(vehicleForm, { plateNo: '', model: '', batteryCapacityKwh: '', maxChargePowerKw: '', fastChargeSupported: true })
  openLifecycle('vehicles'); await loadDriverVehicles()
}
async function bindDriverVehicle() {
  lifecycleBusy.value = true; lifecycleError.value = ''
  try { await bindFleetDriverVehicle(fleetId.value, driver.value.id, { ...vehicleForm }); Object.assign(vehicleForm, { plateNo: '', model: '', batteryCapacityKwh: '', maxChargePowerKw: '', fastChargeSupported: true }); await loadDriverVehicles(); showToast('车辆已绑定到该用车人') }
  catch (e) { lifecycleError.value = fieldError(e) } finally { lifecycleBusy.value = false }
}
async function unbindDriverVehicle(vehicle) {
  if (!window.confirm(`确认解绑 ${vehicle.plateMask}？`)) return
  try { await unbindFleetDriverVehicle(fleetId.value, driver.value.id, vehicle.bindingId); await loadDriverVehicles(); showToast('车辆已解绑') }
  catch (e) { lifecycleError.value = fieldError(e) }
}
async function transferDriverVehicle(vehicle) {
  const target = window.prompt('请输入目标用车人会员编号：')
  if (!target) return
  if (!/^[1-9]\d{0,18}$/.test(target)) { lifecycleError.value = '会员编号无效'; return }
  try { await transferFleetDriverVehicle(fleetId.value, driver.value.id, vehicle.bindingId, target); await loadDriverVehicles(); showToast('已更换用车人') }
  catch (e) { lifecycleError.value = fieldError(e) }
}

const { data: fleetData, loading: fleetLoading, error: fleetError, load: loadFleet } = useResource((id) => getFleet(id).then(payload))
const { data: usageData, loading: usageLoading, error: usageError, load: loadUsage } = useResource((id, value) => getFleetUsage(id, value).then(payload))
const { data: membersData, loading: membersLoading, error: membersError, load: loadMembers } = useResource((id, params) => getFleetMembers(id, params).then(pageData))

const fleetStatus = computed(() => commonStatuses[fleetData.value?.status] ?? { label: fleetData.value?.status ?? '—', tone: 'b-neutral' })
const creditLimit = computed(() => Number(usageData.value?.creditLimit ?? fleetData.value?.creditLimit ?? 0))
const used = computed(() => Number(usageData.value?.usedAmount ?? 0))
const reserved = computed(() => Number(usageData.value?.reservedAmount ?? 0))
const remaining = computed(() => Number(usageData.value?.remainingAmount ?? 0))
const usedWidth = computed(() => percent(used.value, creditLimit.value))
const reservedWidth = computed(() => Math.min(percent(reserved.value, creditLimit.value), Math.max(0, 100 - usedWidth.value)))
const currentLimitUsage = computed(() => period.value === currentPeriodKey ? usageData.value : currentUsage.value)
const minimumLimit = computed(() => Number(currentLimitUsage.value?.usedAmount ?? 0) + Number(currentLimitUsage.value?.reservedAmount ?? 0))
const members = computed(() => membersData.value?.items ?? [])
const memberTotal = computed(() => membersData.value?.total ?? 0)
const usageMap = computed(() => new Map((usageData.value?.items ?? []).map((item) => [String(item.userId), item])))
const currentUsageMap = computed(() => new Map((currentLimitUsage.value?.items ?? []).map((item) => [String(item.userId), item])))

function usageOf(member) {
  const row = usageMap.value.get(String(member.id))
  const memberUsed = Number(row?.usedAmount ?? 0)
  const memberReserved = Number(row?.reservedAmount ?? 0)
  const memberRemaining = row
    ? (row.remainingAmount === null ? null : Number(row.remainingAmount))
    : (member.memberMonthlyLimit === null ? null : Number(member.memberMonthlyLimit) - memberUsed - memberReserved)
  return { used: memberUsed, reserved: memberReserved, remaining: memberRemaining, minimum: memberUsed + memberReserved }
}

async function ensureCurrentUsage() {
  if (period.value === currentPeriodKey || currentUsage.value || currentUsageLoading.value) return
  currentUsageLoading.value = true
  currentUsageError.value = null
  try {
    currentUsage.value = payload(await getFleetUsage(fleetId.value, currentPeriodKey))
  } catch (caught) {
    currentUsageError.value = caught
  } finally {
    currentUsageLoading.value = false
  }
}

function loadMembersPage() {
  if (!fleetId.value) return
  loadMembers(fleetId.value, { page: memberPage.value, pageSize: memberPageSize })
}

function loadUsagePeriod() {
  if (!fleetId.value) return
  loadUsage(fleetId.value, period.value)
}

function changeMemberPage(next) {
  memberPage.value = next
  loadMembersPage()
}

function submitLookup() {
  lookupError.value = ''
  const value = lookup.value.trim()
  if (!/^[1-9]\d{0,18}$/.test(value)) {
    lookupError.value = '请输入有效的车队 ID（正整数）。'
    return
  }
  router.push({ name: 'fleet', params: { fleetId: value } })
}

watch(fleetId, (id) => {
  if (!id) {
    if (actor.value?.fleetId) {
      router.replace({ name: 'fleet', params: { fleetId: String(actor.value.fleetId) } })
    }
    return
  }
  memberPage.value = 1
  currentUsage.value = null
  currentUsageError.value = null
  loadFleet(id)
  loadUsage(id, period.value)
  loadMembers(id, { page: 1, pageSize: memberPageSize })
}, { immediate: true })

watch(period, () => {
  loadUsagePeriod()
  ensureCurrentUsage()
})

const fleetLimitOpen = ref(false)
const fleetLimitValue = ref('')
const fleetLimitError = ref('')
const savingFleetLimit = ref(false)

async function openFleetLimit() {
  fleetLimitValue.value = creditLimit.value.toFixed(2)
  fleetLimitError.value = ''
  fleetLimitOpen.value = true
  await ensureCurrentUsage()
  if (currentUsageError.value) fleetLimitError.value = errorMessage(currentUsageError.value)
}

async function submitFleetLimit() {
  if (savingFleetLimit.value) return
  fleetLimitError.value = ''
  if (!currentLimitUsage.value) {
    await ensureCurrentUsage()
    if (!currentLimitUsage.value) {
      fleetLimitError.value = currentUsageError.value
        ? errorMessage(currentUsageError.value)
        : '当前月用量尚未加载，请稍后重试。'
      return
    }
  }
  const trimmed = fleetLimitValue.value.trim()
  if (!trimmed) {
    fleetLimitError.value = '请输入信用额度。'
    return
  }
  const value = optionalMoneyInput(trimmed)
  if (value === null) {
    fleetLimitError.value = '请输入不小于 0、最多两位小数的额度。'
    return
  }
  if (Number(value) < minimumLimit.value) {
    fleetLimitError.value = `新额度不能低于当月已用 + 预占（¥${money(minimumLimit.value)}）。`
    return
  }
  savingFleetLimit.value = true
  try {
    const { data } = await updateFleetLimit(fleetId.value, value)
    fleetData.value = data.data
    fleetLimitOpen.value = false
    loadUsage(fleetId.value, period.value)
    showToast('车队额度已更新')
  } catch (caught) {
    fleetLimitError.value = fieldError(caught)
  } finally {
    savingFleetLimit.value = false
  }
}

const memberLimitOpen = ref(false)
const memberTarget = ref(null)
const memberLimitValue = ref('')
const memberLimitError = ref('')
const savingMemberLimit = ref(false)
const memberMinimum = ref(0)

async function openMemberLimit(member) {
  memberTarget.value = member
  memberLimitValue.value = member.memberMonthlyLimit === null || member.memberMonthlyLimit === undefined
    ? ''
    : Number(member.memberMonthlyLimit).toFixed(2)
  memberMinimum.value = 0
  memberLimitError.value = ''
  memberLimitOpen.value = true
  await ensureCurrentUsage()
  if (currentUsageError.value) {
    memberLimitError.value = errorMessage(currentUsageError.value)
    return
  }
  const row = currentUsageMap.value.get(String(member.id))
  memberMinimum.value = Number(row?.usedAmount ?? 0) + Number(row?.reservedAmount ?? 0)
}

async function submitMemberLimit() {
  if (savingMemberLimit.value || !memberTarget.value) return
  memberLimitError.value = ''
  if (!currentLimitUsage.value) {
    await ensureCurrentUsage()
    if (!currentLimitUsage.value) {
      memberLimitError.value = currentUsageError.value
        ? errorMessage(currentUsageError.value)
        : '当前月用量尚未加载，请稍后重试。'
      return
    }
    const row = currentUsageMap.value.get(String(memberTarget.value.id))
    memberMinimum.value = Number(row?.usedAmount ?? 0) + Number(row?.reservedAmount ?? 0)
  }
  const text = memberLimitValue.value.trim()
  let value = null
  if (text) {
    value = optionalMoneyInput(text)
    if (value === null) {
      memberLimitError.value = '请输入不小于 0、最多两位小数的限额，留空表示无限制。'
      return
    }
    if (Number(value) < memberMinimum.value) {
      memberLimitError.value = `个人月限额不能低于当月已用 + 预占（¥${money(memberMinimum.value)}）。`
      return
    }
  }
  savingMemberLimit.value = true
  try {
    await updateFleetMemberLimit(fleetId.value, memberTarget.value.id, value)
    memberLimitOpen.value = false
    loadMembersPage()
    loadUsage(fleetId.value, period.value)
    showToast('个人月限额已更新')
  } catch (caught) {
    memberLimitError.value = fieldError(caught)
  } finally {
    savingMemberLimit.value = false
  }
}
</script>

<template>
  <div v-if="!fleetId" class="page-head">
    <div>
      <h1>车队管理</h1>
      <p class="page-sub">按车队 ID 查看额度与成员用量。ADMIN 需显式 allOperators=true 才能跨车队访问。</p>
    </div>
  </div>
  <div v-if="!fleetId" class="panel" style="max-width: 560px">
    <div class="panel-head"><span class="panel-title">选择车队</span><span class="panel-hint">按服务端车队 ID</span></div>
    <form class="form-grid" @submit.prevent="submitLookup">
      <div class="field">
        <label for="fleet-lookup">车队 ID</label>
        <input id="fleet-lookup" v-model="lookup" class="control mono" inputmode="numeric" placeholder="如 1"
          data-autofocus />
      </div>
      <p class="form-hint">演示库中 demo_fleet_01 对应车队 #1；其它车队需管理员授权后才能访问。</p>
      <p v-if="lookupError" class="form-error" role="alert">{{ lookupError }}</p>
      <button class="btn btn-primary" type="submit" style="justify-self: start">查看车队</button>
    </form>
    <div class="form-grid" style="margin-top: 20px">
      <h3>可管理的车队</h3>
      <button v-for="fleet in fleetDirectory" :key="fleet.id" class="link-btn" type="button" @click="router.push({ name: 'fleet', params: { fleetId: fleet.id } })">{{ fleet.fleetName }} · #{{ fleet.id }}</button>
      <h3>创建车队</h3>
      <input v-if="platformAdmin" v-model="createAccount" class="control" placeholder="车队账号 ID" />
      <input v-model="createName" class="control" placeholder="车队名称" />
      <input v-model="createLimit" class="control" placeholder="月额度" inputmode="decimal" />
      <p v-if="lifecycleError" class="form-error" role="alert">{{ lifecycleError }}</p>
      <button class="btn btn-primary" type="button" :disabled="lifecycleBusy" @click="createTeam">创建车队</button>
    </div>
  </div>

  <template v-else>
    <div class="page-head">
      <div>
        <h1>车队管理</h1>
        <p class="page-sub">{{ fleetData?.fleetName ?? `车队 #${fleetId}` }} · 额度变更不能低于当月已用 + 预占；退款恢复原订单月额度。</p>
      </div>
      <div class="page-actions period-field">
        <div class="field">
          <label for="fleet-period">账期</label>
          <select id="fleet-period" v-model="period" class="control">
            <option v-for="item in periods" :key="item.key" :value="item.key">{{ item.key }}</option>
          </select>
        </div>
      </div>
    </div>

    <div class="grid">
      <div class="panel s5">
        <div class="panel-head">
          <span class="panel-title">车队额度</span>
          <span class="badge" :class="fleetStatus.tone">{{ fleetStatus.label }}</span>
        </div>
        <div v-if="fleetLoading || usageLoading" class="skeleton">
          <div class="sk lg w60" />
          <div class="sk w100" />
          <div class="sk w80" />
        </div>
        <StateBlock v-else-if="fleetError" kind="error" :title="errorTitle(fleetError)" :message="errorMessage(fleetError)"
          action-label="重试" @action="loadFleet(fleetId)" />
        <StateBlock v-else-if="usageError" kind="error" :title="errorTitle(usageError)" :message="errorMessage(usageError)"
          action-label="重试" @action="loadUsagePeriod" />
        <template v-else>
          <div class="metric-label">信用额度 · {{ period }}</div>
          <div class="metric disp" style="margin-top: 6px">¥{{ money(creditLimit) }}</div>
          <div class="progress" style="margin-top: 16px">
            <div class="used" :style="{ width: `${usedWidth}%` }" />
            <div class="reserved" :style="{ width: `${reservedWidth}%` }" />
          </div>
          <div class="stat-row">
            <div>
              <div class="sl">已用</div>
              <div class="sv">¥{{ money(used) }}</div>
            </div>
            <div>
              <div class="sl">预占</div>
              <div class="sv" style="color: var(--warn)">¥{{ money(reserved) }}</div>
            </div>
            <div>
              <div class="sl">剩余</div>
              <div class="sv" style="color: var(--charge-600)">¥{{ money(remaining) }}</div>
            </div>
          </div>
          <div class="notice" style="margin-top: 16px">
            <AppIcon name="info" :size="16" />
            <span>调额下限按当前月（{{ currentPeriodKey }}）已用 + 预占：<b class="mono">{{ currentLimitUsage ? `¥${money(minimumLimit)}` : '读取中…' }}</b>；退款会恢复原订单月额度。</span>
          </div>
          <button class="btn btn-sm" type="button" style="margin-top: 16px" @click="openFleetLimit">
            <AppIcon name="edit" :size="14" />调整车队额度
          </button>
          <dl class="kv" style="margin-top: 18px; grid-template-columns: 96px 1fr; font-size: 12px">
            <dt>车队 ID</dt>
            <dd class="mono">#{{ fleetData?.id ?? fleetId }}</dd>
            <dt>车队账号</dt>
            <dd class="mono">{{ fleetData?.accountId ? `account #${fleetData.accountId}` : '—' }}</dd>
            <dt>联系电话</dt>
            <dd class="mono">{{ fleetData?.contactPhoneMask || '—' }}</dd>
          </dl>
        </template>
      </div>

      <div class="panel s7">
        <div class="panel-head">
          <span class="panel-title">车队成员用量</span>
          <span><button class="btn btn-sm" @click="openLifecycle('invite')">邀请成员</button> <button class="btn btn-sm" @click="openLifecycle('cards')">批量开卡</button></span>
        </div>
        <div v-if="membersLoading" class="skeleton sk-rows">
          <div class="sk" />
          <div class="sk" />
          <div class="sk" />
          <div class="sk" />
        </div>
        <StateBlock v-else-if="membersError" kind="error" :title="errorTitle(membersError)" :message="errorMessage(membersError)"
          action-label="重试" @action="loadMembersPage" />
        <StateBlock v-else-if="!members.length" title="车队暂无成员"
          message="成员加入车队后，这里会显示个人月限额与当月已用、预占。" icon="users" />
        <template v-else>
          <div class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>会员</th>
                  <th class="num">个人月限额</th>
                  <th class="num">已用</th>
                  <th class="num">预占</th>
                  <th class="num">剩余</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="member in members" :key="member.id">
                  <td>
                    <b>会员 #{{ member.id }}</b>
                    <div class="cell-sub mono">account #{{ member.accountId }} · {{ member.phoneMask || '无手机号' }}</div>
                  </td>
                  <td class="num mono">
                    <span v-if="member.memberMonthlyLimit === null" class="badge b-neutral">无限制</span>
                    <template v-else>¥{{ money(member.memberMonthlyLimit) }}</template>
                  </td>
                  <td class="num mono">¥{{ money(usageOf(member).used) }}</td>
                  <td class="num mono">¥{{ money(usageOf(member).reserved) }}</td>
                  <td class="num mono">
                    <template v-if="usageOf(member).remaining === null">—</template>
                    <template v-else>¥{{ money(usageOf(member).remaining) }}</template>
                  </td>
                  <td class="cell-actions">
                    <button class="link-btn" type="button" @click="openMemberLimit(member)">调额</button>
                    <button class="link-btn" type="button" @click="manageVehicles(member)">车辆</button>
                    <button class="link-btn" type="button" @click="removeMember(member)">移除</button>
                    <button v-if="platformAdmin" class="link-btn" type="button" @click="transferMember(member)">转队</button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <PagerBar v-if="memberTotal > memberPageSize" :total="memberTotal" :page="memberPage"
            :page-size="memberPageSize" @change="changeMemberPage" />
        </template>
      </div>
    </div>
  </template>

  <BaseDrawer :open="lifecycleOpen" :title="lifecycleMode === 'invite' ? '邀请成员' : lifecycleMode === 'cards' ? '批量开卡' : '用车人车辆'" @close="lifecycleOpen = false; cardPassword = ''">
    <div class="form-grid">
      <template v-if="lifecycleMode === 'invite'"><label for="invite-user">会员编号</label><input id="invite-user" v-model="inviteUser" class="control" inputmode="numeric" /><p class="form-hint">会员确认邀请后才会加入；活动订单期间不能转队。</p></template>
      <template v-else-if="lifecycleMode === 'cards'"><label for="card-names">新成员账号（每行一个，最多 100 个）</label><textarea id="card-names" v-model="cardNames" class="control" rows="5" /><label for="card-password">初始密码</label><input id="card-password" v-model="cardPassword" type="password" autocomplete="new-password" class="control" /><p class="form-hint">本批账号使用相同初始密码；开卡失败时整批回滚。</p></template>
      <template v-else>
        <p>用车人：会员 #{{ driver?.id }}</p>
        <div v-for="vehicle in driverVehicles" :key="vehicle.bindingId" class="row">{{ vehicle.plateMask }} · {{ vehicle.model }} <button class="link-btn" @click="transferDriverVehicle(vehicle)">更换用车人</button><button class="link-btn" @click="unbindDriverVehicle(vehicle)">解绑</button></div>
        <p v-if="!driverVehicles.length" class="form-hint">暂无绑定车辆。</p>
        <input v-model="vehicleForm.plateNo" class="control" placeholder="车牌号" /><input v-model="vehicleForm.model" class="control" placeholder="车型" />
        <input v-model="vehicleForm.batteryCapacityKwh" class="control" placeholder="电池容量（kWh）" inputmode="decimal" /><input v-model="vehicleForm.maxChargePowerKw" class="control" placeholder="最大充电功率（kW）" inputmode="decimal" />
        <label><input v-model="vehicleForm.fastChargeSupported" type="checkbox" /> 支持快充</label>
        <button class="btn" type="button" :disabled="lifecycleBusy" @click="bindDriverVehicle">绑定车辆</button>
      </template>
      <p v-if="lifecycleError" class="form-error" role="alert">{{ lifecycleError }}</p>
    </div>
    <template #foot><button class="btn" type="button" @click="lifecycleOpen = false; cardPassword = ''">关闭</button><button v-if="lifecycleMode !== 'vehicles'" class="btn btn-primary" :disabled="lifecycleBusy" @click="submitLifecycle">确认</button></template>
  </BaseDrawer>

  <BaseDrawer :open="fleetLimitOpen" title="调整车队额度" @close="fleetLimitOpen = false">
    <div class="form-grid">
      <div class="field">
        <label for="fleet-credit">信用额度（元）</label>
        <input id="fleet-credit" v-model="fleetLimitValue" class="control mono" inputmode="decimal" data-autofocus />
      </div>
      <p class="form-hint">新额度不能低于当前月（{{ currentPeriodKey }}）已用 + 预占<template v-if="currentUsageLoading">（读取中…）</template><template v-else>（¥{{ money(minimumLimit) }}）</template>；零额度也可作为有效上限。</p>
      <p v-if="fleetLimitError" class="form-error" role="alert">{{ fleetLimitError }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="fleetLimitOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="savingFleetLimit || currentUsageLoading" @click="submitFleetLimit">
        {{ savingFleetLimit ? '保存中…' : currentUsageLoading ? '读取中…' : '保存额度' }}
      </button>
    </template>
  </BaseDrawer>

  <BaseDrawer :open="memberLimitOpen" title="调整个人月限额" @close="memberLimitOpen = false">
    <div class="form-grid">
      <p class="form-hint" style="margin-top: 0">
        会员 <b class="mono">#{{ memberTarget?.id }}</b> · {{ memberTarget?.phoneMask || '无手机号' }}
      </p>
      <div class="field">
        <label for="member-credit">个人月限额（元，留空为无限制）</label>
        <input id="member-credit" v-model="memberLimitValue" class="control mono" inputmode="decimal"
          placeholder="留空表示无限制" data-autofocus />
      </div>
      <p class="form-hint">不能低于当前月（{{ currentPeriodKey }}）已用 + 预占<template v-if="currentUsageLoading">（读取中…）</template><template v-else>（¥{{ money(memberMinimum) }}）</template>；填 0.00 表示零额度。</p>
      <p v-if="memberLimitError" class="form-error" role="alert">{{ memberLimitError }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="memberLimitOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="savingMemberLimit || currentUsageLoading" @click="submitMemberLimit">
        {{ savingMemberLimit ? '保存中…' : currentUsageLoading ? '读取中…' : '保存限额' }}
      </button>
    </template>
  </BaseDrawer>
</template>
