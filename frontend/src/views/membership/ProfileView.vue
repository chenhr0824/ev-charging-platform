<script setup>
import { computed, onMounted, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import StateBlock from '../../components/StateBlock.vue'
import { getProfile, updateProfile, submitVerification, getFleetInvitations, respondFleetInvitation } from '../../api/membership.js'
import { useResource } from '../../composables/useResource.js'
import { payload } from '../../utils/api.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { commonStatuses, memberLevels, realNameStatuses } from '../../utils/labels.js'
import { dateTime, money } from '../../utils/format.js'
import { showToast } from '../../composables/useToast.js'

const { data: profile, loading, error, load } = useResource(() => getProfile().then(payload))
const phone = ref('')
const saving = ref(false)
const formError = ref('')
const legalName = ref('')
const documentNumber = ref('')
const verificationError = ref('')
const submittingVerification = ref(false)
const invitations = ref([])
const invitationError = ref('')
async function loadInvitations() { try { invitations.value = payload(await getFleetInvitations()) ?? [] } catch (e) { invitationError.value = errorMessage(e) } }
async function respondInvitation(item, decision) {
  if (!window.confirm(`确认${decision === 'ACCEPTED' ? '加入' : '拒绝'}「${item.fleetName}」？`)) return
  try { await respondFleetInvitation(item.id, decision); await Promise.all([load(), loadInvitations()]); showToast('邀请已处理') }
  catch (e) { invitationError.value = errorMessage(e) }
}

async function verify() {
  if (submittingVerification.value) return
  submittingVerification.value = true; verificationError.value = ''
  try {
    await submitVerification({ name: legalName.value, documentNumber: documentNumber.value })
    legalName.value = ''; documentNumber.value = ''; await load(); showToast('实名申请已提交，等待审核')
  } catch (caught) { verificationError.value = fieldError(caught) }
  finally { submittingVerification.value = false }
}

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
  if (!/^1\d{10}$/.test(value)) {
    formError.value = '请输入有效的 11 位手机号。'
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

onMounted(() => { load(); loadInvitations() })
</script>

<template>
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
          <input id="profile-phone" v-model="phone" class="control mono" inputmode="numeric" maxlength="11"
            placeholder="请输入 11 位手机号" autocomplete="tel" :disabled="saving" />
        </div>
        <p class="form-hint">提交后以 AES-GCM 加密入库、HMAC-SHA-256 检索，页面仅回显脱敏号码。演示环境不校验短信验证码。</p>
        <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
        <button class="btn btn-primary" type="submit" :disabled="saving" style="justify-self: start">
          <AppIcon name="check" :size="16" />{{ saving ? '保存中…' : '保存修改' }}
        </button>
      </form>
    </div>
    <div v-if="['UNVERIFIED', 'REJECTED'].includes(profile?.realNameStatus)" class="panel s7">
      <div class="panel-head"><span class="panel-title">提交实名认证</span></div>
      <form class="form-grid" @submit.prevent="verify">
        <div class="field"><label for="real-name">姓名</label><input id="real-name" v-model="legalName" class="control" maxlength="50" autocomplete="name" required /></div>
        <div class="field"><label for="document-number">证件号码</label><input id="document-number" v-model="documentNumber" class="control" maxlength="32" autocomplete="off" required /></div>
        <p class="form-hint">提交后由管理员审核；本演示不接入真实身份核验服务。</p>
        <p v-if="verificationError" class="form-error" role="alert">{{ verificationError }}</p>
        <button class="btn btn-primary" type="submit" :disabled="submittingVerification">提交审核</button>
      </form>
    </div>
    <div class="panel s7">
      <div class="panel-head"><span class="panel-title">车队邀请</span></div>
      <p v-if="invitationError" class="form-error" role="alert">{{ invitationError }}</p>
      <p v-if="!invitations.length" class="form-hint">暂无待处理邀请。</p>
      <div v-for="item in invitations" :key="item.id" class="row">
        <span>{{ item.fleetName }} 邀请您加入车队</span>
        <button class="btn btn-sm" @click="respondInvitation(item, 'ACCEPTED')">接受</button>
        <button class="btn btn-sm" @click="respondInvitation(item, 'DECLINED')">拒绝</button>
      </div>
    </div>
  </div>
</template>
