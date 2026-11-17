<template>
  <!-- 临时导航：D 模块接入公共布局后可整体替换，不影响各模块路由 -->
  <nav class="topnav">
    <RouterLink to="/">联调</RouterLink>
    <RouterLink to="/monitoring">监控看板</RouterLink>
    <RouterLink to="/monitoring/alarms">告警管理</RouterLink>
    <RouterLink to="/monitoring/work-orders">维修工单</RouterLink>
  </nav>
  <main><RouterView /></main>
</template>

<script setup>
import { RouterLink, RouterView } from 'vue-router'
</script>

<style>
:root { color: #193641; background: #f4f8f7; font-family: "Microsoft YaHei", sans-serif; }
body { margin: 0; }
main { width: min(44rem, calc(100% - 3rem)); margin: 3vh auto 10vh; }
section { padding: 2rem; background: white; border: 1px solid #cbdad6; border-radius: 12px; }
h1 { margin-top: 0; }
p { line-height: 1.7; }

.topnav {
  display: flex; gap: 1.4rem; align-items: center;
  padding: .75rem 1.5rem;
  background: white; border-bottom: 1px solid #cbdad6;
}
.topnav a { color: #5a7a75; text-decoration: none; font-size: .95rem; }
.topnav a:hover { color: #193641; }
.topnav a.router-link-active { color: #1a8f6f; font-weight: 600; }
</style>
