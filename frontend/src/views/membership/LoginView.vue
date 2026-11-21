<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '../../components/AppIcon.vue'
import { signIn, signedInDestination } from '../../session.js'
import { errorMessage } from '../../utils/apiError.js'
import { registerMember } from '../../api/membership.js'

const route = useRoute()
const router = useRouter()
const username = ref('demo_owner_01')
const password = ref('Demo123!')
const pending = ref(false)
const message = ref(route.query.expired === '1' ? '登录状态已失效，请重新登录。' : '')
const registering = ref(false)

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
    if (registering.value) {
      await registerMember({ username: name, password: password.value })
      registering.value = false
      message.value = '注册成功，请登录后提交实名信息并绑定车辆。'
      return
    }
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
          <div class="wm-sub">充电与运营服务</div>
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

      <div class="login-tag">让每一次充电，<em>更从容</em>。</div>
      <p class="login-lede">连接车主、车队与运营人员，统一管理充电服务、设备运维和结算业务。</p>
      <div class="login-status">
        <span class="lamp"><i />便捷充电</span>
        <span class="lamp"><i />车队服务</span>
        <span class="lamp"><i />运营协同</span>
      </div>
      <div class="login-foot">充电桩运营服务平台 · 演示环境</div>
    </div>

    <div class="login-panel">
      <div class="login-card">
        <h1>{{ registering ? '注册车主账号' : '账号登录' }}</h1>
        <p class="sub">{{ registering ? '创建账号后可提交实名并绑定车辆。' : '使用平台账号登录，进入您的业务工作台。' }}</p>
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
          <div class="login-err" role="alert">{{ message }}</div>
          <button class="btn btn-primary" type="submit" :disabled="pending">
            {{ pending ? '提交中…' : registering ? '注册' : '登录' }}
          </button>
          <button class="link-btn" type="button" @click="registering = !registering; message = ''; password = ''">{{ registering ? '已有账号，返回登录' : '注册车主账号' }}</button>
        </form>
        <div class="login-demo">
          演示账号（统一密码 <b class="mono">Demo123!</b>）：
          <button class="link-btn" type="button" @click="fill('demo_owner_01')">demo_owner_01</button>（车主）·
          <button class="link-btn" type="button" @click="fill('demo_fleet_01')">demo_fleet_01</button>（车队）·
          <button class="link-btn" type="button" @click="fill('demo_staff_03')">demo_staff_03</button>（运营）·
          <button class="link-btn" type="button" @click="fill('demo_staff_01')">demo_staff_01</button>（平台财务）·
          <button class="link-btn" type="button" @click="fill('demo_staff_02')">demo_staff_02</button>（运营商财务）·
          <button class="link-btn" type="button" @click="fill('demo_staff_04')">demo_staff_04</button>（管理员）。<br />
          数据为虚构样例，充值为模拟入账。
        </div>
      </div>
    </div>
  </div>
</template>
