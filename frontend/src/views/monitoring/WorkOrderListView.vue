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
  acceptWorkOrder, arriveWorkOrder, cancelWorkOrder, closeWorkOrder,
  createWorkOrder, fetchAssignees, fetchWorkOrders, fetchWorkOrderEvents, fetchAlarm, repairWorkOrder, verifyWorkOrder
} from '../../api/monitoring.js'
import { actor } from '../../session.js'
import { shortDateTime } from '../../utils/format.js'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const filters = ref({ alarmId: '', status: '' })
const message = ref('')
const messageType = ref('info')
const busy = ref(false)
const selectedOrder = ref(null)
const selectedAlarm = ref(null)
const events = ref([])
const cancelReason = ref('')

// 时间线直接取数据库事件，让页面能与 Service 的每一步操作对应起来。
async function showFlow(row) {
  try {
    const [history, alarm] = await Promise.all([
      fetchWorkOrderEvents(row.id, { page: 1, pageSize: 100 }), fetchAlarm(row.alarmId)
    ])
    selectedOrder.value = row
    selectedAlarm.value = alarm.data.data
    events.value = history.data.data.items
  } catch (error) { tip(error.response?.data?.message || '读取流程失败', 'error') }
}

const assignForm = ref({ alarmId: '', assigneeAccountId: '' })
const assignees = ref([])
const assigneesLoading = ref(false)
// 修复结果与更换部件由维修人员现场填写，不预填任何结论性内容
const repairForm = ref({ result: '', parts: '' })

const STATUS_TAG = {
  ASSIGNED: 'warning', ACCEPTED: 'primary', ARRIVED: 'primary',
  REPAIRED: 'info', VERIFIED: 'info', CLOSED: 'success', CANCELLED: 'danger'
}
// 与共享字典一致：筛选项与表格使用同一套中文名称
const STATUS_LABEL = {
  ASSIGNED: '待接单', ACCEPTED: '已接单', ARRIVED: '已到场',
  REPAIRED: '已修复', VERIFIED: '已复核', CLOSED: '已关闭', CANCELLED: '已取消'
}
// 当前状态 → 可执行的维修动作
const NEXT = {
  ASSIGNED: ['accept', 'cancel'],
  ACCEPTED: ['arrive', 'cancel'],
  ARRIVED: ['repair', 'cancel'],
  REPAIRED: ['verify', 'cancel'],
  VERIFIED: ['verify', 'close', 'cancel']
}
const ACTION_LABEL = { accept: '接单', arrive: '到场', repair: '修复完成', verify: '复核通过', close: '关闭', cancel: '取消' }

const permissions = computed(() => actor.value?.permissions ?? [])
const canManage = computed(() => permissions.value.includes('monitoring:manage'))
const isAdmin = computed(() => (actor.value?.roles ?? []).some((r) => r === 'ADMIN' || r === 'PLATFORM_ADMIN'))
const myAccountId = computed(() => String(actor.value?.accountId ?? ''))

/** 写操作按权限与受派人控制显示；只读账号仍可查看列表。 */
function canAct(row) {
  if (!canManage.value) return false
  return isAdmin.value || String(row.assigneeAccountId) === myAccountId.value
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
    total.value = Number(data.data.total)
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
  if (!assignForm.value.assigneeAccountId) {
    tip('请选择受派人', 'warning')
    return
  }
  try {
    await createWorkOrder(assignForm.value.alarmId.trim(), assignForm.value.assigneeAccountId.trim())
    tip('派单成功')
    assignForm.value.alarmId = ''
    assignForm.value.assigneeAccountId = ''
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

async function act(row, action) {
  if (busy.value) return
  if (action === 'cancel' && !cancelReason.value.trim()) {
    tip('请先填写取消原因', 'warning'); return
  }
  if (action === 'repair' && !repairForm.value.result.trim()) {
    tip('请填写修复结果后再提交', 'warning')
    return
  }
  busy.value = true
  try {
    if (action === 'accept') await acceptWorkOrder(row.id, '已接单')
    else if (action === 'arrive') await arriveWorkOrder(row.id, '已到达现场')
    else if (action === 'repair') {
      await repairWorkOrder(
        row.id,
        repairForm.value.result.trim(),
        repairForm.value.parts.trim() || null
      )
      repairForm.value = { result: '', parts: '' }
    } else if (action === 'verify') await verifyWorkOrder(row.id, '复核通过')
    else if (action === 'close') await closeWorkOrder(row.id, '观察合格，关闭')
    else if (action === 'cancel') await cancelWorkOrder(row.id, cancelReason.value.trim())
    tip(ACTION_LABEL[action] + '成功')
    await load()
  } catch (error) {
    tip(error.response?.data?.message || '操作失败', 'error')
  } finally { busy.value = false }
}

onMounted(() => {
  load()
  if (canManage.value) loadAssignees()
})
</script>

<template>
  <h1>维修工单</h1>
  <p class="hint">处理顺序：接单 → 到场 → 填写修复结果 → 复核 → 持续正常观察 → 关闭。
    观察期间再次故障时，修复后重新点击「复核通过」开始新一轮观察；观察时长以告警规则为准。</p>

  <section class="toolbar">
    <ElInput v-model="filters.alarmId" placeholder="告警 ID" style="width: 120px" />
    <ElSelect v-model="filters.status" placeholder="状态" clearable style="width: 140px">
      <ElOption v-for="(label, value) in STATUS_LABEL" :key="value" :label="label" :value="value" />
    </ElSelect>
    <ElButton type="primary" :loading="loading" @click="page = 1; load()">查询</ElButton>
  </section>

  <template v-if="canManage">
    <section class="toolbar">
      <span class="label">派单：</span>
      <ElInput v-model="assignForm.alarmId" placeholder="告警 ID" style="width: 110px" />
      <ElSelect v-model="assignForm.assigneeAccountId" placeholder="选择受派人" :loading="assigneesLoading"
        style="width: 210px">
        <ElOption v-for="item in assignees" :key="item.id" :value="String(item.id)"
          :label="`${item.username}（${item.roles}）`" />
      </ElSelect>
      <span v-if="!assigneesLoading && !assignees.length" class="hint">暂无可派单的运维账号</span>
      <ElButton type="primary" @click="doAssign">派单</ElButton>
    </section>

    <section class="toolbar"><ElInput v-model="cancelReason" placeholder="取消工单时必填原因" style="width: 360px" /></section>
    <section class="toolbar">
      <span class="label">修复填报：</span>
      <ElInput v-model="repairForm.result" placeholder="修复结果（必填）" style="width: 240px" />
      <ElInput v-model="repairForm.parts" placeholder="更换部件（选填）" style="width: 200px" />
      <span class="hint">在「已到场」的工单上点「修复完成」时提交</span>
    </section>
  </template>

  <p v-if="loading" class="loading-tip" role="status">查询中…</p>
  <p v-if="message" :class="['tip', messageType]" role="status">{{ message }}</p>

  <ElTable :data="rows" size="small">
    <ElTableColumn prop="id" label="ID" width="65" />
    <ElTableColumn prop="workOrderNo" label="工单号" width="165" />
    <ElTableColumn prop="alarmId" label="告警" width="70" />
    <ElTableColumn prop="assigneeAccountId" label="受派人" width="80" />
    <ElTableColumn label="状态" width="105">
      <template #default="{ row }">
        <ElTag :type="STATUS_TAG[row.status] || 'info'" size="small">
          {{ STATUS_LABEL[row.status] || row.status }}
        </ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn label="派单时间" width="105">
      <template #default="{ row }">{{ shortDateTime(row.assignedAt) }}</template>
    </ElTableColumn>
    <ElTableColumn label="操作" min-width="200">
      <template #default="{ row }">
        <ElButton size="small" @click="showFlow(row)">查看流程</ElButton>
        <template v-if="canAct(row)">
          <ElButton v-for="a in (NEXT[row.status] || [])" :key="a" size="small"
                    :type="a === 'cancel' ? 'danger' : 'primary'"
                    :disabled="busy" @click="act(row, a)">{{ ACTION_LABEL[a] }}</ElButton>
        </template>
        <span v-else class="readonly">—</span>
      </template>
    </ElTableColumn>
  </ElTable>

  <section v-if="selectedOrder" class="flow-panel">
    <h2>工单 {{ selectedOrder.workOrderNo }} 的完整处理记录</h2>
    <p>关联告警：{{ selectedAlarm?.alarmCode }}；观察 {{ selectedAlarm?.recoveryCheckMinutes }} 分钟；
      观察起点：{{ shortDateTime(selectedAlarm?.recoveryCheckStartedAt) || '尚未开始' }}。</p>
    <p class="hint">达到观察时长后仍需正常心跳和连续正常采集。若同时存在其他故障或充电订单，A 模块会据此保留故障/占用状态。</p>
    <ElTable :data="events" size="small">
      <ElTableColumn label="时间"><template #default="{ row }">{{ shortDateTime(row.eventAt) }}</template></ElTableColumn>
      <ElTableColumn label="从"><template #default="{ row }">{{ STATUS_LABEL[row.fromStatus] || '创建' }}</template></ElTableColumn>
      <ElTableColumn label="到"><template #default="{ row }">{{ STATUS_LABEL[row.toStatus] || row.eventType }}</template></ElTableColumn>
      <ElTableColumn prop="actorAccountId" label="操作账号" />
      <ElTableColumn prop="content" label="处理说明" />
    </ElTable>
  </section>
  <div class="pager">
    <ElPagination v-model:current-page="page" v-model:page-size="pageSize" :total="total"
                  layout="total, prev, pager, next" @current-change="load" />
  </div>
</template>

<style scoped>
.flow-panel { margin-top: 1.5rem; padding: 1rem; border: 1px solid #dbe5e1; border-radius: 8px; }
.toolbar { display: flex; gap: .6rem; flex-wrap: wrap; align-items: center; margin-bottom: 1rem; }
.label { color: #5a7a75; font-size: .9rem; }
.hint { color: #8aa39e; font-size: .82rem; }
.readonly { color: #b0c0bc; }
.tip { }
.tip.error { color: #b4543a; }
.tip.warning { color: #b8860b; }
.loading-tip { color: #5a7a75; }
.tip.info { color: #1a8f6f; }
.pager { margin-top: 1rem; display: flex; justify-content: flex-end; }
</style>
