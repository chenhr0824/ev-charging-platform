import * as assets from './assets.js'

export {
  listOperators, listStations, listPiles, listGuns, listHistory, listAcceptances, listChangeRequests, readAll
} from './assets.js'

// A pages receive the business payload. Existing callers of assets.js keep their Axios response.
const withPayload = (request) => (...args) => assets.unwrapAssetResponse(request(...args))

export const getAssetSummary = withPayload(assets.getAssetSummary)
export const getOperators = assets.listOperators
export const getOperator = withPayload(assets.getOperator)
export const createOperator = withPayload(assets.createOperator)
export const updateOperator = withPayload(assets.updateOperator)

export const getStations = assets.listStations
export const getStation = withPayload(assets.getStation)
export const createStation = withPayload(assets.createStation)

export const getPiles = assets.listPiles
export const getPile = withPayload(assets.getPile)
export const createPile = withPayload(assets.createPile)
export const getGuns = assets.listGuns
export const getGun = withPayload(assets.getGun)
export const createGun = withPayload(assets.createGun)

export const getPileHistory = withPayload(assets.getPileHistory)
export const getGunHistory = withPayload(assets.getGunHistory)
export const getAcceptances = assets.listAcceptances
export const createAcceptance = withPayload(assets.createAcceptance)

export const getChangeRequests = assets.listChangeRequests
export const getChangeRequest = withPayload(assets.getChangeRequest)
export const createChangeRequest = withPayload(assets.createChangeRequest)
export const reviewChangeRequest = withPayload(assets.reviewChangeRequest)
