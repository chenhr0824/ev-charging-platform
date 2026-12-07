<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElButton, ElInput, ElOption, ElPagination, ElSelect, ElTable, ElTableColumn, ElTag } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import 'element-plus/es/components/input/style/css'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/pagination/style/css'
import 'element-plus/es/components/table/style/css'
import 'element-plus/es/components/table-column/style/css'
import 'element-plus/es/components/tag/style/css'
import {
  acknowledgeAlarm, createWorkOrder, fetchAlarm, fetchAlarmEvents, fetchAlarms, fetchAssignees
} from '../../api/monitoring.js'
import { actor } from '../../session.js'
import { shortDateTime } from '../../utils/format.js'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const filters = ref({ pileId: '', status: '', alarmLevel: '' })
const message = ref('')
const messageType = ref('info')

const detail = ref(null)
const events = ref([])
const eventsTotal = ref(0)
const eventPage = ref(1)
const detailVisible = ref(false)
const assignee = ref('')
const assignees = ref([])
const assigneesLoading = ref(false)

// 与共享字典一致：筛选项、表格、详情使用同一套中文名称
const STATUS_LABEL = {
  OPEN: '待响应', ACKNOWLEDGED: '已响应', PROCESSING: '处理中',
  RECOVERED: '已恢复', CLOSED: '已关闭'
}
const LEVEL_LABEL = { CRITICAL: '严重', MAJOR: '重要', WARNING: '警告', INFO: '提示' }

const permissions = computed(() => actor.value?.permissions ?? [])
const canManage = computed(() => permissions.value.includes('monitoring:manage'))
const LEVEL_TAG = { CRITICAL: 'danger', MAJOR: 'warning', WARNING: 'info', INFO: 'success' }
const STATUS_TAG = {
  OPEN: 'danger', ACKNOWLEDGED: 'warning', PROCESSING: 'primary', RECOVERED: 'info', CLOSED: 'success'
}
function tip(text, type = 'info') {
  message.value = text
  messageType.value = type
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
    total.value = Number(data.data.total) || 0
    message.value = ''
  } catch (error) {
    tip(error.response?.data?.message || '查询失败', 'error')
  } finally {
    loading.value = false
  }
}

async function openDetail(row) {
  try {
    const [alarmRes, eventRes] = await Promise.all([
      fetchAlarm(row.id),
      fetchAlarmEvents(row.id, { page: eventPage.value, pageSize: 20 })
    ])
    detail.value = alarmRes.data.data
    events.value = eventRes.data.data.items
    eventsTotal.value = eventRes.data.data.total
    detailVisible.value = true
  } catch (error) {
    tip(error.response?.data?.message || '详情加载失败', 'error')
  }
}

async function doAcknowledge(row) {
  try {
    await acknowledgeAlarm(row.id, '运维确认响应')
    tip('已确认响应')
    await load()
  } catch (error) {
    tip(error.response?.data?.message || '确认失败', 'error')
  }
}

async function doAssign(row) {
  if (!assignee.value) {
    tip('请选择受派人', 'warning')
    return
  }
  try {
    await createWorkOrder(row.id, Number(assignee.value))
    tip('派单成功，告警进入 PROCESSING')
    await load()
  } catch (error) {
    tip(error.response?.data?.message || '派单失败', 'error')
  }
}

async function loadAssignees() {
  assigneesLoading.value = true
  try {
    const { data } = await fetchAssignees()
    assignees.value = data.data
  } catch (error) {
    assignees.value = []
    tip(error.response?.data?.message || '受派人列表加载失败', 'warning')
  } finally {
    assigneesLoading.value = false
  }
}

function reset() {
  filters.value = { pileId: '', status: '', alarmLevel: '' }
  page.value = 1
  load()
}

onMounted(() => {
  load()
  if (canManage.value) loadAssignees()
})
</script>

<template>
  <h1>告警管理</h1>

  <section class="toolbar">
    <ElInput v-model="filters.pileId" placeholder="桩 ID" style="width: 110px" />
    <ElSelect v-model="filters.status" placeholder="状态" clearable style="width: 150px">
      <ElOption label="待响应" value="OPEN" />
      <ElOption label="已响应" value="ACKNOWLEDGED" />
      <ElOption label="处理中" value="PROCESSING" />
      <ElOption label="已恢复" value="RECOVERED" />
      <ElOption label="已关闭" value="CLOSED" />
    </ElSelect>
    <ElSelect v-model="filters.alarmLevel" placeholder="等级" clearable style="width: 120px">
      <ElOption label="严重" value="CRITICAL" />
      <ElOption label="重要" value="MAJOR" />
      <ElOption label="警告" value="WARNING" />
      <ElOption label="提示" value="INFO" />
    </ElSelect>
    <ElButton type="primary" :loading="loading" @click="page = 1; load()">查询</ElButton>
    <ElButton @click="reset">重置</ElButton>
    <template v-if="canManage">
      <span class="label">受派人</span>
      <ElSelect v-model="assignee" placeholder="选择运维账号" :loading="assigneesLoading" style="width: 190px">
        <ElOption v-for="item in assignees" :key="item.id" :value="String(item.id)"
          :label="`${item.username}（${item.roles}）`" />
      </ElSelect>
      <span v-if="!assigneesLoading && !assignees.length" class="hint">暂无可派单的运维账号</span>
    </template>
  </section>

  <p v-if="loading" class="loading-tip" role="status">查询中…</p>
  <p v-if="message" :class="['tip', messageType]" role="status">{{ message }}</p>

  <ElTable :data="rows" size="small" @row-click="openDetail">
    <ElTableColumn prop="id" label="ID" width="65" />
    <ElTableColumn prop="alarmCode" label="告警码" width="150" />
    <ElTableColumn label="等级" width="100">
      <template #default="{ row }">
        <ElTag :type="LEVEL_TAG[row.alarmLevel] || 'info'" size="small">{{ LEVEL_LABEL[row.alarmLevel] || row.alarmLevel }}</ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn prop="pileId" label="桩" width="70" />
    <ElTableColumn prop="gunId" label="枪" width="70" />
    <ElTableColumn label="状态" width="130">
      <template #default="{ row }">
        <ElTag :type="STATUS_TAG[row.status] || 'info'" size="small">{{ STATUS_LABEL[row.status] || row.status }}</ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn label="发生时间" width="105">
      <template #default="{ row }">{{ shortDateTime(row.occurredAt) }}</template>
    </ElTableColumn>
    <ElTableColumn label="响应截止" width="105">
      <template #default="{ row }">{{ shortDateTime(row.responseDeadline) }}</template>
    </ElTableColumn>
    <ElTableColumn label="操作" min-width="170">
      <template #default="{ row }">
        <template v-if="canManage">
          <ElButton v-if="row.status === 'OPEN'" size="small" @click.stop="doAcknowledge(row)">确认</ElButton>
          <ElButton v-if="['OPEN', 'ACKNOWLEDGED'].includes(row.status)" size="small" type="primary"
                    @click.stop="doAssign(row)">派单</ElButton>
        </template>
        <span v-else class="readonly">—</span>
      </template>
    </ElTableColumn>
  </ElTable>

  <div class="pager">
    <ElPagination v-model:current-page="page" v-model:page-size="pageSize" :total="total"
                  layout="total, prev, pager, next" @current-change="load" />
  </div>

  <section v-if="detailVisible && detail" class="detail">
    <h2>告警 #{{ detail.id }} 详情</h2>
    <p>
      <strong>{{ detail.alarmCode }}</strong>
      ｜ 等级 {{ LEVEL_LABEL[detail.alarmLevel] || detail.alarmLevel }}
      ｜ 状态 {{ STATUS_LABEL[detail.status] || detail.status }}
      ｜ 场站 {{ detail.stationIdSnapshot }}
      ｜ 桩 {{ detail.pileId }}<span v-if="detail.gunId"> / 枪 {{ detail.gunId }}</span>
    </p>
    <p>
      发生 {{ shortDateTime(detail.occurredAt) }}
      ｜ 响应截止 {{ shortDateTime(detail.responseDeadline) }}
      ｜ 观察 {{ detail.recoveryCheckMinutes }} 分钟
      ｜ 升级 {{ detail.escalationLevel }} 次
    </p>
    <h3>事件时间线（{{ eventsTotal }} 条）</h3>
    <ul>
      <li v-for="e in events" :key="e.id">
        {{ shortDateTime(e.eventAt) }} — {{ e.eventType }}：{{ e.content || '—' }}
      </li>
    </ul>
    <ElButton @click="detailVisible = false">收起</ElButton>
  </section>
</template>

<style scoped>
.toolbar { display: flex; gap: .6rem; flex-wrap: wrap; align-items: center; margin-bottom: 1rem; }
.readonly { color: #b0c0bc; }
.label { color: #5a7a75; font-size: .9rem; }
.hint { color: #8aa39e; font-size: .82rem; }
.loading-tip { color: #5a7a75; }
.tip.info { color: #1a8f6f; }
.tip.error { color: #b4543a; }
.tip.warning { color: #b8860b; }
.pager { margin-top: 1rem; display: flex; justify-content: flex-end; }
.detail { margin-top: 2rem; padding: 1rem; background: white; border: 1px solid #cbdad6; border-radius: 8px; }
</style>
