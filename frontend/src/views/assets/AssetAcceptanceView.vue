<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { createAcceptance, listAcceptances, listPiles, readAll } from '../../api/assetData.js'
import AssetTag from '../../components/assets/AssetTag.vue'
import { assetError, assetTime, canAsset, publicAssetReader } from '../../components/assets/assetTools.js'
import BaseDrawer from '../../components/BaseDrawer.vue'
import PagerBar from '../../components/PagerBar.vue'
import StateBlock from '../../components/StateBlock.vue'
import { showToast } from '../../composables/useToast.js'
import { shanghaiInputTime, useOperationsScope, withShanghaiOffset } from './operationsTools.js'
import './assets.css'

const route = useRoute()
const canRead = computed(() => canAsset('assets:read') && !publicAssetReader())
const { operators, operatorId, stationId, visibleStations, station, initialize, selectOperator } = useOperationsScope()
const piles = ref([])
const pileId = ref('')
const pile = computed(() => piles.value.find(row => row.id === pileId.value))
const canCreate = computed(() => canRead.value && canAsset('assets:write') && !!pile.value && !pile.value.retiredAt)
const presence = ref('')
const recorded = ref(new Set())
const visiblePiles = computed(() => piles.value.filter(row => !presence.value
  || recorded.value.has(row.id) === (presence.value === 'recorded')))
const rows = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = 20
const latest = ref(null)
const recordSearch = ref('')
const loadingScope = ref(false)
const scopeError = ref('')
const loading = ref(false)
const error = ref('')
const drawer = ref('')
const detail = ref(null)
const detailSnapshot = computed(() => detail.value?.configSnapshot ?? {})
const saving = ref(false)
const formError = ref('')
const form = reactive({})
const checks = [
  { key: 'protocolTestResult', label: '协议联调' },
  { key: 'nameplateCheckResult', label: '铭牌核对' },
  { key: 'interfaceCheckResult', label: '接口核对' },
  { key: 'acceptanceResult', label: '整体验收' }
]
const allChecksPassed = computed(() => checks.slice(0, 3).every(check => form[check.key] === 'PASS'))
let scopeVersion = 0
let listVersion = 0

function clearRecords() {
  listVersion++
  loading.value = false
  error.value = ''
  total.value = 0
  rows.value = []
  latest.value = null
  closeDrawer()
}

async function loadScope() {
  const version = ++scopeVersion
  const current = () => version === scopeVersion
  presence.value = ''
  piles.value = []
  pileId.value = ''
  clearRecords()
  scopeError.value = ''
  if (!canRead.value) return
  loadingScope.value = true
  try {
    const selection = await initialize(route.query, current)
    if (current()) await loadPiles(selection.pileId, current)
  } catch (failure) {
    if (current()) scopeError.value = assetError(failure)
  } finally {
    if (current()) loadingScope.value = false
  }
}

async function loadPiles(wanted, current) {
  const selectedStation = stationId.value
  if (!selectedStation) return
  const result = await readAll(params => listPiles(selectedStation, params))
  if (!current()) return
  piles.value = result
  pileId.value = result.find(row => row.id === wanted)?.id ?? (wanted ? '' : result[0]?.id ?? '')
  await loadRecords(1)
}

async function switchStation(change) {
  const version = ++scopeVersion
  const current = () => version === scopeVersion
  change()
  presence.value = ''
  piles.value = []
  pileId.value = ''
  clearRecords()
  scopeError.value = ''
  loadingScope.value = true
  try {
    await loadPiles(null, current)
  } catch (failure) {
    if (current()) scopeError.value = assetError(failure)
  } finally {
    if (current()) loadingScope.value = false
  }
}

async function filterPiles(value) {
  const version = ++scopeVersion
  const current = () => version === scopeVersion
  const previous = pileId.value
  scopeError.value = ''
  clearRecords()
  loadingScope.value = true
  try {
    if (value) {
      const matched = new Set()
      for (let start = 0; start < piles.value.length; start += 6) {
        const part = piles.value.slice(start, start + 6)
        const result = await Promise.all(part.map(async row => {
          const records = await listAcceptances(row.id, { page: 1, pageSize: 1 })
          return records.total > 0 ? row.id : null
        }))
        if (!current()) return
        result.filter(Boolean).forEach(id => matched.add(id))
      }
      recorded.value = matched
    }
    presence.value = value
    pileId.value = visiblePiles.value.find(row => row.id === previous)?.id ?? visiblePiles.value[0]?.id ?? ''
    await loadRecords(1)
  } catch (failure) {
    if (current()) scopeError.value = assetError(failure)
  } finally {
    if (current()) loadingScope.value = false
  }
}

async function loadRecords(nextPage = page.value) {
  const version = ++listVersion
  error.value = ''
  rows.value = []
  total.value = 0
  page.value = nextPage
  if (!canRead.value || !pileId.value) return
  loading.value = true
  try {
    const selected = pileId.value
    const keyword = recordSearch.value.trim().toLocaleLowerCase('zh-CN')
    if (keyword) {
      const records = await readAll((params) => listAcceptances(selected, params))
      if (version !== listVersion) return
      const matching = records.filter((row) => [row.inspectorAccountId, row.notes, row.id].some(
        (value) => String(value ?? '').toLocaleLowerCase('zh-CN').includes(keyword)))
      rows.value = matching.slice((nextPage - 1) * pageSize, nextPage * pageSize)
      total.value = matching.length
      latest.value = records[0] ?? null
    } else {
      const data = await listAcceptances(selected, { page: nextPage, pageSize })
      if (version !== listVersion) return
      rows.value = data.items
      total.value = Number(data.total)
      if (nextPage === 1) latest.value = data.items[0] ?? null
    }
  } catch (failure) {
    if (version === listVersion) error.value = assetError(failure)
  } finally {
    if (version === listVersion) loading.value = false
  }
}

function openRecord(row) {
  detail.value = row
  drawer.value = 'detail'
}

function openForm() {
  if (!canCreate.value) return
  const now = shanghaiInputTime()
  Object.assign(form, {
    protocolTestResult: '', nameplateCheckResult: '', interfaceCheckResult: '', acceptanceResult: '',
    protocolTestedAt: now, acceptedAt: now, notes: '', observations: ''
  })
  formError.value = ''
  drawer.value = 'form'
}

function closeDrawer() {
  if (!saving.value) drawer.value = ''
}

async function submit() {
  if (!canCreate.value || saving.value) return
  formError.value = ''
  const protocolTestedAt = withShanghaiOffset(form.protocolTestedAt)
  const acceptedAt = withShanghaiOffset(form.acceptedAt)
  if (!protocolTestedAt || !acceptedAt || Date.parse(protocolTestedAt) > Date.parse(acceptedAt)
    || Date.parse(acceptedAt) > Date.now()) {
    formError.value = '请核对时间。协议联调须先于或等于验收时间，验收时间不能在未来。'
    return
  }
  if (form.acceptanceResult === 'PASS' && !allChecksPassed.value) {
    formError.value = '协议联调、铭牌及接口均通过后，才能登记验收通过。'
    return
  }
  const currentPile = pileId.value
  const body = { protocolTestedAt, acceptedAt }
  checks.forEach(({ key }) => { body[key] = form[key] })
  if (form.notes.trim()) body.notes = form.notes.trim()
  if (form.observations.trim()) body.configSnapshot = { description: form.observations.trim() }
  saving.value = true
  try {
    await createAcceptance(currentPile, body)
    drawer.value = ''
    showToast('已登记验收记录。')
    if (pileId.value !== currentPile) return
    if (presence.value === 'unrecorded') presence.value = ''
    await loadRecords(1)
  } catch (failure) {
    formError.value = assetError(failure)
  } finally {
    saving.value = false
  }
}

watch(() => [canRead.value, route.query.operatorId, route.query.stationId, route.query.pileId,
  route.query.gunId, route.query.targetType, route.query.targetId],
  loadScope, { immediate: true })
</script>

<template>
  <article class="assets-page">
  <header class="asset-page-head">
    <div><h1>验收管理</h1><p class="page-sub">查阅充电桩的验收记录和设备配置快照，登记现场核对结果。</p></div>
    <div class="page-actions" v-if="canRead">
      <RouterLink v-if="pile" class="btn" :to="{
        name: 'assets-history', query: { stationId, pileId }
      }">查看桩状态历史</RouterLink>
      <button v-if="canAsset('assets:write')" type="button" class="btn btn-primary"
        :disabled="!canCreate || loadingScope" @click="openForm">登记验收</button>
    </div>
  </header>

  <section v-if="!canRead" class="asset-panel">
    <StateBlock kind="locked" title="没有查看验收的权限" message="请使用有设施读取权限的后台账号。" />
  </section>
  <section v-else class="asset-panel">
    <form class="asset-toolbar acceptance-filters" @submit.prevent="loadRecords(1)">
      <label class="asset-filter"><span>运营商</span>
        <select class="control" :value="operatorId" :disabled="loadingScope"
          @change="switchStation(() => selectOperator($event.target.value))">
          <option value="">全部授权运营商</option>
          <option v-for="item in operators" :key="item.id" :value="item.id">{{ item.operatorName }}</option>
        </select>
      </label>
      <label class="asset-filter"><span>场站</span>
        <select class="control" :value="stationId" :disabled="loadingScope || !visibleStations.length"
          @change="switchStation(() => { stationId = $event.target.value })">
          <option value="" disabled>请选择场站</option>
          <option v-for="item in visibleStations" :key="item.id" :value="item.id">{{ item.stationName }}</option>
        </select>
      </label>
      <label class="asset-filter"><span>验收记录</span>
        <select class="control" :value="presence" :disabled="loadingScope || !piles.length" @change="filterPiles($event.target.value)">
          <option value="">全部充电桩</option>
          <option value="recorded">有验收记录</option>
          <option value="unrecorded">无验收记录</option>
        </select>
      </label>
      <label class="asset-filter"><span>充电桩</span>
        <select v-model="pileId" class="control" :disabled="loadingScope || !visiblePiles.length"
          @change="clearRecords(); loadRecords(1)">
          <option value="" disabled>请选择充电桩</option>
          <option v-for="item in visiblePiles" :key="item.id" :value="item.id">{{ item.pileCode }} · {{ item.model }}</option>
        </select>
      </label>
      <label class="asset-filter asset-search">搜索记录<input v-model="recordSearch" placeholder="验收账号、编号或备注" maxlength="100" /></label>
      <button class="btn btn-primary" type="submit" :disabled="loadingScope || loading || !pileId">查询记录</button>
      <button class="btn" type="button" :disabled="loadingScope || loading || !pileId" @click="recordSearch = ''; loadRecords(1)">重置搜索</button>
    </form>

    <p v-if="loadingScope || loading" class="acceptance-loading" role="status">{{ loadingScope ? '正在读取场站和充电桩…' : '正在读取验收记录…' }}</p>
    <StateBlock v-else-if="scopeError || error" kind="error" title="验收数据加载失败" :message="scopeError || error"
      action-label="重试" @action="scopeError ? loadScope() : loadRecords()" />
    <StateBlock v-else-if="!stationId" title="请选择可查看的场站" />
    <StateBlock v-else-if="!pile" :title="piles.length ? '没有匹配的充电桩' : '本站暂无充电桩'" />
    <template v-else>
      <div class="acceptance-overview">
        <div><b>{{ pile.pileCode }}</b><span>{{ pile.model }} · {{ station?.stationName }}</span></div>
        <div><span>最近登记结果</span><AssetTag v-if="latest" kind="result" :value="latest.acceptanceResult" /><b v-else>暂无记录</b></div>
        <div><span>验收时间</span><b>{{ assetTime(latest?.acceptedAt) }}</b></div>
      </div>
      <p v-if="latest" class="cell-sub overview-note">实际投运资格由后端按验收记录和设备当前配置核验。</p>
      <StateBlock v-if="!rows.length" :title="latest ? '没有匹配的验收记录' : '这台充电桩暂无验收记录'" />
      <template v-else>
        <div class="asset-table-wrap">
          <table class="asset-table">
            <thead><tr><th>验收时间</th><th>协议联调</th><th>铭牌核对</th><th>接口核对</th>
              <th>整体验收</th><th>验收账号</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td class="mono">{{ assetTime(row.acceptedAt) }}</td>
                <td><AssetTag kind="result" :value="row.protocolTestResult" /></td>
                <td><AssetTag kind="result" :value="row.configSnapshot?.nameplateCheckResult" /></td>
                <td><AssetTag kind="result" :value="row.configSnapshot?.interfaceCheckResult" /></td>
                <td><AssetTag kind="result" :value="row.acceptanceResult" /></td>
                <td class="mono">#{{ row.inspectorAccountId }}</td>
                <td><button type="button" class="btn btn-sm" @click="openRecord(row)">查看记录</button></td>
              </tr>
            </tbody>
          </table>
        </div>
        <PagerBar :total="total" :page="page" :page-size="pageSize" @change="loadRecords" />
      </template>
    </template>
  </section>

  <BaseDrawer :open="drawer !== ''" :title="drawer === 'form' ? '登记验收' : '验收记录详情'" @close="closeDrawer">
    <form v-if="drawer === 'form'" id="asset-acceptance-form" class="asset-form" @submit.prevent="submit">
      <p class="notice">{{ pile?.pileCode }} · {{ pile?.model }}。设备配置快照由服务端读取并保存。</p>
      <div class="asset-form-grid">
        <label class="field"><span>协议联调时间（北京时间）</span>
          <input v-model="form.protocolTestedAt" class="control" type="datetime-local" step="1" required>
        </label>
        <label class="field"><span>验收时间（北京时间）</span>
          <input v-model="form.acceptedAt" class="control" type="datetime-local" step="1" required>
        </label>
      </div>
      <div class="asset-form-grid">
        <label v-for="check in checks" :key="check.key" class="field"><span>{{ check.label }}</span>
          <select v-model="form[check.key]" class="control" required>
            <option value="" disabled>请选择结果</option>
            <option value="PASS">通过</option>
            <option value="FAIL">未通过</option>
          </select>
        </label>
      </div>
      <label class="field"><span>验收备注</span>
        <textarea v-model="form.notes" class="control" maxlength="1000" rows="3" placeholder="可填写核对结果或失败原因" />
      </label>
      <label class="field"><span>快照补充说明</span>
        <textarea v-model="form.observations" class="control" maxlength="500" rows="2" placeholder="选填。请填写现场配置变化，不含密码、密钥与令牌。" />
      </label>
      <p v-if="formError" class="asset-form-error" role="alert">{{ formError }}</p>
    </form>
    <template v-else-if="detail && drawer === 'detail'">
      <dl class="kv">
        <dt>记录编号</dt><dd class="mono">#{{ detail.id }}</dd>
        <dt>充电桩</dt><dd>{{ pile?.pileCode ?? detail.pileId }}</dd>
        <dt>协议联调</dt><dd><AssetTag kind="result" :value="detail.protocolTestResult" /></dd>
        <dt>联调时间</dt><dd>{{ assetTime(detail.protocolTestedAt) }}</dd>
        <dt>铭牌核对</dt><dd><AssetTag kind="result" :value="detailSnapshot.nameplateCheckResult" /></dd>
        <dt>接口核对</dt><dd><AssetTag kind="result" :value="detailSnapshot.interfaceCheckResult" /></dd>
        <dt>整体验收</dt><dd><AssetTag kind="result" :value="detail.acceptanceResult" /></dd>
        <dt>验收账号</dt><dd class="mono">#{{ detail.inspectorAccountId }}</dd>
        <dt>验收时间</dt><dd>{{ assetTime(detail.acceptedAt) }}</dd>
        <dt>备注</dt><dd>{{ detail.notes ?? '—' }}</dd>
      </dl>
      <h4 class="drawer-section-title">设备配置快照</h4>
      <pre class="asset-snapshot acceptance-snapshot">{{ JSON.stringify(detailSnapshot, null, 2) }}</pre>
    </template>
    <template v-if="drawer === 'form'" #foot>
      <button type="button" class="btn" :disabled="saving" @click="closeDrawer">取消</button>
      <button class="btn btn-primary" type="submit" form="asset-acceptance-form" :disabled="saving || !canCreate">
        {{ saving ? '正在登记…' : '保存验收结果' }}
      </button>
    </template>
  </BaseDrawer>
  </article>
</template>

<style scoped>
.acceptance-loading { margin: 0; padding: 16px; color: var(--muted); }
.acceptance-overview { display: grid; grid-template-columns: minmax(0, 1.5fr) 1fr 1fr; gap: 12px; margin: 12px 16px; padding: 14px; border-radius: var(--r-sm); background: var(--surface-2); }
.acceptance-overview > div { display: flex; align-items: flex-start; flex-direction: column; gap: 4px; }
.acceptance-overview span:not(.badge) { color: var(--muted); font-size: .78rem; }
.overview-note { margin: 8px 16px 16px; }
.acceptance-snapshot { margin: 0; font-size: .79rem; }
@media (max-width: 600px) {
  .acceptance-overview { grid-template-columns: 1fr; }
}
</style>
