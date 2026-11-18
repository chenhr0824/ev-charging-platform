import 'element-plus/dist/index.css'

export default [
  {
    path: '/orders',
    component: () => import('../../views/billing/OrderListView.vue'),
    meta: { title: '充电订单' }
  },
  {
    path: '/orders/:orderId',
    component: () => import('../../views/billing/OrderDetailView.vue'),
    meta: { title: '订单详情' }
  },
  {
    path: '/billing/rules',
    component: () => import('../../views/billing/RulesView.vue'),
    meta: { title: '计费规则' }
  }
]
