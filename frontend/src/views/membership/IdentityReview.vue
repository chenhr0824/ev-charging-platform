<script setup>
import { ref, onMounted } from 'vue'
import http from '../../api/http'
const pending = ref([]), references = ref({}), message = ref('')
async function load() {
  try { pending.value = (await http.get('/membership/identity-reviews')).data.data }
  catch(e) { message.value = e.response?.data?.message || e.message }
}
async function review(item, approved) {
  try {
    await http.post('/membership/identity-reviews/'+item.id, { approved, reference:references.value[item.id] })
    message.value='已记录审核结果'
    await load()
  } catch(e) { message.value = e.response?.data?.message || e.message }
}
onMounted(load)
</script>
<template><h1>实名审核</h1><p>核对线下凭证后填写核验记录编号。</p>
  <section v-for="item in pending" :key="item.id" class="panel">
    <b>{{ item.username }} · {{ item.legalName }}</b>
    <input v-model="references[item.id]" maxlength="100" placeholder="核验记录编号">
    <button class="btn" @click="review(item,true)">通过</button>
    <button class="btn" @click="review(item,false)">退回</button>
  </section><p v-if="!pending.length">暂无待核验申请。</p><p role="status">{{ message }}</p>
</template>
