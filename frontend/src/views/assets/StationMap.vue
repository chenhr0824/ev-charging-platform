<script setup>
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import { actor } from '../../session'
import { listGuns, listStations } from '../../api/assetData.js'
import { projectStation, stationOverview } from '../../api/osm'

const route = useRoute()
const stations = ref([])
const selected = ref(null)
const plot = ref(null)
const bounds = ref({ width: 0, height: 0 })
const loading = ref(true)
const message = ref('')
const guns = ref([])
const gunStatus = ref('')
const failedTiles = ref(new Set())
const tileAttempts = ref(new Map())
const camera = ref(null)
const overview = computed(() => stationOverview(stations.value, bounds.value.width, bounds.value.height, camera.value))
const tileError = computed(() => overview.value.tiles.some(t => failedTiles.value.has(t.url)))
let observer
let disposed = false

async function readPages(loader, current = () => true) {
  const rows = new Map()
  const pageSize = 100
  for (let page = 1; !disposed && current(); page++) {
    const data = await loader({ page, pageSize })
    for (const item of data.items) rows.set(String(item.id), item)
    if (!data.items.length || page * pageSize >= Number(data.total)) break
  }
  return [...rows.values()]
}

function requestedStation() {
  const id = route.query.stationId
  return typeof id === 'string' ? stations.value.find((item) => String(item.id) === id) : undefined
}

watch(selected, async (station, _, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  guns.value = []
  if (!station) {
    gunStatus.value = ''
    return
  }
  gunStatus.value = '正在读取充电枪…'
  try {
    const rows = await readPages((params) => listGuns(station.id, params), () => current)
    if (current) { guns.value = rows; gunStatus.value = '' }
  } catch (e) {
    if (current) gunStatus.value = e.response?.data?.message || '充电枪信息读取失败'
  }
})

watch(() => route.query.stationId, () => {
  const station = requestedStation()
  if (station) {
    selected.value = station
    centerSelected()
  }
})

onMounted(async () => {
  observer = new ResizeObserver(([entry]) => { bounds.value = entry.contentRect })
  observer.observe(plot.value)
  try {
    const rows = await readPages(listStations)
    if (disposed) return
    stations.value = rows.sort((a,b) => a.stationCode.localeCompare(b.stationCode))
    selected.value = requestedStation() ?? rows[0] ?? null
    if (requestedStation()) centerSelected()
  } catch (e) {
    message.value = e.response?.data?.message || '电站信息读取失败'
  } finally {
    loading.value = false
  }
})
onBeforeUnmount(() => { disposed = true; observer?.disconnect() })

let drag = null
function moveCamera(x, y, scale) {
  camera.value = { x: Math.max(0, Math.min(1, x)), y: Math.max(0, Math.min(1, y)), scale }
}
function zoom(factor, event) {
  const view = overview.value.camera
  if (!view) return
  const rect = plot.value.getBoundingClientRect()
  const dx = event ? event.clientX - rect.left - rect.width / 2 : 0
  const dy = event ? event.clientY - rect.top - rect.height / 2 : 0
  const scale = Math.max(256, Math.min(256 * 2 ** 19, view.scale * factor))
  moveCamera(view.x + dx * (1/view.scale - 1/scale), view.y + dy * (1/view.scale - 1/scale), scale)
}
function beginDrag(event) {
  if (!event.isPrimary || event.button !== 0 || event.target.closest('button,a') || !overview.value.camera) return
  drag = { id: event.pointerId, x: event.clientX, y: event.clientY, view: overview.value.camera }
  plot.value.setPointerCapture(event.pointerId)
}
function pan(event) {
  if (!drag || event.pointerId !== drag.id) return
  const { x, y, view } = drag
  moveCamera(view.x - (event.clientX-x)/view.scale, view.y - (event.clientY-y)/view.scale, view.scale)
}
function endDrag(event) {
  if (drag?.id === event.pointerId) drag = null
}
function centerSelected() {
  if (!selected.value || !overview.value.markers.some(m => m.station.id === selected.value.id)) return
  const { x, y } = projectStation(selected.value)
  moveCamera(x, y, overview.value.camera.scale)
}

function retryTiles() {
  for (const tile of overview.value.tiles) {
    if (failedTiles.value.delete(tile.url)) {
      tileAttempts.value.set(tile.url, (tileAttempts.value.get(tile.url) ?? 0) + 1)
    }
  }
}

function failed(event, url) {
  event.target.style.visibility = 'hidden'
  failedTiles.value.add(url)
}
</script>

<template>
  <header class="map-heading">
    <div><h1>电站地图</h1><p v-if="!loading && !message">{{ overview.markers.length }} 座电站已定位</p></div>
    <label v-if="stations.length" class="station-picker">
      <span>定位到电站</span>
      <select v-model="selected" @change="centerSelected"><option v-for="s in stations" :key="s.id" :value="s">{{ s.stationName }}</option></select>
    </label>
  </header>
  <div class="station-layout">
    <section ref="plot" class="plot" aria-label="全部电站地图"
      @wheel.prevent="zoom(2 ** (-Math.sign($event.deltaY) / 2), $event)"
      @pointerdown="beginDrag" @pointermove="pan" @pointerup="endDrag" @pointercancel="endDrag" @lostpointercapture="endDrag">
      <img v-for="t in overview.tiles" :key="t.key + ':' + (tileAttempts.get(t.url) ?? 0)" class="tile" alt="" :src="t.url"
        :style="{left:t.left+'px',top:t.top+'px',width:t.size+'px',height:t.size+'px'}"
        @error="failed($event,t.url)" @load="$event.target.style.visibility='visible'; failedTiles.delete(t.url)">
      <button v-for="m in overview.markers" :key="m.station.id" class="marker"
        :title="m.station.stationName" :aria-label="m.station.stationName"
        :aria-pressed="selected?.id === m.station.id" :style="{left:m.left+'px',top:m.top+'px'}"
        @click="selected=m.station"><AppIcon name="bolt" :size="14"/><span>{{ m.station.stationCode }}</span></button>
      <span v-if="loading || message || !overview.markers.length || tileError" class="notice" role="status">
        {{ loading ? '正在读取电站…' : message || (!overview.markers.length ? '暂无可定位的电站' : '部分街道底图未加载，仍可点击站点') }}
      </span>
      <div class="controls" aria-label="地图视图">
        <button type="button" aria-label="放大" @click="zoom(2)">＋</button>
        <button type="button" aria-label="缩小" @click="zoom(0.5)">−</button>
        <button type="button" @click="camera=null">显示全部</button>
        <button v-if="tileError" type="button" @click="retryTiles">重试底图</button>
      </div>
      <a class="credit" href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">© OpenStreetMap contributors</a>
    </section>
    <aside v-if="selected" class="station-detail" aria-label="所选电站详情">
      <header class="detail-title">
        <div class="plug-icon"><AppIcon name="plug" :size="23"/></div>
        <div><span class="station-code">{{ selected.stationCode }}</span><h2>{{ selected.stationName }}</h2></div>
      </header>
      <p class="address">{{ selected.address }}</p>
      <section class="availability" aria-label="充电枪可用情况" aria-live="polite">
        <p v-if="gunStatus" role="status">{{ gunStatus }}</p>
        <template v-else>
          <div class="capacity"><span>可用充电枪</span><span><strong>{{ guns.filter(g => g.available).length }}</strong><small> / {{ guns.length }} 把</small></span></div>
          <div v-if="guns.length" class="capacity-track" aria-hidden="true">
            <i v-for="gun in guns" :key="gun.id" :class="{ready:gun.available}"></i>
          </div>
        </template>
      </section>
      <dl class="station-facts">
        <div><dt>营业时间</dt><dd>{{ selected.businessHours }}</dd></div>
        <div><dt>停车费</dt><dd>{{ selected.parkingFeeStandard }}</dd></div>
        <div v-if="selected.longitude != null && selected.latitude != null">
          <dt>经纬度<small>GCJ-02</small></dt>
          <dd class="coords">{{ Number(selected.longitude).toFixed(5) }}° E<br>{{ Number(selected.latitude).toFixed(5) }}° N</dd>
        </div>
      </dl>

      <RouterLink v-if="actor?.permissions?.includes('assets:read')" class="btn charge-link"
        :to="{ name: 'assets-stations', query: { stationId: selected.id } }">
        查看场站档案 <AppIcon name="arrowRight" :size="17" />
      </RouterLink>

      <RouterLink v-if="actor?.memberUserId" class="btn btn-primary charge-link" :to="{name:'orders', query:{station:selected.id}}">
        选择本站充电枪 <AppIcon name="arrowRight" :size="17"/>
      </RouterLink>
      <RouterLink v-if="actor?.memberUserId" class="btn charge-link" :to="{name:'service-requests', query:{station:selected.id}}">
        报告本站充电枪故障
      </RouterLink>
    </aside>
  </div>
</template>

<style scoped>
.map-heading,.station-picker,.detail-title,.capacity,.controls { display:flex; align-items:center }
.map-heading { justify-content:space-between; flex-wrap:wrap; gap:14px; margin:2px 0 20px }
.map-heading h1 { font-size:clamp(24px,2.5vw,34px); line-height:1.2; letter-spacing:-.04em }
.map-heading p,.station-picker span,.address,.station-facts dt { color:var(--muted) }
.map-heading p { margin-top:6px }
.station-picker { gap:10px; font-size:13px }
.station-picker select { min-height:40px; max-width:100%; padding:0 12px; border:1px solid var(--rule-2); border-radius:9px; background:white }
.station-layout { display:grid; grid-template-columns:minmax(0,1fr) minmax(250px,30%); overflow:hidden; border:1px solid var(--rule); border-radius:18px; background:white; box-shadow:var(--sh-1) }
.plot { position:relative; min-width:0; min-height:clamp(440px,65vh,720px); overflow:hidden; isolation:isolate; touch-action:none; user-select:none; cursor:grab; background-color:#e9f0eb; background-image:radial-gradient(#becec3 1px,transparent 1px); background-size:18px 18px }
.plot:active { cursor:grabbing }
.tile { position:absolute; max-width:none; pointer-events:none }
.marker { position:absolute; transform:translate(-50%,-100%); display:flex; align-items:center; gap:3px; min-height:25px; padding:2px 6px; border:1px solid #719382; border-radius:8px; background:#fff; color:#194d3a; font:600 11px var(--mono); box-shadow:0 2px 5px #133d282b }
.marker::after { content:''; position:absolute; top:100%; left:50%; margin-left:-4px; border:4px solid transparent; border-top-color:#54836a }
.marker:hover,.marker:focus-visible { z-index:3; border-color:var(--charge) }
.marker[aria-pressed=true] { color:white; background:#13593f; border-color:#13593f; box-shadow:0 0 0 3px #27a36b38,0 3px 7px #143c2b40; z-index:2 }
.controls { position:absolute; bottom:18px; left:14px; z-index:4; gap:2px; padding:4px; border:1px solid var(--rule); border-radius:10px; background:white; box-shadow:var(--sh-1) }
.controls button { border:0; border-radius:6px; background:white; color:var(--ink); min-height:35px; min-width:36px; font-size:17px }
.controls button:last-child { font-size:13px; padding:0 10px }
.controls button:hover { background:var(--charge-100) }
.credit,.notice { position:absolute; background:#fffffff2; font-size:11px; color:var(--ink-2) }
.credit { right:0; bottom:0; padding:1px 5px }
.notice { left:12px; top:12px; padding:5px 9px; border-radius:7px; pointer-events:none }
.station-detail { padding:clamp(18px,2vw,30px); border-left:1px solid var(--rule); min-width:0; display:flex; flex-direction:column }
.detail-title { gap:12px }
.plug-icon { display:grid; place-items:center; width:44px; height:44px; flex:none; background:#e2f2e8; border-radius:13px; color:#16613e }
.station-code,.coords { font-family:var(--mono); font-variant-numeric:tabular-nums }
.station-code { color:var(--muted); font-size:12px }
.detail-title h2 { font-size:21px; line-height:1.3 }
.address { margin:14px 0 22px; line-height:1.65 }
.availability { background:#eef7f1; color:#184e36; padding:14px 16px; border-radius:11px }
.capacity { justify-content:space-between; gap:8px; font-size:13px; font-weight:600 }
.capacity strong { font:700 29px/1 var(--display) }
.capacity small { color:var(--muted); font-size:13px }
.capacity-track { display:flex; gap:4px; margin-top:11px }
.capacity-track i { flex:1; height:4px; background:#cad8cf; border-radius:4px }
.capacity-track i.ready { background:#258555 }
.station-facts { margin:12px 0 24px }
.station-facts div { display:flex; justify-content:space-between; align-items:baseline; gap:12px; padding:12px 0; border-bottom:1px solid var(--rule) }
.station-facts dt { flex:none; font-size:13px }
.station-facts dt small { display:block; font:10px var(--mono) }
.station-facts dd { margin:0; text-align:right }
.coords { font-size:12px; line-height:1.7 }
.charge-link { width:100%; min-height:42px; margin-top:auto; justify-content:space-between }
@media(max-width:800px) {
  .station-layout { grid-template-columns:1fr }
  .plot { min-height:clamp(340px,52vh,480px) }
  .station-detail { border-left:0; border-top:1px solid var(--rule) }
}
@media(max-width:480px) {
  .map-heading { margin-bottom:12px }
  .station-picker { flex-wrap:wrap; gap:5px }
  .marker { min-height:21px; padding:1px 4px; font-size:10px }
  .marker svg { display:none }
}
</style>
