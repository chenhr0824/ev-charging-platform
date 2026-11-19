import { reactive, readonly } from 'vue'

const items = reactive([])
const timers = new Map()
let seed = 0

function clearTimer(id) {
  const timer = timers.get(id)
  if (timer) {
    clearTimeout(timer)
    timers.delete(id)
  }
}

export function dismissToast(id) {
  clearTimer(id)
  const index = items.findIndex((item) => item.id === id)
  if (index >= 0) items.splice(index, 1)
}

export function showToast(message, options = {}) {
  const key = options.key ?? `toast-${++seed}`
  const existing = items.find((item) => item.key === key)
  if (existing) dismissToast(existing.id)
  const id = `toast-${++seed}`
  const toast = {
    id,
    key,
    message,
    actionLabel: options.actionLabel ?? '',
    onAction: typeof options.onAction === 'function' ? options.onAction : null
  }
  items.push(toast)
  const duration = options.duration ?? (toast.onAction ? 9000 : 4600)
  if (duration > 0) timers.set(id, setTimeout(() => dismissToast(id), duration))
  return id
}

export function runToastAction(toast) {
  dismissToast(toast.id)
  toast.onAction?.()
}

export const toasts = readonly(items)
