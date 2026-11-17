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
import { acknowledgeAlarm, closeAlarm, fetchAlarmDetail, fetchAlarms, recoverAlarm } from '../../api/monitoring.js'

const OPERATOR_ID = 42 // 联调占位：D 模块登录接入后改为会话中的账号

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const filters = ref({ pileId: '', status: '', alarmLevel: '' })

const detail = ref(null)
const detailVisible = ref(false)
const message = ref('')

const LEVEL_TAG = { CRITICAL: 'danger', MAJOR: 'warning', WARNING: 'info', INFO: 'success' }
const STATUS_TAG = {
  OPEN: 'danger', ACKNOWLEDGED: 'warning', PROCESSING: 'primary', RECOVERED: 'info', CLOSED: 'success'
}

async function load() {
  loading.value = true
  try {
    const { data } = await fetchAlarms({
      pileId: filters.value.pileId || undefined,
      status: filters.value.status || undefined,
      alarmLevel: filters.value.alarmLevel || undefined,
      page: page.value,
      pageSize: pageSize.value
    })
    rows.value = data.data.items
    total.value = data.data.total
    message.value = ''
  } catch (error) {
    message.value = error.response?.data?.message || '查询失败，请检查后端是否启动'
  } finally {
    loading.value = false
  }
}

async function openDetail(row) {
  try {
    const { data } = await fetchAlarmDetail(row.id)
    detail.value = data.data
    detailVisible.value = true
  } catch (error) {
    message.value = error.response?.data?.message || '详情加载失败'
  }
}

async function act(id, action) {
  try {
    const payload = { operatorAccountId: OPERATOR_ID, note: '' }
    if (action === 'acknowledge') await acknowledgeAlarm(id, payload)
    if (action === 'recover') await recoverAlarm(id, payload)
    if (action === 'close') await closeAlarm(id, payload)
    message.value = '操作成功'
    await load()
  } catch (error) {
    message.value = error.response?.data?.message || '操作失败'
  }
}

function reset() {
  filters.value = { pileId: '', status: '', alarmLevel: '' }
  page.value = 1
  load()
}

function fmtTime(value) {
  if (!value) return '—'
  const s = String(value).replace('T', ' ')
  return s.length >= 16 ? s.slice(5, 16) : s
}

onMounted(load)
</script>

<template>
  <h1>告警管理</h1>

  <section class="toolbar">
    <ElInput v-model="filters.pileId" placeholder="桩 ID" style="width: 120px" />
    <ElSelect v-model="filters.status" placeholder="状态" clearable style="width: 150px">
      <ElOption label="OPEN 待响应" value="OPEN" />
      <ElOption label="ACKNOWLEDGED 已响应" value="ACKNOWLEDGED" />
      <ElOption label="PROCESSING 处理中" value="PROCESSING" />
      <ElOption label="RECOVERED 已恢复" value="RECOVERED" />
      <ElOption label="CLOSED 已关闭" value="CLOSED" />
    </ElSelect>
    <ElSelect v-model="filters.alarmLevel" placeholder="等级" clearable style="width: 130px">
      <ElOption label="CRITICAL" value="CRITICAL" />
      <ElOption label="MAJOR" value="MAJOR" />
      <ElOption label="WARNING" value="WARNING" />
      <ElOption label="INFO" value="INFO" />
    </ElSelect>
    <ElButton type="primary" :loading="loading" @click="page = 1; load()">查询</ElButton>
    <ElButton @click="reset">重置</ElButton>
  </section>

  <p v-if="message" role="status" class="tip">{{ message }}</p>

  <ElTable :data="rows" v-loading="loading" size="small" @row-click="openDetail">
    <ElTableColumn prop="id" label="ID" width="70" />
    <ElTableColumn prop="alarmCode" label="告警码" width="150" />
    <ElTableColumn label="等级" width="100">
      <template #default="{ row }">
        <ElTag :type="LEVEL_TAG[row.alarmLevel] || 'info'" size="small">{{ row.alarmLevel }}</ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn prop="pileId" label="桩" width="80" />
    <ElTableColumn prop="gunId" label="枪" width="80" />
    <ElTableColumn label="状态" width="130">
      <template #default="{ row }">
        <ElTag :type="STATUS_TAG[row.status] || 'info'" size="small">{{ row.status }}</ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn label="发生时间" width="115">
      <template #default="{ row }">{{ fmtTime(row.occurredAt) }}</template>
    </ElTableColumn>
    <ElTableColumn label="响应截止" width="115">
      <template #default="{ row }">{{ fmtTime(row.responseDeadline) }}</template>
    </ElTableColumn>
    <ElTableColumn prop="escalationLevel" label="升级" width="70" />
    <ElTableColumn label="操作" width="200">
      <template #default="{ row }">
        <ElButton v-if="row.status === 'OPEN'" size="small" @click.stop="act(row.id, 'acknowledge')">确认</ElButton>
        <ElButton v-if="['PROCESSING', 'ACKNOWLEDGED'].includes(row.status)" size="small" @click.stop="act(row.id, 'recover')">恢复</ElButton>
        <ElButton v-if="row.status === 'RECOVERED'" size="small" @click.stop="act(row.id, 'close')">关闭</ElButton>
      </template>
    </ElTableColumn>
  </ElTable>

  <div class="pager">
    <ElPagination v-model:current-page="page" v-model:page-size="pageSize" :total="total"
                  layout="total, prev, pager, next" @current-change="load" />
  </div>

  <section v-if="detailVisible && detail" class="detail">
    <h2>告警 #{{ detail.alarm.id }} 详情</h2>
    <p>
      <strong>{{ detail.alarm.alarmCode }}</strong> ｜ 状态 {{ detail.alarm.status }}
      ｜ 等级 {{ detail.alarm.alarmLevel }}
      ｜ 场站快照 {{ detail.alarm.stationIdSnapshot }}
    </p>
    <h3>事件时间线</h3>
    <ul>
      <li v-for="e in detail.events" :key="e.id">
        {{ e.eventAt }} — {{ e.eventType }}：{{ e.content || '—' }}
      </li>
    </ul>
    <h3>关联工单</h3>
    <ul>
      <li v-for="w in detail.workOrders" :key="w.id">
        {{ w.workOrderNo }} — {{ w.status }}（受派人 {{ w.assigneeAccountId }}）
      </li>
    </ul>
    <ElButton @click="detailVisible = false">收起</ElButton>
  </section>
</template>

<style scoped>
.toolbar { display: flex; gap: .6rem; flex-wrap: wrap; margin-bottom: 1rem; }
.tip { color: #b4543a; }
.pager { margin-top: 1rem; display: flex; justify-content: flex-end; }
.detail { margin-top: 2rem; padding: 1rem; background: white; border: 1px solid #cbdad6; border-radius: 8px; }
</style>