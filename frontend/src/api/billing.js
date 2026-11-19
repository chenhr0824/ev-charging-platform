import http from './http'

let csrfToken = null
let csrfPromise = null

async function csrf(force = false) {
  if (csrfToken && !force) return csrfToken
  if (!csrfPromise || force) {
    csrfPromise = http.get('/auth/csrf')
      .then((response) => {
        const body = response.data
        if (body.code !== 'OK') throw new Error(body.message || '获取 CSRF 令牌失败')
        csrfToken = body.data.token
        return csrfToken
      })
      .finally(() => { csrfPromise = null })
  }
  return csrfPromise
}

function unwrap(response) {
  const body = response.data
  if (!body || body.code !== 'OK') {
    const error = new Error(body?.message || '请求失败')
    error.code = body?.code
    throw error
  }
  return body.data
}

function normalizeError(error) {
  const body = error.response?.data
  const wrapped = new Error(body?.message || error.message || '请求失败')
  wrapped.code = body?.code
  wrapped.status = error.response?.status
  return wrapped
}

async function get(url, params, retry = true) {
  try {
    return unwrap(await http.get(url, { params }))
  } catch (error) {
    if (error.response?.status === 403 && retry) {
      csrfToken = null
      await csrf(true)
      return get(url, params, false)
    }
    throw normalizeError(error)
  }
}

async function post(url, data, retry = true) {
  const token = await csrf()
  try {
    return unwrap(await http.post(url, data, { headers: { 'X-CSRF-TOKEN': token } }))
  } catch (error) {
    if (error.response?.status === 403 && retry) {
      csrfToken = null
      return post(url, data, false)
    }
    throw normalizeError(error)
  }
}

export const listOrders = (params) => get('/orders', params)
export const getOrder = (orderId) => get(`/orders/${orderId}`)
export const startOrder = (body) => post('/orders', body)
export const stopOrder = (orderId, body = {}) => post(`/orders/${orderId}/stop`, body)
export const cancelOrder = (orderId, body) => post(`/orders/${orderId}/cancel`, body)
export const listBillingDetails = (orderId, params) => get(`/orders/${orderId}/billing-details`, params)
export const listPayments = (orderId, params) => get(`/orders/${orderId}/payments`, params)
export const payOrder = (orderId, body) => post(`/orders/${orderId}/payments`, body)
export const listRefunds = (orderId, params) => get(`/orders/${orderId}/refunds`, params)
export const refundPayment = (paymentId, body) => post(`/payments/${paymentId}/refunds`, body)
export const reviewOrder = (orderId, body) => post(`/orders/${orderId}/review`, body)

export const listTimePeriods = () => get('/charging-time-periods')
export const listRules = (params) => get('/charging-rules', params)
export const createRule = (body) => post('/charging-rules', body)
export const getBillingSummary = (params) => get('/billing/summary', params)
