export default [{
  path: '/stations/map',
  name: 'station-map',
  component: () => import('../../views/assets/StationMap.vue'),
  meta: { title: '电站地图', group: '本人服务', module: '资产运维', permission: 'assets:read', navOrder: 1 }
}, {
  path: '/assets',
  name: 'asset-admin',
  component: () => import('../../views/assets/AssetAdminView.vue'),
  meta: {
    title: '设施台账与验收',
    group: '平台管理',
    module: '资产运维',
    navLabel: '设施台账',
    icon: 'plug',
    navOrder: 4,
    permission: 'assets:write'
  }
}, {
  path: '/assets/change-requests',
  name: 'asset-change-reviews',
  component: () => import('../../views/assets/AssetChangeReviewView.vue'),
  meta: {
    title: '资产变更审核',
    group: '平台管理',
    module: '资产运维',
    navLabel: '资产变更审核',
    icon: 'shield',
    navOrder: 5,
    permission: 'assets:review'
  }
}]
