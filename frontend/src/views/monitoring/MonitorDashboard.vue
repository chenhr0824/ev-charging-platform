<script setup>
import { businessLabel } from '../../utils/labels'
import { onMounted, onUnmounted, ref } from 'vue'
import { ElButton, ElCard, ElTable, ElTableColumn, ElTag } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/card/style/css'
import 'element-plus/es/components/table/style/css'
import 'element-plus/es/components/table-column/style/css'
import 'element-plus/es/components/tag/style/css'
import * as echarts from 'echarts/core'
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { shortDateTime } from '../../utils/format.js'
import { fetchActiveAlarms, fetchLatestReadings } from '../../api/monitoring.js'

echarts.use([BarChart, LineChart, GridComponent, LegendComponent, TooltipComponent, CanvasRenderer])

const readings = ref([])
const alarms = ref([])
const message = ref('')
const updatedAt = ref('')
const chartRef = ref(null)
let chart = null
let timer = null

// 设计稿固定阈值：心跳超过 120 秒未上报即判离线
const OFFLINE_THRESHOLD_SECONDS = 120

function silenceSeconds(collectedAt) {
  if (!collectedAt) return null
  const last = new Date(collectedAt.replace(' ', 'T'))
  const now = new Date()
  return Math.floor((now - last) / 1000)
}

function isOffline(row) {
  const s = silenceSeconds(row.collectedAt)
  return s !== null && s > OFFLINE_THRESHOLD_SECONDS
}

async function load() {
  try {
    const [latest, active] = await Promise.all([fetchLatestReadings(), fetchActiveAlarms()])
    readings.value = latest.data.data || []
    alarms.value = active.data.data || []
    updatedAt.value = new Date().toLocaleTimeString()
    message.value = ''
    renderChart()
  } catch (error) {
    message.value = error.response?.data?.message || '加载失败，请确认后端已启动'
  }
}

function renderChart() {
  if (!chartRef.value) return
  if (!chart) {
    chart = echarts.init(chartRef.value)
  }
  const piles = readings.value.map((r) => String(r.pileId))
  chart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['功率 kW', '模块温度 ℃'] },
    grid: { left: 48, right: 24, top: 40, bottom: 32 },
    xAxis: { type: 'category', data: piles, name: '桩' },
    yAxis: [{ type: 'value', name: 'kW' }, { type: 'value', name: '℃' }],
    series: [
      { name: '功率 kW', type: 'bar', data: readings.value.map((r) => r.powerKw) },
      { name: '模块温度 ℃', type: 'line', yAxisIndex: 1, data: readings.value.map((r) => r.moduleTempC) }
    ]
  })
}

function resize() { chart?.resize() }
onMounted(() => {
  load()
  timer = setInterval(load, 30000) // 与后端扫描周期一致
  window.addEventListener('resize', resize)
})

onUnmounted(() => {
  clearInterval(timer)
  window.removeEventListener('resize', resize)
  chart?.dispose()
  chart = null
})
</script>

<template>
  <h1>设备监控看板</h1>
  <p class="tip">
    数据每 30 秒刷新一次｜最近更新 {{ updatedAt || '—' }}｜
    活动告警 {{ alarms.length }} 条｜离线判定阈值 {{ OFFLINE_THRESHOLD_SECONDS }} 秒
  </p>
  <p v-if="message" class="error" role="status">{{ message }}</p>

  <ElCard shadow="never">
    <template #header>各桩最新采集（功率与温度）</template>
    <div ref="chartRef" class="chart"></div>
  </ElCard>

  <ElCard shadow="never" class="block">
    <template #header>最新采集明细</template>
    <ElTable :data="readings" size="small">
      <ElTableColumn prop="pileId" label="桩" width="80" />
      <ElTableColumn prop="gunId" label="枪" width="80" />
      <ElTableColumn label="采集时间" width="115">
        <template #default="{ row }">{{ shortDateTime(row.collectedAt) }}</template>
      </ElTableColumn>
      <ElTableColumn prop="outputVoltageV" label="电压 V" width="100" />
      <ElTableColumn prop="outputCurrentA" label="电流 A" width="100" />
      <ElTableColumn prop="powerKw" label="功率 kW" width="100" />
      <ElTableColumn prop="moduleTempC" label="温度 ℃" width="100" />
      <ElTableColumn prop="faultCode" label="故障码" width="140" />
      <ElTableColumn label="通信状态" width="110">
        <template #default="{ row }">
          <ElTag :type="isOffline(row) ? 'danger' : 'success'" size="small">
            {{ isOffline(row) ? '离线' : '在线' }}
          </ElTag>
        </template>
      </ElTableColumn>
    </ElTable>
  </ElCard>

  <ElCard shadow="never" class="block">
    <template #header>活动告警</template>
    <ElTable :data="alarms" size="small">
      <ElTableColumn prop="id" label="ID" width="70" />
      <ElTableColumn prop="alarmCode" label="告警码" width="160" />
      <ElTableColumn label="等级" width="100"><template #default="{row}"><ElTag>{{ businessLabel(row.alarmLevel) }}</ElTag></template></ElTableColumn>
      <ElTableColumn prop="pileId" label="桩" width="80" />
      <ElTableColumn label="状态" width="130"><template #default="{row}"><ElTag>{{ businessLabel(row.status) }}</ElTag></template></ElTableColumn>
      <ElTableColumn prop="responseDeadline" label="响应截止" width="190" />
      <ElTableColumn prop="escalationLevel" label="升级次数" width="100" />
    </ElTable>
    <p v-if="!alarms.length" class="empty">当前没有活动告警</p>
  </ElCard>

  <div class="actions">
    <ElButton type="primary" @click="load">立即刷新</ElButton>
  </div>
</template>

<style scoped>
.tip { color: #5a7a75; }
.error { color: #b4543a; }
.chart { height: 320px; width: 100%; }
.block { margin-top: 1.5rem; }
.empty { color: #8aa19c; padding: .5rem 0; }
.actions { margin-top: 1.5rem; }
</style>