<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import StateBlock from '../../components/StateBlock.vue'
import {
  createAcceptance, createChangeRequest, createGun, createPile, createStation,
  getAcceptances, getAssetSummary, getChangeRequests, getGuns, getOperators,
  getPileHistory, getPiles, getStations, readAll
} from '../../api/assetData.js'
import { actor } from '../../session.js'
import { errorMessage, errorTitle, fieldError } from '../../utils/apiError.js'
import { dateTime, isoDateOnly } from '../../utils/format.js'
import { showToast } from '../../composables/useToast.js'

const STATION_STATUS = {
  PREPARING: { label: '筹备中', tone: 'b-neutral' },
  OPERATING: { label: '运营中', tone: 'b-ok' },
  SUSPENDED: { label: '已暂停', tone: 'b-warn' },
  RETIRED: { label: '已退役', tone: 'b-danger' }
}
const DEVICE_STATUS = {
  IDLE: { label: '空闲', tone: 'b-ok' },
  OCCUPIED: { label: '占用', tone: 'b-info' },
  FAULT: { label: '故障', tone: 'b-danger' },
  OFFLINE: { label: '离线', tone: 'b-neutral' }
}
const GUN_TYPES = { DC_FAST: '直流快充', AC_SLOW: '交流慢充' }
const CHANGE_TYPES = {
  MODIFY: '信息变更',
  RETROFIT: '设备改造',
  MIGRATE: '归属迁移',
  RETIRE: '退役',
  DISABLE: '停用',
  ENABLE: '启用'
}
const CHANGE_STATUS = {
  PENDING: { label: '待审核', tone: 'b-warn' },
  APPLIED: { label: '已生效', tone: 'b-ok' },
  REJECTED: { label: '已驳回', tone: 'b-danger' }
}
const TARGET_LABELS = { STATION: '场站', PILE: '充电桩', GUN: '充电枪' }

const loading = ref(true)
const error = ref(null)
const summary = ref(null)
const operators = ref([])
const stations = ref([])
const selectedStation = ref(null)
const piles = ref([])
const pilesLoading = ref(false)
const selectedPile = ref(null)
const guns = ref([])
const acceptances = ref([])
const history = ref([])
const detailError = ref('')
const detailLoading = ref(false)
const changes = ref([])
const changesLoading = ref(false)
const changesError = ref('')
let stationRequest = 0
let pileRequest = 0

const canReview = computed(() => actor.value?.permissions?.includes('assets:review'))
const selectedGuns = computed(() => guns.value.filter((gun) => String(gun.pileId) === String(selectedPile.value?.id)))
const metrics = computed(() => [
  { label: '场站', value: summary.value?.stationCount, unit: '座' },
  { label: '充电桩', value: summary.value?.pileCount, unit: '台' },
  { label: '充电枪', value: summary.value?.gunCount, unit: '把' },
  { label: '空闲枪', value: summary.value?.idleGunCount, unit: '把' },
  { label: '故障枪', value: summary.value?.faultGunCount, unit: '把' },
  { label: '离线枪', value: summary.value?.offlineGunCount, unit: '把' }
])

function operatorName(id) {
  return operators.value.find((item) => String(item.id) === String(id))?.operatorName ?? `运营商 #${id}`
}

function stationTone(status) {
  return STATION_STATUS[status]?.tone ?? 'b-neutral'
}

function deviceTone(status) {
  return DEVICE_STATUS[status]?.tone ?? 'b-neutral'
}

function changeTone(status) {
  return CHANGE_STATUS[status]?.tone ?? 'b-neutral'
}

async function loadOverview(stationId = selectedStation.value?.id) {
  loading.value = true
  error.value = null
  try {
    const [counts, operatorRows, stationRows] = await Promise.all([
      getAssetSummary(),
      readAll(getOperators),
      readAll(getStations)
    ])
    summary.value = counts
    operators.value = operatorRows
    stations.value = stationRows
      .sort((left, right) => String(left.stationCode).localeCompare(String(right.stationCode)))
    const keep = stations.value.find((station) => String(station.id) === String(stationId))
    if (keep) await selectStation(keep)
    else if (stations.value.length) await selectStation(stations.value[0])
    else clearStation()
  } catch (caught) {
    error.value = caught
  } finally {
    loading.value = false
  }
}

async function loadChanges() {
  changesLoading.value = true
  changesError.value = ''
  try {
    changes.value = (await getChangeRequests({ page: 1, pageSize: 15 })).items
  } catch (caught) {
    changesError.value = errorMessage(caught)
  } finally {
    changesLoading.value = false
  }
}

function clearStation() {
  stationRequest += 1
  pileRequest += 1
  selectedStation.value = null
  selectedPile.value = null
  piles.value = []
  guns.value = []
  acceptances.value = []
  history.value = []
  pilesLoading.value = false
  detailLoading.value = false
}

async function selectStation(station) {
  if (!station) {
    clearStation()
    return
  }
  const request = ++stationRequest
  pileRequest += 1
  selectedStation.value = station
  selectedPile.value = null
  piles.value = []
  guns.value = []
  acceptances.value = []
  history.value = []
  pilesLoading.value = true
  detailLoading.value = false
  detailError.value = ''
  try {
    const pileRows = await readAll((params) => getPiles(station.id, params))
    if (request !== stationRequest) return
    piles.value = pileRows
    if (piles.value.length) await selectPile(piles.value[0])
  } catch (caught) {
    if (request === stationRequest) detailError.value = errorMessage(caught)
  } finally {
    if (request === stationRequest) pilesLoading.value = false
  }
}

async function selectPile(pile) {
  if (!pile || !selectedStation.value) return
  const request = ++pileRequest
  const stationId = selectedStation.value.id
  selectedPile.value = pile
  guns.value = []
  acceptances.value = []
  history.value = []
  detailLoading.value = true
  detailError.value = ''
  try {
    const [gunRows, acceptancePage, historyPage] = await Promise.all([
      readAll((params) => getGuns(stationId, params)),
      getAcceptances(pile.id, { page: 1, pageSize: 20 }),
      getPileHistory(pile.id, { page: 1, pageSize: 8 })
    ])
    if (request !== pileRequest) return
    guns.value = gunRows
    acceptances.value = acceptancePage.items
    history.value = historyPage.items
  } catch (caught) {
    if (request === pileRequest) detailError.value = errorMessage(caught)
  } finally {
    if (request === pileRequest) detailLoading.value = false
  }
}

async function refreshStationData() {
  if (!selectedStation.value) return
  const stationId = selectedStation.value.id
  const pileId = selectedPile.value?.id
  const rows = await readAll((params) => getPiles(stationId, params))
  if (stationId !== selectedStation.value?.id) return
  piles.value = rows
  const pile = rows.find((item) => String(item.id) === String(pileId)) ?? rows[0]
  if (pile) await selectPile(pile)
  else selectedPile.value = null
}

const stationOpen = ref(false)
const stationSaving = ref(false)
const stationError = ref('')
const stationForm = reactive({
  stationCode: '', operatorId: '', stationName: '', address: '', longitude: '116.3100000',
  latitude: '39.9800000', parkingSpaces: '10', businessHours: '07:00-22:00',
  parkingFeeStandard: '充电期间免费停车 2 小时', contactPhone: '', remark: ''
})

function openStation() {
  stationForm.stationCode = ''
  stationForm.operatorId = operators.value[0]?.id ?? ''
  stationForm.stationName = ''
  stationForm.address = ''
  stationForm.longitude = '116.3100000'
  stationForm.latitude = '39.9800000'
  stationForm.parkingSpaces = '10'
  stationForm.businessHours = '07:00-22:00'
  stationForm.parkingFeeStandard = '充电期间免费停车 2 小时'
  stationForm.contactPhone = ''
  stationForm.remark = ''
  stationError.value = ''
  stationOpen.value = true
}

async function submitStation() {
  if (stationSaving.value) return
  stationError.value = ''
  if (!stationForm.stationCode.trim() || !stationForm.stationName.trim() || !stationForm.address.trim()) {
    stationError.value = '请填写场站编号、名称和地址。'
    return
  }
  if (!stationForm.operatorId) {
    stationError.value = '请选择所属运营商。'
    return
  }
  if (!/^[0-9]+$/.test(stationForm.parkingSpaces) || Number(stationForm.parkingSpaces) < 0) {
    stationError.value = '停车位须为不小于 0 的整数。'
    return
  }
  const body = {
    stationCode: stationForm.stationCode.trim(),
    operatorId: String(stationForm.operatorId),
    stationName: stationForm.stationName.trim(),
    address: stationForm.address.trim(),
    longitude: stationForm.longitude.trim(),
    latitude: stationForm.latitude.trim(),
    parkingSpaces: Number(stationForm.parkingSpaces),
    businessHours: stationForm.businessHours.trim(),
    parkingFeeStandard: stationForm.parkingFeeStandard.trim()
  }
  if (stationForm.contactPhone.trim()) body.contactPhone = stationForm.contactPhone.trim()
  if (stationForm.remark.trim()) body.remark = stationForm.remark.trim()
  stationSaving.value = true
  try {
    const created = await createStation(body)
    stationOpen.value = false
    showToast('场站已建档，初始状态为筹备中')
    await loadOverview(created.id)
  } catch (caught) {
    stationError.value = fieldError(caught)
  } finally {
    stationSaving.value = false
  }
}

const pileOpen = ref(false)
const pileSaving = ref(false)
const pileError = ref('')
const pileForm = reactive({
  pileCode: '', model: '', ratedPowerKw: '120.00', gunCapacity: '2',
  communicationProtocol: 'OCPP 1.6', warrantyExpiresOn: '', commissionedOn: '', remark: ''
})

function openPile() {
  if (!selectedStation.value) return
  const nextYear = new Date()
  nextYear.setFullYear(nextYear.getFullYear() + 1)
  pileForm.pileCode = ''
  pileForm.model = ''
  pileForm.ratedPowerKw = '120.00'
  pileForm.gunCapacity = '2'
  pileForm.communicationProtocol = 'OCPP 1.6'
  pileForm.warrantyExpiresOn = isoDateOnly(nextYear)
  pileForm.commissionedOn = ''
  pileForm.remark = ''
  pileError.value = ''
  pileOpen.value = true
}

async function submitPile() {
  if (pileSaving.value) return
  pileError.value = ''
  if (!pileForm.pileCode.trim() || !pileForm.model.trim()) {
    pileError.value = '请填写充电桩编号和型号。'
    return
  }
  if (!/^[0-9]+(\.[0-9]{1,2})?$/.test(pileForm.ratedPowerKw) || Number(pileForm.ratedPowerKw) <= 0) {
    pileError.value = '额定功率须为大于 0、最多两位小数的数值。'
    return
  }
  if (!/^[0-9]+$/.test(pileForm.gunCapacity) || Number(pileForm.gunCapacity) < 1) {
    pileError.value = '枪容量须为正整数。'
    return
  }
  if (!pileForm.warrantyExpiresOn) {
    pileError.value = '请填写质保截止日期。'
    return
  }
  if (pileForm.commissionedOn && pileForm.commissionedOn > pileForm.warrantyExpiresOn) {
    pileError.value = '投运日期不得晚于质保截止日期。'
    return
  }
  const body = {
    pileCode: pileForm.pileCode.trim(),
    stationId: String(selectedStation.value.id),
    model: pileForm.model.trim(),
    ratedPowerKw: pileForm.ratedPowerKw.trim(),
    gunCapacity: Number(pileForm.gunCapacity),
    communicationProtocol: pileForm.communicationProtocol.trim(),
    warrantyExpiresOn: pileForm.warrantyExpiresOn
  }
  if (pileForm.commissionedOn) body.commissionedOn = pileForm.commissionedOn
  if (pileForm.remark.trim()) body.remark = pileForm.remark.trim()
  pileSaving.value = true
  try {
    const created = await createPile(body)
    pileOpen.value = false
    showToast('充电桩已建档，需登记充电枪并验收后才能启用')
    await refreshStationData()
    if (created) {
      const pile = piles.value.find((item) => String(item.id) === String(created.id))
      if (pile) await selectPile(pile)
    }
  } catch (caught) {
    pileError.value = fieldError(caught)
  } finally {
    pileSaving.value = false
  }
}

const gunOpen = ref(false)
const gunSaving = ref(false)
const gunError = ref('')
const gunForm = reactive({
  gunCode: '', gunNo: '', gunType: 'DC_FAST', interfaceStandard: 'GB/T 20234', maxPowerKw: '', remark: ''
})

function openGun() {
  if (!selectedPile.value) return
  const nextNo = Math.max(0, ...selectedGuns.value.map((gun) => Number(gun.gunNo))) + 1
  gunForm.gunCode = `${selectedPile.value.pileCode}-G${nextNo}`
  gunForm.gunNo = String(nextNo)
  gunForm.gunType = 'DC_FAST'
  gunForm.interfaceStandard = 'GB/T 20234'
  gunForm.maxPowerKw = selectedPile.value.ratedPowerKw
  gunForm.remark = ''
  gunError.value = ''
  gunOpen.value = true
}

async function submitGun() {
  if (gunSaving.value) return
  gunError.value = ''
  if (!gunForm.gunCode.trim() || !gunForm.interfaceStandard.trim()) {
    gunError.value = '请填写充电枪编号和接口标准。'
    return
  }
  if (!/^[0-9]+$/.test(gunForm.gunNo) || Number(gunForm.gunNo) < 1) {
    gunError.value = '枪序号须为正整数。'
    return
  }
  if (!/^[0-9]+(\.[0-9]{1,2})?$/.test(gunForm.maxPowerKw) || Number(gunForm.maxPowerKw) <= 0) {
    gunError.value = '单枪功率须为大于 0、最多两位小数的数值。'
    return
  }
  const body = {
    gunCode: gunForm.gunCode.trim(),
    pileId: String(selectedPile.value.id),
    gunNo: Number(gunForm.gunNo),
    gunType: gunForm.gunType,
    interfaceStandard: gunForm.interfaceStandard.trim(),
    maxPowerKw: gunForm.maxPowerKw.trim()
  }
  if (gunForm.remark.trim()) body.remark = gunForm.remark.trim()
  gunSaving.value = true
  try {
    await createGun(body)
    gunOpen.value = false
    showToast('充电枪已登记')
    await selectPile(selectedPile.value)
  } catch (caught) {
    gunError.value = fieldError(caught)
  } finally {
    gunSaving.value = false
  }
}

const acceptanceOpen = ref(false)
const acceptanceSaving = ref(false)
const acceptanceError = ref('')
const acceptanceForm = reactive({
  protocolTestResult: 'PASS', acceptanceResult: 'PASS', nameplateCheckResult: 'PASS',
  interfaceCheckResult: 'PASS', notes: ''
})

function openAcceptance() {
  if (!selectedPile.value) return
  acceptanceForm.protocolTestResult = 'PASS'
  acceptanceForm.acceptanceResult = 'PASS'
  acceptanceForm.nameplateCheckResult = 'PASS'
  acceptanceForm.interfaceCheckResult = 'PASS'
  acceptanceForm.notes = ''
  acceptanceError.value = ''
  acceptanceOpen.value = true
}

async function submitAcceptance() {
  if (acceptanceSaving.value) return
  acceptanceError.value = ''
  if (acceptanceForm.notes.length > 1000) {
    acceptanceError.value = '验收备注不能超过 1000 个字符。'
    return
  }
  const at = new Date().toISOString()
  const body = {
    protocolTestResult: acceptanceForm.protocolTestResult,
    protocolTestedAt: at,
    acceptanceResult: acceptanceForm.acceptanceResult,
    nameplateCheckResult: acceptanceForm.nameplateCheckResult,
    interfaceCheckResult: acceptanceForm.interfaceCheckResult,
    acceptedAt: at
  }
  if (acceptanceForm.notes.trim()) body.notes = acceptanceForm.notes.trim()
  acceptanceSaving.value = true
  try {
    await createAcceptance(selectedPile.value.id, body)
    acceptanceOpen.value = false
    showToast('验收记录已保存，设备可用性已重算')
    await refreshStationData()
  } catch (caught) {
    acceptanceError.value = fieldError(caught)
  } finally {
    acceptanceSaving.value = false
  }
}

const changeOpen = ref(false)
const changeSaving = ref(false)
const changeError = ref('')
const changeTarget = ref(null)
const changeValues = ref({})
const changeDestination = ref('')
const changeForm = reactive({ targetType: '', targetId: '', targetLabel: '', changeType: 'MODIFY', reason: '' })

const changeFieldDefs = computed(() => {
  const target = changeTarget.value
  const type = changeForm.targetType
  if (!target || !['MODIFY', 'RETROFIT'].includes(changeForm.changeType)) return []
  if (type === 'STATION') {
    return [
      { key: 'stationName', label: '场站名称', current: target.stationName },
      { key: 'address', label: '详细地址', current: target.address },
      { key: 'longitude', label: '经度', current: target.longitude },
      { key: 'latitude', label: '纬度', current: target.latitude },
      { key: 'parkingSpaces', label: '停车位', type: 'number', current: target.parkingSpaces },
      { key: 'businessHours', label: '营业时间', current: target.businessHours },
      { key: 'parkingFeeStandard', label: '停车费标准', current: target.parkingFeeStandard },
      { key: 'contactPhone', label: '联系电话', type: 'tel', current: target.contactPhoneMask },
      { key: 'remark', label: '备注', current: target.remark }
    ]
  }
  if (type === 'PILE') {
    return [
      { key: 'model', label: '设备型号', current: target.model },
      { key: 'ratedPowerKw', label: '额定功率 (kW)', current: target.ratedPowerKw },
      { key: 'gunCapacity', label: '枪容量', type: 'number', current: target.gunCapacity },
      { key: 'communicationProtocol', label: '通信协议', current: target.communicationProtocol },
      { key: 'commissionedOn', label: '投运日期', type: 'date', current: target.commissionedOn },
      { key: 'warrantyExpiresOn', label: '质保截止', type: 'date', current: target.warrantyExpiresOn },
      { key: 'remark', label: '备注', current: target.remark }
    ]
  }
  return [
    { key: 'gunNo', label: '枪序号', type: 'number', current: target.gunNo },
    { key: 'gunType', label: '枪类型', current: GUN_TYPES[target.gunType] ?? target.gunType, options: GUN_TYPES },
    { key: 'interfaceStandard', label: '接口标准', current: target.interfaceStandard },
    { key: 'maxPowerKw', label: '最大功率 (kW)', current: target.maxPowerKw },
    { key: 'remark', label: '备注', current: target.remark }
  ]
})

const migrateOptions = computed(() => {
  const target = changeTarget.value
  if (!target) return []
  if (changeForm.targetType === 'STATION') {
    return operators.value
      .filter((item) => String(item.id) !== String(target.operatorId))
      .map((item) => ({ value: String(item.id), label: `${item.operatorName}（${item.operatorCode}）` }))
  }
  if (changeForm.targetType === 'PILE') {
    return stations.value
      .filter((item) => String(item.id) !== String(target.stationId) && item.status !== 'RETIRED')
      .map((item) => ({ value: String(item.id), label: `${item.stationName}（${item.stationCode}）` }))
  }
  return piles.value
    .filter((item) => String(item.id) !== String(target.pileId) && !item.retiredAt)
    .map((item) => ({ value: String(item.id), label: `${item.pileCode} · ${item.model}` }))
})

const migrateLabel = computed(() => {
  if (changeForm.targetType === 'STATION') return '迁移到运营商'
  if (changeForm.targetType === 'PILE') return '迁移到目标场站'
  return '迁移到目标充电桩'
})

function openChange(type, target, changeType = 'MODIFY') {
  if (!target) return
  changeTarget.value = target
  changeForm.targetType = type
  changeForm.targetId = String(target.id)
  changeForm.targetLabel = type === 'STATION' ? target.stationName : type === 'PILE' ? target.pileCode : target.gunCode
  changeForm.changeType = changeType
  changeForm.reason = ''
  changeValues.value = {}
  changeDestination.value = ''
  changeError.value = ''
  changeOpen.value = true
}

async function submitChange() {
  if (changeSaving.value) return
  changeError.value = ''
  if (!changeForm.reason.trim()) {
    changeError.value = '请填写变更原因。'
    return
  }
  if (changeForm.reason.length > 500) {
    changeError.value = '变更原因不能超过 500 个字符。'
    return
  }
  const requestedData = {}
  if (changeForm.changeType === 'MIGRATE') {
    if (!changeDestination.value) {
      changeError.value = '请选择迁移目标。'
      return
    }
    const key = changeForm.targetType === 'STATION' ? 'operatorId'
      : changeForm.targetType === 'PILE' ? 'stationId' : 'pileId'
    requestedData[key] = changeDestination.value
  } else {
    for (const field of changeFieldDefs.value) {
      const value = changeValues.value[field.key]
      if (value === undefined || value === null || String(value).trim() === '') continue
      requestedData[field.key] = field.type === 'number' ? Number(value) : String(value).trim()
    }
    if (['MODIFY', 'RETROFIT'].includes(changeForm.changeType) && !Object.keys(requestedData).length) {
      changeError.value = '请至少填写一个变更字段。'
      return
    }
  }
  changeSaving.value = true
  try {
    await createChangeRequest({
      targetType: changeForm.targetType,
      targetId: changeForm.targetId,
      changeType: changeForm.changeType,
      requestedData,
      reason: changeForm.reason.trim()
    })
    changeOpen.value = false
    showToast('变更申请已提交，等待平台审核')
    await loadChanges()
  } catch (caught) {
    changeError.value = fieldError(caught)
  } finally {
    changeSaving.value = false
  }
}

onMounted(async () => {
  await loadOverview()
  await loadChanges()
})
</script>

<template>
  <div class="page-head">
    <div>
      <h1>设施台账与验收</h1>
      <p class="page-sub">维护场站、充电桩与充电枪档案；验收通过后才能启用设备，正式变更统一走审核。</p>
    </div>
    <div class="page-actions">
      <button class="btn" type="button" :disabled="loading" @click="loadOverview()">
        <AppIcon name="refresh" :size="15" />刷新
      </button>
      <button class="btn btn-primary" type="button" :disabled="!operators.length" @click="openStation">
        <AppIcon name="plus" :size="15" />新建场站
      </button>
    </div>
  </div>

  <StateBlock v-if="error" kind="error" :title="errorTitle(error)" :message="errorMessage(error)"
    action-label="重试" @action="loadOverview()" />
  <template v-else>
    <section class="metrics" aria-label="资产概览">
      <article v-for="item in metrics" :key="item.label" class="panel metric-card">
        <span class="metric-label">{{ item.label }}</span>
        <strong class="metric-value">{{ Number(item.value ?? 0) }}<small>{{ item.unit }}</small></strong>
      </article>
    </section>

    <div class="asset-layout">
      <section class="panel station-panel" aria-labelledby="station-title">
        <div class="panel-head">
          <h2 id="station-title" class="panel-title">场站档案</h2>
          <span class="panel-hint">{{ stations.length }} 座</span>
        </div>
        <div v-if="loading" class="skeleton"><div class="sk" /><div class="sk" /><div class="sk" /></div>
        <StateBlock v-else-if="!stations.length" title="暂无可见场站" icon="plug" />
        <div v-else class="table-wrap">
          <table>
            <thead><tr><th>场站</th><th>运营商</th><th>状态</th><th class="num">车位</th></tr></thead>
            <tbody>
              <tr v-for="station in stations" :key="station.id" class="selectable"
                :class="{ selected: String(selectedStation?.id) === String(station.id) }"
                @click="selectStation(station)">
                <td><span class="mono">{{ station.stationCode }}</span><div class="cell-sub">{{ station.stationName }}</div></td>
                <td>{{ operatorName(station.operatorId) }}</td>
                <td><span class="badge" :class="stationTone(station.status)">{{ STATION_STATUS[station.status]?.label ?? station.status }}</span></td>
                <td class="num mono">{{ station.parkingSpaces }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="panel detail-panel" aria-labelledby="asset-detail-title">
        <StateBlock v-if="!selectedStation" title="选择一座场站查看桩枪档案" icon="plug" />
        <template v-else>
          <div class="panel-head detail-head">
            <div>
              <h2 id="asset-detail-title" class="panel-title">{{ selectedStation.stationName }}</h2>
              <p class="panel-hint mono">{{ selectedStation.stationCode }} · {{ selectedStation.address }}</p>
            </div>
            <span class="badge" :class="stationTone(selectedStation.status)">{{ STATION_STATUS[selectedStation.status]?.label ?? selectedStation.status }}</span>
          </div>
          <div class="page-actions detail-actions">
            <button class="btn btn-sm" type="button" @click="openChange('STATION', selectedStation)">
              <AppIcon name="edit" :size="14" />申请场站变更
            </button>
            <button class="btn btn-sm btn-primary" type="button" @click="openPile">
              <AppIcon name="plus" :size="14" />新建充电桩
            </button>
          </div>

          <p v-if="detailError" class="form-error" role="alert">{{ detailError }}</p>
          <p v-if="pilesLoading || detailLoading" class="muted" role="status">正在读取桩枪与验收记录…</p>
          <StateBlock v-else-if="!piles.length" title="该场站尚未登记充电桩" icon="plug" />
          <div v-else class="detail-block">
            <h3 class="block-title">充电桩</h3>
            <div class="table-wrap">
              <table>
                <thead><tr><th>桩编号</th><th>型号</th><th class="num">功率</th><th class="num">枪容量</th><th>状态</th><th></th></tr></thead>
                <tbody>
                  <tr v-for="pile in piles" :key="pile.id" class="selectable"
                    :class="{ selected: String(selectedPile?.id) === String(pile.id) }" @click="selectPile(pile)">
                    <td class="mono">{{ pile.pileCode }}</td>
                    <td>{{ pile.model }}</td>
                    <td class="num mono">{{ pile.ratedPowerKw }} kW</td>
                    <td class="num mono">{{ pile.gunCapacity }}</td>
                    <td>
                      <span class="badge" :class="deviceTone(pile.status)">{{ DEVICE_STATUS[pile.status]?.label ?? pile.status }}</span>
                      <span class="badge" :class="pile.enabled ? 'b-ok' : 'b-neutral'">{{ pile.enabled ? '已启用' : '未启用' }}</span>
                    </td>
                    <td class="row-actions">
                      <button class="btn btn-sm" type="button" @click.stop="selectPile(pile)">查看</button>
                      <button class="btn btn-sm" type="button" @click.stop="openChange('PILE', pile)">变更</button>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>

          <div v-if="selectedPile" class="detail-block">
            <div class="block-head">
              <h3 class="block-title">{{ selectedPile.pileCode }} · 充电枪与验收</h3>
              <div class="page-actions">
                <button class="btn btn-sm" type="button" @click="openGun"><AppIcon name="plus" :size="14" />登记充电枪</button>
                <button class="btn btn-sm btn-primary" type="button" @click="openAcceptance"><AppIcon name="check" :size="14" />新增验收</button>
              </div>
            </div>
            <div class="table-wrap">
              <table>
                <thead><tr><th>枪编号</th><th class="num">序号</th><th>类型</th><th class="num">功率</th><th>状态</th><th></th></tr></thead>
                <tbody>
                  <tr v-for="gun in selectedGuns" :key="gun.id">
                    <td class="mono">{{ gun.gunCode }}</td>
                    <td class="num mono">{{ gun.gunNo }}</td>
                    <td>{{ GUN_TYPES[gun.gunType] ?? gun.gunType }}</td>
                    <td class="num mono">{{ gun.maxPowerKw }} kW</td>
                    <td>
                      <span class="badge" :class="deviceTone(gun.status)">{{ DEVICE_STATUS[gun.status]?.label ?? gun.status }}</span>
                      <span class="badge" :class="gun.enabled ? 'b-ok' : 'b-neutral'">{{ gun.enabled ? '已启用' : '未启用' }}</span>
                    </td>
                    <td><button class="btn btn-sm" type="button" @click="openChange('GUN', gun)">变更</button></td>
                  </tr>
                </tbody>
              </table>
              <p v-if="!selectedGuns.length" class="muted empty-row">尚未登记充电枪；通过验收前至少登记一把枪。</p>
            </div>

            <div class="split">
              <section>
                <h4 class="sub-title">验收记录</h4>
                <ul v-if="acceptances.length" class="record-list">
                  <li v-for="item in acceptances" :key="item.id">
                    <span class="badge" :class="item.acceptanceResult === 'PASS' ? 'b-ok' : 'b-danger'">
                      {{ item.acceptanceResult === 'PASS' ? '验收通过' : '验收未通过' }}
                    </span>
                    <span>{{ dateTime(item.acceptedAt) }}</span>
                    <span class="muted">{{ item.notes || '—' }}</span>
                  </li>
                </ul>
                <p v-else class="muted">暂无验收记录。</p>
              </section>
              <section>
                <h4 class="sub-title">状态变化</h4>
                <ul v-if="history.length" class="record-list">
                  <li v-for="item in history" :key="item.id">
                    <span class="mono">{{ item.oldStatus }} → {{ item.newStatus }}</span>
                    <span>{{ dateTime(item.occurredAt) }}</span>
                    <span class="muted">{{ item.reason || item.sourceModule }}</span>
                  </li>
                </ul>
                <p v-else class="muted">暂无状态变化。</p>
              </section>
            </div>
          </div>
        </template>
      </section>
    </div>

    <section class="panel changes-panel" aria-labelledby="changes-title">
      <div class="panel-head">
        <h2 id="changes-title" class="panel-title">最近变更申请</h2>
        <RouterLink v-if="canReview" class="link" :to="{ name: 'asset-change-reviews' }">进入变更审核 <AppIcon name="arrowRight" :size="14" /></RouterLink>
      </div>
      <p v-if="changesLoading" class="muted" role="status">正在读取变更申请…</p>
      <StateBlock v-else-if="changesError" kind="error" title="变更申请读取失败" :message="changesError"
        action-label="重试" @action="loadChanges" />
      <StateBlock v-else-if="!changes.length" title="暂无变更申请" icon="inbox" />
      <div v-else class="table-wrap">
        <table>
          <thead><tr><th>编号</th><th>目标</th><th>类型</th><th>状态</th><th>提交时间</th></tr></thead>
          <tbody>
            <tr v-for="item in changes" :key="item.id">
              <td class="mono">#{{ item.id }}</td>
              <td>{{ TARGET_LABELS[item.targetType] ?? item.targetType }} #{{ item.targetId }}</td>
              <td>{{ CHANGE_TYPES[item.changeType] ?? item.changeType }}</td>
              <td><span class="badge" :class="changeTone(item.status)">{{ CHANGE_STATUS[item.status]?.label ?? item.status }}</span></td>
              <td>{{ dateTime(item.submittedAt) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </template>

  <BaseDrawer :open="stationOpen" title="新建场站" @close="stationOpen = false">
    <form class="form-grid" @submit.prevent="submitStation">
      <div class="field-row">
        <div class="field">
          <label for="station-code">场站编号</label>
          <input id="station-code" v-model.trim="stationForm.stationCode" class="control mono" maxlength="32" required data-autofocus>
        </div>
        <div class="field">
          <label for="station-operator">所属运营商</label>
          <select id="station-operator" v-model="stationForm.operatorId" class="control" required>
            <option v-for="operator in operators" :key="operator.id" :value="operator.id">
              {{ operator.operatorName }}（{{ operator.operatorCode }}）
            </option>
          </select>
        </div>
      </div>
      <div class="field">
        <label for="station-name">场站名称</label>
        <input id="station-name" v-model.trim="stationForm.stationName" class="control" maxlength="100" required>
      </div>
      <div class="field">
        <label for="station-address">详细地址</label>
        <input id="station-address" v-model.trim="stationForm.address" class="control" maxlength="255" required>
      </div>
      <div class="field-row">
        <div class="field"><label for="station-longitude">经度</label><input id="station-longitude" v-model.trim="stationForm.longitude" class="control mono" required></div>
        <div class="field"><label for="station-latitude">纬度</label><input id="station-latitude" v-model.trim="stationForm.latitude" class="control mono" required></div>
      </div>
      <div class="field-row">
        <div class="field"><label for="station-spaces">停车位</label><input id="station-spaces" v-model.trim="stationForm.parkingSpaces" class="control" type="number" min="0" required></div>
        <div class="field"><label for="station-phone">联系电话（选填）</label><input id="station-phone" v-model.trim="stationForm.contactPhone" class="control" type="tel" maxlength="16"></div>
      </div>
      <div class="field"><label for="station-hours">营业时间</label><input id="station-hours" v-model.trim="stationForm.businessHours" class="control" maxlength="255" required></div>
      <div class="field"><label for="station-fee">停车费标准</label><input id="station-fee" v-model.trim="stationForm.parkingFeeStandard" class="control" maxlength="500" required></div>
      <div class="field"><label for="station-remark">备注（选填）</label><textarea id="station-remark" v-model.trim="stationForm.remark" class="control" rows="2" maxlength="500"></textarea></div>
      <p v-if="stationError" class="form-error" role="alert">{{ stationError }}</p>
      <button class="btn btn-primary" type="submit" :disabled="stationSaving">{{ stationSaving ? '保存中…' : '建立场站档案' }}</button>
    </form>
  </BaseDrawer>

  <BaseDrawer :open="pileOpen" title="新建充电桩" @close="pileOpen = false">
    <form class="form-grid" @submit.prevent="submitPile">
      <div class="field"><label for="pile-code">桩编号</label><input id="pile-code" v-model.trim="pileForm.pileCode" class="control mono" maxlength="64" required data-autofocus></div>
      <div class="field"><label for="pile-model">设备型号</label><input id="pile-model" v-model.trim="pileForm.model" class="control" maxlength="100" required></div>
      <div class="field-row">
        <div class="field"><label for="pile-power">额定功率 (kW)</label><input id="pile-power" v-model.trim="pileForm.ratedPowerKw" class="control mono" required></div>
        <div class="field"><label for="pile-capacity">枪容量</label><input id="pile-capacity" v-model.trim="pileForm.gunCapacity" class="control" type="number" min="1" required></div>
      </div>
      <div class="field"><label for="pile-protocol">通信协议</label><input id="pile-protocol" v-model.trim="pileForm.communicationProtocol" class="control" maxlength="64" required></div>
      <div class="field-row">
        <div class="field"><label for="pile-commissioned">投运日期（选填）</label><input id="pile-commissioned" v-model="pileForm.commissionedOn" class="control" type="date"></div>
        <div class="field"><label for="pile-warranty">质保截止</label><input id="pile-warranty" v-model="pileForm.warrantyExpiresOn" class="control" type="date" required></div>
      </div>
      <div class="field"><label for="pile-remark">备注（选填）</label><textarea id="pile-remark" v-model.trim="pileForm.remark" class="control" rows="2" maxlength="500"></textarea></div>
      <p class="form-hint">新建桩默认停用；需登记充电枪并通过验收，且投运日期落在首次验收通过日至今天之间，才能申请启用。</p>
      <p v-if="pileError" class="form-error" role="alert">{{ pileError }}</p>
      <button class="btn btn-primary" type="submit" :disabled="pileSaving">{{ pileSaving ? '保存中…' : '建立充电桩档案' }}</button>
    </form>
  </BaseDrawer>

  <BaseDrawer :open="gunOpen" title="登记充电枪" @close="gunOpen = false">
    <form class="form-grid" @submit.prevent="submitGun">
      <div class="field"><label for="gun-code">枪编号</label><input id="gun-code" v-model.trim="gunForm.gunCode" class="control mono" maxlength="64" required data-autofocus></div>
      <div class="field-row">
        <div class="field"><label for="gun-no">枪序号</label><input id="gun-no" v-model.trim="gunForm.gunNo" class="control" type="number" min="1" required></div>
        <div class="field"><label for="gun-type">枪类型</label><select id="gun-type" v-model="gunForm.gunType" class="control"><option v-for="(label, value) in GUN_TYPES" :key="value" :value="value">{{ label }}</option></select></div>
      </div>
      <div class="field"><label for="gun-interface">接口标准</label><input id="gun-interface" v-model.trim="gunForm.interfaceStandard" class="control" maxlength="100" required></div>
      <div class="field"><label for="gun-power">单枪最大功率 (kW)</label><input id="gun-power" v-model.trim="gunForm.maxPowerKw" class="control mono" required></div>
      <div class="field"><label for="gun-remark">备注（选填）</label><textarea id="gun-remark" v-model.trim="gunForm.remark" class="control" rows="2" maxlength="500"></textarea></div>
      <p class="form-hint">枪序号必须在桩容量内且不可重复，单枪功率不得超过桩额定功率。</p>
      <p v-if="gunError" class="form-error" role="alert">{{ gunError }}</p>
      <button class="btn btn-primary" type="submit" :disabled="gunSaving">{{ gunSaving ? '保存中…' : '登记充电枪' }}</button>
    </form>
  </BaseDrawer>

  <BaseDrawer :open="acceptanceOpen" title="新增设备验收" @close="acceptanceOpen = false">
    <form class="form-grid" @submit.prevent="submitAcceptance">
      <p class="form-hint">{{ selectedPile?.pileCode }} · {{ selectedPile?.model }}。验收通过前须至少登记一把充电枪。</p>
      <div class="field"><label for="acceptance-protocol">协议测试</label><select id="acceptance-protocol" v-model="acceptanceForm.protocolTestResult" class="control"><option value="PASS">通过</option><option value="FAIL">未通过</option></select></div>
      <div class="field"><label for="acceptance-nameplate">铭牌核对</label><select id="acceptance-nameplate" v-model="acceptanceForm.nameplateCheckResult" class="control"><option value="PASS">通过</option><option value="FAIL">未通过</option></select></div>
      <div class="field"><label for="acceptance-interface">枪接口核对</label><select id="acceptance-interface" v-model="acceptanceForm.interfaceCheckResult" class="control"><option value="PASS">通过</option><option value="FAIL">未通过</option></select></div>
      <div class="field"><label for="acceptance-result">验收结论</label><select id="acceptance-result" v-model="acceptanceForm.acceptanceResult" class="control"><option value="PASS">通过</option><option value="FAIL">未通过</option></select></div>
      <div class="field"><label for="acceptance-notes">验收备注（选填）</label><textarea id="acceptance-notes" v-model.trim="acceptanceForm.notes" class="control" rows="3" maxlength="1000"></textarea></div>
      <p class="form-hint">验收时间取提交时刻；通过结论要求协议、铭牌和接口三项均为“通过”。</p>
      <p v-if="acceptanceError" class="form-error" role="alert">{{ acceptanceError }}</p>
      <button class="btn btn-primary" type="submit" :disabled="acceptanceSaving">{{ acceptanceSaving ? '保存中…' : '保存验收记录' }}</button>
    </form>
  </BaseDrawer>

  <BaseDrawer :open="changeOpen" title="提交资产变更申请" @close="changeOpen = false">
    <form class="form-grid" @submit.prevent="submitChange">
      <dl class="kv">
        <dt>目标</dt><dd>{{ TARGET_LABELS[changeForm.targetType] }} #{{ changeForm.targetId }} · {{ changeForm.targetLabel }}</dd>
        <dt>申请人</dt><dd>账号 #{{ actor?.accountId }}</dd>
      </dl>
      <div class="field">
        <label for="change-type">变更类型</label>
        <select id="change-type" v-model="changeForm.changeType" class="control">
          <option v-for="(label, value) in CHANGE_TYPES" :key="value" :value="value">{{ label }}</option>
        </select>
      </div>
      <template v-if="changeForm.changeType === 'MIGRATE'">
        <div class="field">
          <label for="change-destination">{{ migrateLabel }}</label>
          <select id="change-destination" v-model="changeDestination" class="control" required>
            <option value="">请选择</option>
            <option v-for="option in migrateOptions" :key="option.value" :value="option.value">{{ option.label }}</option>
          </select>
        </div>
      </template>
      <template v-else>
        <div v-for="field in changeFieldDefs" :key="field.key" class="field">
          <label :for="'change-' + field.key">{{ field.label }}</label>
          <select v-if="field.options" :id="'change-' + field.key" v-model="changeValues[field.key]" class="control">
            <option value="">保持不变</option>
            <option v-for="(label, value) in field.options" :key="value" :value="value">{{ label }}</option>
          </select>
          <input v-else :id="'change-' + field.key" v-model="changeValues[field.key]" class="control"
            :type="field.type || 'text'" :placeholder="field.current ? `当前：${field.current}` : '留空保持不变'">
        </div>
      </template>
      <div class="field">
        <label for="change-reason">变更原因</label>
        <textarea id="change-reason" v-model.trim="changeForm.reason" class="control" rows="3" maxlength="500" required></textarea>
      </div>
      <p class="form-hint">提交后由具备资产审核权限的平台管理员复核；审核通过前不会修改设备档案。</p>
      <p v-if="changeError" class="form-error" role="alert">{{ changeError }}</p>
      <button class="btn btn-primary" type="submit" :disabled="changeSaving">{{ changeSaving ? '提交中…' : '提交变更申请' }}</button>
    </form>
  </BaseDrawer>
</template>

<style scoped>
.metrics { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 12px; margin-bottom: 18px; }
.metric-card { padding: 14px 16px; }
.metric-value { display: flex; align-items: baseline; gap: 4px; margin-top: 5px; font: 700 27px/1.1 var(--display); letter-spacing: -.03em; }
.metric-value small { font: 600 11px var(--body); color: var(--muted); }
.asset-layout { display: grid; grid-template-columns: minmax(0, .82fr) minmax(0, 1.45fr); gap: 16px; align-items: start; }
.station-panel, .detail-panel { min-width: 0; }
.detail-head { align-items: flex-start; }
.detail-actions { margin: 8px 0 16px; }
.detail-block { margin-top: 18px; padding-top: 16px; border-top: 1px solid var(--rule); }
.block-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.block-title { font-size: 15px; margin-bottom: 10px; }
.sub-title { font-size: 12px; color: var(--muted); text-transform: uppercase; letter-spacing: .06em; margin: 16px 0 8px; font-family: var(--mono); }
.split { display: grid; grid-template-columns: 1fr 1fr; gap: 18px; }
.record-list { display: grid; gap: 8px; margin: 0; padding: 0; list-style: none; }
.record-list li { display: flex; flex-wrap: wrap; gap: 6px 10px; align-items: center; padding: 8px 0; border-bottom: 1px dashed var(--rule); font-size: 12.5px; }
.selectable { cursor: pointer; }
.selectable.selected { background: #eef7f1; }
.row-actions { white-space: nowrap; }
.cell-sub { color: var(--muted); font-size: 11.5px; margin-top: 2px; }
.empty-row { padding: 12px 0; margin: 0; }
.changes-panel { margin-top: 16px; }
.link { display: inline-flex; align-items: center; gap: 4px; color: var(--charge-600); font-size: 12.5px; font-weight: 600; }
.muted { color: var(--muted); }
.form-error { color: var(--danger, #b4543a); font-size: 12.5px; margin: 0; }
.form-hint { color: var(--muted); font-size: 11.5px; line-height: 1.6; margin: 0; }
@media (max-width: 900px) {
  .asset-layout { grid-template-columns: 1fr; }
  .split { grid-template-columns: 1fr; }
}
</style>
