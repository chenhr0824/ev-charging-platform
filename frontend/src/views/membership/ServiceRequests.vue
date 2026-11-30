<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {actor} from '../../session'
import http from '../../api/http'
import {listOrders} from '../../api/billing'
import { useResource } from '../../composables/useResource'
import { payload } from '../../utils/api'
import { errorMessage } from '../../utils/apiError'
const labels={FAULT:'设备报障',REVIEW:'订单评价',CORPORATE:'对公结算申请',PRICE:'专属价格申请',PENDING:'待处理',PUBLISHED:'已评价',RESOLVED:'已处理',APPROVED:'已批准',REJECTED:'已驳回'}
const owner=computed(()=>!!actor.value?.memberUserId)
const fleet=computed(()=>!!actor.value?.fleetId)
const staff=computed(()=>actor.value?.permissions?.includes('monitoring:manage') ||
 (actor.value?.allOperators && actor.value?.permissions?.includes('membership:manage')))
const route = useRoute()
const kind=ref(owner.value?'FAULT':'CORPORATE'),orders=ref([]),rows=ref([]),orderId=ref(''),rating=ref(5),description=ref(''),replies=ref({}),message=ref(''),busy=ref(false),more=ref(false)
const faultSource = ref('GUN')
const stationId = ref('')
const gunId = ref('')
const orderPage = ref(0)
const moreOrders = ref(false)
const usesOrder = computed(() => kind.value === 'REVIEW' || (kind.value === 'FAULT' && faultSource.value === 'ORDER'))
const needsGun = computed(() => kind.value === 'FAULT' && faultSource.value === 'GUN')
const { data: stations, error: stationError, load: loadStations } = useResource(() => assetChoices('/stations'))
const { data: guns, error: gunError, loading: gunsLoading, load: loadGuns, reset: resetGuns } =
  useResource(async id => (await assetChoices('/stations/' + encodeURIComponent(id) + '/guns')).filter(gun => !gun.retiredAt))

async function assetChoices(path) {
  const options = []
  for (let page = 1; ; page++) {
    const result = payload(await http.get(path, { params: { page, pageSize: 100 } }))
    options.push(...result.items)
    if (!result.items.length || options.length >= Number(result.total)) return options
  }
}

async function expandOrders() {
  const status = kind.value === 'REVIEW' ? 'PAID' : undefined
  const page = orderPage.value + 1
  const result = await listOrders({ page, pageSize: 20, status })
  orders.value = [...orders.value, ...result.items]
  orderPage.value = page
  moreOrders.value = orders.value.length < Number(result.total)
}

async function setRequestType() {
  orderId.value = ''
  orders.value = []
  orderPage.value = 0
  moreOrders.value = false
  if (owner.value && usesOrder.value) await perform(expandOrders)
}

watch(stationId, id => {
  gunId.value = ''
  if (id) loadGuns(id)
  else resetGuns()
})

async function refresh(append=false){
 const before=append?rows.value.at(-1).id:0
 const {data}=await http.get('/service-requests',{params:{staff:staff.value,before}})
 rows.value=append?[...rows.value,...data.data]:data.data
 more.value=data.data.length===50
}
async function perform(job){
 busy.value=true
 try {await job()} catch(e){message.value=e.response?.data?.message || e.message} finally{busy.value=false}
}
async function submit(){
 await http.post('/service-requests', {
   kind: kind.value,
   description: description.value,
   orderId: owner.value && usesOrder.value ? orderId.value : null,
   gunId: owner.value && needsGun.value ? gunId.value : null,
   rating: kind.value === 'REVIEW' ? rating.value : null
 })
 description.value='';await refresh();message.value='已提交'
}
async function decide(row,status){
 await http.post('/service-requests/'+row.id+'/decision',{status,reply:replies.value[row.id]})
 await refresh();message.value='已保存处理结果'
}
onMounted(()=>perform(async()=>{
 await refresh()
 if (owner.value) {
   const choices = await loadStations()
   const requested = route.query.station
   if (choices?.some(station => station.id === requested)) stationId.value = requested
 }
}))
</script>
<template>
<h1>{{staff?'服务受理':'我的服务'}}</h1>
<form v-if="owner || fleet" class="panel" @submit.prevent="perform(submit)">
<label>类型 <select v-model="kind" class="control" :disabled="busy" @change="setRequestType"><option v-for="k in (owner?['FAULT','REVIEW']:['CORPORATE','PRICE'])" :key="k" :value="k">{{labels[k]}}</option></select></label>
<label v-if="owner && kind === 'FAULT'">报障方式
  <select v-model="faultSource" class="control" :disabled="busy" @change="setRequestType">
    <option value="GUN">按场站和充电枪报障</option>
    <option value="ORDER">关联本人订单</option>
  </select>
</label>
<template v-if="owner && needsGun">
  <label>场站
    <select v-model="stationId" class="control" required>
      <option disabled value="">选择场站</option>
      <option v-for="station in stations" :key="station.id" :value="station.id">{{ station.stationName }}</option>
    </select>
  </label>
  <label>充电枪
    <select v-model="gunId" class="control" required :disabled="!stationId || gunsLoading">
      <option disabled value="">{{ gunsLoading ? '读取中…' : '选择充电枪' }}</option>
      <option v-for="gun in guns" :key="gun.id" :value="gun.id">{{ gun.gunCode }}</option>
    </select>
  </label>
  <p v-if="stationError || gunError" class="form-error" role="alert">{{ errorMessage(stationError || gunError) }}</p>
  <p v-else-if="stationId && guns && !guns.length">该场站暂无可报障的充电枪。</p>
</template>
<template v-if="owner && usesOrder">
  <label>关联订单
    <select v-model="orderId" class="control" required>
      <option disabled value="">请选择订单</option>
      <option v-for="order in orders" :key="order.id" :value="order.id">{{ order.orderNo }} · 枪 {{ order.gunId }}</option>
    </select>
  </label>
  <button v-if="moreOrders" class="btn" type="button" :disabled="busy" @click="perform(expandOrders)">加载更早的订单</button>
  <p v-else-if="!busy && !orders.length">{{ kind === 'REVIEW' ? '暂时没有已支付的订单。' : '没有关联订单时可按场站和充电枪报障。' }}</p>
</template>
<label v-if="kind==='REVIEW'">评分 <select v-model="rating"><option v-for="n in 5" :key="n" :value="n">{{n}} 星</option></select></label>
<label>内容 <textarea v-model.trim="description" maxlength="500" required></textarea></label>
<button class="btn" :disabled="busy || (owner && (needsGun ? !gunId : !orderId))">提交</button></form>
<p role="status">{{message}}</p>
<button class="btn" :disabled="busy" @click="perform(()=>refresh())">刷新记录</button>
<p v-if="!rows.length">暂无记录</p>
<article v-for="r in rows" :key="r.id" class="panel">
<h3>{{labels[r.kind]}} #{{r.id}} · {{labels[r.status]}}</h3>
<p>
  <template v-if="r.fleetId">车队 #{{ r.fleetId }}</template>
  <template v-else>
    <span v-if="r.orderId">订单 #{{ r.orderId }} · </span>充电枪 {{ r.gunCode || r.gunId }}
  </template>
  <span v-if="r.rating"> · {{ r.rating }} 星</span>
</p>
<p>{{r.description}}</p><p v-if="r.reply">处理回复：{{r.reply}}</p>
<div v-if="staff && r.status==='PENDING'"><input v-model.trim="replies[r.id]" placeholder="填写处理结果或审批理由" maxlength="500">
<button v-for="action in (r.kind==='FAULT'?['RESOLVED']:['APPROVED','REJECTED'])" :key="action" :disabled="busy||!replies[r.id]" @click="perform(()=>decide(r,action))">{{labels[action]}}</button></div>
</article><button v-if="more" :disabled="busy" @click="perform(()=>refresh(true))">加载更多</button>
</template>
<style scoped>form{display:grid;gap:12px;max-width:640px}label{display:grid;gap:4px}article{margin-top:12px}textarea{min-height:70px}</style>
