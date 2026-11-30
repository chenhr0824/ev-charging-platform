import LoginView from '../../views/membership/LoginView.vue'
import DashboardView from '../../views/membership/DashboardView.vue'
import ProfileView from '../../views/membership/ProfileView.vue'
import VehiclesView from '../../views/membership/VehiclesView.vue'
import WalletView from '../../views/membership/WalletView.vue'
import CouponsView from '../../views/membership/CouponsView.vue'
import FleetView from '../../views/membership/FleetView.vue'
import ActivitiesView from '../../views/membership/ActivitiesView.vue'
import RolesView from '../../views/membership/RolesView.vue'
import ForbiddenView from '../../views/membership/ForbiddenView.vue'

export default [
  { path:'/service-requests', name:'service-requests', component:()=>import('../../views/membership/ServiceRequests.vue'),
    meta:{title:'报障、评价与企业申请',group:'本人服务',permission:'orders:self',anyPermissions:['orders:self','fleet:manage','monitoring:manage','membership:manage']} },
  { path: '/register', name: 'register', component: () => import('../../views/membership/RegisterView.vue'), meta: { public: true, title: '车主注册' } },
  { path: '/admin/identity', name: 'identity-review', component: () => import('../../views/membership/IdentityReview.vue'), meta: { permission: 'membership:manage', group: '平台管理', title: '实名审核与会员等级', navLabel: '会员管理', navOrder: 3, icon: 'users' } },
  { path: '/login', name: 'login', component: LoginView, meta: { public: true, title: '登录' } },
  { path: '/', name: 'dashboard', component: DashboardView, meta: { permission: 'membership:self', title: '控制台', group: '本人服务', module: '会员运营', icon: 'dashboard', navOrder: 1 } },
  { path: '/me/profile', name: 'profile', component: ProfileView, meta: { permission: 'membership:self', title: '会员资料', group: '本人服务', module: '会员运营', icon: 'profile', navOrder: 2 } },
  { path: '/me/vehicles', name: 'vehicles', component: VehiclesView, meta: { permission: 'membership:self', title: '我的车辆', group: '本人服务', module: '会员运营', icon: 'vehicles', navOrder: 3 } },
  { path: '/me/wallet', name: 'wallet', component: WalletView, meta: { permission: 'membership:self', title: '我的钱包', group: '本人服务', module: '会员运营', icon: 'wallet', navOrder: 4 } },
  { path: '/me/coupons', name: 'coupons', component: CouponsView, meta: { permission: 'membership:self', title: '我的优惠券', group: '本人服务', module: '会员运营', icon: 'coupons', navOrder: 5 } },
  { path: '/fleets', name: 'fleet-lookup', component: FleetView, meta: { permission: 'fleet:manage', title: '车队管理', navLabel: '车队概览', group: '车队管理', module: '会员运营', icon: 'fleet', navOrder: 1, navMatch: ['fleet', 'fleet-lookup'] } },
  { path: '/fleets/:fleetId', name: 'fleet', component: FleetView, meta: { permission: 'fleet:manage', title: '车队管理', group: '车队管理', module: '会员运营', icon: 'fleet' } },
  { path: '/admin/coupon-activities', name: 'activities', component: ActivitiesView, meta: { permission: 'membership:manage', title: '优惠活动管理', navLabel: '优惠活动', group: '平台管理', module: '会员运营', icon: 'activities', navOrder: 1 } },
  { path: '/admin/roles', name: 'roles', component: RolesView, meta: { permission: 'security:manage', title: '授权管理', group: '平台管理', module: '会员运营', icon: 'roles', navOrder: 2 } },
  { path: '/forbidden', name: 'forbidden', component: ForbiddenView, meta: { title: '访问受限' } }
]
