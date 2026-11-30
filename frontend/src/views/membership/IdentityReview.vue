<script setup>
import { ref, onMounted } from 'vue'
import http from '../../api/http'
import {
  findMembersByPhone, findMembersByUsername, getIdentityReviewHistory, updateMemberLevel
} from '../../api/membership'
import { payload } from '../../utils/api'
import { errorMessage } from '../../utils/apiError'
import { dateTime } from '../../utils/format'
import { memberLevels } from '../../utils/labels'

const pending = ref([]), references = ref({}), message = ref('')
const history = ref([])
const searchType = ref('username')
const searchText = ref('')
const members = ref(null)
const levelMessage = ref('')
const busy = ref(false)

async function load() {
  try {
    const [pendingResponse, historyResponse] = await Promise.all([
      http.get('/membership/identity-reviews'),
      getIdentityReviewHistory()
    ])
    pending.value = pendingResponse.data.data
    history.value = historyResponse.data.data
  } catch (e) { message.value = e.response?.data?.message || e.message }
}
async function review(item, approved) {
  try {
    await http.post('/membership/identity-reviews/'+item.id, { approved, reference:references.value[item.id] })
    message.value='已记录审核结果'
    await load()
  } catch(e) { message.value = e.response?.data?.message || e.message }
}

function clearSearch() {
  members.value = null
  levelMessage.value = ''
}

function changeSearchType() {
  searchText.value = ''
  clearSearch()
}

async function searchMembers() {
  busy.value = true
  clearSearch()
  try {
    const findMembers = searchType.value === 'phone' ? findMembersByPhone : findMembersByUsername
    const items = payload(await findMembers(searchText.value))
    members.value = items.map(member => ({ ...member, selectedLevel: member.memberLevel }))
  } catch (error) {
    levelMessage.value = errorMessage(error)
  } finally {
    busy.value = false
  }
}

async function saveLevel(member) {
  busy.value = true
  levelMessage.value = ''
  try {
    await updateMemberLevel(member.id, member.selectedLevel)
    member.memberLevel = member.selectedLevel
    levelMessage.value = `已更新 ${member.username} 的会员等级`
  } catch (error) {
    levelMessage.value = errorMessage(error)
  } finally {
    busy.value = false
  }
}

onMounted(load)
</script>
<template><h1>实名审核</h1><p>核对线下凭证后填写核验记录编号。</p>
  <section v-for="item in pending" :key="item.id" class="panel">
    <b>{{ item.username }} · {{ item.legalName }}</b>
    <input v-model="references[item.id]" maxlength="100" placeholder="核验记录编号">
    <button class="btn" :disabled="!references[item.id]?.trim()" @click="review(item,true)">通过</button>
    <button class="btn" :disabled="!references[item.id]?.trim()" @click="review(item,false)">退回</button>
  </section><p v-if="!pending.length">暂无待核验申请。</p><p role="status">{{ message }}</p>
  <section v-if="history.length" class="panel" aria-labelledby="review-history">
    <h2 id="review-history" class="panel-title">最近审核记录</h2>
    <p class="muted">审核人不能审核本人的实名申请；每次结论独立留痕。</p>
    <div class="table-wrap">
      <table>
        <thead><tr><th>审核时间</th><th>会员账号</th><th>结果</th><th>审核人</th><th>核验记录编号</th></tr></thead>
        <tbody>
          <tr v-for="item in history" :key="item.id">
            <td>{{ dateTime(item.reviewedAt) }}</td>
            <td class="mono">{{ item.memberUsername }}</td>
            <td><span class="badge" :class="item.decision === 'APPROVED' ? 'b-ok' : 'b-danger'">{{ item.decision === 'APPROVED' ? '通过' : '退回' }}</span></td>
            <td class="mono">{{ item.reviewerUsername }}</td>
            <td class="mono">{{ item.reference }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
  <section class="panel" aria-labelledby="membership-levels">
    <h2 id="membership-levels" class="panel-title">会员等级</h2>
    <form class="field" @submit.prevent="searchMembers">
      <label for="member-level-search-type">查找方式</label>
      <select id="member-level-search-type" v-model="searchType" class="control" :disabled="busy" @change="changeSearchType">
        <option value="username">登录账号前缀</option>
        <option value="phone">完整手机号</option>
      </select>
      <label for="member-level-search">{{ searchType === 'phone' ? '完整手机号' : '登录账号前缀' }}</label>
      <input id="member-level-search" v-model.trim="searchText" class="control"
        :type="searchType === 'phone' ? 'tel' : 'text'" :maxlength="searchType === 'phone' ? 16 : 50"
        :disabled="busy" required @input="clearSearch">
      <button class="btn" :disabled="busy || !searchText">查找会员</button>
    </form>
    <p v-if="members && !members.length">没有匹配的会员</p>
    <div v-if="members?.length" class="table-wrap">
      <table>
        <thead><tr><th>会员账号</th><th>会员等级</th><th></th></tr></thead>
        <tbody>
          <tr v-for="member in members" :key="member.id">
            <td>{{ member.username }}</td>
            <td>
              <select v-model="member.selectedLevel" class="control" :aria-label="member.username + ' 的会员等级'" :disabled="busy">
                <option v-for="(level, value) in memberLevels" :key="value" :value="value">{{ level.label }}</option>
              </select>
            </td>
            <td><button class="btn" :disabled="busy || member.selectedLevel === member.memberLevel"
              @click="saveLevel(member)">保存等级</button></td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-if="levelMessage" role="status">{{ levelMessage }}</p>
  </section>
</template>
