import http from './http'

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

async function get(url, params) {
  try { return unwrap(await http.get(url, { params })) }
  catch (error) { throw normalizeError(error) }
}

async function post(url, data) {
  try { return unwrap(await http.post(url, data)) }
  catch (error) { throw normalizeError(error) }
}

export const listOrders = (params) => get('/orders', params)
export const getOrder = (orderId) => get(`/orders/${orderId}`)
export const startOrder = (body) => post('/orders', body)
export const reportMeter = (id, body) => post(`/orders/${id}/meter`, body)
export const disconnectOrder = id => post(`/orders/${id}/disconnect`, {})
export const stopOrder = (orderId, body = {}) => post(`/orders/${orderId}/stop`, body)
export const cancelOrder = (orderId, body) => post(`/orders/${orderId}/cancel`, body)
export const listBillingDetails = (orderId, params) => get(`/orders/${orderId}/billing-details`, params)
export const listPayments = (orderId, params) => get(`/orders/${orderId}/payments`, params)
export const payOrder = (orderId, body) => post(`/orders/${orderId}/payments`, body)
export const listRefunds = (orderId, params) => get(`/orders/${orderId}/refunds`, params)
export const refundPayment = (paymentId, body) => post(`/payments/${paymentId}/refunds`, body)
export const reviewOrder = (orderId, body) => post(`/orders/${orderId}/review`, body)

export const listTimePeriods = stationId => get('/charging-time-periods', { stationId })
export const listRules = (params) => get('/charging-rules', params)
export const createRule = (body) => post('/charging-rules', body)
export const getBillingSummary = (params) => get('/billing/summary', params)
