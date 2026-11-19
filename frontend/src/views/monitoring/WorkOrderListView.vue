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
import {
  acceptWorkOrder, arriveWorkOrder, cancelWorkOrder, closeWorkOrder,
  createWorkOrder, fetchWorkOrders, repairWorkOrder, verifyWorkOrder
} from '../../api/monitoring.js'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const filters = ref({ alarmId: '', status: '' })
const message = ref('')
const messageType = ref('info')

const assignForm = ref({ alarmId: '', assigneeAccountId: '41' })
const repairResult = ref('已更换故障模块并复位')

const STATUS_TAG = {
  ASSIGNED: 'warning', ACCEPTED: 'primary', ARRIVED: 'primary',
  REPAIRED: 'info', VERIFIED: 'info', CLOSED: 'success', CANCELLED: 'danger'
}
// 当前状态 → 可执行的维修动作
const NEXT = {
  ASSIGNED: ['accept', 'cancel'],
  ACCEPTED: ['arrive', 'cancel'],
  ARRIVED: ['repair', 'cancel'],
  REPAIRED: ['verify', 'cancel'],
  VERIFIED: ['close']
}
const ACTION_LABEL = { accept: '接单', arrive: '到场', repair: '修复完成', verify: '复核通过', close: '关闭', cancel: '取消' }

function fmtTime(value) {
  if (!value) return '—'
  const s = String(value).replace('T', ' ')
  return s.length >= 16 ? s.slice(5, 16) : s
}

function tip(text, type = 'info') {
  message.value = text
  messageType.value = type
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
    tip(error.response?.data?.message || '查询失败', 'error')
  } finally {
    loading.value = false
  }
}

async function doAssign() {
  if (!assignForm.value.alarmId) {
    tip('请填写告警 ID', 'warning')
    return
  }
  try {
    await createWorkOrder(Number(assignForm.value.alarmId), Number(assignForm.value.assigneeAccountId))
    tip('派单成功')
    assignForm.value.alarmId = ''
    await load()
  } catch (error) {
    tip(error.response?.data?.message || '派单失败', 'error')
  }
}

async function act(row, action) {
  try {
    if (action === 'accept') await acceptWorkOrder(row.id, '已接单')
    else if (action === 'arrive') await arriveWorkOrder(row.id, '已到达现场')
    else if (action === 'repair') await repairWorkOrder(row.id, repairResult.value, null)
    else if (action === 'verify') await verifyWorkOrder(row.id, '复核通过')
    else if (action === 'close') await closeWorkOrder(row.id, '观察合格，关闭')
    else if (action === 'cancel') await cancelWorkOrder(row.id, '运维调整，取消工单')
    tip(ACTION_LABEL[action] + '成功')
    await load()
  } catch (error) {
    tip(error.response?.data?.message || '操作失败', 'error')
  }
}

onMounted(load)
</script>

<template>
  <h1>维修工单</h1>

  <section class="toolbar">
    <ElInput v-model="filters.alarmId" placeholder="告警 ID" style="width: 120px" />
    <ElSelect v-model="filters.status" placeholder="状态" clearable style="width: 140px">
      <ElOption label="ASSIGNED 待接单" value="ASSIGNED" />
      <ElOption label="ACCEPTED 已接单" value="ACCEPTED" />
      <ElOption label="ARRIVED 已到场" value="ARRIVED" />
      <ElOption label="REPAIRED 已修复" value="REPAIRED" />
      <ElOption label="VERIFIED 已复核" value="VERIFIED" />
      <ElOption label="CLOSED 已关闭" value="CLOSED" />
      <ElOption label="CANCELLED 已取消" value="CANCELLED" />
    </ElSelect>
    <ElButton type="primary" :loading="loading" @click="page = 1; load()">查询</ElButton>
  </section>

  <section class="toolbar">
    <span class="label">派单：</span>
    <ElInput v-model="assignForm.alarmId" placeholder="告警 ID" style="width: 110px" />
    <ElInput v-model="assignForm.assigneeAccountId" placeholder="受派人账号" style="width: 130px" />
    <ElButton type="primary" @click="doAssign">派单</ElButton>
    <span class="label">修复结果：</span>
    <ElInput v-model="repairResult" placeholder="修复结果" style="width: 240px" />
  </section>

  <p v-if="loading" class="loading-tip" role="status">查询中…</p>
  <p v-if="message" :class="['tip', messageType]" role="status">{{ message }}</p>

  <ElTable :data="rows" size="small">
    <ElTableColumn prop="id" label="ID" width="65" />
    <ElTableColumn prop="workOrderNo" label="工单号" width="165" />
    <ElTableColumn prop="alarmId" label="告警" width="70" />
    <ElTableColumn prop="assigneeAccountId" label="受派人" width="80" />
    <ElTableColumn label="状态" width="105">
      <template #default="{ row }">
        <ElTag :type="STATUS_TAG[row.status] || 'info'" size="small">{{ row.status }}</ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn label="派单时间" width="105">
      <template #default="{ row }">{{ fmtTime(row.assignedAt) }}</template>
    </ElTableColumn>
    <ElTableColumn label="操作" min-width="200">
      <template #default="{ row }">
        <ElButton v-for="a in (NEXT[row.status] || [])" :key="a" size="small"
                  :type="a === 'cancel' ? 'danger' : 'primary'"
                  @click="act(row, a)">{{ ACTION_LABEL[a] }}</ElButton>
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
.label { color: #5a7a75; font-size: .9rem; }
.tip { }
.tip.error { color: #b4543a; }
.tip.warning { color: #b8860b; }
.loading-tip { color: #5a7a75; }
.tip.info { color: #1a8f6f; }
.pager { margin-top: 1rem; display: flex; justify-content: flex-end; }
</style>