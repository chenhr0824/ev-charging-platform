<script setup>
import { actor, homeForActor } from '../../session.js'
</script>
<template>
  <div class="panel"><h1>404 · 页面不存在</h1><p>请检查地址，或返回工作台。</p><RouterLink class="btn btn-primary" :to="homeForActor(actor)">返回工作台</RouterLink></div>
</template>
