
import { actor } from '../../session.js'
import { publicAssetReader } from '../../components/assets/assetTools.js'
import '../../views/assets/assets.css'

const catalog = () => import('../../views/assets/AssetCatalogView.vue')
const operations = () => import('../../views/assets/AssetOperationsView.vue')
const changes = () => import('../../views/assets/AssetChangesView.vue')

function staffAccess(to) {
  const required = to.meta.permission
  if (
    publicAssetReader() ||
    !actor.value?.permissions?.includes(required)
  ) {
    return { name: 'forbidden' }
  }
}

function staffMeta(meta) {
  Object.defineProperty(meta, 'anyPermissions', {
    enumerable: true,
    get: () => publicAssetReader() ? [] : [meta.permission]
  })
  return meta
}

function facilityPage(name, title, icon, navOrder, component, props, access = 'read') {
  const review = access === 'review'
  const meta = {
    title,
    icon,
    navOrder,
    group: '场站与设施',
    module: '场站与充电设施',
    permission: review ? 'assets:review' : 'assets:read'
  }

  return {
    path: '/assets/' + name,
    name: 'assets-' + name,
    component,
    props,
    meta: access === 'read' ? meta : staffMeta(meta),
    ...(access === 'read' ? {} : { beforeEnter: staffAccess })
  }
}

export default [
  {
    path: '/stations/map',
    name: 'station-map',
    component: () => import('../../views/assets/StationMap.vue'),
    meta: {
      title: '电站地图',
      icon: 'bolt',
      group: '本人服务',
      module: '场站与充电设施',
      permission: 'assets:read',
      navOrder: 1
    }
  },
  {
    path: '/assets',
    name: 'asset-admin',
    component: () => import('../../views/assets/AssetAdminView.vue'),
    meta: staffMeta({
      title: '设施台账与验收',
      group: '平台管理',
      module: '资产运维',
      navLabel: '设施台账',
      icon: 'plug',
      navOrder: 4,
      permission: 'assets:write'
    }),
    beforeEnter: staffAccess
  },
  {
    path: '/assets/change-requests',
    name: 'asset-change-reviews',
    component: () => import('../../views/assets/AssetChangeReviewView.vue'),
    meta: staffMeta({
      title: '资产变更审核',
      group: '平台管理',
      module: '资产运维',
      navLabel: '资产变更审核',
      icon: 'shield',
      navOrder: 5,
      permission: 'assets:review'
    }),
    beforeEnter: staffAccess
  },
  facilityPage('operators', '运营商管理', 'users', 1, catalog, { kind: 'operator' }, 'staff'),
  facilityPage('stations', '场站管理', 'dashboard', 2, catalog, { kind: 'station' }),
  facilityPage('piles', '充电桩管理', 'bolt', 3, catalog, { kind: 'pile' }),
  facilityPage('guns', '充电枪管理', 'plug', 4, catalog, { kind: 'gun' }),
  facilityPage('status', '设备状态', 'power', 5, operations, { mode: 'status' }),
  facilityPage('history', '状态历史', 'calendar', 6, operations, { mode: 'history' }, 'staff'),
  facilityPage(
    'acceptances',
    '设备验收',
    'check',
    7,
    () => import('../../views/assets/AssetAcceptanceView.vue'),
    {},
    'staff'
  ),
  facilityPage('requests', '变更申请', 'edit', 8, changes, { reviewMode: false }, 'staff'),
  facilityPage('reviews', '变更审批', 'shield', 9, changes, { reviewMode: true }, 'review')
]
