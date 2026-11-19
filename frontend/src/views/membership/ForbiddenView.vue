<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import StateBlock from '../../components/StateBlock.vue'
import AppIcon from '../../components/AppIcon.vue'
import { actor, homeForActor } from '../../session.js'
import { permissionLabel, roleLabel } from '../../utils/labels.js'

const router = useRouter()
const roles = computed(() => (actor.value?.roles ?? []).map(roleLabel).join('、') || '未分配角色')
const permissions = computed(() => (actor.value?.permissions ?? []).map(permissionLabel).join('、') || '无')

function goHome() {
  router.replace(homeForActor(actor.value))
}
</script>

<template>
  <div class="page-head">
    <div>
      <h1>访问受限</h1>
      <p class="page-sub">当前账号没有访问该页面的权限。入口隐藏不能替代后端鉴权，权限以服务端校验为准。</p>
    </div>
  </div>
  <div class="panel">
    <StateBlock kind="locked" title="403 · 权限不足" message="如需访问，请联系管理员调整角色或授权；本页仅说明当前会话的权限状态。" />
    <dl class="kv" style="max-width: 620px; margin: 0 auto 22px">
      <dt>当前角色</dt>
      <dd>{{ roles }}</dd>
      <dt>已获权限</dt>
      <dd>{{ permissions }}</dd>
    </dl>
    <div class="row" style="justify-content: center">
      <button class="btn btn-primary" type="button" @click="goHome"><AppIcon name="arrowLeft" :size="16" />前往我的首页</button>
    </div>
  </div>
</template>
