<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getGun, getPile, listGuns, listHistory, listPiles, readAll } from '../../api/assetData.js'
import AssetTag from '../../components/assets/AssetTag.vue'
import { assetError, assetLabels, assetReason, assetTime, canAsset, publicAssetReader } from '../../components/assets/assetTools.js'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import { useOperationsScope, withShanghaiOffset } from './operationsTools.js'
import './assets.css'

const props = defineProps({ mode: { type: String, default: 'status' } })
const route = useRoute()
const isHistory = computed(() => props.mode === 'history')
const canAudit = computed(() => canAsset('assets:read') && !publicAssetReader())
const canRead = computed(() => isHistory.value ? canAudit.value : canAsset('assets:read'))
const { operators, operatorId, stationId, visibleStations, station, initialize, selectOperator } = useOperationsScope()
const targetType = ref('PILE')
const devices = ref([])
const targetId = ref('')
const parentPiles = ref([])
const parentPileId = ref('')
const visibleDevices = computed(() => devices.value.filter(row => !parentPileId.value || row.pileId === parentPileId.value))
const target = computed(() => devices.value.find(row => row.id === targetId.value))
const gunMode = computed(() => targetType.value === 'GUN')
const code = (row) => gunMode.value ? row?.gunCode : row?.pileCode

const statusFilter = ref('')
const serviceFilter = ref('')
const sourceModule = ref('')
const keyword = ref('')
const from = ref('')
const to = ref('')
const filterError = ref('')
const loadingScope = ref(false)
const scopeError = ref('')
const loading = ref(false)
const error = ref('')
const rows = ref([])
const page = ref(1)
const pageSize = 20
const total = ref(0)
const detail = ref(null)
const detailOpen = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const latestEvent = ref(null)
const lastEventError = ref(false)
let scopeVersion = 0
let rowsVersion = 0
let detailVersion = 0

function clearRows() {
  rowsVersion++
  loading.value = false
  error.value = ''
  rows.value = []
  total.value = 0
  closeDetail()
}

async function loadScope() {
  const version = ++scopeVersion
  const current = () => version === scopeVersion
  clearRows()
  devices.value = []
  targetId.value = ''
  scopeError.value = ''
  if (!canRead.value) return
  loadingScope.value = true
  try {
    const selection = await initialize(route.query, current)
    if (!current()) return
    targetType.value = selection.gunId ? 'GUN' : 'PILE'
    parentPileId.value = selection.gunId ? selection.pileId ?? '' : ''
    await loadDevices(selection.gunId || selection.pileId, current)
  } catch (failure) {
    if (current()) scopeError.value = assetError(failure)
  } finally {
    if (current()) loadingScope.value = false
  }
}

async function loadDevices(wanted, current) {
  const selectedStation = stationId.value
  if (!selectedStation) return
  const list = gunMode.value ? listGuns : listPiles
  const [choices, piles] = await Promise.all([
    readAll(params => list(selectedStation, params)),
    gunMode.value ? readAll(params => listPiles(selectedStation, params)) : []
  ])
  if (!current()) return
  devices.value = choices
  parentPiles.value = piles
  if (!piles.some(row => row.id === parentPileId.value)) parentPileId.value = ''
  targetId.value = visibleDevices.value.find(row => row.id === wanted)?.id
    ?? (isHistory.value && !wanted ? visibleDevices.value[0]?.id ?? '' : '')
  await loadRows(1)
}

async function switchScope(change) {
  const version = ++scopeVersion
  const current = () => version === scopeVersion
  change()
  devices.value = []
  parentPiles.value = []
  parentPileId.value = ''
  targetId.value = ''
  scopeError.value = ''
  clearRows()
  loadingScope.value = true
  try {
    await loadDevices(null, current)
  } catch (failure) {
    if (current()) scopeError.value = assetError(failure)
  } finally {
    if (current()) loadingScope.value = false
  }
}

async function loadRows(nextPage = page.value) {
  const normalizedFrom = withShanghaiOffset(from.value)
  const normalizedTo = withShanghaiOffset(to.value)
  filterError.value = ''
  if (isHistory.value && normalizedFrom && normalizedTo
    && Date.parse(normalizedFrom) >= Date.parse(normalizedTo)) {
    filterError.value = '结束时间必须晚于开始时间。'
    return
  }
  const version = ++rowsVersion
  closeDetail()
  rows.value = []
  total.value = 0
  error.value = ''
  page.value = nextPage
  if (!canRead.value || !stationId.value || (isHistory.value && !targetId.value)) {
    loading.value = false
    return
  }
  loading.value = true
  const paging = { page: nextPage, pageSize }
  try {
    const search = keyword.value.trim().toLocaleLowerCase('zh-CN')
    const scopedDevice = targetId.value
    const scopedPile = parentPileId.value
    const scopedStation = stationId.value
    const type = targetType.value
    const history = isHistory.value
    const list = type === 'GUN' ? listGuns : listPiles
    const params = history
      ? { sourceModule: sourceModule.value || undefined, from: normalizedFrom, to: normalizedTo }
      : { status: statusFilter.value || undefined, [type === 'GUN' ? 'available' : 'enabled']: serviceFilter.value || undefined }
    const loader = history
      ? (pagination) => listHistory(type, scopedDevice, { ...pagination, ...params })
      : (pagination) => list(scopedStation, { ...pagination, ...params })
    let result
    if (search || (!history && (scopedPile || scopedDevice))) {
      const all = await readAll(loader)
      const matching = history
        ? all.filter(row => [row.sourceEventId, row.reason, row.actorAccountId].some(
          value => String(value ?? '').toLocaleLowerCase('zh-CN').includes(search)))
        : all.filter(row => (!scopedDevice || row.id === scopedDevice) && (!scopedPile || row.pileId === scopedPile)
          && (!search || String((type === 'GUN' ? row.gunCode : row.pileCode) ?? '').toLocaleLowerCase('zh-CN').includes(search)))
      result = { items: matching.slice((nextPage - 1) * pageSize, nextPage * pageSize), total: matching.length }
    } else {
      result = await loader(paging)
    }
    if (version !== rowsVersion) return
    rows.value = result.items
    total.value = Number(result.total)
  } catch (failure) {
    if (version === rowsVersion) error.value = assetError(failure)
  } finally {
    if (version === rowsVersion) loading.value = false
  }
}

function resetFilters() {
  statusFilter.value = ''
  serviceFilter.value = ''
  sourceModule.value = ''
  keyword.value = ''
  parentPileId.value = ''
  targetId.value = isHistory.value ? visibleDevices.value[0]?.id ?? '' : ''
  from.value = ''
  to.value = ''
  loadRows(1)
}

async function openDetail(row) {
  const version = ++detailVersion
  detail.value = row
  detailOpen.value = true
  detailError.value = ''
  latestEvent.value = null
  lastEventError.value = false
  if (isHistory.value) return
  detailLoading.value = true
  try {
    const latest = await (gunMode.value ? getGun : getPile)(row.id)
    if (version !== detailVersion) return
    detail.value = latest
    if (canAudit.value) {
      try {
        const history = await listHistory(targetType.value, row.id, { page: 1, pageSize: 1 })
        if (version === detailVersion) latestEvent.value = history.items[0] ?? null
      } catch {
        if (version === detailVersion) lastEventError.value = true
      }
    }
  } catch (failure) {
    if (version === detailVersion) detailError.value = assetError(failure)
  } finally {
    if (version === detailVersion) detailLoading.value = false
  }
}

function closeDetail() {
  detailVersion++
  detailOpen.value = false
  detailLoading.value = false
}

function deviceQuery(row) {
  return {
    stationId: stationId.value,
    pileId: gunMode.value ? row.pileId : row.id,
    ...(gunMode.value ? { gunId: row.id } : {})
  }
}

watch(() => [props.mode, canRead.value, route.query.operatorId, route.query.stationId, route.query.pileId,
  route.query.gunId, route.query.targetType, route.query.targetId],
  loadScope, { immediate: true })
</script>

<template>
  <article class="assets-page">
  <header class="asset-page-head">
    <div>
      <h1>{{ isHistory ? '状态历史' : '设备状态' }}</h1>
      <p class="page-sub">{{ isHistory ? '按设备、事件来源与发生时间查阅状态变更。' : '查看各场站桩枪的运行状态、最近通信和充电枪可用性。' }}</p>
    </div>
    <RouterLink v-if="canAudit" class="btn" :to="{
      name: isHistory ? 'assets-status' : 'assets-history',
      query: isHistory && target ? deviceQuery(target) : stationId ? { stationId } : {}
    }">{{ isHistory ? '设备状态' : '状态历史' }}</RouterLink>
  </header>

  <section v-if="!canRead" class="asset-panel">
    <StateBlock kind="locked" title="没有查看设备审计的权限" message="请使用有设施读取权限的后台账号。" />
  </section>
  <section v-else class="asset-panel">
    <form class="asset-toolbar operation-filters" @submit.prevent="loadRows(1)">
      <label class="asset-filter"><span>运营商</span>
        <select class="control" :value="operatorId" :disabled="loadingScope" @change="switchScope(() => selectOperator($event.target.value))">
          <option value="">全部授权运营商</option>
          <option v-for="item in operators" :key="item.id" :value="item.id">{{ item.operatorName }}</option>
        </select>
      </label>
      <label class="asset-filter"><span>场站</span>
        <select class="control" :value="stationId" :disabled="loadingScope || !visibleStations.length"
          @change="switchScope(() => { stationId = $event.target.value })">
          <option value="" disabled>请选择场站</option>
          <option v-for="item in visibleStations" :key="item.id" :value="item.id">{{ item.stationName }}</option>
        </select>
      </label>
      <label class="asset-filter"><span>设备类型</span>
        <select class="control" :value="targetType" :disabled="loadingScope"
          @change="switchScope(() => { targetType = $event.target.value; serviceFilter = '' })">
          <option value="PILE">充电桩</option>
          <option value="GUN">充电枪</option>
        </select>
      </label>
      <label v-if="gunMode" class="asset-filter"><span>所属充电桩</span>
        <select v-model="parentPileId" class="control" :disabled="loadingScope || !parentPiles.length"
          @change="targetId = isHistory ? visibleDevices[0]?.id ?? '' : ''; loadRows(1)">
          <option value="">全部充电桩</option>
          <option v-for="pile in parentPiles" :key="pile.id" :value="pile.id">{{ pile.pileCode }}</option>
        </select>
      </label>
      <label class="asset-filter"><span>{{ gunMode ? '充电枪' : '充电桩' }}</span>
        <select v-model="targetId" class="control" :disabled="loadingScope || !visibleDevices.length" @change="loadRows(1)">
          <option value="" :disabled="isHistory">{{ isHistory ? '请选择设备' : '全部设备' }}</option>
          <option v-for="item in visibleDevices" :key="item.id" :value="item.id">{{ code(item) }}</option>
        </select>
      </label>
      <label class="asset-filter asset-search">搜索
        <input v-model="keyword" :placeholder="isHistory ? '事件 ID、账号或原因' : '搜索设备编号'" maxlength="100" />
      </label>
      <template v-if="isHistory">
        <label class="asset-filter"><span>来源模块</span>
          <select v-model="sourceModule" class="control">
            <option value="">全部来源</option>
            <option v-for="(entry, value) in assetLabels.source" :key="value" :value="value">{{ entry[0] }}</option>
          </select>
        </label>
        <label class="asset-filter"><span>开始时间（北京时间）</span><input v-model="from" class="control" type="datetime-local"></label>
        <label class="asset-filter"><span>结束时间（北京时间）</span><input v-model="to" class="control" type="datetime-local"></label>
      </template>
      <template v-else>
        <label class="asset-filter"><span>运行状态</span>
          <select v-model="statusFilter" class="control">
            <option value="">全部状态</option>
            <option v-for="(entry, value) in assetLabels.device" :key="value" :value="value">{{ entry[0] }}</option>
          </select>
        </label>
        <label class="asset-filter"><span>{{ gunMode ? '充电可用性' : '启用状态' }}</span>
          <select v-model="serviceFilter" class="control">
            <option value="">全部</option>
            <option value="true">{{ gunMode ? '可用' : '启用' }}</option>
            <option value="false">{{ gunMode ? '不可用' : '停用' }}</option>
          </select>
        </label>
      </template>
      <div class="page-actions">
        <button class="btn btn-primary" :disabled="loadingScope || loading || !stationId || (isHistory && !targetId)">查询</button>
        <button class="btn" type="button" :disabled="loadingScope" @click="resetFilters">重置筛选</button>
      </div>
      <p v-if="filterError" class="toolbar-error text-danger" role="alert">{{ filterError }}</p>
    </form>

    <p v-if="loadingScope || loading" class="operations-loading" role="status">{{ loadingScope ? '正在读取设备范围…' : '正在查询…' }}</p>
    <StateBlock v-else-if="scopeError || error" kind="error" title="设备数据加载失败" :message="scopeError || error"
      action-label="重试" @action="scopeError ? loadScope() : loadRows()" />
    <StateBlock v-else-if="!stationId" title="请选择可查看的场站" />
    <StateBlock v-else-if="isHistory && !targetId" :title="devices.length ? '请选择设备' : '本站暂无该类设备'" />
    <StateBlock v-else-if="!rows.length" :title="isHistory ? '没有匹配的状态记录' : '没有匹配的设备'" />
    <template v-else>
      <div class="asset-table-wrap">
        <table v-if="isHistory" class="asset-table">
          <thead><tr><th>发生时间</th><th>变更前</th><th>变更后</th><th>来源模块</th><th>原因</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id">
              <td class="mono">{{ assetTime(row.occurredAt) }}</td>
              <td><AssetTag v-if="row.oldStatus" kind="device" :value="row.oldStatus" /><span v-else>—</span></td>
              <td><AssetTag kind="device" :value="row.newStatus" /></td>
              <td><AssetTag kind="source" :value="row.sourceModule" /></td>
              <td><span class="truncate" :title="row.reason">{{ row.reason }}</span></td>
              <td><button type="button" class="btn btn-sm" @click="openDetail(row)">查看事件</button></td>
            </tr>
          </tbody>
        </table>
        <table v-else class="asset-table">
          <thead><tr><th>{{ gunMode ? '枪编号' : '桩编号' }}</th><th>运行状态</th><th>启用状态</th>
            <th>{{ gunMode ? '充电可用性' : '最近心跳' }}</th><th>原因／容量</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id">
              <td><b class="cell-strong">{{ code(row) }}</b><div class="cell-sub">{{ gunMode ? '桩 #' + row.pileId : row.model }}</div></td>
              <td><AssetTag kind="device" :value="row.status" /></td>
              <td><AssetTag v-if="!row.retiredAt" kind="enabled" :value="row.enabled" /><span v-else class="text-danger">已退役</span></td>
              <td v-if="gunMode" :class="row.available ? 'text-ok' : 'text-warn'">{{ row.available ? '可用' : '不可用' }}</td>
              <td v-else class="mono">{{ assetTime(row.lastHeartbeatAt) }}</td>
              <td>{{ gunMode ? assetReason(row.unavailableReason) : row.gunCapacity + ' 枪位' }}</td>
              <td><div class="asset-actions">
                <button type="button" class="btn btn-sm" @click="openDetail(row)">查看详情</button>
                <RouterLink v-if="canAudit" class="btn btn-sm btn-ghost" :to="{ name: 'assets-history', query: deviceQuery(row) }">状态历史</RouterLink>
              </div></td>
            </tr>
          </tbody>
        </table>
      </div>
      <PagerBar :page="page" :page-size="pageSize" :total="total" @change="loadRows" />
    </template>
  </section>

  <BaseDrawer :open="detailOpen" :title="isHistory ? '状态变更事件' : '设备状态详情'" @close="closeDetail">
    <p v-if="detailLoading" role="status">正在读取最新设备详情…</p>
    <p v-if="detailError" class="text-danger" role="alert">{{ detailError }}</p>
    <dl v-if="detail && isHistory" class="kv">
      <dt>设备</dt><dd>{{ code(target) ?? '—' }}</dd>
      <dt>变更前</dt><dd><AssetTag v-if="detail.oldStatus" kind="device" :value="detail.oldStatus" /><span v-else>—</span></dd>
      <dt>变更后</dt><dd><AssetTag kind="device" :value="detail.newStatus" /></dd>
      <dt>业务事件时间</dt><dd>{{ assetTime(detail.occurredAt) }}</dd>
      <dt>记录时间</dt><dd>{{ assetTime(detail.recordedAt) }}</dd>
      <dt>来源模块</dt><dd><AssetTag kind="source" :value="detail.sourceModule" /></dd>
      <dt>来源事件 ID</dt><dd class="mono break-value">{{ detail.sourceEventId }}</dd>
      <dt>操作账号</dt><dd>{{ detail.actorAccountId ? '#' + detail.actorAccountId : '系统事件' }}</dd>
      <dt>原因</dt><dd class="break-value">{{ detail.reason }}</dd>
    </dl>
    <dl v-else-if="detail" class="kv">
      <dt>编号</dt><dd class="mono">{{ code(detail) }}</dd>
      <dt>场站</dt><dd>{{ station?.stationName ?? '—' }}</dd>
      <dt>运行状态</dt><dd><AssetTag kind="device" :value="detail.status" /></dd>
      <dt>启用状态</dt><dd><AssetTag v-if="!detail.retiredAt" kind="enabled" :value="detail.enabled" /><span v-else>已退役</span></dd>
      <template v-if="gunMode">
        <dt>所属桩 ID</dt><dd class="mono">{{ detail.pileId }}</dd>
        <dt>枪序号</dt><dd>{{ detail.gunNo }}</dd>
        <dt>枪型</dt><dd>{{ { DC_FAST: '直流快充', AC_SLOW: '交流慢充' }[detail.gunType] ?? detail.gunType }}</dd>
        <dt>接口标准</dt><dd>{{ detail.interfaceStandard }}</dd>
        <dt>最大功率</dt><dd>{{ detail.maxPowerKw }} kW</dd>
        <dt>充电可用性</dt><dd>{{ detail.available ? '可用' : assetReason(detail.unavailableReason) }}</dd>
      </template>
      <template v-else>
        <dt>型号</dt><dd>{{ detail.model }}</dd>
        <dt>额定功率</dt><dd>{{ detail.ratedPowerKw }} kW</dd>
        <dt>通信协议</dt><dd>{{ detail.communicationProtocol }}</dd>
        <dt>最近心跳</dt><dd>{{ assetTime(detail.lastHeartbeatAt) }}</dd>
        <dt>监控起始时间</dt><dd>{{ assetTime(detail.monitoringStartedAt) }}</dd>
      </template>
      <dt>更新时间</dt><dd>{{ assetTime(detail.updatedAt) }}</dd>
      <template v-if="canAudit">
        <dt>最近记录的来源</dt><dd><AssetTag v-if="latestEvent" kind="source" :value="latestEvent.sourceModule" />
          <span v-else>{{ lastEventError ? '读取失败' : '暂无记录' }}</span></dd>
        <dt v-if="latestEvent">最近状态变更</dt><dd v-if="latestEvent">{{ assetTime(latestEvent.occurredAt) }}</dd>
      </template>
    </dl>
    <template v-if="canAudit && detail && !isHistory" #foot>
      <RouterLink class="btn" :to="{ name: 'assets-history', query: deviceQuery(detail) }" @click="closeDetail">查看状态历史</RouterLink>
      <RouterLink class="btn" :to="{ name: 'assets-acceptances', query: deviceQuery(detail) }" @click="closeDetail">查看桩验收</RouterLink>
    </template>
  </BaseDrawer>
  </article>
</template>

<style scoped>
.operation-filters .page-actions { align-self: flex-end; }
.operations-loading { margin: 0; padding: 16px; color: var(--muted); }
.break-value { overflow-wrap: anywhere; }
</style>
