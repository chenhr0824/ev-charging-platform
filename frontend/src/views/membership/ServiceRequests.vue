<script setup>
import {computed,ref,onMounted} from 'vue'
import {actor} from '../../session'
import http from '../../api/http'
import {listOrders} from '../../api/billing'
const labels={FAULT:'设备报障',REVIEW:'订单评价',CORPORATE:'对公结算申请',PRICE:'专属价格申请',PENDING:'待处理',PUBLISHED:'已评价',RESOLVED:'已处理',APPROVED:'已批准',REJECTED:'已驳回'}
const owner=computed(()=>!!actor.value?.memberUserId)
const fleet=computed(()=>!!actor.value?.fleetId)
const staff=computed(()=>actor.value?.permissions?.includes('monitoring:manage') ||
 (actor.value?.allOperators && actor.value?.permissions?.includes('membership:manage')))
const kind=ref(owner.value?'FAULT':'CORPORATE'),orders=ref([]),rows=ref([]),orderId=ref(''),rating=ref(5),description=ref(''),replies=ref({}),message=ref(''),busy=ref(false),more=ref(false)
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
 await http.post('/service-requests',{kind:kind.value,description:description.value,orderId:owner.value?orderId.value:null,rating:kind.value==='REVIEW'?rating.value:null})
 description.value='';await refresh();message.value='已提交'
}
async function decide(row,status){
 await http.post('/service-requests/'+row.id+'/decision',{status,reply:replies.value[row.id]})
 await refresh();message.value='已保存处理结果'
}
onMounted(()=>perform(async()=>{
 if(owner.value){
  for(let page=1;;page++){
   const result=await listOrders({page,pageSize:100})
   orders.value.push(...result.items)
   if(!result.items.length || orders.value.length>=Number(result.total))break
  }
 }
 await refresh()
}))
</script>
<template>
<h1>{{staff?'服务受理':'我的服务'}}</h1>
<form v-if="owner || fleet" class="panel" @submit.prevent="perform(submit)">
<label>类型 <select v-model="kind" @change="orderId=''"><option v-for="k in (owner?['FAULT','REVIEW']:['CORPORATE','PRICE'])" :key="k" :value="k">{{labels[k]}}</option></select></label>
<label v-if="owner">关联订单 <select v-model="orderId" required><option disabled value="">请选择</option><option v-for="o in orders.filter(o=>kind!=='REVIEW'||o.status==='PAID')" :key="o.id" :value="o.id">{{o.orderNo}} · 枪 {{o.gunId}}</option></select></label>
<label v-if="kind==='REVIEW'">评分 <select v-model="rating"><option v-for="n in 5" :key="n" :value="n">{{n}} 星</option></select></label>
<label>内容 <textarea v-model.trim="description" maxlength="500" required></textarea></label>
<button class="btn" :disabled="busy">提交</button></form>
<p role="status">{{message}}</p>
<button class="btn" :disabled="busy" @click="perform(()=>refresh())">刷新记录</button>
<p v-if="!rows.length">暂无记录</p>
<article v-for="r in rows" :key="r.id" class="panel">
<h3>{{labels[r.kind]}} #{{r.id}} · {{labels[r.status]}}</h3>
<p>{{r.fleetId?'车队 '+r.fleetId:'订单 '+r.orderId+' · 枪 '+r.gunId}} {{r.rating?r.rating+' 星':''}}</p>
<p>{{r.description}}</p><p v-if="r.reply">处理回复：{{r.reply}}</p>
<div v-if="staff && r.status==='PENDING'"><input v-model.trim="replies[r.id]" placeholder="填写处理结果或审批理由" maxlength="500">
<button v-for="action in (r.kind==='FAULT'?['RESOLVED']:['APPROVED','REJECTED'])" :key="action" :disabled="busy||!replies[r.id]" @click="perform(()=>decide(r,action))">{{labels[action]}}</button></div>
</article><button v-if="more" :disabled="busy" @click="perform(()=>refresh(true))">加载更多</button>
</template>
<style scoped>form{display:grid;gap:12px;max-width:640px}label{display:grid;gap:4px}article{margin-top:12px}textarea{min-height:70px}</style>
