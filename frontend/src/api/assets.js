import http from './http.js'

const itemPath = (base, id) => base + '/' + encodeURIComponent(String(id))
const unwrap = (request) => request.then(({ data }) => data.data)
const get = (path, params) => unwrap(http.get(path, { params }))
const post = (path, body) => unwrap(http.post(path, body))

export const listOperators = (params) => get('/operators', params)
export const getOperator = (id) => get(itemPath('/operators', id))
export const createOperator = (body) => post('/operators', body)
export const updateOperator = (id, body) => unwrap(http.patch(itemPath('/operators', id), body))

export const listStations = (params) => get('/stations', params)
export const getStation = (id) => get(itemPath('/stations', id))
export const createStation = (body) => post('/stations', body)
export const getAssetSummary = (params) => get('/assets/summary', params)

export const listPiles = (stationId, params) => get(itemPath('/stations', stationId) + '/piles', params)
export const getPile = (id) => get(itemPath('/piles', id))
export const createPile = (body) => post('/piles', body)

export const listGuns = (stationId, params) => get(itemPath('/stations', stationId) + '/guns', params)
export const getGun = (id) => get(itemPath('/guns', id))
export const createGun = (body) => post('/guns', body)

export function listHistory(targetType, id, params) {
  if (targetType !== 'PILE' && targetType !== 'GUN') {
    throw new TypeError('Device history requires a PILE or GUN target')
  }
  return get(itemPath(targetType === 'GUN' ? '/guns' : '/piles', id) + '/status-history', params)
}

export const listAcceptances = (pileId, params) => get(itemPath('/piles', pileId) + '/acceptances', params)
export const createAcceptance = (pileId, body) => post(itemPath('/piles', pileId) + '/acceptances', body)

export const listChangeRequests = (params) => get('/asset-change-requests', params)
export const getChangeRequest = (id) => get(itemPath('/asset-change-requests', id))
export const createChangeRequest = (body) => post('/asset-change-requests', body)
export const reviewChangeRequest = (id, body) => post(itemPath('/asset-change-requests', id) + '/review', body)

// Use a selected parent or server-side filters before collecting pages for a local-only filter.
export async function readAll(loader, params = {}) {
  const rows = new Map()
  for (let page = 1; ; page += 1) {
    const result = await loader({ ...params, page, pageSize: 100 })
    for (const item of result.items) rows.set(String(item.id), item)
    if (!result.items.length || page * 100 >= Number(result.total)) return [...rows.values()]
  }
}
