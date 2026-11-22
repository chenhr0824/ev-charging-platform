<script setup>
import { ref, onMounted } from 'vue'
import http from '../../api/http'
import { findMembersByUsername, updateMemberLevel } from '../../api/membership'
import { payload } from '../../utils/api'
import { errorMessage } from '../../utils/apiError'
import { memberLevels } from '../../utils/labels'

const pending = ref([]), references = ref({}), message = ref('')
const prefix = ref('')
const members = ref(null)
const levelMessage = ref('')
const busy = ref(false)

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

async function searchMembers() {
  busy.value = true
  levelMessage.value = ''
  try {
    const items = payload(await findMembersByUsername(prefix.value))
    members.value = items.map(member => ({ ...member, selectedLevel: member.memberLevel }))
  } catch (error) {
    members.value = null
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
  <section class="panel" aria-labelledby="membership-levels">
    <h2 id="membership-levels" class="panel-title">会员等级</h2>
    <form class="field" @submit.prevent="searchMembers">
      <label for="member-level-prefix">按登录账号查找</label>
      <input id="member-level-prefix" v-model.trim="prefix" class="control" maxlength="50" required>
      <button class="btn" :disabled="busy || !prefix">查找会员</button>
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
