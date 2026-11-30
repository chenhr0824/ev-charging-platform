import assert from 'node:assert/strict'
import test from 'node:test'
import { changeFields, parseChangeValue, snapshotRows } from '../../src/views/assets/assetChangeFields.js'
import { catalogKinds, fieldValue } from '../../src/views/assets/catalogFields.js'
import { listHistory, listStations, readAll, createChangeRequest } from '../../src/api/assets.js'
import http from '../../src/api/http.js'

test('change validation keeps decimal precision and rejects invalid values', () => {
  const longitude = changeFields.STATION.find(({ key }) => key === 'longitude')
  const spaces = changeFields.STATION.find(({ key }) => key === 'parkingSpaces')
  const warranty = changeFields.PILE.find(({ key }) => key === 'warrantyExpiresOn')
  assert.equal(parseChangeValue(longitude, '-179.1000000'), '-179.1000000')
  assert.equal(parseChangeValue(spaces, '0'), 0)
  assert.equal(parseChangeValue(warranty, '2028-02-29'), '2028-02-29')
  assert.throws(() => parseChangeValue(longitude, '-180.0000001'))
  assert.throws(() => parseChangeValue(longitude, '0.00000001'))
  assert.throws(() => parseChangeValue(spaces, '1.5'))
  assert.throws(() => parseChangeValue(warranty, '2027-02-29'))
})

test('snapshot comparison aligns names and displays phone masks instead of ciphertext', () => {
  const rows = snapshotRows({ parking_spaces: 2, contact_phone_mask: '123****01', contact_phone_cipher: 'raw' },
    { parkingSpaces: 4, contactPhone: { mask: '456****02', cipher: 'raw' } },
    { parking_spaces: 4, contact_phone_mask: '456****02' })
  assert.deepEqual(rows.map((row) => row.values), [[2, 4, 4], ['123****01','456****02','456****02']])
  assert.doesNotMatch(JSON.stringify(rows), /raw|cipher/)
})

test('catalog validates device bounds and represents decimal input as text', () => {
  const power = catalogKinds.gun.fields.find(({ key }) => key === 'maxPowerKw')
  const slot = catalogKinds.gun.fields.find(({ key }) => key === 'gunNo')
  assert.equal(fieldValue(power, '60.00'), '60.00')
  assert.equal(fieldValue(slot, '32767'), 32767)
  assert.throws(() => fieldValue(power, '0'))
  assert.throws(() => fieldValue(slot, '32768'))
})

test('scoped pagination requests all relevant pages and deduplicates repeated rows', async () => {
  const calls = []
  async function list(params) {
    calls.push(params)
    return params.page === 1
      ? { items: [{ id: '9223372036854775806' }], total: '101' }
      : { items: [{ id: '9223372036854775806' }, { id: '9223372036854775807' }], total: '101' }
  }
  assert.deepEqual((await readAll(list, { enabled: false })).map(({ id }) => id),
    ['9223372036854775806', '9223372036854775807'])
  assert.deepEqual(calls, [{ page: 1, pageSize: 100, enabled: false }, { page: 2, pageSize: 100, enabled: false }])
})

test('A API uses shared HTTP paths, unwrapped responses and same-origin CSRF', async () => {
  const previous = http.defaults.adapter
  const calls = []
  http.defaults.adapter = async (config) => {
    calls.push(config)
    const data = config.url === '/auth/csrf'
      ? { headerName: 'X-CSRF-TOKEN', token: 'test-token' } : { items: [], total: '0' }
    return { data: { code: 'OK', data }, status: 200, headers: {}, config }
  }
  try {
    assert.deepEqual(await listStations({ page: 2, operatorId: '8' }), { items: [], total: '0' })
    await listHistory('GUN', '9223372036854775807', { sourceModule: 'ASSETS', page: 1 })
    assert.throws(() => listHistory('STATION', 1), TypeError)
    await createChangeRequest({ targetType: 'PILE', targetId: '14', changeType: 'DISABLE', reason: 'test', requestedData: {} })
    assert.deepEqual(calls.map(({ baseURL, url }) => [baseURL, url]), [
      ['/api', '/stations'], ['/api', '/guns/9223372036854775807/status-history'],
      ['/api', '/auth/csrf'], ['/api', '/asset-change-requests']
    ])
    assert.deepEqual(calls[0].params, { page: 2, operatorId: '8' })
    assert.equal(calls.at(-1).headers.get('X-CSRF-TOKEN'), 'test-token')
  } finally {
    http.defaults.adapter = previous
  }
})
