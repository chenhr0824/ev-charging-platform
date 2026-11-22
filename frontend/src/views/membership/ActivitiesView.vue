<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import {
  createCouponActivity, findMembersByPhone, findMembersByUsername, getCouponActivities, issueCoupons,
  updateCouponActivityStatus
} from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { pageData } from '../../utils/api.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { activityStatuses, activityStatusOptions, memberLevels } from '../../utils/labels.js'
import { date, fromShanghaiInput, money, moneyInput, optionalMoneyInput, shanghaiInputValue } from '../../utils/format.js'
import { showToast } from '../../composables/useToast.js'

const page = ref(1)
const pageSize = 10
const status = ref('')
const { data, loading, error, load } = useResource((params) => getCouponActivities(params).then(pageData))
const activities = computed(() => data.value?.items ?? [])
const total = computed(() => data.value?.total ?? 0)

function loadPage() {
  const params = { page: page.value, pageSize }
  if (status.value) params.status = status.value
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

const createOpen = ref(false)
const createError = ref('')
const creating = ref(false)
const form = reactive({
  name: '',
  face: '10.00',
  threshold: '50.00',
  quota: '1000',
  validFrom: '',
  validTo: '',
  stationId: '',
  memberLevel: '',
  fleetId: '',
  userId: '',
  targetRule: '',
  redeemRule: ''
})

function openCreate() {
  const now = new Date()
  form.name = ''
  form.face = '10.00'
  form.threshold = '50.00'
  form.quota = '1000'
  form.validFrom = shanghaiInputValue(now)
  form.validTo = shanghaiInputValue(new Date(now.getTime() + 30 * 86400000))
  form.stationId = ''
  form.memberLevel = ''
  form.fleetId = ''
  form.userId = ''
  form.targetRule = ''
  form.redeemRule = ''
  createError.value = ''
  createOpen.value = true
}

function optionalId(value) {
  const text = String(value ?? '').trim()
  if (!text) return { valid: true, value: undefined }
  if (!/^[1-9]\d{0,18}$/.test(text)) return { valid: false }
  return { valid: true, value: text }
}

async function submitCreate() {
  if (creating.value) return
  createError.value = ''
  const name = form.name.trim()
  if (!name || name.length > 100) {
    createError.value = '活动名称不能为空，且不超过 100 个字符。'
    return
  }
  const face = moneyInput(form.face)
  if (!face) {
    createError.value = '面额须为大于 0、最多两位小数的金额。'
    return
  }
  const threshold = optionalMoneyInput(form.threshold.trim() || '0')
  if (threshold === null) {
    createError.value = '门槛金额须为不小于 0、最多两位小数的金额。'
    return
  }
  if (!/^[1-9]\d{0,8}$/.test(form.quota.trim())) {
    createError.value = '总量须为大于 0 的整数。'
    return
  }
  const validFrom = fromShanghaiInput(form.validFrom)
  const validTo = fromShanghaiInput(form.validTo)
  if (!validFrom || !validTo || new Date(validFrom) >= new Date(validTo)) {
    createError.value = '有效期须完整填写，且开始时间早于结束时间。'
    return
  }
  const station = optionalId(form.stationId)
  const fleet = optionalId(form.fleetId)
  const user = optionalId(form.userId)
  if (!station.valid || !fleet.valid || !user.valid) {
    createError.value = '场站、车队、会员 ID 须为字符串形式的正整数。'
    return
  }
  if (form.targetRule.length > 500 || form.redeemRule.length > 500) {
    createError.value = '规则说明不能超过 500 个字符。'
    return
  }
  const body = {
    activityName: name,
    faceValue: face,
    thresholdAmount: threshold,
    validFrom,
    validTo,
    totalQuota: Number(form.quota)
  }
  if (station.value) body.applicableStationId = station.value
  if (form.memberLevel) body.targetMemberLevel = form.memberLevel
  if (fleet.value) body.targetFleetId = fleet.value
  if (user.value) body.targetUserId = user.value
  if (form.targetRule.trim()) body.targetRule = form.targetRule.trim()
  if (form.redeemRule.trim()) body.redeemRule = form.redeemRule.trim()

  creating.value = true
  try {
    await createCouponActivity(body)
    createOpen.value = false
    page.value = 1
    loadPage()
    showToast('优惠活动已创建，当前状态为 DRAFT')
  } catch (caught) {
    createError.value = fieldError(caught)
  } finally {
    creating.value = false
  }
}

const statusOpen = ref(false)
const statusTarget = ref(null)
const nextStatus = ref('')
const statusError = ref('')
const savingStatus = ref(false)
const statusOptions = computed(() => {
  const current = statusTarget.value?.status
  if (current === 'DRAFT') return [{ value: 'ACTIVE', label: '启用（ACTIVE）' }, { value: 'ENDED', label: '结束（ENDED）' }]
  if (current === 'ACTIVE') return [{ value: 'PAUSED', label: '暂停（PAUSED）' }, { value: 'ENDED', label: '结束（ENDED）' }]
  if (current === 'PAUSED') return [{ value: 'ACTIVE', label: '恢复（ACTIVE）' }, { value: 'ENDED', label: '结束（ENDED）' }]
  return []
})

function openStatus(activity) {
  if (!['DRAFT', 'ACTIVE', 'PAUSED'].includes(activity.status)) return
  statusTarget.value = activity
  nextStatus.value = statusOptions.value[0]?.value ?? ''
  statusError.value = ''
  statusOpen.value = true
}

async function submitStatus() {
  if (savingStatus.value || !statusTarget.value || !nextStatus.value) return
  savingStatus.value = true
  statusError.value = ''
  try {
    await updateCouponActivityStatus(statusTarget.value.id, nextStatus.value)
    statusOpen.value = false
    loadPage()
    showToast(`活动状态已更新为 ${nextStatus.value}`)
  } catch (caught) {
    statusError.value = fieldError(caught)
  } finally {
    savingStatus.value = false
  }
}

const issueOpen = ref(false)
const searchText = ref('')
const searchType = ref('username')
const { data: matches, error: searchError, loading: searching, loaded: searched, load: searchMembers,
  reset: resetMemberSearch } = useResource(async (type, term) => {
  const response = type === 'phone' ? await findMembersByPhone(term) : await findMembersByUsername(term)
  return response.data.data
})

function findMembers() {
  if (!searchText.value) return
  resetMemberSearch()
  searchMembers(searchType.value, searchText.value)
}
function selectMember(id) {
  const ids = new Set(issueInput.value.split(/[,\s]+/).filter(Boolean))
  ids.add(String(id))
  issueInput.value = [...ids].join(',')
}
const issueTarget = ref(null)
const issueInput = ref('')
const issueError = ref('')
const issuing = ref(false)

function openIssue(activity) {
  if (!canIssue(activity)) return
  issueTarget.value = activity
  searchText.value = ''
  searchType.value = 'username'
  resetMemberSearch()
  issueInput.value = ''
  issueError.value = ''
  issueOpen.value = true
}

function canIssue(activity) {
  const now = Date.now()
  return !activity.selfClaimOnly && activity.status === 'ACTIVE'
    && Date.parse(activity.validFrom) <= now && now < Date.parse(activity.validTo)
    && activity.issuedCount < activity.totalQuota
}

function parseUserIds(text) {
  const tokens = String(text).split(/[\s,，;；]+/).filter(Boolean)
  if (!tokens.length) return { error: '请输入至少一个会员 userId。' }
  if (tokens.some((token) => !/^[1-9]\d{0,18}$/.test(token))) {
    return { error: 'userId 须为字符串形式的正整数，用逗号或换行分隔。' }
  }
  const ids = [...new Set(tokens)]
  if (ids.length > 100) return { error: '单次最多发放 100 人。' }
  return { ids }
}

async function submitIssue() {
  if (issuing.value || !issueTarget.value) return
  issueError.value = ''
  const parsed = parseUserIds(issueInput.value)
  if (parsed.error) {
    issueError.value = parsed.error
    return
  }
  issuing.value = true
  try {
    const { data: response } = await issueCoupons(issueTarget.value.id, parsed.ids)
    issueOpen.value = false
    showToast(`已发放 ${response.data?.issuedCount ?? parsed.ids.length} 张优惠券（整批事务）`)
    loadPage()
  } catch (caught) {
    issueError.value = fieldError(caught)
  } finally {
    issuing.value = false
  }
}

onMounted(loadPage)
</script>

<template>
  <div class="page-head">
    <div>
      <h1>优惠活动管理</h1>
      <p class="page-sub">活动 DRAFT/ACTIVE/PAUSED/ENDED；发券冻结规则快照，目标条件取交集，整批事务。</p>
    </div>
    <div class="page-actions">
      <button class="btn btn-primary" type="button" @click="openCreate"><AppIcon name="plus" :size="16" />创建活动</button>
    </div>
  </div>

  <div class="chips" style="margin-bottom: 18px">
    <button v-for="option in activityStatusOptions" :key="option.value" class="chip"
      :class="{ active: status === option.value }" type="button" @click="selectStatus(option.value)">
      {{ option.label }}
    </button>
  </div>

  <div class="panel">
    <div v-if="loading" class="skeleton sk-rows">
      <div class="sk" />
      <div class="sk" />
      <div class="sk" />
      <div class="sk" />
    </div>
    <StateBlock v-else-if="error" kind="error" :title="errorTitle(error)" :message="errorMessage(error)"
      action-label="重试" @action="loadPage" />
    <template v-else>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>活动名称</th>
              <th class="num">面额</th>
              <th class="num">门槛</th>
              <th>有效期</th>
              <th class="num">已发 / 总量</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="activity in activities" :key="activity.id">
              <td>
                <b>{{ activity.activityName }}</b>
                <div class="cell-sub mono">#{{ activity.id }} · created by account {{ activity.createdByAccountId }}</div>
              </td>
              <td class="num mono">¥{{ money(activity.faceValue) }}</td>
              <td class="num mono">¥{{ money(activity.thresholdAmount) }}</td>
              <td class="mono cell-sub">{{ date(activity.validFrom) }} ~ {{ date(activity.validTo) }}</td>
              <td class="num mono">{{ activity.issuedCount }} / {{ activity.totalQuota }}<br />核销 {{ activity.redeemedCount }} 张（{{ activity.issuedCount ? (100 * activity.redeemedCount / activity.issuedCount).toFixed(1) : 0 }}%）</td>
              <td>
                <span class="badge" :class="activityStatuses[activity.status]?.tone ?? 'b-neutral'">
                  {{ activityStatuses[activity.status]?.label ?? activity.status }}
                </span>
              </td>
              <td class="actions">
                <span v-if="activity.selfClaimOnly" class="cell-sub">会员自行领取</span>
                <button v-else class="link-btn" type="button" :disabled="!canIssue(activity)"
                  :title="canIssue(activity) ? '发放优惠券' : '活动当前不可发券'" @click="openIssue(activity)">
                  发券
                </button>
                <button class="link-btn" type="button" :disabled="activity.status === 'ENDED'"
                  @click="openStatus(activity)">启停</button>
              </td>
            </tr>
            <tr v-if="!activities.length" class="table-empty">
              <td colspan="7">
                <StateBlock title="该状态下暂无活动" message="切换上方状态筛选，或创建新的优惠活动。" icon="activities"
                  action-label="创建活动" @action="openCreate" />
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <PagerBar :total="total" :page="page" :page-size="pageSize" @change="changePage" />
    </template>
  </div>

  <BaseDrawer :open="createOpen" title="创建优惠活动" @close="createOpen = false">
    <div class="form-grid">
      <div class="field">
        <label for="activity-name">活动名称</label>
        <input id="activity-name" v-model="form.name" class="control" maxlength="100" placeholder="如 冬季充电满减"
          data-autofocus autocomplete="off" />
      </div>
      <div class="field-row">
        <div class="field">
          <label for="activity-face">面额（元）</label>
          <input id="activity-face" v-model="form.face" class="control mono" inputmode="decimal" />
        </div>
        <div class="field">
          <label for="activity-threshold">门槛金额（元）</label>
          <input id="activity-threshold" v-model="form.threshold" class="control mono" inputmode="decimal" />
        </div>
      </div>
      <div class="field-row">
        <div class="field">
          <label for="activity-quota">总量</label>
          <input id="activity-quota" v-model="form.quota" class="control mono" inputmode="numeric" />
        </div>
        <div class="field">
          <label for="activity-level">定向会员等级（可选）</label>
          <select id="activity-level" v-model="form.memberLevel" class="control">
            <option value="">不限制</option>
            <option v-for="(meta, code) in memberLevels" :key="code" :value="code">{{ meta.label }} {{ code }}</option>
          </select>
        </div>
      </div>
      <div class="field-row">
        <div class="field">
          <label for="activity-from">有效期开始</label>
          <input id="activity-from" v-model="form.validFrom" class="control mono" type="datetime-local" />
        </div>
        <div class="field">
          <label for="activity-to">有效期结束</label>
          <input id="activity-to" v-model="form.validTo" class="control mono" type="datetime-local" />
        </div>
      </div>
      <div class="form-section-title">定向与规则（可选）</div>
      <div class="field-row">
        <div class="field">
          <label for="activity-station">适用场站 ID</label>
          <input id="activity-station" v-model="form.stationId" class="control mono" inputmode="numeric"
            placeholder="留空为全站" />
        </div>
        <div class="field">
          <label for="activity-fleet">定向车队 ID</label>
          <input id="activity-fleet" v-model="form.fleetId" class="control mono" inputmode="numeric"
            placeholder="留空为不限" />
        </div>
      </div>
      <div class="field">
        <label for="activity-user">定向会员 userId</label>
        <input id="activity-user" v-model="form.userId" class="control mono" inputmode="numeric"
          placeholder="留空为不限" />
      </div>
      <div class="field">
        <label for="activity-target-rule">定向规则说明</label>
        <textarea id="activity-target-rule" v-model="form.targetRule" class="control" maxlength="500"
          placeholder="最多 500 字符，仅展示，不作为规则表达式执行" />
      </div>
      <div class="field">
        <label for="activity-redeem-rule">核销规则说明</label>
        <textarea id="activity-redeem-rule" v-model="form.redeemRule" class="control" maxlength="500"
          placeholder="最多 500 字符，仅展示" />
      </div>
      <p class="form-hint">创建后为 DRAFT；启用并冻结规则快照后方可发券。所有定向条件取交集。</p>
      <p v-if="createError" class="form-error" role="alert">{{ createError }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="createOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="creating" @click="submitCreate">
        {{ creating ? '创建中…' : '创建活动' }}
      </button>
    </template>
  </BaseDrawer>

  <BaseDrawer :open="statusOpen" title="变更活动状态" @close="statusOpen = false">
    <div class="form-grid">
      <p class="form-hint" style="margin-top: 0">
        活动 <b>{{ statusTarget?.activityName }}</b> · 当前
        <span class="badge" :class="activityStatuses[statusTarget?.status]?.tone ?? 'b-neutral'">
          {{ activityStatuses[statusTarget?.status]?.label ?? statusTarget?.status }}
        </span>
      </p>
      <div class="field">
        <label for="activity-next-status">目标状态</label>
        <select id="activity-next-status" v-model="nextStatus" class="control">
          <option v-for="option in statusOptions" :key="option.value" :value="option.value">{{ option.label }}</option>
        </select>
      </div>
      <p class="form-hint">启用要求有效期尚未结束；非法状态转换会被服务端以 STATE_CONFLICT 拒绝。</p>
      <p v-if="statusError" class="form-error" role="alert">{{ statusError }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="statusOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="savingStatus || !nextStatus" @click="submitStatus">
        {{ savingStatus ? '提交中…' : '确认变更' }}
      </button>
    </template>
  </BaseDrawer>

  <BaseDrawer :open="issueOpen" title="发放优惠券" @close="issueOpen = false">
    <div class="form-grid">
      <p class="form-hint" style="margin-top: 0">
        活动 <b>{{ issueTarget?.activityName }}</b> · 已发 {{ issueTarget?.issuedCount }} / {{ issueTarget?.totalQuota }}
      </p>
      <div class="field">
        <label for="issue-search-type">会员查找方式</label>
        <select id="issue-search-type" v-model="searchType" class="control" @change="searchText = ''; resetMemberSearch()">
          <option value="username">登录账号前缀</option>
          <option value="phone">完整手机号</option>
        </select>
        <label for="issue-search">查找会员</label>
        <input id="issue-search" v-model.trim="searchText" class="control"
          :type="searchType === 'phone' ? 'tel' : 'text'" @input="resetMemberSearch" @keydown.enter.prevent="findMembers">
          <button class="btn" type="button" :disabled="!searchText || searching" @click="findMembers">查找会员</button>
          <p v-if="searchError" class="form-error" role="alert">{{ errorMessage(searchError) }}</p>
          <p v-else-if="searched && !matches?.length" role="status">没有匹配的会员</p>
          <button v-for="member in matches" :key="member.id" type="button" class="chip" @click="selectMember(member.id)">
            {{ member.username }} · #{{ member.id }} · {{ member.memberLevel }}
          </button>
          <label for="issue-users">目标会员 userId（逗号或换行分隔，最多 100 人）</label>
        <textarea id="issue-users" v-model="issueInput" class="control mono" rows="5" placeholder="如 1,2,3"
          data-autofocus />
      </div>
      <p class="form-hint">发券会校验总量、时效与定向条件；任一目标不符则整批回滚。券规则按发放时快照冻结。</p>
      <p v-if="issueError" class="form-error" role="alert">{{ issueError }}</p>
    </div>
    <template #foot>
      <button class="btn" type="button" @click="issueOpen = false">取消</button>
      <button class="btn btn-primary" type="button" :disabled="issuing" @click="submitIssue">
        {{ issuing ? '发放中…' : '确认发放' }}
      </button>
    </template>
  </BaseDrawer>
</template>
