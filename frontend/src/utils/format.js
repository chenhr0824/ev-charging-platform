const moneyFormatter = new Intl.NumberFormat('zh-CN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2
})
const integerFormatter = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 0 })
const dateTimeFormatter = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false
})
const dateFormatter = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit'
})

export function toCents(value) {
  const number = Number(value)
  if (!Number.isFinite(number)) return 0
  return Math.round(number * 100)
}

export function money(value) {
  return moneyFormatter.format(toCents(value) / 100)
}

export function compactMoney(value) {
  const number = toCents(value) / 100
  if (Math.abs(number) >= 10000) return `${(number / 10000).toFixed(2)} 万`
  return money(number)
}

export function integer(value) {
  const number = Number(value)
  return Number.isFinite(number) ? integerFormatter.format(number) : '0'
}

export function moneyInput(value) {
  const text = String(value ?? '').trim()
  if (!/^\d+(\.\d{0,2})?$/.test(text)) return null
  const number = Number(text)
  if (!Number.isFinite(number) || number <= 0) return null
  return number.toFixed(2)
}

export function optionalMoneyInput(value) {
  const text = String(value ?? '').trim()
  if (!text) return undefined
  if (!/^\d+(\.\d{0,2})?$/.test(text)) return null
  const number = Number(text)
  if (!Number.isFinite(number) || number < 0) return null
  return number.toFixed(2)
}

export function signedMoney(value) {
  const cents = toCents(value)
  const sign = cents > 0 ? '+' : cents < 0 ? '−' : ''
  return `${sign}${money(Math.abs(cents) / 100)}`
}

export function percent(part, total) {
  const base = toCents(total)
  if (!base) return 0
  return Math.min(100, Math.max(0, (toCents(part) / base) * 100))
}

function parseDate(value) {
  if (value === null || value === undefined || value === '') return null
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? null : date
}

export function dateTime(value) {
  const date = parseDate(value)
  if (!date) return '—'
  return dateTimeFormatter.format(date).replace(/\//g, '-')
}

export function date(value) {
  const dateValue = parseDate(value)
  if (!dateValue) return '—'
  return dateFormatter.format(dateValue).replace(/\//g, '-')
}

export function shortDateTime(value) {
  const text = dateTime(value)
  return text === '—' ? text : text.slice(5)
}

function pad(value) {
  return String(value).padStart(2, '0')
}

export function shanghaiInputValue(value) {
  const dateValue = parseDate(value)
  if (!dateValue) return ''
  const shifted = new Date(dateValue.getTime() + 8 * 60 * 60 * 1000)
  return `${shifted.getUTCFullYear()}-${pad(shifted.getUTCMonth() + 1)}-${pad(shifted.getUTCDate())}T${pad(shifted.getUTCHours())}:${pad(shifted.getUTCMinutes())}`
}

export function fromShanghaiInput(value) {
  if (!value) return null
  const dateValue = new Date(`${value}:00+08:00`)
  return Number.isNaN(dateValue.getTime()) ? null : dateValue.toISOString()
}

export function isoDateOnly(dateValue) {
  return shanghaiInputValue(dateValue).slice(0, 10)
}

export function currentPeriod() {
  return todayInput().slice(0, 7)
}

export function monthStartInput() {
  const now = new Date()
  return `${isoDateOnly(now).slice(0, 8)}01`
}

export function todayInput() {
  return isoDateOnly(new Date())
}

export function periodLabel(period) {
  if (!period) return '—'
  const [year, month] = period.split('-')
  return `${year} 年 ${Number(month)} 月`
}

export function monthLabel(value) {
  const dateValue = parseDate(`${value}-01T00:00:00+08:00`)
  if (!dateValue) return value
  return `${Number(value.slice(5, 7))} 月`
}

export function lastMonths(count) {
  const result = []
  const now = new Date(todayInput() + "T00:00:00Z")
  for (let index = count - 1; index >= 0; index -= 1) {
    const dateValue = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - index, 1))
    result.push({
      key: `${dateValue.getUTCFullYear()}-${pad(dateValue.getUTCMonth() + 1)}`,
      label: `${dateValue.getUTCMonth() + 1} 月`,
      current: index === 0
    })
  }
  return result
}

export function lastDays(count) {
  const result = []
  const now = new Date(todayInput() + "T00:00:00Z")
  for (let index = count - 1; index >= 0; index -= 1) {
    const dateValue = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() - index))
    result.push({
      key: isoDateOnly(dateValue),
      label: `${dateValue.getUTCMonth() + 1}/${dateValue.getUTCDate()}`
    })
  }
  return result
}

export function dayKey(value) {
  const dateValue = parseDate(value)
  if (!dateValue) return ''
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Shanghai',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  }).format(dateValue)
}

export function monthKey(value) {
  const key = dayKey(value)
  return key ? key.slice(0, 7) : ''
}

export function idempotencyKey(prefix) {
  const stamp = Date.now().toString(36)
  const random = Math.random().toString(36).slice(2, 8)
  return `${prefix}-${stamp}-${random}`
}

export function maskText(value, head = 4, tail = 3) {
  const text = String(value ?? '')
  if (text.length <= head + tail) return text || '—'
  return `${text.slice(0, head)}****${text.slice(-tail)}`
}
