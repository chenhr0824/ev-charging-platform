<template>
  <section class="billing-page">
    <BillingNav />
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <h2>充电订单</h2>
            <p class="subtitle">开充 → 结束计费 → 余额支付 → 计费明细</p>
          </div>
          <el-button v-if="actor?.memberUserId" type="primary" @click="openStart()">选择设备开充</el-button>
        </div>
      </template>

      <el-form :inline="true" class="filters">
        <el-form-item label="状态">
          <el-select v-model="filters.status" clearable placeholder="全部" style="width: 9rem">
            <el-option v-for="(text, value) in statusText" :key="value" :label="text" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item label="场站">
          <el-input v-model="filters.stationId" clearable placeholder="场站 ID" style="width: 8rem" />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker
            v-model="filters.range"
            type="datetimerange"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            start-placeholder="开始"
            end-placeholder="结束"
            style="width: 22rem"
          />
        </el-form-item>
        <el-form-item>
          <el-button @click="load">查询</el-button>
          <el-button text @click="reset">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="items" border stripe>
        <el-table-column prop="orderNo" label="订单号" min-width="190" />
        <el-table-column prop="gunId" label="枪 ID" width="90" />
        <el-table-column prop="stationIdSnapshot" label="场站" width="90" />
        <el-table-column label="开始时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.startTime) }}</template>
        </el-table-column>
        <el-table-column label="电量 kWh" width="110">
          <template #default="{ row }">{{ row.energyKwh }}</template>
        </el-table-column>
        <el-table-column label="应付" width="100">
          <template #default="{ row }">{{ row.payableAmount }}</template>
        </el-table-column>
        <el-table-column label="已付" width="100">
          <template #default="{ row }">{{ row.paidAmount }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusType[row.status] || 'info'">{{ statusText[row.status] || row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="$router.push(`/orders/${row.id}`)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, prev, pager, next, sizes"
        :total="total"
        :current-page="page"
        :page-size="pageSize"
        :page-sizes="[10, 20, 50]"
        @current-change="changePage"
        @size-change="changeSize"
      />
    </el-card>

    <el-dialog v-model="startVisible" title="开始充电（演示）" width="26rem">
      <el-form label-width="6rem">
        <el-form-item label="场站">
          <el-select v-model="selectedStation" @change="loadGuns">
            <el-option v-for="s in stations" :key="s.id" :label="s.stationName" :value="s.id"/>
          </el-select>
        </el-form-item>
        <el-form-item label="空闲充电枪">
          <el-select v-model="startForm.gunId" placeholder="请选择空闲枪" no-data-text="本站暂无可启动的枪">
            <el-option v-for="g in guns" :key="g.id" :label="g.gunCode" :value="g.id"/>
          </el-select>
        </el-form-item>
        <el-form-item label="绑定车辆">
          <el-select v-model="startForm.vehicleId" no-data-text="请先绑定车辆">
            <el-option v-for="v in vehicles" :key="v.id" :value="v.id" :label="v.model + ' · ' + v.plateMask"/>
          </el-select>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="startVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!startForm.gunId || !startForm.vehicleId" :loading="starting" @click="start">开始充电</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ElButton, ElCard, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput,
  ElMessage, ElOption, ElPagination, ElSelect, ElTable, ElTableColumn, ElTag
} from 'element-plus'
import BillingNav from '../../components/billing/BillingNav.vue'
import { actor } from '../../session'
import http from '../../api/http'
import { listOrders, startOrder } from '../../api/billing'

const router = useRouter()
const statusText = {
  CHARGING: '充电中',
  PENDING_PAYMENT: '待支付',
  PAID: '已支付',
  CANCELLED: '已取消',
  REVIEWING: '待复核'
}
const statusType = {
  CHARGING: 'warning',
  PENDING_PAYMENT: 'danger',
  PAID: 'success',
  CANCELLED: 'info',
  REVIEWING: 'warning'
}

const filters = reactive({ status: '', stationId: '', range: null })
const items = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const startVisible = ref(false)
const starting = ref(false)
const route = useRoute()
const stations = ref([]), guns = ref([]), vehicles = ref([]), selectedStation = ref(null)
async function pages(path, params = {}) {
  const rows = []
  for (let page = 1; ; page++) {
    const {data: {data}} = await http.get(path, {params:{...params,page,pageSize:100}})
    rows.push(...data.items)
    if (!data.items.length || rows.length >= Number(data.total)) return rows
  }
}
async function loadGuns(id) {
  startForm.gunId = undefined
  guns.value = []
  try {
    const rows = await pages('/stations/' + id + '/guns', {available:true})
    if (selectedStation.value === id) {
      guns.value = rows.filter(g => g.available)
      startForm.gunId = guns.value[0]?.id
    }
  } catch (e) { ElMessage.error(e.response?.data?.message || e.message) }
}
async function openStart(id, gunId) {
  startVisible.value = true
  try {
    const [sites, cars] = await Promise.all([pages('/stations'), pages('/me/vehicles')])
    stations.value = sites
    vehicles.value = cars.filter(v => v.status === 'ACTIVE')
    startForm.vehicleId = vehicles.value[0]?.id
    selectedStation.value = id == null ? sites[0]?.id : sites.find(s => String(s.id) === String(id))?.id
    startForm.gunId = undefined
    guns.value = []
    if (id != null && !selectedStation.value) throw new Error('扫码场站不可用')
    if (selectedStation.value) await loadGuns(selectedStation.value)
    if (gunId != null) {
      startForm.gunId = guns.value.find(g => String(g.id) === String(gunId))?.id
      if (!startForm.gunId) ElMessage.warning('扫码充电枪当前不可用')
    }
  } catch (e) { ElMessage.error(e.response?.data?.message || e.message) }
}
const startForm = reactive({ gunId: undefined, vehicleId: undefined })

function formatTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '-'
}

async function load() {
  loading.value = true
  try {
    const params = { page: page.value, pageSize: pageSize.value }
    if (filters.status) params.status = filters.status
    if (filters.stationId) params.stationId = filters.stationId
    if (filters.range?.length === 2) {
      params.from = filters.range[0]
      params.to = filters.range[1]
    }
    const data = await listOrders(params)
    items.value = data.items
    total.value = data.total
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

function reset() {
  filters.status = ''
  filters.stationId = ''
  filters.range = null
  page.value = 1
  load()
}

function changePage(value) {
  page.value = value
  load()
}

function changeSize(value) {
  pageSize.value = value
  page.value = 1
  load()
}

async function start() {
  starting.value = true
  try {
    const order = await startOrder({ gunId: startForm.gunId, vehicleId: startForm.vehicleId })
    ElMessage.success('充电已开始')
    startVisible.value = false
    router.push(`/orders/${order.id}`)
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    starting.value = false
  }
}

onMounted(() => {
  load()
  if (actor.value?.memberUserId && route.query.station) openStart(route.query.station, route.query.gun)
})
</script>

<style scoped>
.billing-page { margin: 0 auto; }
.card-header { display: flex; align-items: center; justify-content: space-between; gap: 1rem; }
h2 { margin: 0 0 0.25rem; }
.subtitle { margin: 0; color: #667; font-size: 0.85rem; }
.filters { margin-bottom: 0.5rem; }
.pager { margin-top: 1rem; justify-content: flex-end; }
.dialog-hint { color: #667; font-size: 0.8rem; line-height: 1.6; }
</style>
