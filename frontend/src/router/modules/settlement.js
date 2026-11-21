const component = () => import('../../views/settlement/SettlementView.vue')
export default [
  { path: '/settlements', name: 'settlements', component, meta: { title: '月度结算', module: '结算对账', icon: 'wallet', navOrder: 21, group: '平台管理', permission: 'settlement:read', navMatch: ['settlement-detail'] } },
  { path: '/settlements/:settlementId', name: 'settlement-detail', component, meta: { title: '结算明细', permission: 'settlement:read' } },
  { path: '/me/invoices', name: 'my-invoices', component, meta: { title: '我的发票', module: '结算对账', icon: 'ticket', navOrder: 9, group: '本人服务', permission: 'invoice:self' } },
  { path: '/invoice-applications', name: 'invoice-applications', component, meta: { title: '发票受理', module: '结算对账', icon: 'ticket', navOrder: 22, group: '平台管理', permission: 'invoice:manage' } }
]
