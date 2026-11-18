<template>
  <nav class="billing-nav">
    <RouterLink to="/orders">充电订单</RouterLink>
    <RouterLink to="/billing/rules">计费规则</RouterLink>
    <RouterLink to="/billing/summary">账单汇总</RouterLink>
    <span class="hint">演示环境：余额支付与电量为模拟数据</span>
  </nav>
</template>

<style scoped>
.billing-nav {
  display: flex;
  align-items: center;
  gap: 1rem;
  margin-bottom: 1rem;
  padding: 0.75rem 1rem;
  background: #ffffff;
  border: 1px solid #cbdad6;
  border-radius: 10px;
}
.billing-nav a {
  color: #193641;
  text-decoration: none;
  font-weight: 600;
}
.billing-nav a.router-link-active {
  color: #0f766e;
}
.hint {
  margin-left: auto;
  color: #667;
  font-size: 0.8rem;
}
</style>
