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
          <el-button v-if="canStart" type="primary" @click="startVisible = true">扫码开充（演示）</el-button>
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
        <el-form-item label="充电枪 ID">
          <el-input-number v-model="startForm.gunId" :min="1" />
        </el-form-item>
        <el-form-item label="车辆 ID">
          <el-input-number v-model="startForm.vehicleId" :min="1" />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">
        后端会校验枪可用、车辆有效绑定和本月额度。开充产生的设备占用与余额扣款需 A/D 模块
        Facade 接入，当前演示使用只读校验和模拟钱包。
      </p>
      <template #footer>
        <el-button @click="startVisible = false">取消</el-button>
        <el-button type="primary" :loading="starting" @click="start">开始充电</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ElButton, ElCard, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber,
  ElMessage, ElOption, ElPagination, ElSelect, ElTable, ElTableColumn, ElTag
} from 'element-plus'
import BillingNav from '../../components/billing/BillingNav.vue'
import { listOrders, startOrder } from '../../api/billing'
import { actor } from '../../session.js'

const router = useRouter()
const canStart = computed(() => (actor.value?.permissions ?? []).includes('orders:self'))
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
const startForm = reactive({ gunId: 1, vehicleId: 1 })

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

onMounted(load)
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
