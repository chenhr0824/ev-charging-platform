export const bizTypeOptions = [
  { value: '', label: '全部流水' },
  { value: 'RECHARGE', label: '充值' },
  { value: 'PAYMENT', label: '支付' },
  { value: 'REFUND', label: '退款' },
  { value: 'ADJUST', label: '调账' }
]

const bizTypes = {
  RECHARGE: { label: '充值', tone: 'b-ok', sign: 1 },
  PAYMENT: { label: '支付', tone: 'b-info', sign: -1 },
  REFUND: { label: '退款', tone: 'b-warn', sign: 1 },
  ADJUST: { label: '调账', tone: 'b-perilla', sign: 1 }
}

export function bizTypeMeta(value) {
  return bizTypes[value] ?? { label: value || '未知', tone: 'b-neutral', sign: 1 }
}

export const couponStatuses = {
  UNUSED: { label: '可使用', tone: 'b-ok', ticket: '' },
  USED: { label: '已使用', tone: 'b-info', ticket: 'used' },
  EXPIRED: { label: '已过期', tone: 'b-warn', ticket: 'expired' },
  REVOKED: { label: '已撤销', tone: 'b-danger', ticket: 'revoked' }
}

export const couponReasons = {
  NOT_UNUSED: '券已非可用状态',
  OUT_OF_VALIDITY: '超出有效期',
  STATION_MISMATCH: '场站不适用',
  LEVEL_MISMATCH: '会员等级不符',
  THRESHOLD_NOT_MET: '未达使用门槛'
}

export const couponStatusOptions = [
  { value: '', label: '全部券' },
  { value: 'UNUSED', label: '可使用' },
  { value: 'USED', label: '已使用' },
  { value: 'EXPIRED', label: '已过期' },
  { value: 'REVOKED', label: '已撤销' }
]

export const activityStatuses = {
  DRAFT: { label: '草稿', tone: 'b-neutral' },
  ACTIVE: { label: '进行中', tone: 'b-ok' },
  PAUSED: { label: '已暂停', tone: 'b-warn' },
  ENDED: { label: '已结束', tone: 'b-danger' }
}

export const activityStatusOptions = [
  { value: '', label: '全部活动' },
  { value: 'DRAFT', label: '草稿' },
  { value: 'ACTIVE', label: '进行中' },
  { value: 'PAUSED', label: '已暂停' },
  { value: 'ENDED', label: '已结束' }
]

export const memberLevels = {
  NORMAL: { label: '普通会员', tone: 'b-neutral' },
  SILVER: { label: '银卡会员', tone: 'b-neutral' },
  GOLD: { label: '金卡会员', tone: 'b-warn' },
  PLATINUM: { label: '铂金会员', tone: 'b-perilla' }
}

export const realNameStatuses = {
  UNVERIFIED: { label: '未实名', tone: 'b-warn' },
  PENDING: { label: '审核中', tone: 'b-info' },
  VERIFIED: { label: '已实名', tone: 'b-ok' },
  REJECTED: { label: '未通过', tone: 'b-danger' }
}

export const commonStatuses = {
  ACTIVE: { label: '正常', tone: 'b-ok' },
  INACTIVE: { label: '停用', tone: 'b-neutral' },
  DISABLED: { label: '已停用', tone: 'b-neutral' },
  FROZEN: { label: '冻结', tone: 'b-warn' },
  LOCKED: { label: '锁定', tone: 'b-danger' },
  CLOSED: { label: '已关闭', tone: 'b-neutral' },
  ENDED: { label: '已解绑', tone: 'b-neutral' }
}

export const roleMeta = {
  OWNER: { label: '车主', tone: 'b-ok' },
  FLEET: { label: '车队管理员', tone: 'b-info' },
  OPS: { label: '运营人员', tone: 'b-neutral' },
  FINANCE_PLATFORM: { label: '平台财务', tone: 'b-warn' },
  FINANCE_OPERATOR: { label: '运营商财务', tone: 'b-warn' },
  ADMIN: { label: '系统管理员', tone: 'b-perilla' }
}

export const permissionLabels = {
  'membership:self': '本人会员服务',
  'vehicles:self': '本人车辆',
  'orders:self': '本人订单',
  'invoice:self': '本人发票',
  'fleet:manage': '车队管理',
  'membership:manage': '会员与优惠运营',
  'billing:manage': '计费管理',
  'assets:read': '资产只读',
  'security:manage': '授权管理',
  'station:manage': '站点管理',
  'pricing:manage': '定价管理',
  'settlement:manage': '结算管理',
  'refund:manage': '退款管理',
  'report:read': '报表只读',
  'audit:read': '审计只读',
  'account:manage': '账号管理',
  'config:manage': '配置管理'
}

export function permissionLabel(code) {
  return permissionLabels[code] ?? code
}

export function labelOf(dictionary, value, fallback) {
  return dictionary[value]?.label ?? (value || fallback || '未知')
}

export function toneOf(dictionary, value, fallback) {
  return dictionary[value]?.tone ?? (fallback || 'b-neutral')
}

export function roleLabel(code) {
  return roleMeta[code]?.label ?? code
}

export function roleTone(code) {
  return roleMeta[code]?.tone ?? 'b-neutral'
}

export const demoGrants = {
  OWNER: ['assets:read', 'membership:self', 'orders:self', 'invoice:self'],
  FLEET: ['assets:read', 'fleet:manage'],
  OPS: ['assets:read', 'assets:write', 'monitoring:read', 'monitoring:manage'],
  FINANCE_PLATFORM: [
    'assets:read', 'billing:manage', 'settlement:read',
    'settlement:prepare', 'settlement:confirm-platform', 'invoice:manage'
  ],
  FINANCE_OPERATOR: ['assets:read', 'settlement:read', 'settlement:confirm-operator'],
  ADMIN: [
    'assets:read', 'assets:review', 'billing:manage', 'monitoring:read', 'monitoring:manage',
    'fleet:manage', 'membership:manage', 'settlement:read', 'settlement:prepare',
    'invoice:manage', 'security:manage'
  ]
}

export const demoAccounts = [
  { accountId: '1', label: 'demo_owner_01', kind: '车主账号', type: 'OWNER', role: 'OWNER', memberUserId: '1', status: 'ACTIVE' },
  { accountId: '21', label: 'demo_fleet_01', kind: '车队账号', type: 'FLEET', role: 'FLEET', status: 'ACTIVE' },
  { accountId: '41', label: 'demo_staff_01', kind: '平台财务', type: 'STAFF', role: 'FINANCE_PLATFORM', status: 'ACTIVE' },
  { accountId: '42', label: 'demo_staff_02', kind: '运营商财务', type: 'STAFF', role: 'FINANCE_OPERATOR', status: 'ACTIVE' },
  { accountId: '43', label: 'demo_staff_03', kind: '运营人员', type: 'STAFF', role: 'OPS', status: 'ACTIVE' },
  { accountId: '44', label: 'demo_staff_04', kind: '系统管理员', type: 'STAFF', role: 'ADMIN', status: 'ACTIVE' }
]
