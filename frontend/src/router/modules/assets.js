export default [{
  path: '/stations/map',
  name: 'station-map',
  component: () => import('../../views/assets/StationMap.vue'),
  meta: { title: '电站地图', group: '本人服务', permission: 'assets:read', navOrder: 1 }
}]
