<script setup>
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { actor } from '../../session'
import http from '../../api/http'
import { projectStation, stationOverview } from '../../api/osm'

const stations = ref([])
const selected = ref(null)
const plot = ref(null)
const bounds = ref({ width: 0, height: 0 })
const loading = ref(true)
const message = ref('')
const guns = ref([])
const gunStatus = ref('')
const failedTiles = ref(new Set())
const camera = ref(null)
const overview = computed(() => stationOverview(stations.value, bounds.value.width, bounds.value.height, camera.value))
const tileError = computed(() => overview.value.tiles.some(t => failedTiles.value.has(t.url)))
let observer
let disposed = false

async function readPages(path) {
  const rows = []
  for (let page = 1; !disposed; page++) {
    const { data: { data } } = await http.get(path, { params: { page, pageSize: 100 } })
    rows.push(...data.items)
    if (!data.items.length || rows.length >= Number(data.total)) break
  }
  return rows
}

watch(selected, async (station, _, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  guns.value = []
  gunStatus.value = '正在读取充电枪…'
  try {
    const rows = await readPages('/stations/' + station.id + '/guns')
    if (current) { guns.value = rows; gunStatus.value = '' }
  } catch (e) {
    if (current) gunStatus.value = e.response?.data?.message || '充电枪信息读取失败'
  }
})

onMounted(async () => {
  observer = new ResizeObserver(([entry]) => { bounds.value = entry.contentRect })
  observer.observe(plot.value)
  try {
    const rows = await readPages('/stations')
    if (disposed) return
    stations.value = rows.sort((a,b) => a.stationCode.localeCompare(b.stationCode))
    selected.value = rows[0] ?? null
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
  if (!overview.value.markers.some(m => m.station.id === selected.value.id)) return
  const { x, y } = projectStation(selected.value)
  moveCamera(x, y, overview.value.camera.scale)
}

function failed(event, url) {
  event.target.style.visibility = 'hidden'
  failedTiles.value.add(url)
}
</script>

<template>
  <h1>电站地图</h1>
  <div class="station-layout">
    <section ref="plot" class="plot" aria-label="全部电站地图"
      @wheel.prevent="zoom(2 ** (-Math.sign($event.deltaY) / 2), $event)"
      @pointerdown="beginDrag" @pointermove="pan" @pointerup="endDrag" @pointercancel="endDrag" @lostpointercapture="endDrag">
      <img v-for="t in overview.tiles" :key="t.key" class="tile" alt="" :src="t.url"
        :style="{left:t.left+'px',top:t.top+'px',width:t.size+'px',height:t.size+'px'}"
        @error="failed($event,t.url)" @load="$event.target.style.visibility='visible'; failedTiles.delete(t.url)">
      <button v-for="m in overview.markers" :key="m.station.id" class="marker"
        :title="m.station.stationName" :aria-label="m.station.stationName"
        :aria-pressed="selected?.id === m.station.id" :style="{left:m.left+'px',top:m.top+'px'}"
        @click="selected=m.station">{{ m.station.stationCode }}</button>
      <span v-if="loading || message || !overview.markers.length || tileError" class="notice" role="status">
        {{ loading ? '正在读取电站…' : message || (!overview.markers.length ? '暂无可定位的电站' : '部分街道底图未加载，仍可点击站点') }}
      </span>
      <div class="controls" aria-label="地图视图">
        <button type="button" aria-label="放大" @click="zoom(2)">＋</button>
        <button type="button" aria-label="缩小" @click="zoom(0.5)">−</button>
        <button type="button" @click="camera=null">显示全部</button>
      </div>
      <a class="credit" href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">© OpenStreetMap contributors</a>
    </section>
    <aside v-if="selected">
      <label>选择电站
        <select v-model="selected" @change="centerSelected"><option v-for="s in stations" :key="s.id" :value="s">{{ s.stationName }}</option></select>
      </label>
      <h2>{{ selected.stationName }}</h2>
      <p>{{ selected.stationCode }} · {{ selected.address }}</p>
      <p v-if="selected.longitude != null && selected.latitude != null">经度 {{ Number(selected.longitude).toFixed(5) }}° E<br>纬度 {{ Number(selected.latitude).toFixed(5) }}° N<br><small>坐标系 GCJ-02</small></p>
      <p>营业时间　{{ selected.businessHours }}</p><p>停车费　{{ selected.parkingFeeStandard }}</p>
      <p v-if="gunStatus">{{ gunStatus }}</p>
      <p v-else>充电枪 {{ guns.length }} 把，其中 {{ guns.filter(g => g.available).length }} 把可用</p>
      <p v-if="actor?.memberUserId"><RouterLink :to="{name:'orders', query:{station:selected.id}}">选择本站充电枪</RouterLink></p>
    </aside>
  </div>
</template>

<style scoped>
.station-layout{display:grid;grid-template-columns:minmax(0,2fr) minmax(220px,1fr);gap:18px}
.controls{position:absolute;bottom:12px;left:10px;z-index:2;display:flex;gap:4px}.controls button{background:white;color:#174e39;border:1px solid #879f93;border-radius:5px;min-height:32px;padding:0 10px;cursor:pointer}
.plot{touch-action:none;user-select:none;cursor:grab;position:relative;height:clamp(360px,58vh,650px);overflow:hidden;border-radius:12px;border:1px solid #bccdc4;background:#eaf1ed}
.plot:active{cursor:grabbing}.tile{position:absolute;max-width:none;pointer-events:none}
.marker{position:absolute;transform:translate(-50%,-100%);background:#fff;color:#174e39;border:2px solid #276148;border-radius:7px;padding:2px 5px;font-weight:650;cursor:pointer}
.marker::after{content:'';position:absolute;top:100%;left:50%;margin-left:-4px;border:4px solid transparent;border-top-color:#276148}
.marker[aria-pressed=true]{background:#175a42;color:white;z-index:1}
.credit,.notice{position:absolute;background:#fffffff2;padding:2px 5px;font-size:12px}
.credit{bottom:0;right:0;color:#284d3b}.notice{top:0;left:0}
aside{padding:16px;border:1px solid #d3e1da;border-radius:12px}select{display:block;width:100%;padding:8px}
@media(max-width:760px){.station-layout{grid-template-columns:1fr}}
</style>
