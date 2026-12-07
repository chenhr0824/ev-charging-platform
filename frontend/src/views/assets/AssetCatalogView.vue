<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  createGun, createOperator, createPile, createStation, getAssetSummary, getGun, getOperator,
  getPile, getStation, listGuns, listOperators, listPiles, listStations, readAll, updateOperator
} from '../../api/assetData.js'
import AppIcon from '../../components/AppIcon.vue'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import AssetTag from '../../components/assets/AssetTag.vue'
import { assetError, assetReason, assetTime, canAsset, publicAssetReader } from '../../components/assets/assetTools.js'
import { showToast } from '../../composables/useToast.js'
import { actor } from '../../session.js'
import { catalogKinds, deviceStates, fieldValue, gunTypes, stationStates } from './catalogFields.js'

const props = defineProps({ kind: { type: String, required: true } })
const route = useRoute()
const kind = computed(() => props.kind)
const view = computed(() => catalogKinds[kind.value])
const device = computed(() => kind.value === 'pile' || kind.value === 'gun')
const canWrite = computed(() => !publicAssetReader() && canAsset('assets:write'))
const canEditOperator = computed(() => !publicAssetReader() && canAsset('assets:review'))
const canReadAudit = computed(() => !publicAssetReader() && canAsset('assets:read'))
const canCreate = computed(() => canWrite.value && (kind.value !== 'operator' || actor.value?.allOperators))
const getters = { operator: getOperator, station: getStation, pile: getPile, gun: getGun }
const creators = { operator: createOperator, station: createStation, pile: createPile, gun: createGun }
const pageSize = 20
const emptyFilters = () => ({ keyword: '', status: '', enabled: '', available: '', operatorId: '', stationId: '', pileId: '' })
const filters = reactive(emptyFilters())
const applied = ref(emptyFilters())
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(true)
const loadError = ref('')
const setupFailed = ref(false)
const operators = ref([])
const stations = ref([])
const piles = ref([])
const pileOptionsError = ref('')
const loadingPiles = ref(false)
const summary = ref(null)
const summaryError = ref('')
let initSequence = 0
let listSequence = 0
let pileSequence = 0
let summarySequence = 0
let detailSequence = 0

const operatorById = computed(() => new Map(operators.value.map(item => [String(item.id), item.operatorName])))
const stationById = computed(() => new Map(stations.value.map(item => [String(item.id), item.stationName])))
const pileById = computed(() => new Map(piles.value.map(item => [String(item.id), item])))
const activeStationName = computed(() => stationById.value.get(applied.value.stationId) ?? '')
const selectedPile = computed(() => pileById.value.get(String(form.pileId)))
const metrics = [['pileCount', '充电桩'], ['gunCount', '充电枪'], ['faultGunCount', '故障枪'], ['offlineGunCount', '离线枪']]
const boolOptions = [['true', '已启用'], ['false', '已停用']]
const drawer = ref('')
const selected = ref(null)
const detailLoading = ref(false)
const detailError = ref('')
const editing = ref(false)
const form = reactive({})
const clearPhone = ref(false)
const saving = ref(false)
const formError = ref('')
const formFields = computed(() => editing.value
  ? view.value.fields.filter(field => field.key !== 'operatorCode')
  : view.value.fields)
const detailFields = computed(() => [
  ...view.value.details,
  ...(device.value ? [['retiredAt', '退役时间']] : []),
  ['createdAt', '创建时间'], ['updatedAt', '最近更新'], ['remark', '备注']
])
const canOpenCreate = computed(() => {
  if (kind.value === 'station') return operators.value.length > 0
  if (kind.value === 'pile') return stations.value.some(row => String(row.id) === filters.stationId && row.status !== 'RETIRED')
  if (kind.value === 'gun') return !loadingPiles.value && piles.value.some(row => !row.retiredAt)
  return true
})
const drawerTitle = computed(() => {
  if (drawer.value === 'form') return (editing.value ? '编辑' : '新增') + view.value.noun
  if (drawer.value === 'toggle') return (selected.value?.enabled ? '停用' : '启用') + view.value.noun
  return view.value.noun + '详情'
})

function validOption(items, id) {
  return typeof id === 'string' && items.some(item => String(item.id) === id)
}

function cleanQuery(fields) {
  return Object.fromEntries(Object.entries(fields).filter(([, value]) => value !== ''))
}

async function initialize() {
  const sequence = ++initSequence
  listSequence += 1
  const currentKind = kind.value
  Object.assign(filters, emptyFilters())
  applied.value = emptyFilters()
  rows.value = []
  total.value = 0
  page.value = 1
  loading.value = true
  loadError.value = ''
  setupFailed.value = false
  operators.value = []
  stations.value = []
  piles.value = []
  if (!saving.value) closeDrawer()

  try {
    if (currentKind === 'station') {
      const directory = await readAll(listOperators)
      if (sequence !== initSequence) return
      operators.value = directory
    }
    if (currentKind === 'pile' || currentKind === 'gun') {
      const directory = await readAll(listStations)
      if (sequence !== initSequence) return
      stations.value = directory
      const requestedStation = route.query.stationId
      filters.stationId = validOption(directory, requestedStation) ? requestedStation : String(directory[0]?.id ?? '')
      if (currentKind === 'gun') {
        await loadPileOptions(filters.stationId)
        if (sequence !== initSequence) return
        if (validOption(piles.value, route.query.pileId)) filters.pileId = route.query.pileId
      }
    }
    await applyFilters()
    const requestedStation = route.query.stationId
    if (sequence === initSequence && currentKind === 'station'
        && typeof requestedStation === 'string' && /^[1-9]\d*$/.test(requestedStation)) {
      await openDetail({ id: requestedStation })
    }
  } catch (error) {
    if (sequence === initSequence) {
      setupFailed.value = true
      loadError.value = assetError(error)
      loading.value = false
    }
  }
}

async function loadPileOptions(stationId) {
  const sequence = ++pileSequence
  piles.value = []
  pileOptionsError.value = ''
  loadingPiles.value = Boolean(stationId)
  if (!stationId) return
  try {
    const entries = await readAll(params => listPiles(stationId, params))
    if (sequence === pileSequence && kind.value === 'gun') piles.value = entries
  } catch (error) {
    if (sequence === pileSequence) pileOptionsError.value = assetError(error)
  } finally {
    if (sequence === pileSequence) loadingPiles.value = false
  }
}

function changeStation() {
  filters.pileId = ''
  if (kind.value === 'gun') loadPileOptions(filters.stationId)
}

async function loadRows(nextPage = page.value) {
  const sequence = ++listSequence
  const currentKind = kind.value
  const { keyword, operatorId, status, enabled, available, stationId, pileId } = applied.value
  const params = { page: nextPage, pageSize }
  page.value = nextPage
  loading.value = true
  loadError.value = ''
  try {
    let result
    if (currentKind === 'operator') {
      result = await listOperators({ ...params, ...cleanQuery({ keyword, enabled }) })
    } else if (currentKind === 'station') {
      result = await listStations({ ...params, ...cleanQuery({ keyword, operatorId, status }) })
    } else if (!stationId) {
      result = { items: [], total: 0 }
    } else {
      const isGun = currentKind === 'gun'
      const loader = filters => isGun ? listGuns(stationId, filters) : listPiles(stationId, filters)
      const serverFilters = cleanQuery(isGun ? { status, available } : { status, enabled })
      if (keyword || (isGun && (pileId || enabled))) {
        const scoped = await readAll(loader, serverFilters)
        const matching = scoped.filter(row => {
          if (isGun && pileId && String(row.pileId) !== pileId) return false
          if (isGun && enabled && String(row.enabled) !== enabled) return false
          const fields = isGun ? [row.gunCode, row.interfaceStandard] : [row.pileCode, row.model, row.communicationProtocol]
          return fields.some(value => String(value ?? '').toLowerCase().includes(keyword.toLowerCase()))
        })
        result = { items: matching.slice((nextPage - 1) * pageSize, nextPage * pageSize), total: matching.length }
      } else {
        result = await loader({ ...params, ...serverFilters })
      }
    }
    if (sequence !== listSequence) return
    rows.value = result.items
    total.value = Number(result.total)
    if (nextPage > 1 && !rows.value.length) await loadRows(Math.max(1, Math.ceil(total.value / pageSize)))
  } catch (error) {
    if (sequence === listSequence) loadError.value = assetError(error)
  } finally {
    if (sequence === listSequence) loading.value = false
  }
}

async function loadSummary(stationId) {
  const sequence = ++summarySequence
  summary.value = null
  summaryError.value = ''
  if (!stationId || !device.value) return
  try {
    const result = await getAssetSummary({ stationId })
    if (sequence === summarySequence) summary.value = result
  } catch (error) {
    if (sequence === summarySequence) summaryError.value = assetError(error)
  }
}

function applyFilters() {
  applied.value = { ...filters, keyword: filters.keyword.trim() }
  loadSummary(applied.value.stationId)
  return loadRows(1)
}

function resetFilters() {
  Object.assign(filters, { ...emptyFilters(), stationId: filters.stationId })
  return applyFilters()
}

function reload() {
  if (setupFailed.value) return initialize()
  loadSummary(applied.value.stationId)
  return loadRows()
}

async function openDetail(row) {
  const sequence = ++detailSequence
  const currentKind = kind.value
  selected.value = row
  detailError.value = ''
  detailLoading.value = true
  drawer.value = 'detail'
  try {
    const latest = await getters[currentKind](row.id)
    if (sequence === detailSequence && currentKind === kind.value) selected.value = latest
  } catch (error) {
    if (sequence === detailSequence) detailError.value = assetError(error)
  } finally {
    if (sequence === detailSequence) detailLoading.value = false
  }
}

function closeDrawer() {
  if (saving.value) return
  detailSequence += 1
  drawer.value = ''
  selected.value = null
  formError.value = ''
}

function openForm(asEdit = false) {
  editing.value = asEdit
  clearPhone.value = false
  formError.value = ''
  for (const key of Object.keys(form)) delete form[key]
  for (const field of view.value.fields) {
    const old = asEdit && field.key !== 'contactPhone' ? selected.value?.[field.key] : ''
    form[field.key] = old == null ? '' : String(old)
  }
  if (!asEdit && kind.value === 'pile') form.stationId = filters.stationId
  if (!asEdit && kind.value === 'gun') form.pileId = filters.pileId
  drawer.value = 'form'
}

function options(source) {
  if (source === 'gunTypes') return gunTypes
  if (source === 'operators') return operators.value.map(row => [String(row.id), row.operatorName])
  if (source === 'stations') return stations.value.filter(row => row.status !== 'RETIRED')
    .map(row => [String(row.id), row.stationName])
  return piles.value.filter(row => !row.retiredAt).map(row => [String(row.id), row.pileCode])
}

function createBody() {
  const body = {}
  for (const field of formFields.value) {
    const name = field.key
    if (editing.value && name === 'contactPhone') {
      if (clearPhone.value) body[name] = null
      else if (form[name].trim()) body[name] = fieldValue(field, form[name])
      continue
    }
    const value = fieldValue(field, form[name])
    const previous = String(selected.value?.[name] ?? '').trim() || null
    if (editing.value ? value !== previous : value !== null) body[name] = value
  }
  if (kind.value === 'pile' && body.commissionedOn
      && (body.commissionedOn > new Date().toISOString().slice(0, 10) || body.commissionedOn > body.warrantyExpiresOn)) {
    throw new Error('投运日期不得晚于今天或质保截止日期')
  }
  if (kind.value === 'gun' && selectedPile.value
      && (body.gunNo > selectedPile.value.gunCapacity || Number(body.maxPowerKw) > Number(selectedPile.value.ratedPowerKw))) {
    throw new Error('枪序号和最大功率须在所属充电桩的配置范围内')
  }
  if (!Object.keys(body).length) throw new Error('请先修改需要保存的字段')
  return body
}

async function save() {
  formError.value = ''
  let body
  try {
    body = createBody()
  } catch (error) {
    formError.value = error.message
    return
  }
  const currentKind = kind.value
  const asEdit = editing.value
  saving.value = true
  try {
    const result = asEdit
      ? await updateOperator(selected.value.id, body)
      : await creators[currentKind](body)
    showToast(asEdit ? '运营商档案已更新' : catalogKinds[currentKind].noun + '已新增')
    drawer.value = ''
    selected.value = null
    if (currentKind !== kind.value) return
    if (asEdit) await reload()
    else {
      const stationId = String(result.stationId ?? filters.stationId)
      Object.assign(filters, { ...emptyFilters(), stationId })
      if (currentKind === 'gun') filters.pileId = String(result.pileId)
      await applyFilters()
    }
  } catch (error) {
    formError.value = assetError(error)
  } finally {
    saving.value = false
  }
}

function openToggle() {
  formError.value = ''
  drawer.value = 'toggle'
}

async function toggleOperator() {
  const enabled = !selected.value.enabled
  saving.value = true
  formError.value = ''
  try {
    await updateOperator(selected.value.id, { enabled })
    showToast(enabled ? '运营商已启用' : '运营商已停用')
    drawer.value = ''
    selected.value = null
    await reload()
  } catch (error) {
    formError.value = assetError(error)
  } finally {
    saving.value = false
  }
}

function textValue(row, key) {
  const value = row?.[key]
  if (value === null || value === undefined || value === '') return '—'
  if (key === 'operatorId') return operatorById.value.get(String(value)) ?? String(value)
  if (key === 'stationId') return stationById.value.get(String(value)) ?? String(value)
  if (key === 'pileId') return pileById.value.get(String(value))?.pileCode ?? String(value)
  if (key === 'gunType') return gunTypes.find(([code]) => code === value)?.[1] ?? value
  if (key === 'ratedPowerKw' || key === 'maxPowerKw') return value + ' kW'
  if (key.endsWith('At')) return assetTime(value)
  return value
}

function childLink(row) {
  return kind.value === 'station'
    ? { name: 'assets-piles', query: { stationId: row.id } }
    : { name: 'assets-guns', query: { stationId: row.stationId, pileId: row.id } }
}

function historyLink(row) {
  const targetType = kind.value.toUpperCase()
  const query = { stationId: row.stationId, pileId: targetType === 'PILE' ? row.id : row.pileId,
    targetType, targetId: row.id }
  if (targetType === 'GUN') query.gunId = row.id
  return { name: 'assets-history', query }
}

function changeLink(changeType) {
  return {
    name: 'assets-requests',
    query: { targetType: kind.value.toUpperCase(), targetId: selected.value.id, changeType, create: '1' }
  }
}

function nextEnable(row) {
  const enabled = kind.value === 'station' ? row.status === 'OPERATING' : row.enabled
  return enabled ? ['DISABLE', '申请停用'] : ['ENABLE', '申请启用']
}

watch(() => [kind.value, route.query.stationId, route.query.pileId], initialize, { immediate: true })
</script>

<template>
  <section class="assets-page catalog-page">
    <header class="page-head asset-page-head">
      <div>
        <h1>{{ view.title }}</h1>
        <p v-if="kind === 'operator'" class="page-sub">维护运营商档案与服务启用状态。</p>
        <p v-else-if="kind === 'station'" class="page-sub">按运营商查看场站、运营状态和下属设施。</p>
        <p v-else class="page-sub">选择场站查看{{ view.noun }}档案，运行状态与启用状态分别展示。</p>
      </div>
      <div class="page-actions">
        <RouterLink v-if="kind === 'station'" class="btn" :to="{ name: 'station-map' }">
          <AppIcon name="dashboard" :size="15" />电站地图
        </RouterLink>
        <button class="btn" type="button" :disabled="loading" @click="reload">
          <AppIcon name="refresh" :size="15" />刷新
        </button>
        <button v-if="canCreate" class="btn btn-primary" type="button" :disabled="!canOpenCreate"
          @click="openForm()">
          <AppIcon name="plus" :size="16" />新增{{ view.noun }}
        </button>
      </div>
    </header>

    <div v-if="summary" class="asset-metric-grid catalog-metrics" :aria-label="`${activeStationName}的设施概况`">
      <div v-for="[key, label] in metrics" :key="key" class="asset-metric catalog-metric">
        <span>{{ label }}</span><strong>{{ summary[key] }}</strong>
      </div>
    </div>
    <p v-if="summaryError" class="catalog-notice" role="status">
      场站概况读取失败。{{ summaryError }}
      <button class="link-btn" type="button" @click="loadSummary(applied.stationId)">重试概况</button>
    </p>

    <section class="panel asset-panel catalog-panel" :aria-label="`${view.noun}列表`" :aria-busy="loading">
      <form class="toolbar asset-toolbar catalog-toolbar" @submit.prevent="applyFilters">
        <div v-if="device" class="field asset-filter">
          <label for="catalog-station">所属场站</label>
          <select id="catalog-station" v-model="filters.stationId" class="control" @change="changeStation">
            <option value="">选择场站</option>
            <option v-for="item in stations" :key="item.id" :value="String(item.id)">{{ item.stationName }}</option>
          </select>
        </div>
        <div v-if="kind === 'station'" class="field asset-filter">
          <label for="catalog-operator">所属运营商</label>
          <select id="catalog-operator" v-model="filters.operatorId" class="control">
            <option value="">全部运营商</option>
            <option v-for="item in operators" :key="item.id" :value="String(item.id)">{{ item.operatorName }}</option>
          </select>
        </div>
        <div v-if="kind === 'gun'" class="field asset-filter">
          <label for="catalog-pile">所属充电桩</label>
          <select id="catalog-pile" v-model="filters.pileId" class="control" :disabled="loadingPiles || !filters.stationId">
            <option value="">{{ loadingPiles ? '读取充电桩…' : '全部充电桩' }}</option>
            <option v-for="item in piles" :key="item.id" :value="String(item.id)">{{ item.pileCode }}</option>
          </select>
        </div>
        <div class="field asset-filter catalog-keyword">
          <label for="catalog-keyword">关键词</label>
          <input id="catalog-keyword" v-model="filters.keyword" class="control" type="search" maxlength="255"
            :placeholder="view.keyword" />
        </div>
        <div v-if="kind !== 'operator'" class="field asset-filter">
          <label for="catalog-status">{{ kind === 'station' ? '运营状态' : '运行状态' }}</label>
          <select id="catalog-status" v-model="filters.status" class="control">
            <option value="">全部状态</option>
            <option v-for="[value, label] in kind === 'station' ? stationStates : deviceStates"
              :key="value" :value="value">{{ label }}</option>
          </select>
        </div>
        <div v-if="kind !== 'station'" class="field asset-filter">
          <label for="catalog-enabled">启用状态</label>
          <select id="catalog-enabled" v-model="filters.enabled" class="control">
            <option value="">全部状态</option>
            <option v-for="[value, label] in boolOptions" :key="value" :value="value">{{ label }}</option>
          </select>
        </div>
        <div v-if="kind === 'gun'" class="field asset-filter">
          <label for="catalog-available">可用性</label>
          <select id="catalog-available" v-model="filters.available" class="control">
            <option value="">全部</option><option value="true">可用</option><option value="false">不可用</option>
          </select>
        </div>
        <div class="asset-actions catalog-actions">
          <button class="btn btn-primary" type="submit"><AppIcon name="search" :size="15" />查询</button>
          <button class="btn" type="button" @click="resetFilters">重置</button>
        </div>
      </form>
      <p v-if="pileOptionsError" class="catalog-notice" role="status">
        充电桩选项读取失败。{{ pileOptionsError }}
        <button class="link-btn" type="button" @click="loadPileOptions(filters.stationId)">重试选项</button>
      </p>

      <div v-if="loading" class="skeleton catalog-skeleton" role="status" aria-label="正在加载档案">
        <div class="sk lg w100" /><div class="sk lg w100" /><div class="sk lg w80" />
      </div>
      <StateBlock v-else-if="loadError" kind="error" title="档案加载失败" :message="loadError"
        action-label="重试" @action="reload" />
      <StateBlock v-else-if="device && !applied.stationId" title="请选择场站"
        :message="`选择授权范围内的场站后可查看${view.noun}。`" :icon="view.icon" />
      <StateBlock v-else-if="!rows.length" :title="`暂无匹配的${view.noun}`"
        message="可调整筛选条件后重新查询。" :icon="view.icon" action-label="重置筛选" @action="resetFilters" />
      <template v-else>
        <div class="catalog-table-title">
          <h2>{{ activeStationName || view.noun + '档案' }}</h2>
          <span class="muted">共 {{ total }} 条记录</span>
        </div>
        <div class="table-wrap asset-table-wrap">
          <table class="asset-table catalog-table">
            <thead>
              <tr>
                <th scope="col">{{ view.noun }}</th>
                <th v-for="[key, label] in view.columns" :key="key" scope="col">{{ label }}</th>
                <th scope="col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td>
                  <div class="catalog-identity">
                    <span class="catalog-row-icon"><AppIcon :name="view.icon" :size="16" /></span>
                    <div>
                      <strong class="cell-strong">{{ kind === 'gun' || kind === 'pile' ? textValue(row, view.code) : textValue(row, view.name) }}</strong>
                      <p class="cell-sub mono">
                        {{ kind === 'gun' ? `枪位 ${row.gunNo}` : textValue(row, kind === 'pile' ? view.name : view.code) }}
                      </p>
                    </div>
                  </div>
                </td>
                <td v-for="[key] in view.columns" :key="key">
                  <AssetTag v-if="key === 'status'" :value="row.status" :kind="kind === 'station' ? 'station' : 'device'" />
                  <AssetTag v-else-if="key === 'enabled'" :value="row.retiredAt ? 'RETIRED' : row.enabled" kind="enabled" />
                  <template v-else-if="key === 'available'">
                    <span class="badge" :class="row.available ? 'b-ok' : 'b-neutral'">{{ row.available ? '可用' : '不可用' }}</span>
                    <p v-if="!row.available && row.unavailableReason" class="cell-sub">{{ assetReason(row.unavailableReason) }}</p>
                  </template>
                  <template v-else-if="key === 'contact'">
                    <span>{{ textValue(row, 'contactName') }}</span>
                    <p v-if="row.contactPhoneMask" class="cell-sub mono">{{ row.contactPhoneMask }}</p>
                  </template>
                  <span v-else :class="{ mono: ['ratedPowerKw', 'maxPowerKw', 'warrantyExpiresOn', 'updatedAt'].includes(key) }">
                    {{ textValue(row, key) }}
                  </span>
                </td>
                <td>
                  <span class="asset-actions catalog-row-actions">
                    <button class="link-btn" type="button" @click="openDetail(row)">详情</button>
                    <RouterLink v-if="kind === 'station' || kind === 'pile'" class="link-btn"
                      :to="childLink(row)">{{ kind === 'station' ? '桩列表' : '枪列表' }}</RouterLink>
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <PagerBar :total="total" :page="page" :page-size="pageSize" @change="loadRows" />
      </template>
    </section>

    <BaseDrawer :open="Boolean(drawer)" :title="drawerTitle" @close="closeDrawer">
      <template v-if="drawer === 'detail'">
        <div v-if="detailLoading" class="skeleton" role="status" aria-label="正在读取详情"><div class="sk lg w100" /></div>
        <StateBlock v-else-if="detailError" kind="error" title="详情加载失败" :message="detailError"
          action-label="重试" @action="openDetail(selected)" />
        <template v-else-if="selected">
          <header class="catalog-detail-head">
            <div class="catalog-identity">
              <span class="catalog-row-icon"><AppIcon :name="view.icon" :size="20" /></span>
              <div>
                <h4>{{ device ? textValue(selected, view.code) : textValue(selected, view.name) }}</h4>
                <p class="cell-sub mono">
                  {{ kind === 'gun' ? `枪位 ${selected.gunNo}` : textValue(selected, device ? view.name : view.code) }}
                </p>
              </div>
            </div>
            <div class="asset-actions">
              <AssetTag v-if="kind !== 'operator'" :value="selected.status" :kind="kind === 'station' ? 'station' : 'device'" />
              <AssetTag v-if="kind !== 'station'" :value="selected.retiredAt ? 'RETIRED' : selected.enabled" kind="enabled" />
            </div>
          </header>
          <dl class="asset-detail-grid catalog-details">
            <div v-for="[key, label] in detailFields" :key="key" :class="{ 'catalog-wide': ['address', 'parkingFeeStandard', 'remark'].includes(key) }">
              <dt>{{ label }}</dt><dd>{{ textValue(selected, key) }}</dd>
            </div>
            <div v-if="kind === 'gun'" class="catalog-wide">
              <dt>可用性</dt>
              <dd>{{ selected.available ? '可用' : assetReason(selected.unavailableReason) }}</dd>
            </div>
          </dl>
          <div v-if="kind !== 'operator'" class="asset-actions catalog-detail-links">
            <RouterLink v-if="kind === 'station'" class="btn btn-sm" :to="{ name: 'station-map', query: { stationId: selected.id } }">
              在地图查看
            </RouterLink>
            <RouterLink v-if="kind === 'station' || kind === 'pile'" class="btn btn-sm"
              :to="childLink(selected)">{{ kind === 'station' ? '查看充电桩' : '查看充电枪' }}</RouterLink>
            <RouterLink v-if="device && canReadAudit" class="btn btn-sm" :to="historyLink(selected)">状态历史</RouterLink>
            <RouterLink v-if="kind === 'pile' && canReadAudit" class="btn btn-sm"
              :to="{ name: 'assets-acceptances', query: { stationId: selected.stationId, pileId: selected.id } }">验收记录</RouterLink>
          </div>
          <div v-if="canWrite && kind !== 'operator' && !selected.retiredAt && selected.status !== 'RETIRED'"
            class="asset-actions catalog-detail-links">
            <RouterLink class="btn btn-primary btn-sm" :to="changeLink('MODIFY')">申请编辑</RouterLink>
            <RouterLink class="btn btn-sm" :to="changeLink(nextEnable(selected)[0])">{{ nextEnable(selected)[1] }}</RouterLink>
            <RouterLink class="btn btn-sm" :to="changeLink('RETROFIT')">申请改造</RouterLink>
            <RouterLink class="btn btn-sm" :to="changeLink('MIGRATE')">申请迁移</RouterLink>
            <RouterLink class="btn btn-sm" :to="changeLink('RETIRE')">申请退役</RouterLink>
          </div>
        </template>
      </template>
      <form v-else-if="drawer === 'form'" id="asset-catalog-form" class="form-grid asset-form asset-form-grid catalog-form"
        @submit.prevent="save">
        <p v-if="!editing && kind !== 'operator'" class="form-hint catalog-wide">
          {{ device ? '设备建档后默认停用且离线，投运前须完成验收并申请启用。' : '场站建档后为筹备中，运营前须申请启用。' }}
        </p>
        <div v-for="(field, index) in formFields" :key="field.key" class="field"
          :class="{ 'catalog-wide': ['textarea', 'phone'].includes(field.type) || field.key === 'address' }">
          <label :for="`asset-form-${field.key}`">{{ field.label }}<span v-if="field.required" class="catalog-required"> *</span></label>
          <select v-if="field.type === 'select'" :id="`asset-form-${field.key}`" v-model="form[field.key]" class="control"
            :required="field.required" :data-autofocus="index === 0 ? '' : undefined">
            <option value="">请选择</option>
            <option v-for="[value, label] in options(field.source)" :key="value" :value="value">{{ label }}</option>
          </select>
          <textarea v-else-if="field.type === 'textarea'" :id="`asset-form-${field.key}`" v-model="form[field.key]" class="control"
            :maxlength="field.maxlength" :required="field.required" />
          <input v-else :id="`asset-form-${field.key}`" v-model="form[field.key]" class="control"
            :type="field.type === 'date' ? 'date' : field.type === 'phone' ? 'tel' : 'text'"
            :inputmode="field.type === 'decimal' ? 'decimal' : field.type === 'integer' ? 'numeric' : undefined"
            :required="field.required" :maxlength="field.maxlength" :autocomplete="field.type === 'phone' ? 'off' : undefined"
            :data-autofocus="index === 0 ? '' : undefined" :disabled="field.type === 'phone' && clearPhone"
            :placeholder="field.type === 'phone' && editing ? '留空保持原号码' : undefined" />
          <label v-if="field.type === 'phone' && editing && selected?.contactPhoneMask" class="catalog-checkbox">
            <input v-model="clearPhone" type="checkbox" />清除已保存的电话号码
          </label>
          <p v-if="field.key === 'pileId' && selectedPile" class="form-hint">
            枪位容量 {{ selectedPile.gunCapacity }} · 额定功率 {{ selectedPile.ratedPowerKw }} kW
          </p>
        </div>
        <p v-if="formError" class="form-error catalog-wide" role="alert">{{ formError }}</p>
      </form>
      <template v-else-if="drawer === 'toggle' && selected">
        <p v-if="selected.enabled">停用 {{ selected.operatorName }} 后，该运营商所属场站无法接收新的充电订单。</p>
        <p v-else>确认启用 {{ selected.operatorName }}？</p>
        <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
      </template>
      <template #foot>
        <button class="btn" type="button" :disabled="saving" @click="closeDrawer">
          {{ drawer === 'detail' ? '关闭' : '取消' }}
        </button>
        <template v-if="drawer === 'detail' && kind === 'operator' && canEditOperator && selected && !detailLoading && !detailError">
          <button class="btn" type="button" @click="openToggle">{{ selected.enabled ? '停用' : '启用' }}</button>
          <button class="btn btn-primary" type="button" @click="openForm(true)">编辑运营商</button>
        </template>
        <button v-if="drawer === 'form'" class="btn btn-primary" type="submit" form="asset-catalog-form" :disabled="saving">
          {{ saving ? '保存中…' : '保存' }}
        </button>
        <button v-if="drawer === 'toggle'" class="btn" :class="selected?.enabled ? 'btn-danger' : 'btn-primary'"
          type="button" :disabled="saving" @click="toggleOperator">
          {{ saving ? '提交中…' : selected?.enabled ? '确认停用' : '确认启用' }}
        </button>
      </template>
    </BaseDrawer>
  </section>
</template>

<style scoped>
.catalog-panel { padding: 18px; }
.catalog-page > .page-head { margin-bottom: 0; }
.catalog-toolbar { column-gap: 10px; row-gap: 13px; padding: 0; border-bottom: 0; }
.catalog-toolbar .control { width: 100%; }
.catalog-keyword { flex: 1 1 170px; }
.catalog-actions { display: flex; align-items: center; gap: 8px; }
.catalog-metric strong { font-variant-numeric: tabular-nums; }
.catalog-notice { margin: 0 0 12px; color: var(--muted); font-size: 13px; }
.catalog-table-title { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
.catalog-table-title h2 { font-size: 15px; }
.catalog-table-title span { font-size: 12px; white-space: nowrap; }
.catalog-table { min-width: 710px; }
.catalog-identity { display: flex; align-items: center; gap: 9px; }
.catalog-identity .cell-sub { margin-top: 2px; }
.catalog-row-icon {
  flex: none; display: inline-grid; place-items: center; width: 32px; height: 32px;
  border-radius: 7px; background: var(--surface-2); color: var(--pine-800);
}
.catalog-row-actions { display: inline-flex; flex-wrap: nowrap; gap: 10px; white-space: nowrap; }
.catalog-detail-head { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 12px; padding-bottom: 14px; }
.catalog-detail-head h4 { margin: 0; font-size: 16px; }
.catalog-details { margin: 0 0 16px; }
.catalog-detail-links { margin-top: 12px; }
.catalog-wide { grid-column: 1 / -1; }
.catalog-checkbox { display: inline-flex; align-items: center; gap: 6px; color: var(--muted); }
.catalog-checkbox input { width: auto; margin: 0; }
.catalog-required { color: var(--danger); }
.catalog-skeleton { padding: 10px 0; }
@media (max-width: 720px) {
  .catalog-panel { padding: 12px; }
  .catalog-toolbar .field { flex: 1 1 130px; }
  .catalog-toolbar .control { min-width: 0; }
  .catalog-actions { flex: 1 0 100%; }
}
</style>
