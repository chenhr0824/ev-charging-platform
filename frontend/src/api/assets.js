import http from './http.js'

const stationPath = (id) => '/stations/' + encodeURIComponent(id)
const pilePath = (id) => '/piles/' + encodeURIComponent(id)
const changePath = (id) => '/asset-change-requests/' + encodeURIComponent(id)

export const getAssetSummary = (params = {}) => http.get('/assets/summary', { params })
export const getOperators = (params = {}) => http.get('/operators', { params })
export const createOperator = (body) => http.post('/operators', body)
export const updateOperator = (id, body) => http.patch('/operators/' + encodeURIComponent(id), body)

export const getStations = (params = {}) => http.get('/stations', { params })
export const getStation = (id) => http.get(stationPath(id))
export const createStation = (body) => http.post('/stations', body)
export const getPiles = (stationId, params = {}) => http.get(stationPath(stationId) + '/piles', { params })
export const getGuns = (stationId, params = {}) => http.get(stationPath(stationId) + '/guns', { params })
export const createPile = (body) => http.post('/piles', body)
export const createGun = (body) => http.post('/guns', body)

export const getPileHistory = (pileId, params = {}) => http.get(pilePath(pileId) + '/status-history', { params })
export const getGunHistory = (gunId, params = {}) =>
  http.get('/guns/' + encodeURIComponent(gunId) + '/status-history', { params })
export const getAcceptances = (pileId, params = {}) => http.get(pilePath(pileId) + '/acceptances', { params })
export const createAcceptance = (pileId, body) => http.post(pilePath(pileId) + '/acceptances', body)

export const getChangeRequests = (params = {}) => http.get('/asset-change-requests', { params })
export const getChangeRequest = (id) => http.get(changePath(id))
export const createChangeRequest = (body) => http.post('/asset-change-requests', body)
export const reviewChangeRequest = (id, body) => http.post(changePath(id) + '/review', body)
