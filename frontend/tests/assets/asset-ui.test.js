import assert from 'node:assert/strict'
import test from 'node:test'
import { changeFields, parseChangeValue, snapshotRows } from '../../src/views/assets/assetChangeFields.js'
import { catalogKinds, fieldValue } from '../../src/views/assets/catalogFields.js'
import * as legacy from '../../src/api/assets.js'
import * as assets from '../../src/api/assetData.js'
import http from '../../src/api/http.js'

const { listHistory, listStations, readAll, createChangeRequest } = assets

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

test('A pages share one response shape on list and detail calls, retaining legacy Axios exports', async () => {
  const previous = http.defaults.adapter
  const deviceId = '9223372036854775807'
  const item = { id: deviceId, pileCode: 'PILE-A' }
  const page = { total: '1', items: [item] }
  const paths = [
    ['getOperators', [], '/operators'], ['getStations', [], '/stations'],
    ['getPiles', ['11'], '/stations/11/piles'], ['getGuns', ['11'], '/stations/11/guns'],
    ['getAcceptances', [deviceId], '/piles/' + deviceId + '/acceptances'],
    ['getChangeRequests', [], '/asset-change-requests']
  ]
  const pages = new Set(paths.map(([, , url]) => url))
  const calls = []
  http.defaults.adapter = async (config) => {
    calls.push(config.url)
    return { data: { code: 'OK', data: pages.has(config.url) ? page : item }, status: 200, headers: {}, config }
  }
  try {
    for (const [name, args, url] of paths) {
      const response = await legacy[name](...args)
      assert.equal(response.status, 200)
      assert.deepEqual(response.data, { code: 'OK', data: page })
      assert.deepEqual(await assets[name](...args), page)
      assert.deepEqual(calls.splice(0), [url, url])
    }
    for (const [name, url] of [
      ['getOperator', '/operators/'], ['getStation', '/stations/'], ['getPile', '/piles/'],
      ['getGun', '/guns/'], ['getChangeRequest', '/asset-change-requests/']
    ]) {
      assert.deepEqual(await assets[name](deviceId), item)
      assert.equal(calls.pop(), url + deviceId)
    }
  } finally {
    http.defaults.adapter = previous
  }
})

test('A writes share the transport, body, CSRF and unwrapped returned record', async () => {
  const previous = http.defaults.adapter
  const calls = []
  const payload = { id: '9223372036854775807', status: 'APPLIED' }
  http.defaults.adapter = async (config) => {
    calls.push(config)
    const data = config.url === '/auth/csrf' ? { headerName: 'X-CSRF-TOKEN', token: 'test-token' } : payload
    return { data: { code: 'OK', data }, status: 200, headers: {}, config }
  }
  try {
    for (const [name, params, body, method, url] of [
      ['createOperator', [], { operatorCode: 'OP-A' }, 'post', '/operators'],
      ['updateOperator', ['1'], { enabled: false }, 'patch', '/operators/1'],
      ['createStation', [], { stationCode: 'STA-A' }, 'post', '/stations'],
      ['createPile', [], { stationId: '20' }, 'post', '/piles'],
      ['createGun', [], { pileId: '21' }, 'post', '/guns'],
      ['createAcceptance', ['21'], { acceptanceResult: 'PASS' }, 'post', '/piles/21/acceptances'],
      ['createChangeRequest', [], { targetType: 'PILE', targetId: '21' }, 'post', '/asset-change-requests'],
      ['reviewChangeRequest', ['22'], { decision: 'APPROVE' }, 'post', '/asset-change-requests/22/review']
    ]) {
      assert.deepEqual(await assets[name](...params, body), payload)
      const [csrf, write] = calls.splice(0)
      assert.equal(csrf.url, '/auth/csrf')
      assert.equal(write.url, url)
      assert.equal(write.method, method)
      assert.equal(write.baseURL, '/api')
      assert.deepEqual(JSON.parse(write.data), body)
      assert.equal(write.headers.get('X-CSRF-TOKEN'), 'test-token')
    }
    assert.deepEqual((await legacy.reviewChangeRequest('22', { decision: 'APPROVE' })).data.data, payload)
  } finally {
    http.defaults.adapter = previous
  }
})

test('A payload API preserves the server error envelope for page error messages', async () => {
  const previous = http.defaults.adapter
  const conflict = { response: { status: 409, data: { code: 'VERSION_CONFLICT', message: '设备档案已变更' } } }
  http.defaults.adapter = async (config) => {
    if (config.url === '/auth/csrf') {
      const data = { headerName: 'X-CSRF-TOKEN', token: 'test-token' }
      return { data: { code: 'OK', data }, status: 200, headers: {}, config }
    }
    throw conflict
  }
  try {
    await assert.rejects(assets.reviewChangeRequest('23', { decision: 'APPROVE' }), error => error === conflict)
  } finally {
    http.defaults.adapter = previous
  }
})
