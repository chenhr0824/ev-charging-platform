// C 设备监控与故障工单模块路由，由 src/router/index.js 自动加载
export default [
  {
    path: '/monitoring',
    name: 'monitoring-dashboard',
    component: () => import('../../views/monitoring/MonitorDashboard.vue'),
    meta: { title: '设备监控看板' }
  },
  {
    path: '/monitoring/alarms',
    name: 'monitoring-alarms',
    component: () => import('../../views/monitoring/AlarmListView.vue'),
    meta: { title: '告警管理' }
  },
  {
    path: '/monitoring/work-orders',
    name: 'monitoring-work-orders',
    component: () => import('../../views/monitoring/WorkOrderListView.vue'),
    meta: { title: '维修工单' }
  }
]