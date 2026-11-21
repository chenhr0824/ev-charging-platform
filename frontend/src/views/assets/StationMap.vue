<script setup>
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { actor } from '../../session'
import http from '../../api/http'
import { osmEmbed } from '../../api/osm'
import { loadAmap } from '../../api/amap'

const stations = ref([])
const selected = ref(null)
const container = ref(null)
const loading = ref(true)
const message = ref('')
const online = ref(false)
const street = ref(false)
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
onMounted(async () => {
  try {
    for (let page = 1; ; page++) {
      const { data: { data } } = await http.get('/stations', { params: { page, pageSize: 100 } })
      if (disposed) return
      stations.value.push(...data.items)
      if (!data.items.length || stations.value.length >= Number(data.total)) break
    }
    selected.value = points.value[0] ?? stations.value[0]
    loading.value = false
    if (!points.value.length || !import.meta.env.VITE_AMAP_KEY) return
    const AMap = await loadAmap()
    if (disposed) return
    map = new AMap.Map(container.value, { zoom: 12 })
    for (const s of points.value) {
      const marker = new AMap.Marker({ position: [Number(s.longitude), Number(s.latitude)] })
      marker.on('click', () => select(s))
      map.add(marker)
    }
    map.setFitView()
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
      <button v-if="externalUrl" type="button" @click="street=!street">{{street?'关闭街道地图':'查看本站街道地图（OpenStreetMap）'}}</button>
      <label>选择场站
        <select :value="selected?.id" @change="select(stations.find(s => String(s.id) === $event.target.value))">
          <option v-for="s in stations" :key="s.id" :value="s.id">{{ s.stationName }}</option>
        </select>
      </label>
      <template v-if="selected">
        <h2>{{ selected.stationName }}</h2><p>{{ selected.address }}</p>
        <p>营业时间　{{ selected.businessHours }}</p><p>停车费　{{ selected.parkingFeeStandard }}</p>
        <p>{{ selected.longitude }}° E，{{ selected.latitude }}° N</p>
        <p v-if="actor?.memberUserId"><RouterLink :to="{name:'orders', query:{station:selected.id}}">选择本站充电枪</RouterLink></p>
        <a v-if="externalUrl" :href="externalUrl" target="_blank" rel="noopener noreferrer">在高德地图查看此站 ↗</a>
      </template>
    </aside>
  </section>
  <section v-if="street && externalUrl">
    <h2>{{selected.stationName}} · 街道地图</h2>
    <iframe title="本站 OpenStreetMap 街道地图" :src="osmEmbed(selected)" style="width:100%;height:420px;border:0"></iframe>
    <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">© OpenStreetMap contributors</a>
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
