<script setup>
import { businessLabel } from '../../utils/labels'
import { ref, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import http from '../../api/http'

import InvoiceActions from './InvoiceActions.vue'
import { actor } from '../../session'
const can = permission => actor.value?.permissions.includes(permission)
const parties = computed(() => ['PLATFORM','OPERATOR'].filter(p => can('settlement:confirm-'+p.toLowerCase())))
const party = ref(''), decision = ref('APPROVE'), comment = ref('')
const finding = ref({lineId:'',differenceType:'PAYMENT',amountDelta:'0',energyDeltaKwh:null,finding:''})
const voidId = ref(''), voidReason = ref(''), frozen = ref(null)
async function showVersion(version){
  try { frozen.value=(await http.get('/settlements/'+id.value+'/versions/'+version)).data.data.snapshot }
  catch(e){error.value=e.response?.data?.message || e.message}
}
const differenceId = ref(''), resolution = ref(''), adjustment = ref('')
const route = useRoute()
const id = computed(() => route.params.settlementId)
const own = computed(() => route.path === '/me/invoices')
const bills = computed(() => route.path.startsWith('/settlements'))
const tabs = { lines:'订单明细', differences:'对账差异',adjustments:'调整提议', versions:'送审版本', confirmations:'双方确认', invoices:'结算票据' }
const fields = {
  settlements: {id:'结算单',operatorId:'运营商',stationId:'场站',period:'账期',status:'状态',payableAmount:'应结金额'},
  adjustments:{id:'调整编号',differenceId:'差异编号',amountDelta:'调整金额',reason:'说明',versionNo:'版本',status:'状态'},
  lines:{id:'明细编号',orderId:'订单',energyKwh:'电量 kWh',paidAmount:'收款',refundAmount:'退款',platformFee:'平台费'},
  differences:{id:'差异编号',lineId:'明细',finding:'差异说明',amountDelta:'差额',status:'状态'},
  versions:{versionNo:'版本',payableAmount:'送审金额',createdAt:'送审时间'},
  confirmations:{versionNo:'版本',party:'签署方',decision:'决定',decidedAt:'决定时间'},
  invoices:{invoiceNo:'发票号',title:'抬头',amount:'金额',kind:'类型',derivedStatus:'状态'},
  applications:{needsReversal:'待红冲',applicationNo:'申请号',orderId:'订单',title:'抬头',amount:'金额',status:'状态'}
}
const tab = ref('lines'), page = ref(1), rows = ref([]), total = ref(0), error = ref(''), header = ref(null), busy = ref(false)
const period = ref(''), station = ref(''), operator = ref('')
const columns = computed(() => fields[id.value ? tab.value : bills.value ? 'settlements' : 'applications'])
const endpoint = computed(() => id.value ? '/settlements/'+id.value+'/'+tab.value : bills.value ? '/settlements' : own.value ? '/me/invoice-applications' : '/invoice-applications')
let generation = 0
async function load() {
  const seq = ++generation
  error.value = ''; rows.value = []; total.value = 0; header.value = null
  const params = {page: page.value,pageSize:20}
  if (bills.value && !id.value && period.value) params.period = period.value
  try {
    const [list, detail] = await Promise.all([http.get(endpoint.value,{params}), id.value ? http.get('/settlements/'+id.value) : null])
    if (seq !== generation) return
    rows.value = list.data.data.items; total.value = list.data.data.total; header.value = detail?.data.data
  } catch(e) { if(seq === generation) error.value = e.response?.data?.message || e.message }
}
watch(() => route.fullPath, () => { tab.value='lines'; page.value=1; load() },{immediate:true})
async function action(path,body,method='post') {
  if(busy.value) return
  busy.value=true
  try {
    await http.request({url:path,method,data:body})
    await load()
  } catch(e) { error.value=e.response?.data?.message || e.message }
  finally {busy.value=false}
}
function changeTab(key){tab.value=key;page.value=1;frozen.value=null;differenceId.value='';voidId.value='';load()}
function paginate(n){page.value=n;load()}
</script>
<template>
<section>

<h1>{{ id ? '结算单 '+id : bills ? '月度结算' : own ? '我的发票' : '发票受理' }}</h1>
<form v-if="bills && !id" @submit.prevent="action('/settlements',{operatorId:operator,stationId:station,period})">
<label>账期 <input type="month" v-model="period" required></label>
<button type="button" @click="paginate(1)">查询</button>
<template v-if="can('settlement:prepare')"><label>运营商 ID <input required pattern="[1-9][0-9]*" v-model="operator"></label>
<label>场站 ID <input required pattern="[1-9][0-9]*" v-model="station"></label>
<button :disabled="busy">生成月结单</button></template>
</form>
<template v-if="id">
<p v-if="header">{{header.period}} · {{businessLabel(header.status)}} · 应结 ¥{{header.payableAmount}} · 版本 {{header.versionNo}}</p>
<button v-if="can('settlement:prepare') && header && ['DRAFT','REJECTED','RECONCILING'].includes(header.status)" :disabled="busy" @click="action('/settlements/'+id+'/reconcile',{})">重新对账</button>
<button v-if="can('settlement:prepare') && header?.status==='RECONCILING'" :disabled="busy" @click="action('/settlements/'+id+'/submit',{expectedVersionNo:header.versionNo})">冻结并送审</button>
<form v-if="header?.status==='PENDING_CONFIRMATION' && parties.length" @submit.prevent="action('/settlements/'+id+'/confirmations',{versionNo:header.versionNo,party,decision,comment})">
<label>签署方 <select v-model="party" required><option value="">请选择</option><option v-for="p in parties" :key="p" :value="p">{{p==='PLATFORM'?'平台':'运营商'}}</option></select></label>
<select aria-label="审核决定" v-model="decision"><option value="APPROVE">通过</option><option value="REJECT">驳回</option></select>
<label>审核意见 <input v-model="comment" maxlength="500" :required="decision==='REJECT'"></label><button :disabled="busy">提交确认</button></form>
<form v-if="tab==='differences' && header?.status==='RECONCILING' && can('settlement:prepare')" @submit.prevent="action('/settlement-differences/'+differenceId,{status:'RESOLVED',resolution},'patch')">
<label>差异编号 <select v-model="differenceId" required><option v-for="row in rows" :key="row.id" :value="row.id">{{row.id}} {{row.finding}}</option></select></label>
<label>处理说明 <input v-model="resolution" maxlength="500" required></label>
<label>拟调整金额 <input type="number" step="0.01" v-model="adjustment"></label>
<button type="button" :disabled="busy || !differenceId || !resolution || !Number(adjustment)" @click="action('/settlement-differences/'+differenceId+'/adjustments',{amountDelta:adjustment,reason:resolution})">登记调整</button>
<button :disabled="busy">解决差异</button></form>
<form v-if="tab==='lines' && header?.status==='RECONCILING' && can('settlement:prepare')" @submit.prevent="action('/settlements/'+id+'/differences',finding)">
<label>明细 <select v-model="finding.lineId" required><option v-for="r in rows" :key="r.id" :value="r.id">{{r.id}} · 订单 {{r.orderId}}</option></select></label>
<select aria-label="差异类型" v-model="finding.differenceType"><option value="PAYMENT">收退款</option><option value="PRICE">价格</option><option value="ENERGY">电量</option></select>
<label>金额差额 <input type="number" step=".01" v-model="finding.amountDelta" required></label><label v-if="finding.differenceType==='ENERGY'">电量差额 <input type="number" step=".001" v-model="finding.energyDeltaKwh" required></label>
<label>发现的问题 <input v-model="finding.finding" maxlength="500" required></label><button :disabled="busy">登记差异</button></form>
<form v-if="tab==='adjustments' && header?.status==='RECONCILING' && can('settlement:prepare')" @submit.prevent="action('/settlement-adjustments/'+voidId+'/void',{reason:voidReason})">
<label>待作废提议 <select required v-model="voidId"><option v-for="r in rows.filter(r=>r.status==='PROPOSED')" :key="r.id" :value="r.id">{{r.id}} · {{r.reason}}</option></select></label>
<label>作废原因 <input v-model="voidReason" required maxlength="500"></label><button :disabled="busy">作废提议</button></form>
<nav><button v-for="(label,key) in tabs" :key="key" :aria-pressed="tab===key" @click="changeTab(key)">{{label}}</button></nav>
</template>
<InvoiceActions v-if="!bills || (id && tab==='invoices' && can('invoice:manage'))" :key="route.path" :mode="bills?'settlement':own?'self':'manage'" :rows="rows" :settlement="header" @refresh="load" @error="error=$event" />
<p v-if="error" role="alert">{{error}} <button @click="load">重新加载</button></p>
<div class="scroll"><table><thead><tr><th v-for="(label,key) in columns" :key="key">{{label}}</th></tr></thead>
<tbody><tr v-for="row in rows" :key="row.id"><td v-for="(_,key) in columns" :key="key"><RouterLink v-if="key==='id' && bills && !id" :to="'/settlements/'+row.id">{{row.id}}</RouterLink><button v-else-if="id && tab==='versions' && key==='versionNo'" @click="showVersion(row.versionNo)">查看第 {{row.versionNo}} 版</button><template v-else-if="key==='needsReversal'">{{Number(row[key])?'是':'否'}}</template><template v-else>{{['status','derivedStatus','kind','party','decision'].includes(key) ? businessLabel(row[key]) : (row[key] ?? '—')}}</template></td></tr></tbody></table></div>
<details v-if="id && tab==='versions' && frozen" open><summary>送审快照</summary><pre>{{JSON.stringify(frozen,null,2)}}</pre></details>
<p v-if="!error && !rows.length">暂无记录</p>
<footer><button :disabled="page===1" @click="paginate(page-1)">上一页</button> 第 {{page}} 页，共 {{total}} 条 <button :disabled="page*20>=total" @click="paginate(page+1)">下一页</button></footer>
</section></template>
<style scoped>h1,nav,footer{margin:1rem 0}form,nav{display:flex;flex-wrap:wrap;gap:.6rem;align-items:center}input{max-width:9rem}button{padding:.35rem .65rem;cursor:pointer}.scroll{overflow:auto}table{width:100%;border-collapse:collapse}th,td{text-align:left;padding:.55rem;border-bottom:1px solid #d5e1dd;white-space:nowrap}button[aria-pressed=true]{background:#185b50;color:white}[role=alert]{color:#9a3026}</style>
