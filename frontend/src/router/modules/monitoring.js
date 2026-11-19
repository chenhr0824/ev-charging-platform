// C 设备监控与故障工单模块路由，由 src/router/index.js 自动加载
// meta.group / navLabel / permission 供 D 的公共外壳生成导航与访问校验
export default [
  {
    path: '/monitoring',
    name: 'monitoring-dashboard',
    component: () => import('../../views/monitoring/MonitorDashboard.vue'),
    meta: {
      title: '设备监控看板',
      group: '平台管理',
      module: '设备监控',
      navLabel: '监控看板',
      icon: 'dashboard',
      navOrder: 10,
      permission: 'monitoring:read'
    }
  },
  {
    path: '/alarms',
    name: 'monitoring-alarms',
    component: () => import('../../views/monitoring/AlarmListView.vue'),
    meta: {
      title: '告警管理',
      group: '平台管理',
      module: '设备监控',
      navLabel: '告警管理',
      icon: 'alert',
      navOrder: 11,
      permission: 'monitoring:read'
    }
  },
  {
    path: '/work-orders',
    name: 'monitoring-work-orders',
    component: () => import('../../views/monitoring/WorkOrderListView.vue'),
    meta: {
      title: '维修工单',
      group: '平台管理',
      module: '设备监控',
      navLabel: '维修工单',
      icon: 'edit',
      navOrder: 12,
      permission: 'monitoring:read'
    }
  }
]