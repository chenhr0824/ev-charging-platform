import http from './http.js'

const fleetPath = (fleetId) => '/fleets/' + encodeURIComponent(fleetId)
const activityPath = (activityId) => '/coupon-activities/' + encodeURIComponent(activityId)
const rolePath = (roleId) => '/roles/' + encodeURIComponent(roleId)

export const getProfile = () => http.get('/me/profile')
export const updateProfile = (changes) => http.patch('/me/profile', changes)
export const findMembersByUsername = prefix => http.get('/membership/member-search', { params: { prefix } })
export const findMembersByPhone = (phone) => http.post('/membership/member-search', { phone })
export const updateMemberLevel = (id, memberLevel) =>
  http.patch('/membership/members/' + encodeURIComponent(id) + '/level', { memberLevel })
export const getIdentityReviewHistory = () => http.get('/membership/identity-reviews/history')

export const getVehicles = (params = {}) => http.get('/me/vehicles', { params })
export const bindVehicle = (vehicle) => http.post('/me/vehicle-bindings', vehicle)
export const unbindVehicle = (bindingId) =>
  http.post('/me/vehicle-bindings/' + encodeURIComponent(bindingId) + '/unbind', {})

export const getWallet = () => http.get('/me/wallet')
export const getWalletTransactions = (params = {}) => http.get('/me/wallet/transactions', { params })
export const createDemoRecharge = (recharge) => http.post('/me/wallet/recharges', recharge)

export const getCoupons = (params = {}) => http.get('/me/coupons', { params })
export const getCouponActivities = (params = {}) => http.get('/coupon-activities', { params })
export const createCouponActivity = (activity) => http.post('/coupon-activities', activity)
export const updateCouponActivityStatus = (activityId, status) =>
  http.post(activityPath(activityId) + '/status', { status })
export const issueCoupons = (activityId, userIds) => http.post(activityPath(activityId) + '/issues', { userIds })

export const getFleet = (fleetId) => http.get(fleetPath(fleetId))
export const getFleetMembers = (fleetId, params = {}) => http.get(fleetPath(fleetId) + '/members', { params })
export const updateFleetLimit = (fleetId, creditLimit) =>
  http.patch(fleetPath(fleetId) + '/limits', { creditLimit })
export const updateFleetMemberLimit = (fleetId, userId, memberMonthlyLimit) =>
  http.patch(fleetPath(fleetId) + '/members/' + encodeURIComponent(userId) + '/limits', { memberMonthlyLimit })
export const getFleetUsage = (fleetId, period) => http.get(fleetPath(fleetId) + '/usage', { params: { period } })
export const getFleetBill = (fleetId, params) => http.get(fleetPath(fleetId) + '/bill', { params })
export const updateFleetContact = (fleetId, phone) => http.patch(fleetPath(fleetId) + '/contact', { phone })

export const getRoles = (params = {}) => http.get('/roles', { params })
export const getPermissions = (params = {}) => http.get('/permissions', { params })
export const updateAccountRoles = (accountId, roleIds) =>
  http.patch('/accounts/' + encodeURIComponent(accountId) + '/roles', { roleIds })
export const updateRolePermissions = (roleId, permissionIds) => http.patch(rolePath(roleId) + '/permissions', { permissionIds })

export const getAccountRoles = id => http.get('/accounts/' + encodeURIComponent(id) + '/roles')
export const getRolePermissions = id => http.get(rolePath(id) + '/permissions')
