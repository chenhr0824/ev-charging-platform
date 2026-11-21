const memory = new Map()
const keyFor = accountId => `ev:coupon-seen:v1:${accountId}`

export function seenCoupons(accountId) {
  if (!accountId) return new Set()
  const key = keyFor(accountId)
  const seen = new Set(memory.get(key) ?? [])
  try {
    const stored = JSON.parse(localStorage.getItem(key) || '[]')
    if (Array.isArray(stored)) stored.forEach(id => seen.add(String(id)))
  } catch { /* Storage may be unavailable; keep this session usable. */ }
  return seen
}

export function markCouponsSeen(accountId, items) {
  if (!accountId || !items?.length) return
  const key = keyFor(accountId)
  const seen = seenCoupons(accountId)
  items.forEach(item => { if (item.id != null) seen.add(String(item.id)) })
  memory.set(key, [...seen])
  try { localStorage.setItem(key, JSON.stringify([...seen])) } catch { /* Session-only fallback. */ }
  window.dispatchEvent(new CustomEvent('ev:coupons-seen', { detail: { accountId: String(accountId) } }))
}

export function countUnseenCoupons(accountId, items) {
  const seen = seenCoupons(accountId)
  return items.filter(item => !seen.has(String(item.id))).length
}
