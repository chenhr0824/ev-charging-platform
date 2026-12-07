<script setup>
import { computed, onMounted, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import { getChangeRequest, getChangeRequests, reviewChangeRequest } from '../../api/assetData.js'
import { actor } from '../../session.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { dateTime } from '../../utils/format.js'
import { showToast } from '../../composables/useToast.js'

const CHANGE_TYPES = {
  MODIFY: '信息变更', RETROFIT: '设备改造', MIGRATE: '归属迁移',
  RETIRE: '退役', DISABLE: '停用', ENABLE: '启用'
}
const CHANGE_STATUS = {
  PENDING: { label: '待审核', tone: 'b-warn' },
  APPLIED: { label: '已生效', tone: 'b-ok' },
  REJECTED: { label: '已驳回', tone: 'b-danger' }
}
const TARGET_LABELS = { STATION: '场站', PILE: '充电桩', GUN: '充电枪' }
const statusOptions = [
  { value: 'PENDING', label: '待审核' },
  { value: 'APPLIED', label: '已生效' },
  { value: 'REJECTED', label: '已驳回' },
  { value: '', label: '全部申请' }
]

const rows = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = 10
const status = ref('PENDING')
const loading = ref(true)
const error = ref(null)

const detailOpen = ref(false)
const detail = ref(null)
const detailLoading = ref(false)
const detailError = ref('')
const reviewComment = ref('')
const reviewError = ref('')
const reviewing = ref(false)
let listRequest = 0

const isOwn = computed(() =>
  String(detail.value?.applicantAccountId ?? '') === String(actor.value?.accountId ?? ''))
const canReview = computed(() => actor.value?.permissions?.includes('assets:review')
  && detail.value?.status === 'PENDING' && !isOwn.value)

async function load() {
  const request = ++listRequest
  loading.value = true
  error.value = null
  const params = { page: page.value, pageSize }
  if (status.value) params.status = status.value
  try {
    const data = await getChangeRequests(params)
    if (request !== listRequest) return
    rows.value = data.items
    total.value = Number(data.total)
    const lastPage = Math.max(1, Math.ceil(total.value / pageSize))
    if (page.value > lastPage) {
      page.value = lastPage
      await load()
    }
  } catch (caught) {
    if (request === listRequest) error.value = caught
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function changeStatus(value) {
  if (status.value === value) return
  status.value = value
  page.value = 1
  load()
}

function changePage(next) {
  page.value = next
  load()
}

async function openDetail(row) {
  detailOpen.value = true
  detail.value = null
  detailError.value = ''
  reviewComment.value = ''
  reviewError.value = ''
  detailLoading.value = true
  try {
    detail.value = await getChangeRequest(row.id)
  } catch (caught) {
    detailError.value = errorMessage(caught)
  } finally {
    detailLoading.value = false
  }
}

async function review(decision) {
  if (reviewing.value || !canReview.value) return
  reviewError.value = ''
  const comment = reviewComment.value.trim()
  if (decision === 'REJECT' && !comment) {
    reviewError.value = '驳回时必须填写审核意见。'
    return
  }
  reviewing.value = true
  try {
    await reviewChangeRequest(detail.value.id, { decision, comment: comment || null })
    detailOpen.value = false
    showToast(decision === 'APPROVE' ? '变更已审核通过并生效' : '变更已驳回')
    load()
  } catch (caught) {
    reviewError.value = fieldError(caught)
  } finally {
    reviewing.value = false
  }
}

function targetLabel(item) {
  if (!item) return '—'
  return `${TARGET_LABELS[item.targetType] ?? item.targetType} #${item.targetId}`
}

function pretty(value) {
  if (value === null || value === undefined) return '—'
  return JSON.stringify(value, null, 2)
}

onMounted(load)
</script>

<template>
  <div class="page-head">
    <div>
      <h1>资产变更审核</h1>
      <p class="page-sub">审核场站、充电桩和充电枪的变更申请；申请人不能审核自己的申请，通过后立即写入设备档案。</p>
    </div>
    <div class="page-actions">
      <button class="btn" type="button" :disabled="loading" @click="load">
        <AppIcon name="refresh" :size="15" />刷新
      </button>
    </div>
  </div>

  <div class="chips" style="margin-bottom: 18px">
    <button v-for="option in statusOptions" :key="option.value || 'ALL'" class="chip"
      :class="{ active: status === option.value }" type="button" @click="changeStatus(option.value)">
      {{ option.label }}
    </button>
  </div>

  <section class="panel">
    <div v-if="loading" class="skeleton"><div class="sk" /><div class="sk" /><div class="sk" /><div class="sk" /></div>
    <StateBlock v-else-if="error" kind="error" :title="errorTitle(error)" :message="errorMessage(error)"
      action-label="重试" @action="load" />
    <StateBlock v-else-if="!rows.length" title="当前筛选下没有变更申请" icon="inbox" />
    <template v-else>
      <div class="table-wrap">
        <table>
          <thead>
            <tr><th>编号</th><th>目标</th><th>变更类型</th><th>申请人</th><th>提交时间</th><th>状态</th><th></th></tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id">
              <td class="mono">#{{ row.id }}</td>
              <td>{{ targetLabel(row) }}</td>
              <td>{{ CHANGE_TYPES[row.changeType] ?? row.changeType }}</td>
              <td class="mono">account #{{ row.applicantAccountId }}</td>
              <td>{{ dateTime(row.submittedAt) }}</td>
              <td><span class="badge" :class="CHANGE_STATUS[row.status]?.tone ?? 'b-neutral'">{{ CHANGE_STATUS[row.status]?.label ?? row.status }}</span></td>
              <td><button class="btn btn-sm" type="button" @click="openDetail(row)">查看</button></td>
            </tr>
          </tbody>
        </table>
      </div>
      <PagerBar v-if="total > pageSize" :total="total" :page="page" :page-size="pageSize" @change="changePage" />
    </template>
  </section>

  <BaseDrawer :open="detailOpen" title="变更申请详情" @close="detailOpen = false">
    <p v-if="detailLoading" class="muted" role="status">正在读取申请详情…</p>
    <StateBlock v-else-if="detailError" kind="error" title="详情读取失败" :message="detailError" />
    <template v-else-if="detail">
      <dl class="kv">
        <dt>申请编号</dt><dd class="mono">#{{ detail.id }}</dd>
        <dt>目标</dt><dd>{{ targetLabel(detail) }}</dd>
        <dt>变更类型</dt><dd>{{ CHANGE_TYPES[detail.changeType] ?? detail.changeType }}</dd>
        <dt>申请人</dt><dd class="mono">account #{{ detail.applicantAccountId }}</dd>
        <dt>提交时间</dt><dd>{{ dateTime(detail.submittedAt) }}</dd>
        <dt>状态</dt><dd><span class="badge" :class="CHANGE_STATUS[detail.status]?.tone ?? 'b-neutral'">{{ CHANGE_STATUS[detail.status]?.label ?? detail.status }}</span></dd>
        <dt>变更原因</dt><dd>{{ detail.reason }}</dd>
        <template v-if="detail.reviewedAt">
          <dt>审核时间</dt><dd>{{ dateTime(detail.reviewedAt) }}</dd>
          <dt>审核人</dt><dd class="mono">account #{{ detail.reviewerAccountId }}</dd>
          <dt>审核意见</dt><dd>{{ detail.reviewComment || '—' }}</dd>
        </template>
      </dl>

      <h3 class="drawer-section-title">变更前快照</h3>
      <pre class="json-block">{{ pretty(detail.beforeData) }}</pre>
      <h3 class="drawer-section-title">申请修改内容</h3>
      <pre class="json-block">{{ pretty(detail.requestedData) }}</pre>
      <template v-if="detail.afterData">
        <h3 class="drawer-section-title">审核后快照</h3>
        <pre class="json-block">{{ pretty(detail.afterData) }}</pre>
      </template>

      <template v-if="detail.status === 'PENDING'">
        <h3 class="drawer-section-title">审核处理</h3>
        <p v-if="isOwn" class="form-hint">这是当前账号提交的申请，不能由本人审核；请由其他管理员处理。</p>
        <template v-else>
          <div class="field">
            <label for="review-comment">审核意见（驳回时必填）</label>
            <textarea id="review-comment" v-model.trim="reviewComment" class="control" rows="3" maxlength="500"></textarea>
          </div>
          <p v-if="reviewError" class="form-error" role="alert">{{ reviewError }}</p>
          <div class="review-actions">
            <button class="btn btn-primary" type="button" :disabled="reviewing" @click="review('APPROVE')">
              审核通过并生效
            </button>
            <button class="btn btn-danger" type="button" :disabled="reviewing" @click="review('REJECT')">
              驳回申请
            </button>
          </div>
        </template>
      </template>
    </template>
  </BaseDrawer>
</template>

<style scoped>
.muted { color: var(--muted); }
.form-hint { color: var(--muted); font-size: 11.5px; line-height: 1.6; margin: 0; }
.form-error { color: var(--danger, #b4543a); font-size: 12.5px; margin: 8px 0 0; }
.json-block {
  margin: 0 0 8px; padding: 12px; border: 1px solid var(--rule); border-radius: 8px;
  background: #f7faf8; font: 11.5px/1.65 var(--mono); white-space: pre-wrap; overflow-wrap: anywhere;
}
.review-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 12px; }
</style>
