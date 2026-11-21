<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import { signIn, signedInDestination } from '../../session.js'
import { errorMessage } from '../../utils/apiError.js'

const route = useRoute()
const router = useRouter()
const username = ref('demo_owner_01')
const password = ref('Demo123!')
const pending = ref(false)
const message = ref(route.query.expired === '1' ? '登录状态已失效，请重新登录。' : '')

const demoAccounts = [
  ['车主', 'demo_owner_01'], ['车队', 'demo_fleet_01'], ['运维', 'demo_staff_03'],
  ['管理员', 'demo_staff_04'], ['平台财务', 'demo_staff_01'], ['运营商财务', 'demo_staff_02']
]

function fill(account) {
  username.value = account
  password.value = 'Demo123!'
  message.value = ''
}

async function submit() {
  if (pending.value) return
  message.value = ''
  const name = username.value.trim()
  if (!name || !password.value) {
    message.value = '请输入用户名和密码。'
    return
  }
  pending.value = true
  try {
    await signIn(name, password.value)
    await router.replace(signedInDestination(router, route.query.redirect))
  } catch (error) {
    const code = error.response?.data?.code
    if (code === 'CSRF_INVALID') {
      message.value = '安全令牌已失效，请重新提交登录。'
    } else if (code === 'LOGIN_FAILED' || error.response?.status === 401) {
      message.value = '用户名或密码不正确，或账号已被锁定。'
    } else if (!error.response) {
      message.value = '无法连接登录服务，请确认后端已启动。'
    } else {
      message.value = errorMessage(error)
    }
    password.value = ''
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <div class="login">
    <div class="login-art">
      <div class="wordmark">
        <div class="mark"><AppIcon name="bolt" :size="22" /></div>
        <div>
          <div class="wm-name">充电桩运营服务平台</div>

        </div>
      </div>

      <div class="flow-diagram">
        <svg viewBox="0 0 460 150" width="100%" style="max-width:460px;display:block" fill="none" role="img"
          aria-label="电网经充电桩与充电枪向车辆电池供电的能量流示意">
          <line x1="20" y1="75" x2="440" y2="75" stroke="#1c6249" stroke-width="2" />
          <g stroke="#7cc7a2" stroke-width="2">
            <path d="M40 75V40M30 40h20M34 30h12M40 20v10" />
            <path d="M40 40l-12 14M40 40l12 14" />
          </g>
          <rect x="120" y="48" width="56" height="54" rx="7" fill="#123b2e" stroke="#7cc7a2" stroke-width="2" />
          <rect x="132" y="60" width="32" height="18" rx="3" fill="#1f8a5b" />
          <circle cx="148" cy="90" r="4" fill="#e0912f" />
          <path d="M176 75h40" stroke="#7cc7a2" stroke-width="2" />
          <path d="M216 66h16v18h-16z" fill="#123b2e" stroke="#7cc7a2" stroke-width="2" />
          <path d="M232 70h8v10h-8" stroke="#7cc7a2" stroke-width="2" />
          <path d="M240 75h40" stroke="#7cc7a2" stroke-width="2" />
          <rect x="280" y="52" width="120" height="46" rx="12" fill="#123b2e" stroke="#7cc7a2" stroke-width="2" />
          <rect x="292" y="64" width="70" height="22" rx="4" fill="#0e2c22" stroke="#1f8a5b" stroke-width="1.5" />
          <rect x="294" y="66" width="52" height="18" rx="2" fill="#1f8a5b" />
          <rect x="366" y="70" width="8" height="10" rx="2" fill="#7cc7a2" />
          <circle cx="300" cy="98" r="7" fill="#0e2c22" stroke="#7cc7a2" stroke-width="2" />
          <circle cx="380" cy="98" r="7" fill="#0e2c22" stroke="#7cc7a2" stroke-width="2" />
          <text x="40" y="125" font-family="Cascadia Mono,Consolas,monospace" font-size="11" fill="#7cc7a2"
            text-anchor="middle">电网</text>
          <text x="148" y="125" font-family="Cascadia Mono,Consolas,monospace" font-size="11" fill="#7cc7a2"
            text-anchor="middle">充电桩</text>
          <text x="224" y="125" font-family="Cascadia Mono,Consolas,monospace" font-size="11" fill="#7cc7a2"
            text-anchor="middle">枪</text>
          <text x="340" y="125" font-family="Cascadia Mono,Consolas,monospace" font-size="11" fill="#7cc7a2"
            text-anchor="middle">车辆电池</text>
          <text x="252" y="60" font-family="Cascadia Mono,Consolas,monospace" font-size="11" fill="#e0912f"
            text-anchor="middle">120 kW</text>
        </svg>
      </div>

      <div class="login-tag">新能源汽车充电服务</div>
      <p class="login-lede">查询电站、启动充电，查看订单、余额与发票。</p>
    </div>

    <div class="login-panel">
      <div class="login-card">
        <h1>账号登录</h1>

        <form class="login-form" aria-label="账号登录" :aria-busy="pending" @submit.prevent="submit">
          <div class="field">
            <label for="login-username">用户名</label>
            <input id="login-username" v-model="username" class="control" name="username" autocomplete="username"
              maxlength="50" required />
          </div>
          <div class="field">
            <label for="login-password">密码</label>
            <input id="login-password" v-model="password" class="control" name="password" type="password"
              autocomplete="current-password" maxlength="72" required />
          </div>
          <div v-if="message" class="login-err" role="alert">{{ message }}</div>
          <button class="btn btn-primary" type="submit" :disabled="pending">
            {{ pending ? '登录中…' : '登录' }}
          </button>
        </form>
        <RouterLink class="register-link" to="/register">注册车主账号 <AppIcon name="arrowRight" :size="14"/></RouterLink>
        <fieldset class="demo-roles">
          <legend>使用演示账号</legend>
          <div class="role-grid">
            <button v-for="[role, account] in demoAccounts" :key="account" type="button"
              :aria-pressed="username === account" @click="fill(account)">{{ role }}</button>
          </div>
          <p>演示密码 <code>Demo123!</code></p>
        </fieldset>
      </div>
    </div>
  </div>
</template>

<style scoped>
.login-card h1 { margin-bottom:24px }
.register-link { display:flex; align-items:center; justify-content:center; gap:6px; margin:14px 0 28px; font-weight:600; text-decoration:none }
.demo-roles { border:0; border-top:1px solid var(--rule-2); margin:0; padding:12px 0 0 }
.demo-roles legend { padding:0 10px 0 0; color:var(--muted); font-weight:600 }
.role-grid { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:8px }
.role-grid button { min-height:38px; border-radius:8px; border:1px solid var(--rule-2); color:var(--ink-2); background:white; font-weight:600 }
.role-grid button:hover,.role-grid button[aria-pressed=true] { background:var(--charge-100); color:var(--pine-800); border-color:var(--charge) }
.demo-roles p { margin-top:12px; color:var(--muted); font-size:12px }
.demo-roles code { font-family:var(--mono) }
</style>
