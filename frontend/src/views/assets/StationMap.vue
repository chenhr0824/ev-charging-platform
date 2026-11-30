<script setup>
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { actor } from '../../session'
import { listStations, readAll } from '../../api/assets.js'
import { loadAmap } from '../../api/amap'

const route = useRoute()
const stations = ref([])
const selected = ref(null)
const container = ref(null)
const loading = ref(true)
const message = ref('')
const online = ref(false)
let map
let disposed = false

const points = computed(() => stations.value.filter(s =>
  [s.longitude, s.latitude].every(v => v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v)))))
const positions = computed(() => {
  const xs = points.value.map(s => Number(s.longitude))
  const ys = points.value.map(s => Number(s.latitude))
  const xmin = Math.min(...xs), xmax = Math.max(...xs)
  const ymin = Math.min(...ys), ymax = Math.max(...ys)
  return points.value.map((station, i) => ({
    station,
    left: (xmax === xmin ? 50 : 6 + 88 * (xs[i] - xmin) / (xmax - xmin)) + '%',
    top: (ymax === ymin ? 50 : 92 - 84 * (ys[i] - ymin) / (ymax - ymin)) + '%'
  }))
})
const externalUrl = computed(() => {
  const s = selected.value
  if (!points.value.includes(s)) return ''
  return 'https://uri.amap.com/marker?' + new URLSearchParams({
    position: [s.longitude, s.latitude].join(','), name: s.stationName, coordinate: 'gaode'
  })
})
function select(s) {
  selected.value = s
  if (map && points.value.includes(s)) map.panTo([Number(s.longitude), Number(s.latitude)])
}
function selectedByRoute() {
  return stations.value.find(s => String(s.id) === String(route.query.stationId ?? ''))
}
watch(() => route.query.stationId, () => {
  const station = selectedByRoute()
  if (station) select(station)
})
onMounted(async () => {
  try {
    const result = await readAll(listStations)
    if (disposed) return
    stations.value = result
    selected.value = selectedByRoute() ?? points.value[0] ?? stations.value[0]
    loading.value = false
    if (!points.value.length) return
    const AMap = await loadAmap()
    if (disposed) return
    map = new AMap.Map(container.value, { zoom: 12 })
    for (const s of points.value) {
      const marker = new AMap.Marker({ position: [Number(s.longitude), Number(s.latitude)] })
      marker.on('click', () => select(s))
      map.add(marker)
    }
    map.setFitView()
    if (selectedByRoute()) select(selected.value)
    online.value = true
  } catch (e) {
    message.value = e.response?.data?.message || e.message
  } finally {
    loading.value = false
  }
})
onBeforeUnmount(() => { disposed = true; map?.destroy() })
</script>

<template>
  <h1>电站地图</h1>
  <p v-if="loading">正在读取电站…</p>
  <p v-if="message" role="status">{{ message }}</p>
  <p v-if="!loading && !stations.length && !message">暂无可查看的场站。</p>
  <section v-if="stations.length" class="station-layout">
    <div class="plot">
      <div ref="container" class="base-map"></div>
      <div v-if="!online" class="coordinate-map" aria-label="电站坐标分布">
        <button v-for="p in positions" :key="p.station.id" :title="p.station.stationName"
          :class="{ active: selected?.id === p.station.id }" :style="{left:p.left,top:p.top}"
          @click="select(p.station)">{{ p.station.stationCode }}</button>
      </div>
    </div>
    <aside>
      <label>选择场站
        <select aria-label="选择场站" :value="selected?.id" @change="select(stations.find(s => String(s.id) === $event.target.value))">
          <option v-for="s in stations" :key="s.id" :value="s.id">{{ s.stationName }}</option>
        </select>
      </label>
      <template v-if="selected">
        <h2>{{ selected.stationName }}</h2><p>{{ selected.address }}</p>
        <p>营业时间　{{ selected.businessHours }}</p><p>停车费　{{ selected.parkingFeeStandard }}</p>
        <p>{{ selected.longitude }}° E，{{ selected.latitude }}° N</p>
        <p><RouterLink :to="{name:'assets-stations', query:{stationId:selected.id}}">查看场站档案</RouterLink></p>
        <p v-if="actor?.memberUserId"><RouterLink :to="{name:'orders', query:{station:selected.id}}">选择本站充电枪</RouterLink></p>
        <a v-if="externalUrl" :href="externalUrl" target="_blank" rel="noopener noreferrer">在高德地图查看此站 ↗</a>
      </template>
    </aside>
  </section>
</template>
<style scoped>
.station-layout{display:grid;grid-template-columns:minmax(0,2fr) minmax(210px,1fr);gap:20px;margin-top:16px}
.plot{position:relative;min-height:380px;overflow:hidden;border-radius:12px;border:1px solid #becfc9}
.base-map,.coordinate-map{position:absolute;inset:0}
.coordinate-map{background-color:#eff5f2;background-image:linear-gradient(#d7e5df 1px,transparent 1px),linear-gradient(90deg,#d7e5df 1px,transparent 1px);background-size:32px 32px}
.coordinate-map button{position:absolute;transform:translate(-50%,-50%);border:1px solid #426957;border-radius:8px;background:white;color:#234838;cursor:pointer}
.coordinate-map button.active{background:#175a42;color:white}
aside{padding:16px;border:1px solid #d3e1da;border-radius:12px}select{display:block;width:100%;padding:8px}
@media(max-width:720px){.station-layout{grid-template-columns:1fr}}
</style>
