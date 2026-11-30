export function phoneError(value) {
  const text = String(value ?? '').trim()
  if (!text) return ''
  if (!/^\+?[0-9]{7,15}$/.test(text)) return '请输入 7–15 位数字的电话号码，可带国际区号前缀 +。'
  if (/^\+?0+$/.test(text)) return '请输入有效的电话号码。'
  let normalized = text
  if (/^\+861[0-9]{10}$/.test(normalized)) normalized = normalized.slice(3)
  if (/^1[0-9]{10}$/.test(normalized) && !/^1[3-9][0-9]{9}$/.test(normalized)) return '请输入有效的电话号码。'
  return ''
}

export function requiredPhoneError(value) {
  return String(value ?? '').trim() ? phoneError(value) : '请输入手机号。'
}
