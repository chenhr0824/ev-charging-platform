<script setup>
import { computed, onMounted, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import StateBlock from '../../components/StateBlock.vue'
import http from '../../api/http'
import { getProfile, getVehicles, updateProfile } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { payload } from '../../utils/api.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { commonStatuses, memberLevels, realNameStatuses } from '../../utils/labels.js'
import { dateTime, money } from '../../utils/format.js'
import { requiredPhoneError } from '../../utils/phone.js'
import { showToast } from '../../composables/useToast.js'

const { data: profile, loading, error, load } = useResource(() => getProfile().then(payload))
const { data: vehicles, load: loadVehicles } = useResource(() => getVehicles({ pageSize: 1 }).then(payload))
const legalName = ref('')
const feedback = ref('')
const pendingAction = ref(false)
const welcomeClaimed = ref(false)
const phone = ref('')
const saving = ref(false)
const formError = ref('')

const level = computed(() => memberLevels[profile.value?.memberLevel] ?? { label: profile.value?.memberLevel ?? '—', tone: 'b-neutral' })
const realName = computed(() => realNameStatuses[profile.value?.realNameStatus] ?? { label: profile.value?.realNameStatus ?? '—', tone: 'b-neutral' })
const status = computed(() => commonStatuses[profile.value?.status] ?? { label: profile.value?.status ?? '—', tone: 'b-neutral' })
const fleetText = computed(() => profile.value?.fleetId ? `车队 #${profile.value.fleetId}` : '—')
const limitText = computed(() => profile.value?.memberMonthlyLimit === null || profile.value?.memberMonthlyLimit === undefined
  ? '无限制'
  : `¥${money(profile.value.memberMonthlyLimit)}`)

async function save() {
  if (saving.value || !profile.value) return
  formError.value = ''
  const value = phone.value.trim()
  const invalid = requiredPhoneError(value)
  if (invalid) {
    formError.value = invalid
    return
  }
  saving.value = true
  try {
    const { data } = await updateProfile({ phone: value })
    profile.value = data.data
    phone.value = ''
    showToast('手机号已更新，页面仅回显脱敏号码')
  } catch (caught) {
    formError.value = fieldError(caught)
  } finally {
    saving.value = false
  }
}

async function onboarding(path, body) {
  pendingAction.value = true
  try {
    await http.post('/me/' + path, body)
    if (path === 'welcome-coupon') welcomeClaimed.value = true
    feedback.value = path === 'identity' ? '已提交人工核验' : '新人券已领取，可在我的优惠券查看'
    legalName.value = ''
    await load()
  } catch (e) { feedback.value = errorMessage(e) }
  finally { pendingAction.value = false }
}
onMounted(async () => {
  await load()
  if (profile.value?.realNameStatus === 'VERIFIED') await loadVehicles()
})
</script>

<template>
  <section v-if="profile" class="panel">
    <form v-if="['UNVERIFIED','REJECTED'].includes(profile.realNameStatus)" @submit.prevent="onboarding('identity', {legalName})">
      <label>实名申请 <input v-model="legalName" required maxlength="60" placeholder="姓名"></label>
      <button class="btn" :disabled="pendingAction">提交人工核验</button>
    </form>
    <p v-else-if="profile.realNameStatus === 'PENDING'">已提交，等待工作人员核验。</p>
    <RouterLink v-else-if="welcomeClaimed" class="btn" to="/me/coupons">查看我的优惠券</RouterLink>
    <RouterLink v-else-if="vehicles && Number(vehicles.total) === 0" class="btn" to="/me/vehicles">绑定车辆以领取新人券</RouterLink>
    <button v-else class="btn" :disabled="pendingAction" @click="onboarding('welcome-coupon', {})">领取新人券</button>
    <p role="status">{{ feedback }}</p>
  </section>
  <div class="page-head">
    <div>
      <h1>会员资料</h1>
      <p class="page-sub">手机号脱敏展示、加密存储；实名状态供展示，开充门槛由平台统一校验。</p>
    </div>
  </div>

  <div v-if="loading" class="panel">
    <div class="skeleton">
      <div class="sk lg w40" />
      <div class="sk w80" />
      <div class="sk w60" />
      <div class="sk w80" />
    </div>
  </div>
  <div v-else-if="error" class="panel">
    <StateBlock kind="error" :title="errorTitle(error)" :message="errorMessage(error)" action-label="重试" @action="load" />
  </div>
  <div v-else class="grid">
    <div class="panel s7">
      <div class="panel-head">
        <span class="panel-title">档案信息</span>
        <span class="badge" :class="status.tone">{{ status.label }} {{ profile?.status }}</span>
      </div>
      <dl class="kv">
        <dt>会员 ID</dt>
        <dd class="mono">{{ profile?.id }}</dd>
        <dt>登录账号</dt>
        <dd class="mono">accountId {{ profile?.accountId }}</dd>
        <dt>手机号</dt>
        <dd class="mono">{{ profile?.phoneMask || '—' }}</dd>
        <dt>实名状态</dt>
        <dd><span class="badge" :class="realName.tone">{{ realName.label }} {{ profile?.realNameStatus }}</span></dd>
        <dt>会员等级</dt>
        <dd><span class="badge" :class="level.tone">{{ level.label }} {{ profile?.memberLevel }}</span></dd>
        <dt>注册渠道</dt>
        <dd>{{ profile?.registerChannel || '—' }}</dd>
        <dt>注册时间</dt>
        <dd class="mono">{{ dateTime(profile?.registeredAt) }}</dd>
        <dt>所属车队</dt>
        <dd>{{ fleetText }}</dd>
        <dt>个人月限额</dt>
        <dd class="mono">{{ limitText }}</dd>
      </dl>
    </div>

    <div class="panel s5">
      <div class="panel-head">
        <span class="panel-title">修改手机号</span>
        <span class="panel-hint">PATCH /me/profile</span>
      </div>
      <form class="form-grid" @submit.prevent="save">
        <div class="field">
          <label for="profile-phone">新手机号</label>
          <input id="profile-phone" v-model="phone" class="control mono" type="tel" maxlength="16"
            placeholder="请输入手机号" autocomplete="tel" :disabled="saving" />
        </div>
        <p class="form-hint">提交后以 AES-GCM 加密入库、HMAC-SHA-256 检索，页面仅回显脱敏号码。演示环境不校验短信验证码。</p>
        <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
        <button class="btn btn-primary" type="submit" :disabled="saving" style="justify-self: start">
          <AppIcon name="check" :size="16" />{{ saving ? '保存中…' : '保存修改' }}
        </button>
      </form>
    </div>
  </div>
</template>
