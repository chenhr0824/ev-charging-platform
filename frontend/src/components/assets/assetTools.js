import { actor } from '../../session.js'
import { dateTime } from '../../utils/format.js'
import { fieldError } from '../../utils/apiError.js'

export const canAsset = (permission) => actor.value?.permissions?.includes(permission) ?? false
export const publicAssetReader = () => actor.value?.roles?.some((role) => role === 'OWNER' || role === 'FLEET') ?? false
export const assetTime = (value) => dateTime(value)
export const assetError = (error) => fieldError(error)

export const assetLabels = {
  device: {
    IDLE: ['空闲', 'ok'], OCCUPIED: ['使用中', 'info'], FAULT: ['故障', 'danger'], OFFLINE: ['离线', 'neutral']
  },
  station: {
    PREPARING: ['筹备中', 'info'], OPERATING: ['运营中', 'ok'], SUSPENDED: ['暂停运营', 'warn'], RETIRED: ['已退役', 'neutral']
  },
  enabled: { true: ['已启用', 'ok'], false: ['已停用', 'warn'], RETIRED: ['已退役', 'neutral'] },
  request: { PENDING: ['待审核', 'warn'], APPLIED: ['已通过', 'ok'], REJECTED: ['已拒绝', 'danger'] },
  type: {
    MODIFY: ['修改档案', 'info'], RETROFIT: ['改造', 'info'], MIGRATE: ['迁移', 'perilla'],
    RETIRE: ['退役', 'danger'], DISABLE: ['停用', 'warn'], ENABLE: ['启用', 'ok']
  },
  target: { STATION: ['场站', 'neutral'], PILE: ['充电桩', 'neutral'], GUN: ['充电枪', 'neutral'] },
  result: { PASS: ['通过', 'ok'], FAIL: ['未通过', 'danger'] },
  source: { ASSETS: ['场站与设施', 'neutral'], BILLING: ['订单计费', 'info'], MONITORING: ['设备监控', 'warn'] }
}

const reasons = {
  OFFLINE_RULE_UNAVAILABLE: '离线规则配置不可用',
  OPERATOR_DISABLED: '运营商已停用',
  STATION_NOT_OPERATING: '场站未运营',
  DEVICE_DISABLED: '设备已停用',
  DEVICE_RETIRED: '设备已退役',
  ACCEPTANCE_REQUIRED: '需要有效验收',
  DEVICE_FAULT: '设备有阻断故障',
  DEVICE_OFFLINE: '设备离线',
  GUN_OCCUPIED: '充电枪已占用'
}

export const assetReason = (value) => reasons[value] ?? value ?? '—'
