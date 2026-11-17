import http from './http.js'

// 告警
export const fetchAlarms = (params) => http.get('/alarms', { params })
export const fetchActiveAlarms = () => http.get('/alarms/active')
export const fetchAlarmDetail = (id) => http.get(`/alarms/${id}`)
export const acknowledgeAlarm = (id, data) => http.post(`/alarms/${id}/acknowledge`, data)
export const recoverAlarm = (id, data) => http.post(`/alarms/${id}/recover`, data)
export const closeAlarm = (id, data) => http.post(`/alarms/${id}/close`, data)

// 工单
export const fetchWorkOrders = (params) => http.get('/work-orders', { params })
export const assignWorkOrder = (data) => http.post('/work-orders', data)
export const transitWorkOrder = (id, data) => http.patch(`/work-orders/${id}/status`, data)
export const fetchWorkOrderEvents = (id) => http.get(`/work-orders/${id}/events`)

// 运行数据
export const fetchReadings = (params) => http.get('/monitor-readings', { params })
export const fetchLatestReadings = () => http.get('/monitor-readings/latest')
export const ingestReading = (data) => http.post('/monitor-readings', data)