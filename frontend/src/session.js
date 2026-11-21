import { readonly, shallowRef } from 'vue'
import { getCurrentActor, login, logout } from './api/auth.js'

const currentActor = shallowRef(null)
export const actor = readonly(currentActor)

export async function restoreSession() {
  try {
    const { data } = await getCurrentActor()
    currentActor.value = data.data
  } catch (error) {
    currentActor.value = null
    if (error.response?.data?.code !== 'UNAUTHENTICATED') throw error
  }
  return currentActor.value
}

export async function signIn(username, password) {
  const { data } = await login(username, password)
  currentActor.value = data.data
}

export async function signOut() {
  await logout()
  currentActor.value = null
}

export function homeForActor(current) {
  if (!current) return { name: 'login' }
  const permissions = current.permissions ?? []
  if (permissions.includes('membership:self')) return { name: 'dashboard' }
  if (permissions.includes('security:manage')) return { name: 'roles' }
  if (permissions.includes('membership:manage')) return { name: 'activities' }
  if (permissions.includes('fleet:manage')) {
    return current.fleetId
      ? { name: 'fleet', params: { fleetId: String(current.fleetId) } }
      : { name: 'fleet-lookup' }
  }
  if (permissions.includes('monitoring:read')) return { name: 'monitoring-dashboard' }
  if (permissions.includes('settlement:read')) return { name: 'settlements' }
  return { name: 'forbidden' }
}

export function signedInDestination(router, path) {
  const current = currentActor.value
  if (typeof path === 'string' && /^\/(?![/\\])/.test(path)) {
    const destination = router.resolve(path)
    if (destination.matched.length && destination.name !== 'login') {
      const required = destination.meta.permission
      if (!required || (destination.meta.anyPermissions ?? [required]).some(p => current?.permissions?.includes(p))) return destination.fullPath
    }
  }
  return homeForActor(current)
}
