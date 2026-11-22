<script setup>
import FleetEnrollment from './FleetEnrollment.vue'
import FleetBillPanel from './FleetBillPanel.vue'
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import {
  getFleet, getFleetMembers, getFleetUsage, updateFleetContact, updateFleetLimit, updateFleetMemberLimit
} from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData, payload } from '../../utils/api.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { commonStatuses } from '../../utils/labels.js'
import { currentPeriod, money, optionalMoneyInput, percent } from '../../utils/format.js'
import { phoneError } from '../../utils/phone.js'
import { showToast } from '../../composables/useToast.js'
import { actor } from '../../session.js'

const route = useRoute()
const router = useRouter()
const fleetId = computed(() => route.params.fleetId ? String(route.params.fleetId) : '')
const lookup = ref('')
const lookupError = ref('')
const currentPeriodKey = currentPeriod()
const period = ref(currentPeriodKey)
const memberPage = ref(1)
const memberPageSize = 10

const { data: fleetData, loading: fleetLoading, error: fleetError, load: loadFleet, reset: resetFleet } = useResource((id) => getFleet(id).then(payload))
const { data: usageData, loading: usageLoading, error: usageError, load: loadUsage } = useResource((id, value) => getFleetUsage(id, value).then(payload))
const { data: currentUsage, loading: currentUsageLoading, error: currentUsageError, load: loadCurrentUsage, reset: resetCurrentUsage } =
  useResource((id) => getFleetUsage(id, currentPeriodKey).then(payload))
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
const contactPhone = ref('')
const contactError = ref('')
const savingContact = ref(false)

async function saveContact(phone) {
  const id = fleetId.value
  if (phone !== null) {
    const invalid = phoneError(phone)
    if (invalid) {
      contactError.value = invalid
      return
    }
  }
  savingContact.value = true
  contactError.value = ''
  try {
    await updateFleetContact(id, phone)
    if (id === fleetId.value) {
      contactPhone.value = ''
      await loadFleet(id)
      showToast(phone === null ? '车队联系电话已清除' : '车队联系电话已更新')
    }
  } catch (caught) {
    if (id === fleetId.value) contactError.value = fieldError(caught)
  } finally {
    savingContact.value = false
  }
}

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
  await loadCurrentUsage(fleetId.value)
}

function loadMembersPage() {
  if (!fleetId.value) return
  loadMembers(fleetId.value, { page: memberPage.value, pageSize: memberPageSize })
}

function loadUsagePeriod() {
  if (!fleetId.value) return
  loadUsage(fleetId.value, period.value)
}

function choosePeriod(event) {
  const input = event.target
  if (input.validity.valid) period.value = input.value
  else input.value = period.value
}

function refreshEnrollment() {
  if (!fleetId.value) return
  resetCurrentUsage()
  loadMembersPage()
  loadUsagePeriod()
  ensureCurrentUsage()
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
  resetFleet()
  resetCurrentUsage()
  contactPhone.value = ''
  contactError.value = ''
  if (!id) {
    if (actor.value?.fleetId) {
      router.replace({ name: 'fleet', params: { fleetId: String(actor.value.fleetId) } })
    }
    return
  }
  memberPage.value = 1
  loadFleet(id)
  loadUsage(id, period.value)
  loadMembers(id, { page: 1, pageSize: memberPageSize })
  ensureCurrentUsage()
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
  <FleetEnrollment v-if="!fleetId || fleetData?.id === fleetId" :fleet-id="fleetId" @updated="refreshEnrollment" />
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
          <input id="fleet-period" class="control" type="month" min="1000-01" max="9999-12"
            :value="period" required @change="choosePeriod" />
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
          <form class="field" style="margin-top: 16px" @submit.prevent="saveContact(contactPhone)">
            <label for="fleet-contact">更新联系电话</label>
            <input id="fleet-contact" v-model.trim="contactPhone" class="control" type="tel"
              maxlength="16" pattern="(?!\+?0+$)\+?[0-9]{7,15}" autocomplete="tel" required>
            <p v-if="contactError" class="form-error" role="alert">{{ contactError }}</p>
            <div class="page-actions">
              <button class="btn btn-sm" type="submit" :disabled="savingContact">保存联系电话</button>
              <button v-if="fleetData?.contactPhoneMask" class="btn btn-sm" type="button"
                :disabled="savingContact" @click="saveContact(null)">清除联系电话</button>
            </div>
          </form>
        </template>
      </div>

      <div class="panel s7">
        <div class="panel-head">
          <span class="panel-title">车队成员用量</span>
          <span class="panel-hint">个人月限额 null = 无限制</span>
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
    <FleetBillPanel v-if="fleetData?.id === fleetId" :fleet-id="fleetId" :period="period" />
  </template>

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
