<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import http from '../../api/http'
import { signIn } from '../../session'
const router = useRouter()
const username = ref(''), password = ref(''), message = ref(''), busy = ref(false)
async function submit() {
  busy.value = true
  try {
    await http.post('/auth/register', {username:username.value, password:password.value})
    await signIn(username.value,password.value)
    await router.replace('/me/profile')
  } catch (e) { message.value = e.response?.data?.message || e.message }
  finally { busy.value = false }
}
</script>
<template>
  <main class="panel" style="max-width:460px;margin:8vh auto">
    <h1>注册车主账号</h1>
    <form class="field" @submit.prevent="submit">
      <label>用户名<input class="control" v-model="username" pattern="[a-zA-Z0-9_]{4,40}" required autocomplete="username" placeholder="4–40 位字母、数字或下划线"></label>
      <label>密码<input class="control" v-model="password" type="password" minlength="8" required autocomplete="new-password"></label>
      <button class="btn primary" :disabled="busy">注册并登录</button><p role="status">{{ message }}</p>
    </form><RouterLink to="/login">已有账号，返回登录</RouterLink>
  </main>
</template>
