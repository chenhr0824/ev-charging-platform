const text = (key, label, maxlength, required = false) => ({ key, label, maxlength, required })
const integer = (key, label, min, max) => ({ key, label, min, max, type: 'integer', required: true })
const decimal = (key, label, min, max, scale) => ({ key, label, min, max, scale, type: 'decimal', required: true })
const choice = (key, label, source) => ({ key, label, source, type: 'select', required: true })
const date = (key, label, required = false) => ({ key, label, required, type: 'date' })
const remark = { key: 'remark', label: '备注', maxlength: 500, type: 'textarea' }
const phone = { key: 'contactPhone', label: '联系电话', maxlength: 32, type: 'phone' }

export const stationStates = [
  ['PREPARING', '筹备中'], ['OPERATING', '运营中'], ['SUSPENDED', '暂停运营'], ['RETIRED', '已退役']
]
export const deviceStates = [['IDLE', '空闲'], ['OCCUPIED', '占用'], ['FAULT', '故障'], ['OFFLINE', '离线']]
export const gunTypes = [['DC_FAST', '直流快充'], ['AC_SLOW', '交流慢充']]

export const catalogKinds = {
  operator: {
    title: '运营商管理', noun: '运营商', code: 'operatorCode', name: 'operatorName', icon: 'fleet',
    keyword: '名称、编号或地址',
    columns: [['contact', '联系人'], ['address', '地址'], ['enabled', '启用状态'], ['updatedAt', '最近更新']],
    details: [['contactName', '联系人'], ['contactPhoneMask', '联系电话'], ['address', '地址']],
    fields: [
      text('operatorCode', '运营商编号', 32, true), text('operatorName', '运营商名称', 100, true),
      text('contactName', '联系人', 50), phone, text('address', '地址', 255), remark
    ]
  },
  station: {
    title: '场站管理', noun: '场站', code: 'stationCode', name: 'stationName', icon: 'dashboard',
    keyword: '名称、编号或地址',
    columns: [['operatorId', '运营商'], ['address', '地址'], ['parkingSpaces', '车位数'],
      ['businessHours', '营业时间'], ['status', '运营状态']],
    details: [['operatorId', '运营商'], ['address', '地址'], ['longitude', '经度'], ['latitude', '纬度'],
      ['parkingSpaces', '车位数'], ['businessHours', '营业时间'], ['parkingFeeStandard', '停车费标准'],
      ['contactPhoneMask', '联系电话']],
    fields: [
      text('stationCode', '场站编号', 32, true), text('stationName', '场站名称', 100, true),
      choice('operatorId', '所属运营商', 'operators'), text('address', '地址', 255, true),
      decimal('longitude', '经度', -180, 180, 7), decimal('latitude', '纬度', -90, 90, 7),
      integer('parkingSpaces', '车位数', 0, 2147483647), text('businessHours', '营业时间', 255, true),
      { ...text('parkingFeeStandard', '停车费标准', 500, true), type: 'textarea' }, phone, remark
    ]
  },
  pile: {
    title: '充电桩管理', noun: '充电桩', code: 'pileCode', name: 'model', icon: 'bolt',
    keyword: '桩编号、型号或通信协议',
    columns: [['ratedPowerKw', '额定功率'], ['gunCapacity', '枪位容量'], ['communicationProtocol', '通信协议'],
      ['status', '运行状态'], ['enabled', '启用状态'], ['warrantyExpiresOn', '质保到期']],
    details: [['stationId', '所属场站'], ['model', '设备型号'], ['ratedPowerKw', '额定功率'],
      ['gunCapacity', '枪位容量'], ['communicationProtocol', '通信协议'], ['commissionedOn', '投运日期'],
      ['warrantyExpiresOn', '质保截止'], ['lastHeartbeatAt', '最近心跳'], ['monitoringStartedAt', '开始监控时间']],
    fields: [
      text('pileCode', '充电桩编号', 64, true), choice('stationId', '所属场站', 'stations'),
      text('model', '型号', 100, true), decimal('ratedPowerKw', '额定功率（kW）', 0.01, 999999.99, 2),
      integer('gunCapacity', '枪位容量', 1, 32767), text('communicationProtocol', '通信协议', 64, true),
      date('warrantyExpiresOn', '质保截止日期', true), date('commissionedOn', '投运日期'), remark
    ]
  },
  gun: {
    title: '充电枪管理', noun: '充电枪', code: 'gunCode', name: 'gunNo', icon: 'plug',
    keyword: '枪编号或接口标准',
    columns: [['pileId', '所属充电桩'], ['gunType', '枪型'], ['interfaceStandard', '接口标准'],
      ['maxPowerKw', '最大功率'], ['status', '运行状态'], ['enabled', '启用状态'], ['available', '可用性']],
    details: [['stationId', '所属场站'], ['pileId', '所属充电桩'], ['gunNo', '枪序号'], ['gunType', '枪型'],
      ['interfaceStandard', '接口标准'], ['maxPowerKw', '最大功率']],
    fields: [
      text('gunCode', '充电枪编号', 64, true), choice('pileId', '所属充电桩', 'piles'),
      integer('gunNo', '枪序号', 1, 32767), choice('gunType', '枪型', 'gunTypes'),
      text('interfaceStandard', '接口标准', 100, true),
      decimal('maxPowerKw', '最大功率（kW）', 0.01, 999999.99, 2), remark
    ]
  }
}

export function fieldValue(field, raw) {
  const value = String(raw ?? '').trim()
  if (!value) {
    if (field.required) throw new Error(`请填写${field.label}`)
    return null
  }
  if (field.type === 'decimal' || field.type === 'integer') {
    const parts = value.match(field.type === 'integer' ? /^\d+$/ : /^-?\d+(?:\.(\d+))?$/)
    const number = Number(value)
    if (!parts || number < field.min || number > field.max || (parts[1]?.length ?? 0) > (field.scale ?? 0)) {
      throw new Error(field.type === 'integer'
        ? `${field.label}须为 ${field.min} 至 ${field.max} 的整数`
        : `${field.label}须在 ${field.min} 至 ${field.max} 之间，最多 ${field.scale} 位小数`)
    }
    return field.type === 'integer' ? number : value
  }
  if (field.type === 'phone' && !/^[+0-9][0-9 ()-]{5,31}$/.test(value)) {
    throw new Error('联系电话格式不合法')
  }
  return value
}
