const text = (key, label, maxLength, optional = false) => ({ key, label, maxLength, optional })
const number = (key, label, min, max, scale = 0) => ({ key, label, min, max, scale })
const date = (key, label, optional = false) => ({ key, label, type: 'date', optional })

export const changeFields = {
  STATION: [
    text('stationName', '场站名称', 100), text('address', '地址', 255),
    number('longitude', '经度', -180, 180, 7), number('latitude', '纬度', -90, 90, 7),
    number('parkingSpaces', '停车位', 0, 2147483647),
    text('businessHours', '营业时间', 255), text('parkingFeeStandard', '停车收费标准', 500),
    { ...text('contactPhone', '联系电话', 32, true), type: 'tel' }, text('remark', '备注', 500, true)
  ],
  PILE: [
    text('model', '型号', 100), number('ratedPowerKw', '额定功率（kW）', 0.01, 999999.99, 2),
    number('gunCapacity', '枪容量', 1, 32767), text('communicationProtocol', '通信协议', 64),
    date('commissionedOn', '投运日期', true), date('warrantyExpiresOn', '质保截止日期'),
    text('remark', '备注', 500, true)
  ],
  GUN: [
    number('gunNo', '枪序号', 1, 32767),
    { key: 'gunType', label: '枪型', options: { DC_FAST: '直流快充', AC_SLOW: '交流慢充' } },
    text('interfaceStandard', '接口标准', 100), number('maxPowerKw', '最大功率（kW）', 0.01, 999999.99, 2),
    text('remark', '备注', 500, true)
  ]
}

export const parentField = { STATION: 'operatorId', PILE: 'stationId', GUN: 'pileId' }

export function parseChangeValue(field, value) {
  const input = String(value ?? '').trim()
  const fail = (detail) => { throw new Error(field.label + detail) }
  if (!input) {
    if (field.optional) return null
    fail('为必填项。')
  }
  if (field.options && !Object.hasOwn(field.options, input)) fail('选项无效。')
  if (field.maxLength && input.length > field.maxLength) fail('超出长度限制。')
  if (field.type === 'tel' && !/^[+0-9][0-9 ()-]{5,31}$/.test(input)) fail('格式不正确。')
  if (field.type === 'date') {
    const roundTrip = new Date(input + 'T00:00:00Z').toJSON()?.slice(0, 10)
    if (!/^\d{4}-\d{2}-\d{2}$/.test(input) || roundTrip !== input) fail('日期无效。')
  }
  if ('min' in field) {
    const pattern = field.scale > 0 ? new RegExp('^-?\\d+(?:\\.\\d{1,' + field.scale + '})?$') : /^\d+$/
    if (!pattern.test(input) || Number(input) < field.min || Number(input) > field.max) {
      fail(`须介于 ${field.min} 至 ${field.max}，${field.scale ? '最多 ' + field.scale + ' 位小数' : '且为整数'}。`)
    }
    if (!field.scale) return Number(input)
  }
  return input
}

const aliases = { operatorId: '运营商 ID', stationId: '场站 ID', pileId: '充电桩 ID',
  retiredAt: '退役时间', enabled: '启用状态', status: '运行状态', guns: '所属充电枪',
  contactPhoneMask: '联系电话', id: '编号' }
for (const field of Object.values(changeFields).flat()) aliases[field.key] = field.label

const camel = (key) => key.replace(/_([a-z])/g, (_, char) => char.toUpperCase())

function snapshotFields(snapshot) {
  const fields = {}
  for (const [key, value] of Object.entries(snapshot ?? {})) {
    if (/cipher|fingerprint|secret|password/i.test(key)) continue
    const field = camel(key)
    fields[field === 'contactPhoneMask' ? 'contactPhone' : field] =
      field === 'contactPhone' && typeof value === 'object' && value ? value.mask ?? '—' : value
  }
  return fields
}

export function snapshotRows(before, requested, after) {
  const columns = [before, requested, after].map(snapshotFields)
  return [...new Set(columns.flatMap(Object.keys))].map((key) => ({
    key, label: aliases[key] ?? key, values: columns.map((column) => column[key])
  }))
}
