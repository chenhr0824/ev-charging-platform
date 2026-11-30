<script setup>
import { computed, onMounted, ref } from 'vue'
import http from '../../api/http'
import { actor } from '../../session'
import { phoneError } from '../../utils/phone'
const emit = defineEmits(['updated'])
const props = defineProps({fleetId:String})
const directory = ref([]), message = ref(''), busy = ref(false)
const fleet = ref({fleetName:'',username:'',password:'',creditLimit:0,contactPhone:''})
const columns = ['username','password','limit','plateNo','model','batteryCapacityKwh','maxChargePowerKw','fastChargeSupported','phone']
const transfer = ref({id:'',limit:0})
const batch = ref(''), removeId = ref('')
const manager = computed(() => actor.value?.allOperators && actor.value?.permissions?.includes('membership:manage'))
async function refresh() { directory.value=(await http.get('/fleets')).data.data }
async function act(job) {
  busy.value=true
  try { await job(); await refresh(); emit('updated'); message.value='已保存' }
  catch(e) { message.value=e.response?.data?.message || e.message }
  finally {busy.value=false}
}
function add() {
  return act(async () => {
    const drivers = batch.value.trim().split(/\r?\n/).map((line, index) => {
      const values=line.split(',').map(v=>v.trim())
      if (![8, 9].includes(values.length) || !['是','否'].includes(values[7])) {
        throw new Error('每行填写八项，末尾可附手机号。快充填写是或否。')
      }
      const phone = values[8] || null
      if (phone) {
        const invalid = phoneError(phone)
        if (invalid) throw new Error(`第 ${index + 1} 行手机号：${invalid}`)
      }
      const driver=Object.fromEntries(columns.map((key,i)=>[key,values[i]]))
      driver.fastChargeSupported=values[7]==='是'
      driver.phone = phone
      return driver
    })
    await http.post('/fleets/'+props.fleetId+'/drivers',drivers)
    batch.value=''
  })
}
function createFleet() {
  return act(async () => {
    if (fleet.value.contactPhone) {
      const invalid = phoneError(fleet.value.contactPhone)
      if (invalid) throw new Error(`联系电话：${invalid}`)
    }
    await http.post('/fleets', { ...fleet.value, contactPhone: fleet.value.contactPhone || null })
    fleet.value = { fleetName: '', username: '', password: '', creditLimit: 0, contactPhone: '' }
  })
}
onMounted(()=>refresh().catch(e=>{message.value=e.response?.data?.message || e.message}))
</script>
<template>
<section class="panel"><h2>{{ fleetId ? '用车人管理' : '车队目录' }}</h2>
  <template v-if="!fleetId">
    <p v-for="item in directory" :key="item.id"><RouterLink :to="'/fleets/'+item.id">{{ item.fleetName }}</RouterLink></p>
    <form v-if="manager" @submit.prevent="createFleet">
      <h3>企业开户</h3>
      <input v-model="fleet.fleetName" required placeholder="企业名称"><input v-model="fleet.username" required placeholder="企业登录账号">
      <input v-model="fleet.password" required type="password" autocomplete="new-password" placeholder="初始密码">
      <label>联系电话<input v-model.trim="fleet.contactPhone" type="tel" maxlength="16" pattern="(?!\+?0+$)\+?[0-9]{7,15}" autocomplete="tel"></label>
      <label>月额度<input v-model="fleet.creditLimit" required type="number" min="0" step="0.01"></label>
      <button class="btn" :disabled="busy">建立车队</button>
    </form>
  </template>
  <template v-else>
    <form @submit.prevent="add"><label>批量开卡并绑定车辆，每行一人，英文逗号分隔
      <textarea class="control" v-model="batch" required placeholder="账号,初始密码,月额度,车牌,车型,容量(kWh),最大功率(kW),快充(是/否),手机号(选填)"></textarea></label>
      <button class="btn" :disabled="busy">开卡并绑定</button>
    </form>
    <form v-if="manager" @submit.prevent="act(async()=>{ await http.put('/fleets/'+fleetId+'/drivers/'+transfer.id,{limit:transfer.limit}); transfer.id='' })">
      <label>已有会员编号 <input v-model="transfer.id" required type="number" min="1"></label>
      <label>新月额度 <input v-model="transfer.limit" required type="number" min="0" step="0.01"></label>
      <button class="btn" :disabled="busy">调入此车队</button>
    </form>
    <form @submit.prevent="act(async()=>{ await http.delete('/fleets/'+fleetId+'/drivers/'+removeId); removeId='' })">
      <label>移出车队的会员编号 <input v-model="removeId" required type="number" min="1"></label><button class="btn" :disabled="busy">移出成员</button>
    </form>
  </template><p role="status">{{ message }}</p>
</section></template>
