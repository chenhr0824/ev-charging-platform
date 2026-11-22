import 'element-plus/dist/index.css'

export default [
  {
    path: '/orders',
    name: 'orders',
    component: () => import('../../views/billing/OrderListView.vue'),
    meta: {
      title: '充电订单', group: '充电业务', module: '订单与计费', icon: 'plug', navOrder: 1
    }
  },
  {
    path: '/orders/:orderId',
    name: 'order-detail',
    component: () => import('../../views/billing/OrderDetailView.vue'),
    meta: { title: '订单详情', module: '订单与计费', nav: false }
  },
  {
    path: '/billing/rules',
    name: 'billing-rules',
    component: () => import('../../views/billing/RulesView.vue'),
    meta: {
      title: '计费规则', group: '充电业务', module: '订单与计费', icon: 'ticket',
      navOrder: 2, permission: 'billing:manage'
    }
  },
  {
    path: '/billing/summary',
    name: 'billing-summary',
    component: () => import('../../views/billing/SummaryView.vue'),
    meta: {
      title: '账单汇总', group: '充电业务', module: '订单与计费', icon: 'inbox', navOrder: 3
    }
  }
]
