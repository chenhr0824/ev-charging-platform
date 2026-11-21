<script setup>
import { onMounted, ref } from 'vue'
import { getVerifications, reviewVerification } from '../../api/membership.js'
import { pageData } from '../../utils/api.js'
import { errorMessage } from '../../utils/apiError.js'
import PagerBar from '../../components/PagerBar.vue'
const page = ref(1), data = ref({ items: [], total: 0 }), error = ref(''), busy = ref(false)
async function load() { error.value = ''; try { data.value = pageData(await getVerifications({ page: page.value, pageSize: 20 })) } catch (e) { error.value = errorMessage(e) } }
async function review(item, decision) {
  if (busy.value || !window.confirm(`确认${decision === 'VERIFIED' ? '通过' : '驳回'}会员 #${item.userId} 的实名申请？`)) return
  busy.value = true; error.value = ''
  try { await reviewVerification(item.id, { decision }); await load() } catch (e) { error.value = errorMessage(e) } finally { busy.value = false }
}
onMounted(load)
</script>
<template>
  <div class="page-head"><div><h1>实名审核</h1><p class="page-sub">审核申请前请核对资料；通过后按新人券活动发放优惠券。</p></div></div>
  <div class="panel"><p v-if="error" class="form-error" role="alert">{{ error }}</p>
    <div class="table-wrap"><table><thead><tr><th>会员</th><th>姓名</th><th>证件</th><th>提交时间</th><th>操作</th></tr></thead>
      <tbody><tr v-for="item in data.items" :key="item.id"><td>#{{ item.userId }}</td><td>{{ item.nameMask }}</td><td>{{ item.documentMask }}</td><td>{{ item.submittedAt }}</td><td><button class="link-btn" :disabled="busy" @click="review(item, 'VERIFIED')">通过</button><button class="link-btn" :disabled="busy" @click="review(item, 'REJECTED')">驳回</button></td></tr>
      <tr v-if="!data.items.length"><td colspan="5">暂无待审核申请</td></tr></tbody></table></div>
    <PagerBar :total="data.total" :page="page" :page-size="20" @change="page = $event; load()" />
  </div>
</template>
