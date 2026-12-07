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

export const getOperator = (id) =>
  http.get('/operators/' + encodeURIComponent(id))

export const getPile = (id) =>
  http.get('/piles/' + encodeURIComponent(id))

export const getGun = (id) =>
  http.get('/guns/' + encodeURIComponent(id))

// Compatibility API for Module A management pages.
export const unwrapAssetResponse = (request) =>
  request.then((response) => response.data.data)

export const listOperators = (params = {}) =>
  unwrapAssetResponse(getOperators(params))

export const listStations = (params = {}) =>
  unwrapAssetResponse(getStations(params))

export const listPiles = (stationId, params = {}) =>
  unwrapAssetResponse(getPiles(stationId, params))

export const listGuns = (stationId, params = {}) =>
  unwrapAssetResponse(getGuns(stationId, params))

export const listAcceptances = (pileId, params = {}) =>
  unwrapAssetResponse(getAcceptances(pileId, params))

export const listChangeRequests = (params = {}) =>
  unwrapAssetResponse(getChangeRequests(params))

export function listHistory(targetType, id, params = {}) {
  if (targetType === 'PILE') {
    return unwrapAssetResponse(getPileHistory(id, params))
  }
  if (targetType === 'GUN') {
    return unwrapAssetResponse(getGunHistory(id, params))
  }
  throw new TypeError('Device history requires a PILE or GUN target')
}

export async function readAll(loader, params = {}) {
  const rows = new Map()

  for (let page = 1; ; page += 1) {
    const result = await loader({ ...params, page, pageSize: 100 })

    for (const item of result.items) {
      rows.set(String(item.id), item)
    }

    if (
      !result.items.length ||
      page * 100 >= Number(result.total)
    ) {
      return [...rows.values()]
    }
  }
}
