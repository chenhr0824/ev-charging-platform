<script setup>
import { computed, ref, watch } from 'vue'
import http from '../../api/http'

const props=defineProps({ mode:String, rows:Array, settlement:Object })
const emit=defineEmits(['refresh','error'])
const selected=ref(''), action=ref(''), busy=ref(false), values=ref({})
const row=computed(()=>props.rows.find(item=>String(item.id)===selected.value))
const actions=computed(()=>{
  const r=row.value
  if(props.mode==='settlement') return [
    ...(props.settlement?.status==='CONFIRMED'?['blue']:[]),
    ...(r?.kind==='BLUE'?['settlementRed']:[])]
  if(props.mode==='self') return ['apply',...(r?.status==='REJECTED'?['resubmit']:[]),...(r?.status==='ISSUED'?['download']:[])]
  if(r?.status==='APPLIED') return ['process','reject']
  if(r?.status==='PROCESSING') return ['issue','reject']
  return r?.status==='ISSUED' && r.kind==='BLUE'?['customerRed']:[]
})
const labels={blue:'登记结算蓝票',settlementRed:'红冲结算蓝票',apply:'申请订单发票',resubmit:'重新提交',download:'下载票据',process:'受理申请',reject:'驳回申请',issue:'开具发票',customerRed:'红冲车主蓝票'}
const fields={blue:['invoiceNo','title','taxNo','amount'],settlementRed:['invoiceNo','amount','reason'],apply:['applicationNo','orderId','title','taxNo','deliveryEmail','amount'],resubmit:['title','taxNo','deliveryEmail','amount'],issue:['invoiceNo','fileReference'],reject:['reason'],customerRed:['applicationNo','invoiceNo','amount','reason','fileReference']}
const names={invoiceNo:'发票号',title:'抬头',taxNo:'企业税号（个人可留空）',amount:'金额',reason:'原因',applicationNo:'申请号',orderId:'订单 ID',deliveryEmail:'收件邮箱',fileReference:'已存放的 PDF 文件名'}
watch(actions,options=>{if(!options.includes(action.value)) action.value=options[0]||''},{immediate:true})
watch(action,()=>{values.value={}})
async function submit(){
  if(busy.value || !action.value) return
  busy.value=true
  const id=selected.value
  try{
    const paths={apply:'/me/invoice-applications',resubmit:'/me/invoice-applications/'+id+'/resubmit',blue:'/settlements/'+props.settlement?.id+'/invoices',settlementRed:'/settlement-invoices/'+id+'/red-invoices',customerRed:'/customer-invoices/'+id+'/red-invoices'}
    if(action.value==='download'){
      const {data}=await http.get('/me/invoice-applications/'+id+'/file')
      window.location.assign(data.data.downloadUrl)
    }else{
      const body={...values.value}
      if(action.value==='blue') body.versionNo=props.settlement.versionNo
      await http.post(paths[action.value]||'/invoice-applications/'+id+'/'+action.value,body)
      values.value={}
      emit('refresh')
    }
  }catch(err){emit('error',err.response?.data?.message||err.message)}
  finally{busy.value=false}
}
</script>
<template><form @submit.prevent="submit">
<label v-if="rows.length">选择记录 <select v-model="selected"><option value="">请选择</option><option v-for="r in rows" :key="r.id" :value="String(r.id)">{{r.applicationNo || r.invoiceNo}} · {{r.status || r.derivedStatus}}</option></select></label>
<template v-if="actions.length"><label>操作 <select v-model="action"><option v-for="a in actions" :key="a" :value="a">{{labels[a]}}</option></select></label>
<label v-for="key in fields[action] || []" :key="key">{{names[key]}} <input v-model="values[key]" :required="key!=='taxNo'" :type="key==='amount'?'number':key==='deliveryEmail'?'email':'text'" :step="key==='amount'?'0.01':undefined" :min="key==='amount'?'0.01':undefined"></label>
<button :disabled="busy">{{labels[action]}}</button></template>
</form></template>
<style scoped>form{display:flex;align-items:center;flex-wrap:wrap;gap:.7rem;margin:1rem 0}label{display:grid;gap:.2rem}input,select,button{padding:.4rem}</style>
