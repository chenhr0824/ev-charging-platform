<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import http from '../../api/http'
import { signIn } from '../../session'
import { requiredPhoneError } from '../../utils/phone'
const router = useRouter()
const username = ref(''), password = ref(''), phone = ref(''), message = ref(''), busy = ref(false)
const registered = ref(false)
async function submit() {
  const phoneInvalid = requiredPhoneError(phone.value)
  if (phoneInvalid) {
    message.value = phoneInvalid
    return
  }
  busy.value = true
  message.value = ''
  try {
    await http.post('/auth/register', { username: username.value, password: password.value, phone: phone.value })
    registered.value = true
    await signIn(username.value, password.value)
    await router.replace('/me/profile')
  } catch (e) {
    message.value = registered.value ? '账号已创建，请前往登录。' : e.response?.data?.message || e.message
  }
  finally { busy.value = false }
}
</script>
<template>
  <main class="panel" style="max-width:460px;margin:8vh auto">
    <h1>注册车主账号</h1>
    <form v-if="!registered" class="field" @submit.prevent="submit">
      <label>用户名<input class="control" v-model="username" pattern="[a-zA-Z0-9_]{4,40}" required autocomplete="username" placeholder="4–40 位字母、数字或下划线"></label>
      <label>手机号<input class="control" v-model.trim="phone" type="tel" maxlength="16" pattern="(?!\+?0+$)\+?[0-9]{7,15}" required autocomplete="tel"></label>
      <label>密码<input class="control" v-model="password" type="password" minlength="8" required autocomplete="new-password"></label>
      <button class="btn btn-primary" :disabled="busy">注册并登录</button>
    </form>
    <p v-if="message" role="status">{{ message }}</p>
    <RouterLink to="/login">前往登录</RouterLink>
  </main>
</template>
