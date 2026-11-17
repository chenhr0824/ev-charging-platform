<script setup>
import { onMounted, ref } from 'vue'
import { ElButton, ElInput, ElOption, ElPagination, ElSelect, ElTable, ElTableColumn, ElTag } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/pagination/style/css'
import 'element-plus/es/components/table/style/css'
import 'element-plus/es/components/table-column/style/css'
import 'element-plus/es/components/tag/style/css'
import { assignWorkOrder, fetchWorkOrders, transitWorkOrder } from '../../api/monitoring.js'

const OPERATOR_ID = 42

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const filters = ref({ alarmId: '', status: '' })
const message = ref('')

const form = ref({ alarmId: '', assigneeAccountId: '42', workOrderNo: '' })

const STATUS_TAG = {
  ASSIGNED: 'warning', ACCEPTED: 'primary', ARRIVED: 'primary',
  REPAIRED: 'info', VERIFIED: 'info', CLOSED: 'success', CANCELLED: 'danger'
}
// 当前状态 → 下一步按钮
const NEXT = {
  ASSIGNED: [['ACCEPTED', '接单'], ['CANCELLED', '取消']],
  ACCEPTED: [['ARRIVED', '到场'], ['CANCELLED', '取消']],
  ARRIVED: [['REPAIRED', '修复完成'], ['CANCELLED', '取消']],
  REPAIRED: [['VERIFIED', '复核通过'], ['CANCELLED', '取消']],
  VERIFIED: [['CLOSED', '闭环']]
}

async function load() {
  loading.value = true
  try {
    const { data } = await fetchWorkOrders({
      alarmId: filters.value.alarmId || undefined,
      status: filters.value.status || undefined,
      page: page.value,
      pageSize: pageSize.value
    })
    rows.value = data.data.items
    total.value = data.data.total
    message.value = ''
  } catch (error) {
    message.value = error.response?.data?.message || '查询失败'
  } finally {
    loading.value = false
  }
}

async function doAssign() {
  try {
    await assignWorkOrder({
      alarmId: Number(form.value.alarmId),
      assigneeAccountId: Number(form.value.assigneeAccountId),
      operatorAccountId: OPERATOR_ID,
      workOrderNo: form.value.workOrderNo,
      note: ''
    })
    message.value = '派单成功'
    form.value = { alarmId: '', assigneeAccountId: '42', workOrderNo: '' }
    await load()
  } catch (error) {
    message.value = error.response?.data?.message || '派单失败'
  }
}

async function transit(id, status) {
  try {
    await transitWorkOrder(id, { status, operatorAccountId: OPERATOR_ID })
    message.value = '状态已更新'
    await load()
  } catch (error) {
    message.value = error.response?.data?.message || '状态更新失败'
  }
}

function genNo() {
  const d = new Date()
  const stamp = `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}`
  form.value.workOrderNo = `WO${stamp}${String(Math.floor(Math.random() * 1000)).padStart(3, '0')}`
}

function fmtTime(value) {
  if (!value) return '—'
  const s = String(value).replace('T', ' ')
  return s.length >= 16 ? s.slice(5, 16) : s
}

onMounted(load)
</script>

<template>
  <h1>维修工单</h1>

  <section class="toolbar">
    <ElInput v-model="filters.alarmId" placeholder="告警 ID" style="width: 130px" />
    <ElSelect v-model="filters.status" placeholder="状态" clearable style="width: 150px">
      <ElOption label="ASSIGNED" value="ASSIGNED" />
      <ElOption label="ACCEPTED" value="ACCEPTED" />
      <ElOption label="ARRIVED" value="ARRIVED" />
      <ElOption label="REPAIRED" value="REPAIRED" />
      <ElOption label="VERIFIED" value="VERIFIED" />
      <ElOption label="CLOSED" value="CLOSED" />
      <ElOption label="CANCELLED" value="CANCELLED" />
    </ElSelect>
    <ElButton type="primary" :loading="loading" @click="page = 1; load()">查询</ElButton>
  </section>

  <section class="toolbar">
    <span class="label">派单：</span>
    <ElInput v-model="form.alarmId" placeholder="告警 ID" style="width: 110px" />
    <ElInput v-model="form.assigneeAccountId" placeholder="受派人账号" style="width: 130px" />
    <ElInput v-model="form.workOrderNo" placeholder="工单号" style="width: 190px" />
    <ElButton @click="genNo">生成工单号</ElButton>
    <ElButton type="primary" @click="doAssign">派单</ElButton>
  </section>

  <p v-if="message" role="status" class="tip">{{ message }}</p>

  <ElTable :data="rows" v-loading="loading" size="small">
    <ElTableColumn prop="id" label="ID" width="70" />
    <ElTableColumn prop="workOrderNo" label="工单号" width="155" />
    <ElTableColumn prop="alarmId" label="告警" width="80" />
    <ElTableColumn prop="assigneeAccountId" label="受派人" width="90" />
    <ElTableColumn label="状态" width="120">
      <template #default="{ row }">
        <ElTag :type="STATUS_TAG[row.status] || 'info'" size="small">{{ row.status }}</ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn label="派单时间" width="110">
      <template #default="{ row }">{{ fmtTime(row.assignedAt) }}</template>
    </ElTableColumn>
    <ElTableColumn label="修复时间" width="110">
      <template #default="{ row }">{{ fmtTime(row.repairedAt) }}</template>
    </ElTableColumn>
    <ElTableColumn label="流转" width="230">
      <template #default="{ row }">
        <ElButton v-for="[status, label] in (NEXT[row.status] || [])" :key="status"
                  size="small" @click="transit(row.id, status)">{{ label }}</ElButton>
      </template>
    </ElTableColumn>
  </ElTable>

  <div class="pager">
    <ElPagination v-model:current-page="page" v-model:page-size="pageSize" :total="total"
                  layout="total, prev, pager, next" @current-change="load" />
  </div>
</template>

<style scoped>
.toolbar { display: flex; gap: .6rem; flex-wrap: wrap; align-items: center; margin-bottom: 1rem; }
.label { color: #5a7a75; }
.tip { color: #b4543a; }
.pager { margin-top: 1rem; display: flex; justify-content: flex-end; }
</style>