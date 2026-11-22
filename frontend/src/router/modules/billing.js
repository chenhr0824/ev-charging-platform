import 'element-plus/dist/index.css'

export default [
  {
    path: '/orders',
    name: 'orders',
    component: () => import('../../views/billing/OrderListView.vue'),
    meta: { title: '充电订单', group: '本人服务', permission: 'orders:self', anyPermissions: ['orders:self', 'billing:manage'] }
  },
  {
    path: '/orders/:orderId',
    name: 'order-detail',
    component: () => import('../../views/billing/OrderDetailView.vue'),
    meta: { title: '订单详情', permission: 'orders:self', anyPermissions: ['orders:self', 'billing:manage'] }
  },
  {
    path: '/billing/rules',
    name: 'billing-rules',
    component: () => import('../../views/billing/RulesView.vue'),
    meta: { title: '计费规则', group: '平台管理', permission: 'billing:manage' }
  },
  {
    path: '/billing/summary',
    name: 'billing-summary',
    component: () => import('../../views/billing/SummaryView.vue'),
    meta: { title: '账单汇总', group: '本人服务', permission: 'billing:manage', anyPermissions: ['orders:self', 'billing:manage'] }
  }
]
