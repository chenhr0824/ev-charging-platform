<template>
  <section class="billing-page">
    <BillingNav />
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <div>
            <h2>计费规则</h2>
            <p class="subtitle">峰谷平时段按北京时间划分，规则按场站与时段维护，区间不可重叠。</p>
          </div>
          <el-button type="primary" @click="openCreate">新增规则</el-button>
        </div>
      </template>

      <el-table :data="periods" border stripe class="periods">
        <el-table-column label="时段" width="100">
          <template #default="{ row }">
            <el-tag :type="periodType[row.timeType] || 'info'">{{ periodText[row.timeType] || row.timeType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="startTime" label="开始时间" />
        <el-table-column prop="endTime" label="结束时间" />
      </el-table>

      <el-form :inline="true" class="filters">
        <el-form-item label="场站">
          <el-input v-model="stationId" placeholder="场站 ID" style="width: 8rem" />
        </el-form-item>
        <el-form-item label="时段">
          <el-select v-model="timeType" clearable placeholder="全部" style="width: 8rem">
            <el-option label="峰" value="PEAK" />
            <el-option label="谷" value="VALLEY" />
            <el-option label="平" value="FLAT" />
          </el-select>
        </el-form-item>
        <el-form-item label="生效时点">
          <el-date-picker
            v-model="effectiveAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            placeholder="按当前时间"
            style="width: 15rem"
          />
        </el-form-item>
        <el-form-item>
          <el-button @click="load">查询</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="items" border stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="stationId" label="场站" width="80" />
        <el-table-column label="时段" width="80">
          <template #default="{ row }">{{ periodText[row.timeType] || row.timeType }}</template>
        </el-table-column>
        <el-table-column prop="versionNo" label="版本" width="70" />
        <el-table-column prop="electricityPrice" label="电价(元/kWh)" width="120" />
        <el-table-column prop="serviceFeePrice" label="服务费单价" width="120" />
        <el-table-column label="服务费方式" width="120">
          <template #default="{ row }">
            {{ row.serviceFeeMode === 'BY_DURATION' ? '按时长' : '按电量' }}
          </template>
        </el-table-column>
        <el-table-column prop="freeMinutes" label="免费分钟" width="100" />
        <el-table-column prop="minimumAmount" label="起步价" width="90" />
        <el-table-column label="生效时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.effectiveFrom) }}</template>
        </el-table-column>
        <el-table-column label="失效时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.effectiveTo) }}</template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, prev, pager, next"
        :total="total"
        :current-page="page"
        :page-size="pageSize"
        @current-change="changePage"
      />
    </el-card>

    <el-dialog v-model="createVisible" title="新增计费规则" width="30rem">
      <el-form label-width="8rem">
        <el-form-item label="场站 ID">
          <el-input-number v-model="form.stationId" :min="1" />
        </el-form-item>
        <el-form-item label="时段">
          <el-select v-model="form.timeType" style="width: 10rem">
            <el-option label="峰" value="PEAK" />
            <el-option label="谷" value="VALLEY" />
            <el-option label="平" value="FLAT" />
          </el-select>
        </el-form-item>
        <el-form-item label="电价(元/kWh)">
          <el-input-number v-model="form.electricityPrice" :min="0" :precision="4" :step="0.1" />
        </el-form-item>
        <el-form-item label="服务费单价">
          <el-input-number v-model="form.serviceFeePrice" :min="0" :precision="4" :step="0.1" />
        </el-form-item>
        <el-form-item label="服务费方式">
          <el-select v-model="form.serviceFeeMode" style="width: 10rem">
            <el-option label="按电量" value="BY_ENERGY" />
            <el-option label="按时长" value="BY_DURATION" />
          </el-select>
        </el-form-item>
        <el-form-item label="免费分钟">
          <el-input-number v-model="form.freeMinutes" :min="0" :max="100000" />
        </el-form-item>
        <el-form-item label="起步价">
          <el-input-number v-model="form.minimumAmount" :min="0" :precision="2" :step="1" />
        </el-form-item>
        <el-form-item label="生效时间">
          <el-date-picker
            v-model="form.effectiveFrom"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            style="width: 15rem"
          />
        </el-form-item>
        <el-form-item label="失效时间">
          <el-date-picker
            v-model="form.effectiveTo"
            type="datetime"
            clearable
            placeholder="长期有效"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            style="width: 15rem"
          />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">
        同一场站同一时段的有效区间不能重叠。起步价按整单最低消费计算，免费分钟只抵扣按时长计费的分段。
      </p>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import {
  ElButton, ElCard, ElDatePicker, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber,
  ElMessage, ElOption, ElPagination, ElSelect, ElTable, ElTableColumn, ElTag
} from 'element-plus'
import BillingNav from '../../components/billing/BillingNav.vue'
import { createRule, listRules, listTimePeriods } from '../../api/billing'

const periodText = { PEAK: '峰', VALLEY: '谷', FLAT: '平' }
const periodType = { PEAK: 'danger', VALLEY: 'success', FLAT: 'info' }

const periods = ref([])
const stationId = ref('1')
const timeType = ref('')
const effectiveAt = ref(null)
const items = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const createVisible = ref(false)
const submitting = ref(false)
const form = reactive({
  stationId: 1,
  timeType: 'FLAT',
  electricityPrice: 2.0,
  serviceFeePrice: 0.5,
  serviceFeeMode: 'BY_ENERGY',
  freeMinutes: 0,
  minimumAmount: 0,
  effectiveFrom: null,
  effectiveTo: null
})

function formatTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '长期有效'
}

async function loadPeriods() {
  try {
    periods.value = await listTimePeriods(stationId.value)
  } catch (error) {
    ElMessage.error(error.message)
  }
}

async function load() {
  if (!stationId.value) {
    ElMessage.warning('请填写场站 ID')
    return
  }
  loading.value = true
  try {
    const params = { stationId: stationId.value, page: page.value, pageSize: pageSize.value }
    if (timeType.value) params.timeType = timeType.value
    if (effectiveAt.value) params.effectiveAt = effectiveAt.value
    await loadPeriods()
    const data = await listRules(params)
    items.value = data.items
    total.value = data.total
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

function changePage(value) {
  page.value = value
  load()
}

function openCreate() {
  form.stationId = Number(stationId.value) || 1
  form.effectiveFrom = new Date().toISOString()
  form.effectiveTo = null
  createVisible.value = true
}

async function submit() {
  if (!form.effectiveFrom) {
    ElMessage.warning('请选择生效时间')
    return
  }
  submitting.value = true
  try {
    await createRule({
      stationId: form.stationId,
      timeType: form.timeType,
      electricityPrice: form.electricityPrice,
      serviceFeePrice: form.serviceFeePrice,
      serviceFeeMode: form.serviceFeeMode,
      freeMinutes: form.freeMinutes,
      minimumAmount: form.minimumAmount,
      effectiveFrom: form.effectiveFrom,
      effectiveTo: form.effectiveTo || null
    })
    ElMessage.success('规则已创建')
    createVisible.value = false
    stationId.value = String(form.stationId)
    page.value = 1
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.billing-page { margin: 0 auto; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 1rem; }
h2 { margin: 0 0 0.25rem; }
.subtitle { margin: 0; color: #667; font-size: 0.85rem; }
.periods { margin-bottom: 1.25rem; }
.filters { margin-bottom: 0.5rem; }
.pager { margin-top: 1rem; justify-content: flex-end; }
.dialog-hint { color: #667; font-size: 0.8rem; line-height: 1.6; }
</style>
