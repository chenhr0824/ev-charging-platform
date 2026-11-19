import http from './http.js'

// 操作人身份：D 的登录接入前用一个演示账号头传递，后端仍会校验受派人
const actorConfig = () => ({ headers: { 'X-Actor-Account-Id': '41' } })

// 告警
export const fetchAlarms = (params) => http.get('/alarms', { params })
export const fetchActiveAlarms = () => http.get('/alarms/active')
export const fetchAlarm = (id) => http.get(`/alarms/${id}`)
export const fetchAlarmEvents = (id, params) => http.get(`/alarms/${id}/events`, { params })
export const acknowledgeAlarm = (id, comment) =>
  http.post(`/alarms/${id}/acknowledge`, { comment }, actorConfig())
export const createWorkOrder = (alarmId, assigneeAccountId) =>
  http.post(`/alarms/${alarmId}/work-orders`, { assigneeAccountId }, actorConfig())

// 工单
export const fetchWorkOrders = (params) => http.get('/work-orders', { params })
export const fetchWorkOrder = (id) => http.get(`/work-orders/${id}`)
export const fetchWorkOrderEvents = (id, params) => http.get(`/work-orders/${id}/events`, { params })
export const acceptWorkOrder = (id, comment) =>
  http.post(`/work-orders/${id}/accept`, { comment }, actorConfig())
export const arriveWorkOrder = (id, comment) =>
  http.post(`/work-orders/${id}/arrive`, { comment }, actorConfig())
export const repairWorkOrder = (id, repairResult, replacedParts) =>
  http.post(`/work-orders/${id}/repair`, { repairResult, replacedParts }, actorConfig())
export const verifyWorkOrder = (id, comment) =>
  http.post(`/work-orders/${id}/verify`, { comment }, actorConfig())
export const closeWorkOrder = (id, comment) =>
  http.post(`/work-orders/${id}/close`, { comment }, actorConfig())
export const cancelWorkOrder = (id, reason) =>
  http.post(`/work-orders/${id}/cancel`, { reason }, actorConfig())

// 告警规则
export const fetchAlarmRules = (params) => http.get('/alarm-rules', { params })

// 采集
export const fetchReadings = (params) => http.get('/monitor-readings', { params })
export const fetchLatestReadings = () => http.get('/monitor-readings/latest')
export const ingestReading = (body) => http.post('/monitor-readings', body)

// 心跳与汇总
export const sendHeartbeat = (pileId) => http.post(`/piles/${pileId}/heartbeats`)
export const fetchSummary = (params) => http.get('/monitoring/summary', { params })