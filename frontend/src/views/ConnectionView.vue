<script setup>
import { computed, onMounted, ref } from 'vue'
import AppIcon from '../components/AppIcon.vue'
import http from '../api/http.js'
import { actor, homeForActor } from '../session.js'
import { roleLabel } from '../utils/labels.js'

const checking = ref(false)
const status = ref('pending')
const message = ref('正在检查连接…')
const roles = computed(() => (actor.value?.roles ?? []).map(roleLabel).join('、') || '未分配角色')

async function checkConnection() {
  checking.value = true
  status.value = 'pending'
  message.value = '正在检查连接…'
  try {
    const { data } = await http.get('/health')
    if (data.code === 'OK' && data.data?.database === 'UP') {
      status.value = 'ok'
      message.value = '后端已响应，数据库查询成功。'
    } else {
      status.value = 'warn'
      message.value = '收到的响应格式异常，请检查 /api 的代理目标。'
    }
  } catch (error) {
    status.value = 'error'
    message.value = error.response?.status === 503
      ? '后端已响应，数据库连接失败。请检查本机 MySQL 和连接配置。'
      : '接口请求失败。请检查后端是否已启动，以及 Vite 的代理配置。'
  } finally {
    checking.value = false
  }
}

onMounted(checkConnection)
</script>

<template>
  <div class="page-head">
    <div>
      <h1>开发联调</h1>
      <p class="page-sub">公共联调入口：经同源 /api 检查后端与数据库链路，不涉及业务数据。</p>
    </div>
    <div class="page-actions">
      <RouterLink v-if="!actor" class="btn" :to="{ name: 'login' }">前往登录</RouterLink>
      <RouterLink v-else class="btn btn-primary" :to="homeForActor(actor)">进入我的首页</RouterLink>
    </div>
  </div>
  <div class="grid">
    <div class="panel s7">
      <div class="panel-head">
        <span class="panel-title">链路检查</span>
        <span class="lamp" :style="{ color: status === 'ok' ? 'var(--ok)' : status === 'error' ? 'var(--danger)' : 'var(--warn)' }">
          <i />{{ status === 'ok' ? 'UP' : status === 'error' ? 'FAILED' : 'CHECKING' }}
        </span>
      </div>
      <p class="state" style="padding: 18px 0; place-items: start" role="status" aria-live="polite">
        <span class="row" style="gap: .5rem"><AppIcon name="power" :size="16" />{{ message }}</span>
      </p>
      <button class="btn btn-primary" type="button" :disabled="checking" @click="checkConnection">
        <AppIcon name="refresh" :size="16" />{{ checking ? '检查中…' : '检查连接' }}
      </button>
    </div>
    <div class="panel s5">
      <div class="panel-head"><span class="panel-title">当前会话</span></div>
      <dl class="kv">
        <dt>账号</dt>
        <dd class="mono">{{ actor ? `#${actor.accountId}` : '未登录' }}</dd>
        <dt>会员</dt>
        <dd class="mono">{{ actor?.memberUserId ? `#${actor.memberUserId}` : '—' }}</dd>
        <dt>角色</dt>
        <dd>{{ roles }}</dd>
        <dt>车队</dt>
        <dd class="mono">{{ actor?.fleetId ? `#${actor.fleetId}` : '—' }}</dd>
      </dl>
      <div class="notice" style="margin-top: 18px">
        <AppIcon name="info" :size="16" />
        <span>D 模块登录、会话与权限由服务端统一校验；本页仅用于开发期联调。</span>
      </div>
    </div>
  </div>
</template>
