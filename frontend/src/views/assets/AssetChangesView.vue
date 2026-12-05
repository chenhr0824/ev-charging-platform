<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import AssetTag from '../../components/assets/AssetTag.vue'
import { assetError, assetLabels, assetTime, canAsset, publicAssetReader } from '../../components/assets/assetTools.js'
import { useResource } from '../../composables/useResource.js'
import { showToast } from '../../composables/useToast.js'
import { actor } from '../../session.js'
import {
  createChangeRequest, getChangeRequest, getGun, getPile, getStation, listChangeRequests, listGuns,
  listOperators, listPiles, listStations, readAll, reviewChangeRequest
} from '../../api/assetData.js'
import { changeFields, parentField, parseChangeValue, snapshotRows } from './assetChangeFields.js'

const props = defineProps({ reviewMode: Boolean })
const route = useRoute()
const targetTypes = assetLabels.target
const operations = assetLabels.type
const states = assetLabels.request
const getTarget = { STATION: getStation, PILE: getPile, GUN: getGun }
const pageSize = 15
const page = ref(1)
const activeId = ref(null)
const filter = reactive({ targetType: '', targetId: '', changeType: '', status: '', keyword: '' })
const applied = ref({})
const writing = ref(false)
const reviewing = ref(false)
const formOpen = ref(false)
const formError = ref('')
const reviewError = ref('')
const reviewComment = ref('')
const decision = ref('APPROVE')
const form = reactive({
  targetType: 'STATION', targetId: '', stationId: '', changeType: 'MODIFY',
  destinationStation: '', destinationId: '', reason: '', selected: [], values: {}
})
const detailRequest = useResource(getChangeRequest)
const target = useResource((type, id) => getTarget[type](id))
const stationOptions = useResource(() => readAll(listStations))
const operatorOptions = useResource(() => readAll(listOperators))
const childOptions = useResource((type, id) => readAll(type === 'PILE' ? (p) => listPiles(id, p) : (p) => listGuns(id, p)))
const destinationPiles = useResource((id) => readAll((p) => listPiles(id, p)))
const detailTarget = useResource((type, id) => getTarget[type](id))
const list = useResource(async (criteria, currentPage) => {
  const { targetType, targetId, status, changeType, keyword } = criteria
  const params = {
    targetType: targetType || undefined, targetId: targetType && targetId ? targetId : undefined,
    status: status || undefined
  }
  if (!changeType && !keyword) return listChangeRequests({ ...params, page: currentPage, pageSize })
  const search = keyword.toLocaleLowerCase('zh-CN')
  const rows = (await readAll(listChangeRequests, params)).filter((row) =>
    (!changeType || row.changeType === changeType) &&
    (!search || [row.id, row.targetId, row.reason, row.applicantAccountId].some(
      (value) => String(value ?? '').toLocaleLowerCase('zh-CN').includes(search))))
  return { items: rows.slice((currentPage - 1) * pageSize, currentPage * pageSize), total: rows.length }
})
const { data: requests, loading, error } = list
const { data: detail, loading: detailLoading, error: detailError } = detailRequest
const { data: candidate, loading: candidateLoading, error: candidateError } = target
const { data: stations, error: stationError } = stationOptions
const { data: operators, error: operatorError } = operatorOptions
const { data: children, error: childrenError } = childOptions
const { data: otherPiles, error: destinationsError } = destinationPiles
const { data: namedTarget } = detailTarget
const formOptionsLoading = computed(() =>
  stationOptions.loading.value || operatorOptions.loading.value || childOptions.loading.value || destinationPiles.loading.value)
const canWrite = computed(() => canAsset('assets:write') && !publicAssetReader())
const canReview = computed(() => canAsset('assets:review') && !publicAssetReader())
const ownRequest = computed(() => detail.value && String(detail.value.applicantAccountId) === String(actor.value?.accountId))
const currentFields = computed(() => changeFields[form.targetType])
const hasFieldForm = computed(() => ['MODIFY', 'RETROFIT'].includes(form.changeType))
const snapshot = computed(() => detail.value ? snapshotRows(detail.value.beforeData, detail.value.requestedData, detail.value.afterData) : [])
const filterError = ref('')

function identifier(v) { return /^[1-9]\d*$/.test(String(v ?? '')) }
function targetName(entity) {
  if (!entity) return ''
  return [entity.stationName ?? entity.pileCode ?? entity.gunCode, entity.stationCode ?? entity.model].filter(Boolean).join(' · ')
}

function changePage(next) {
  page.value = next
  list.load(applied.value, next)
}

function search() {
  filterError.value = ''
  const targetId = filter.targetId.trim()
  if (targetId && (!filter.targetType || !identifier(targetId))) {
    filterError.value = '请选择设备类型，并输入有效的设备 ID。'
    return
  }
  applied.value = { ...filter, targetId, keyword: filter.keyword.trim() }
  changePage(1)
}

function resetFilters() {
  Object.assign(filter, { status: props.reviewMode ? 'PENDING' : '', targetType: '', targetId: '', changeType: '', keyword: '' })
  search()
}

async function openDetail(id) {
  activeId.value = id
  reviewError.value = ''
  reviewComment.value = ''
  decision.value = 'APPROVE'
  detailTarget.reset()
  const row = await detailRequest.load(id)
  if (row && activeId.value === id) detailTarget.load(row.targetType, row.targetId)
}

function closeDetail() {
  if (reviewing.value) return
  activeId.value = null
  detailRequest.reset()
  detailTarget.reset()
}

function refreshList() {
  return list.load(applied.value, page.value)
}

async function submitReview() {
  const row = detail.value
  if (reviewing.value || !canReview.value || ownRequest.value || row?.status !== 'PENDING') return
  reviewError.value = ''
  const comment = reviewComment.value.trim()
  const approved = decision.value === 'APPROVE'
  if (!approved && !comment) {
    reviewError.value = '请填写拒绝理由。'
    return
  }
  reviewing.value = true
  try {
    await ElMessageBox.confirm(approved ? '确认通过并应用这条变更申请？' : '确认拒绝这条变更申请？',
      approved ? '通过申请' : '拒绝申请', {
        type: 'warning', confirmButtonText: approved ? '确认通过' : '确认拒绝', cancelButtonText: '取消'
      })
    const updated = await reviewChangeRequest(row.id, { decision: decision.value, ...(comment ? { comment } : {}) })
    detail.value = updated
    showToast(approved ? '申请已批准，变更已应用。' : '申请已拒绝。')
    await refreshList()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') reviewError.value = assetError(error)
  } finally {
    reviewing.value = false
  }
}

function prepareFields() {
  form.selected = []
  form.values = {}
  for (const field of currentFields.value) {
    if (field.key !== 'contactPhone') form.values[field.key] = String(candidate.value?.[field.key] ?? '')
  }
}

async function updateTarget() {
  target.reset()
  prepareFields()
  if (!identifier(form.targetId)) return
  const type = form.targetType
  const id = form.targetId
  const data = await target.load(type, id)
  if (data && form.targetType === type && form.targetId === id && formOpen.value) prepareFields()
}

function updateScope() {
  form.targetId = ''
  formError.value = ''
  target.reset()
  childOptions.reset()
  prepareFields()
  if (form.targetType !== 'STATION' && form.stationId) childOptions.load(form.targetType, form.stationId)
}

function updateOperation() {
  form.destinationId = ''
  form.destinationStation = ''
  destinationPiles.reset()
  prepareFields()
  if (form.changeType === 'MIGRATE' && form.targetType === 'STATION' && !operatorOptions.loaded.value) {
    operatorOptions.load()
  }
}

async function openForm(preset = {}) {
  if (!canWrite.value) return
  const type = Object.hasOwn(targetTypes, preset.targetType) ? preset.targetType : 'STATION'
  const operation = Object.hasOwn(operations, preset.changeType) ? preset.changeType : 'MODIFY'
  Object.assign(form, { targetType: type, stationId: '', targetId: '', changeType: operation, reason: '' })
  target.reset()
  childOptions.reset()
  formError.value = ''
  formOpen.value = true
  const loadStations = !stationOptions.loaded.value ? stationOptions.load() : Promise.resolve()
  updateOperation()
  if (identifier(preset.targetId)) {
    form.targetId = String(preset.targetId)
    const update = updateTarget()
    await Promise.all([loadStations, update])
    if (type !== 'STATION' && candidate.value?.stationId && form.targetId === String(preset.targetId)) {
      form.stationId = String(candidate.value.stationId)
      await childOptions.load(type, form.stationId)
    }
  }
}

function closeForm() {
  if (!writing.value) formOpen.value = false
}

function handleType() {
  form.stationId = ''
  updateScope()
  updateOperation()
}

function selectDestinationStation() {
  form.destinationId = ''
  destinationPiles.reset()
  if (form.destinationStation) destinationPiles.load(form.destinationStation)
}

function valuesForSubmission() {
  if (form.changeType === 'MIGRATE') {
    if (!identifier(form.destinationId)) throw new Error('请选择迁移目标。')
    const key = parentField[form.targetType]
    if (String(candidate.value?.[key]) === form.destinationId) throw new Error('迁移目标须与当前归属不同。')
    return { [key]: form.destinationId }
  }
  if (!hasFieldForm.value) return {}
  if (!form.selected.length) throw new Error('请选择需要修改的字段。')
  const result = Object.fromEntries(currentFields.value.filter((field) => form.selected.includes(field.key))
    .map((field) => [field.key, parseChangeValue(field, form.values[field.key])]))
  const commissioned = Object.hasOwn(result, 'commissionedOn') ? result.commissionedOn : candidate.value.commissionedOn
  const warranty = result.warrantyExpiresOn ?? candidate.value.warrantyExpiresOn
  if (form.targetType === 'PILE' && commissioned && warranty && commissioned > warranty) {
    throw new Error('投运日期不得晚于质保截止日期。')
  }
  return result
}

async function submitRequest() {
  if (writing.value || !canWrite.value) return
  formError.value = ''
  if (!identifier(form.targetId) || !candidate.value || String(candidate.value.id) !== form.targetId) {
    formError.value = '请选择有效的目标设备。'
    return
  }
  const reason = form.reason.trim()
  if (!reason || reason.length > 500) {
    formError.value = '请填写不超过 500 个字符的申请原因。'
    return
  }
  let requestedData
  try { requestedData = valuesForSubmission() } catch (error) {
    formError.value = error.message
    return
  }
  writing.value = true
  try {
    if (['RETIRE', 'DISABLE', 'MIGRATE'].includes(form.changeType)) {
      await ElMessageBox.confirm('确认提交' + operations[form.changeType][0] + '申请？审核通过后才会应用。',
        '确认变更申请', { type: 'warning', confirmButtonText: '确认提交', cancelButtonText: '取消' })
    }
    const result = await createChangeRequest({ targetType: form.targetType, targetId: form.targetId,
      changeType: form.changeType, requestedData, reason })
    formOpen.value = false
    showToast('变更申请已提交。')
    await refreshList()
    await openDetail(result.id)
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') formError.value = assetError(error)
  } finally {
    writing.value = false
  }
}

function display(value) {
  if (value == null) return '—'
  if (typeof value === 'boolean') return value ? '是' : '否'
  if (typeof value === 'object') return JSON.stringify(value, null, 2)
  return String(value)
}

watch(() => props.reviewMode, () => {
  closeDetail()
  closeForm()
  resetFilters()
}, { immediate: true })

watch(() => [route.query.create, route.query.targetType, route.query.targetId, route.query.changeType], () => {
  if (!props.reviewMode && route.query.create === '1') openForm(route.query)
}, { immediate: true })
</script>

<template>
  <section class="assets-page">
    <header class="asset-page-head">
      <div>
        <h1>{{ reviewMode ? '变更审批' : '变更申请' }}</h1>
        <p>{{ reviewMode ? '查看设施变更申请和数据对比，在审核后应用变更。' : '提交场站、充电桩和充电枪的档案及运营变更。' }}</p>
      </div>
      <button v-if="canWrite && !reviewMode" class="btn btn-primary" type="button" @click="openForm()">
        <AppIcon name="plus" />新增申请
      </button>
    </header>

    <div class="asset-panel">
      <form class="asset-toolbar" @submit.prevent="search">
        <label class="asset-filter asset-search">搜索<input v-model="filter.keyword" placeholder="申请编号、目标 ID 或原因" maxlength="100" /></label>
        <label class="asset-filter">申请状态<select v-model="filter.status">
          <option value="">全部状态</option><option v-for="(value, key) in states" :key="key" :value="key">{{ value[0] }}</option>
        </select></label>
        <label class="asset-filter">变更类型<select v-model="filter.changeType">
          <option value="">全部类型</option><option v-for="(value, key) in operations" :key="key" :value="key">{{ value[0] }}</option>
        </select></label>
        <label class="asset-filter">目标类型<select v-model="filter.targetType" @change="filter.targetId = ''">
          <option value="">全部设备</option><option v-for="(value, key) in targetTypes" :key="key" :value="key">{{ value[0] }}</option>
        </select></label>
        <label v-if="filter.targetType" class="asset-filter">设备 ID<input v-model="filter.targetId" inputmode="numeric" maxlength="19" placeholder="选填" /></label>
        <button class="btn btn-primary" type="submit"><AppIcon name="search" />查询</button>
        <button class="btn" type="button" @click="resetFilters">重置</button>
      </form>
      <p v-if="filterError" class="asset-form-error" role="alert">{{ filterError }}</p>
      <StateBlock v-if="loading" title="正在读取申请…" icon="refresh" aria-live="polite" />
      <StateBlock v-else-if="error" kind="error" title="无法读取申请" :message="assetError(error)" action-label="重试" @action="refreshList" />
      <div v-else-if="requests?.items?.length" class="asset-table-wrap">
        <table class="asset-table">
          <thead><tr><th>申请</th><th>目标设备</th><th>变更类型</th><th>申请状态</th><th>申请人</th><th>提交时间</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="row in requests.items" :key="row.id">
              <td><strong class="mono">#{{ row.id }}</strong><div class="muted small request-reason">{{ row.reason }}</div></td>
              <td><AssetTag kind="target" :value="row.targetType" /> <span class="mono">#{{ row.targetId }}</span></td>
              <td><AssetTag kind="type" :value="row.changeType" /></td>
              <td><AssetTag kind="request" :value="row.status" /></td>
              <td class="mono">{{ row.applicantAccountId }}</td>
              <td>{{ assetTime(row.submittedAt) }}</td>
              <td><button class="link-btn" type="button" @click="openDetail(row.id)">详情</button></td>
            </tr>
          </tbody>
        </table>
      </div>
      <StateBlock v-else :title="reviewMode && applied.status === 'PENDING' ? '暂无待审核申请' : '没有符合条件的申请'" message="可调整筛选条件后重新查询。" />
      <PagerBar v-if="requests?.total > 0" :total="Number(requests.total)" :page="page" :page-size="pageSize" @change="changePage" />
    </div>

    <BaseDrawer :open="activeId != null" :title="'变更申请 #' + (activeId ?? '')" @close="closeDetail">
      <StateBlock v-if="detailLoading" title="正在读取申请详情…" icon="refresh" />
      <StateBlock v-else-if="detailError" kind="error" title="无法读取申请详情" :message="assetError(detailError)" action-label="重试" @action="openDetail(activeId)" />
      <div v-else-if="detail" class="stack">
        <div class="row"><AssetTag kind="request" :value="detail.status" /><AssetTag kind="type" :value="detail.changeType" /></div>
        <dl class="asset-detail-grid">
          <div><dt>目标设备</dt><dd>{{ targetTypes[detail.targetType]?.[0] }} · #{{ detail.targetId }} {{ targetName(namedTarget) }}</dd></div>
          <div><dt>申请人</dt><dd>{{ detail.applicantAccountId }}</dd></div>
          <div><dt>申请时间</dt><dd>{{ assetTime(detail.submittedAt) }}</dd></div>
          <div><dt>审核人 / 审核时间</dt><dd>{{ detail.reviewerAccountId ?? '—' }} / {{ assetTime(detail.reviewedAt) }}</dd></div>
          <div v-if="detail.appliedAt"><dt>应用变更时间</dt><dd>{{ assetTime(detail.appliedAt) }}</dd></div>
          <div class="asset-form-wide"><dt>申请原因</dt><dd>{{ detail.reason }}</dd></div>
          <div v-if="detail.reviewComment" class="asset-form-wide"><dt>审核意见</dt><dd>{{ detail.reviewComment }}</dd></div>
        </dl>
        <section v-if="snapshot.length">
          <h3 class="asset-section-title">变更数据对比</h3>
          <div class="asset-table-wrap">
            <table class="asset-table snapshot-table">
              <thead><tr><th>字段</th><th>变更前</th><th>申请值</th><th v-if="detail.afterData">变更后</th></tr></thead>
              <tbody><tr v-for="row in snapshot" :key="row.key">
                <th>{{ row.label }}</th><td>{{ display(row.values[0]) }}</td><td>{{ display(row.values[1]) }}</td>
                <td v-if="detail.afterData">{{ display(row.values[2]) }}</td>
              </tr></tbody>
            </table>
          </div>
        </section>
        <section v-if="reviewMode && canReview && detail.status === 'PENDING'" class="asset-form">
          <p v-if="ownRequest" class="asset-form-error">申请人不能审核自己的申请。</p>
          <form v-else class="asset-form" @submit.prevent="submitReview">
            <label>审核决定<select v-model="decision" aria-label="审核决定"><option value="APPROVE">通过并应用</option><option value="REJECT">拒绝申请</option></select></label>
            <label>{{ decision === 'REJECT' ? '拒绝理由' : '审核意见（选填）' }}
              <textarea v-model="reviewComment" maxlength="500" :required="decision === 'REJECT'" />
            </label>
            <p v-if="reviewError" class="asset-form-error" role="alert">{{ reviewError }}</p>
            <button class="btn btn-primary" type="submit" :disabled="reviewing">{{ reviewing ? '正在审核…' : '提交审核' }}</button>
          </form>
        </section>
      </div>
    </BaseDrawer>

    <BaseDrawer :open="formOpen" title="新增变更申请" @close="closeForm">
      <form id="asset-change-form" class="asset-form" @submit.prevent="submitRequest">
        <fieldset class="asset-form-grid change-fieldset" :disabled="writing">
          <label>目标类型<select v-model="form.targetType" aria-label="目标类型" @change="handleType">
            <option v-for="(value, key) in targetTypes" :key="key" :value="key">{{ value[0] }}</option>
          </select></label>
          <label>变更类型<select v-model="form.changeType" aria-label="变更类型" @change="updateOperation">
            <option v-for="(value, key) in operations" :key="key" :value="key">{{ value[0] }}</option>
          </select></label>
          <label v-if="form.targetType !== 'STATION'">目标场站<select v-model="form.stationId" aria-label="目标场站" required @change="updateScope">
            <option value="">请选择场站</option><option v-for="s in stations ?? []" :key="s.id" :value="String(s.id)">{{ s.stationName }}</option>
          </select></label>
          <label>目标设备<select v-model="form.targetId" aria-label="目标设备" required @change="updateTarget">
            <option value="">请选择{{ targetTypes[form.targetType][0] }}</option>
            <option v-for="item in (form.targetType === 'STATION' ? stations : children) ?? []" :key="item.id" :value="String(item.id)">
              {{ targetName(item) }}
            </option>
          </select></label>
          <template v-if="form.changeType === 'MIGRATE'">
            <label v-if="form.targetType === 'GUN'">迁入场站<select v-model="form.destinationStation" required @change="selectDestinationStation">
              <option value="">选择迁入场站</option><option v-for="s in stations ?? []" :key="s.id" :value="String(s.id)">{{ s.stationName }}</option>
            </select></label>
            <label>迁移目标<select v-model="form.destinationId" required>
              <option value="">选择迁移目标</option>
              <template v-if="form.targetType === 'STATION'">
                <option v-for="item in operators ?? []" :key="item.id" :value="String(item.id)">{{ item.operatorName }}</option>
              </template>
              <template v-else>
                <option v-for="item in (form.targetType === 'PILE' ? stations : otherPiles) ?? []" :key="item.id" :value="String(item.id)">{{ targetName(item) }}</option>
              </template>
            </select></label>
          </template>
        </fieldset>
        <p v-if="stationError || childrenError || operatorError || destinationsError || candidateError" role="alert" class="asset-form-error">
          {{ assetError(stationError || childrenError || operatorError || destinationsError || candidateError) }}
        </p>
        <p v-if="candidateLoading || formOptionsLoading" class="muted" aria-live="polite">正在读取设备档案…</p>
        <fieldset v-if="hasFieldForm && candidate" class="change-fieldset asset-form-grid" :disabled="writing">
          <legend>选择并填写变更字段</legend>
          <div v-for="field in currentFields" :key="field.key" class="change-field">
            <label class="change-checkbox"><input v-model="form.selected" type="checkbox" :value="field.key" />{{ field.label }}</label>
            <select v-if="form.selected.includes(field.key) && field.options" v-model="form.values[field.key]" :aria-label="field.label" required>
              <option value="">请选择</option><option v-for="(name, code) in field.options" :key="code" :value="code">{{ name }}</option>
            </select>
            <input v-else-if="form.selected.includes(field.key)" v-model="form.values[field.key]" :aria-label="field.label"
              :type="field.type ?? 'text'" :inputmode="'min' in field ? (field.scale ? 'decimal' : 'numeric') : undefined"
              :maxlength="field.maxLength" :placeholder="field.key === 'contactPhone' ? '填写新号码，留空清除' : ''" :required="!field.optional" />
          </div>
        </fieldset>
        <label>申请原因<textarea v-model="form.reason" required maxlength="500" :disabled="writing" placeholder="说明变更原因" /></label>
        <p v-if="formError" class="asset-form-error" role="alert">{{ formError }}</p>
      </form>
      <template #foot>
        <button class="btn" type="button" :disabled="writing" @click="closeForm">取消</button>
        <button class="btn btn-primary" type="submit" form="asset-change-form" :disabled="writing || candidateLoading || formOptionsLoading">
          {{ writing ? '正在提交…' : '提交申请' }}
        </button>
      </template>
    </BaseDrawer>
  </section>
</template>

<style scoped>
.request-reason { max-width: 280px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.snapshot-table { min-width: 350px; table-layout: fixed; }
.snapshot-table td { white-space: pre-wrap; overflow-wrap: anywhere; }
.snapshot-table th, .snapshot-table td { padding: 8px; }
.change-fieldset { min-width: 0; margin: 0; padding: 0; border: 0; }
.change-fieldset legend { margin-bottom: 7px; font-weight: 700; }
.change-field { padding: 6px 0; display: grid; gap: 5px; }
.change-field .change-checkbox { display: flex; align-items: center; gap: 7px; }
.change-checkbox input { width: auto; accent-color: var(--charge); }
</style>
