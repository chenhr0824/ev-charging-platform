const codeMessages = {
  UNAUTHENTICATED: '登录状态已失效，请重新登录。',
  FORBIDDEN: '当前账号没有该操作的权限。',
  CSRF_INVALID: '安全令牌已失效，请刷新页面后重试。',
  LOGIN_FAILED: '用户名或密码不正确。',
  VALIDATION_FAILED: '提交内容未通过校验，请检查后重试。',
  INVALID_REQUEST: '请求参数不合法，请检查输入。',
  NOT_FOUND: '请求的资源不存在。',
  STATE_CONFLICT: '当前数据状态已变化，请刷新后重试。',
  COUPON_UNAVAILABLE: '优惠券当前不可用，请刷新后查看。',
  RATE_LIMITED: '操作过于频繁，请稍后再试。',
  DEMO_RECHARGE_DISABLED: '当前环境未开启演示充值。'
}

export function errorStatus(error) {
  return error?.response?.status ?? null
}

export function errorCode(error) {
  return error?.response?.data?.code ?? null
}

export function errorMessage(error) {
  if (!error) return ''
  if (error.response) {
    const status = error.response.status
    const body = error.response.data
    if (body?.message && typeof body.message === 'string') return body.message
    if (body?.code && codeMessages[body.code]) return codeMessages[body.code]
    if (status === 401) return '登录状态已失效，请重新登录。'
    if (status === 403) return '当前账号没有该操作的权限。'
    if (status === 404) return '请求的资源不存在。'
    if (status === 409) return '数据状态冲突，请刷新后重试。'
    if (status === 429) return '操作过于频繁，请稍后再试。'
    if (status >= 500) return '服务暂时不可用，请稍后重试。'
    return `请求失败（HTTP ${status}）`
  }
  if (error.code === 'ECONNABORTED') return '请求超时，服务可能未启动或网络较慢。'
  return '无法连接服务，请确认后端已启动并允许当前来源访问。'
}

export function errorTitle(error) {
  const status = errorStatus(error)
  if (status === 401) return '登录状态已失效'
  if (status === 403) return '没有访问权限'
  if (status === 404) return '数据不存在'
  if (status && status >= 500) return '服务暂时不可用'
  if (!error?.response) return '无法连接服务'
  return '加载未完成'
}

export function fieldError(error) {
  const fields = error?.response?.data?.data
  if (Array.isArray(fields) && fields.length) {
    return fields.map((item) => item?.message ?? item?.field ?? '字段校验失败').join('；')
  }
  return errorMessage(error)
}
