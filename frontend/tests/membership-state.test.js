import test from 'node:test'
import assert from 'node:assert/strict'
import { dayKey, isoDateOnly, lastDays, lastMonths, monthLabel } from '../src/utils/format.js'
import { homeForActor } from '../src/session.js'
import { countUnseenCoupons, markCouponsSeen, seenCoupons } from '../src/utils/couponSeen.js'

test('业务日期与浏览器时区无关', () => {
  const boundary = new Date('2026-11-30T16:30:00Z')
  assert.equal(dayKey(boundary), '2026-12-01')
  assert.equal(isoDateOnly(boundary), '2026-12-01')
  assert.equal(monthLabel('2026-11'), '11 月')
  assert.equal(lastDays(1)[0].key, dayKey(new Date()))
  assert.equal(lastMonths(1)[0].key, dayKey(new Date()).slice(0, 7))
})

test('员工角色落到有权限的业务入口', () => {
  assert.deepEqual(homeForActor({ permissions: ['monitoring:read'] }), { name: 'monitoring-dashboard' })
  assert.deepEqual(homeForActor({ permissions: ['settlement:read'] }), { name: 'settlements' })
  assert.equal(homeForActor({ permissions: ['billing:manage'] }), '/billing/summary')
  assert.deepEqual(homeForActor({ permissions: [] }), { name: 'business-home' })
})

test('新券已查看状态按账号隔离并可重新读取', async () => {
  const data = new Map()
  globalThis.localStorage = { getItem: key => data.get(key) ?? null, setItem: (key, value) => data.set(key, value) }
  globalThis.window = new EventTarget()
  const issued = [{ id: '501' }, { id: '502' }]
  assert.equal(countUnseenCoupons('1', issued), 2)
  markCouponsSeen('1', [issued[0]])
  assert.equal(countUnseenCoupons('1', issued), 1)
  assert.equal(countUnseenCoupons('2', issued), 2)
  const freshModule = await import('../src/utils/couponSeen.js?reload')
  assert.equal(freshModule.seenCoupons('1').has('501'), true)
  freshModule.markCouponsSeen('1', [issued[1]])
  assert.equal(freshModule.countUnseenCoupons('1', [...issued, { id: '503' }]), 1)
  assert.equal(seenCoupons('2').size, 0)
})
