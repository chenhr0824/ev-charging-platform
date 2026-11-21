import http from './http.js'

const fleetPath = (fleetId) => '/fleets/' + encodeURIComponent(fleetId)
const activityPath = (activityId) => '/coupon-activities/' + encodeURIComponent(activityId)
const rolePath = (roleId) => '/roles/' + encodeURIComponent(roleId)

export const getProfile = () => http.get('/me/profile')
export const updateProfile = (changes) => http.patch('/me/profile', changes)
export const registerMember = (body) => http.post('/auth/register', body)
export const submitVerification = (body) => http.post('/me/verifications', body)
export const getVerifications = (params = {}) => http.get('/verifications', { params })
export const reviewVerification = (id, body) => http.post('/verifications/' + encodeURIComponent(id) + '/review', body)
export const getWelcomeActivity = () => http.get('/welcome-activity')
export const setWelcomeActivity = (activityId) => http.patch('/welcome-activity', { activityId })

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
export const getCouponTargets = (activityId, params = {}) => http.get(activityPath(activityId) + '/targets', { params })

export const getFleet = (fleetId) => http.get(fleetPath(fleetId))
export const getFleets = (params = {}) => http.get('/fleets', { params })
export const createFleet = (body) => http.post('/fleets', body)
export const openFleetCards = (fleetId, members) => http.post(fleetPath(fleetId) + '/cards', { members })
export const inviteFleetMember = (fleetId, userId) => http.post(fleetPath(fleetId) + '/invitations', { userId })
export const getFleetInvitations = () => http.get('/me/fleet-invitations')
export const respondFleetInvitation = (id, decision) => http.post('/me/fleet-invitations/' + encodeURIComponent(id) + '/response', { decision })
export const removeFleetMember = (fleetId, userId) => http.post(fleetPath(fleetId) + '/members/' + encodeURIComponent(userId) + '/remove', {})
export const transferFleetMember = (fleetId, userId, targetFleetId) => http.post(fleetPath(fleetId) + '/members/' + encodeURIComponent(userId) + '/transfer', { targetFleetId })
const fleetDriverPath = (fleetId, userId) => fleetPath(fleetId) + '/members/' + encodeURIComponent(userId) + '/vehicles'
export const getFleetDriverVehicles = (fleetId, userId, params = {}) => http.get(fleetDriverPath(fleetId, userId), { params })
export const bindFleetDriverVehicle = (fleetId, userId, body) => http.post(fleetDriverPath(fleetId, userId), body)
export const unbindFleetDriverVehicle = (fleetId, userId, bindingId) => http.post(fleetDriverPath(fleetId, userId) + '/' + encodeURIComponent(bindingId) + '/unbind', {})
export const transferFleetDriverVehicle = (fleetId, userId, bindingId, targetUserId) => http.post(fleetDriverPath(fleetId, userId) + '/' + encodeURIComponent(bindingId) + '/transfer', { targetUserId })
export const getFleetMembers = (fleetId, params = {}) => http.get(fleetPath(fleetId) + '/members', { params })
export const updateFleetLimit = (fleetId, creditLimit) =>
  http.patch(fleetPath(fleetId) + '/limits', { creditLimit })
export const updateFleetMemberLimit = (fleetId, userId, memberMonthlyLimit) =>
  http.patch(fleetPath(fleetId) + '/members/' + encodeURIComponent(userId) + '/limits', { memberMonthlyLimit })
export const getFleetUsage = (fleetId, period) => http.get(fleetPath(fleetId) + '/usage', { params: { period } })

export const getRoles = (params = {}) => http.get('/roles', { params })
export const getPermissions = (params = {}) => http.get('/permissions', { params })
export const getAccounts = (params = {}) => http.get('/accounts', { params })
export const getAccountRoles = (accountId) => http.get('/accounts/' + encodeURIComponent(accountId) + '/roles')
export const getRolePermissions = (roleId) => http.get(rolePath(roleId) + '/permissions')
export const updateAccountRoles = (accountId, roleIds, expectedRoleIds) =>
  http.patch('/accounts/' + encodeURIComponent(accountId) + '/roles', { roleIds, expectedRoleIds })
export const updateRolePermissions = (roleId, permissionIds, expectedPermissionIds) =>
  http.patch(rolePath(roleId) + '/permissions', { permissionIds, expectedPermissionIds })
