import http from './http.js'

// 身份与 CSRF 由 D 的 session.js / http.js 统一处理，这里不再传操作人
export const fetchAlarms = (params) => http.get('/alarms', { params })
export const fetchActiveAlarms = () => http.get('/alarms/active')
export const fetchAlarm = (id) => http.get(`/alarms/${id}`)
export const fetchAlarmEvents = (id, params) => http.get(`/alarms/${id}/events`, { params })
export const acknowledgeAlarm = (id, comment) => http.post(`/alarms/${id}/acknowledge`, { comment })
export const createWorkOrder = (alarmId, assigneeAccountId) =>
  http.post(`/alarms/${alarmId}/work-orders`, { assigneeAccountId })

export const fetchWorkOrders = (params) => http.get('/work-orders', { params })
export const fetchAssignees = () => http.get('/work-orders/assignees')
export const fetchWorkOrder = (id) => http.get(`/work-orders/${id}`)
export const fetchWorkOrderEvents = (id, params) => http.get(`/work-orders/${id}/events`, { params })
export const acceptWorkOrder = (id, comment) => http.post(`/work-orders/${id}/accept`, { comment })
export const arriveWorkOrder = (id, comment) => http.post(`/work-orders/${id}/arrive`, { comment })
export const repairWorkOrder = (id, repairResult, replacedParts) =>
  http.post(`/work-orders/${id}/repair`, { repairResult, replacedParts })
export const verifyWorkOrder = (id, comment) => http.post(`/work-orders/${id}/verify`, { comment })
export const closeWorkOrder = (id, comment) => http.post(`/work-orders/${id}/close`, { comment })
export const cancelWorkOrder = (id, reason) => http.post(`/work-orders/${id}/cancel`, { reason })

export const fetchAlarmRules = (params) => http.get('/alarm-rules', { params })
export const fetchReadings = (params) => http.get('/monitor-readings', { params })
export const fetchLatestReadings = () => http.get('/monitor-readings/latest')
export const ingestReading = (body) => http.post('/monitor-readings', body)

export const sendHeartbeat = (pileId) => http.post(`/piles/${pileId}/heartbeats`)
export const fetchSummary = (params) => http.get('/monitoring/summary', { params })