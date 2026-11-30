import { computed, ref } from 'vue'
import { getGun, getPile, listOperators, listStations, readAll } from '../../api/assetData.js'

function id(value) {
  return typeof value === 'string' && /^[1-9]\d*$/.test(value) ? value : ''
}

export function shanghaiInputTime(now = new Date()) {
  return new Date(now.getTime() + 8 * 60 * 60 * 1000).toISOString().slice(0, 19)
}

export function withShanghaiOffset(input) {
  return input ? (input.length === 16 ? input + ':00' : input) + '+08:00' : undefined
}

export function useOperationsScope() {
  const operators = ref([])
  const stations = ref([])
  const operatorId = ref('')
  const stationId = ref('')
  const visibleStations = computed(() => stations.value.filter(
    station => !operatorId.value || station.operatorId === operatorId.value
  ))
  const station = computed(() => stations.value.find(item => item.id === stationId.value))

  async function initialize(query, current) {
    const requestedGun = id(query.gunId || (query.targetType === 'GUN' ? query.targetId : ''))
    const requestedPile = id(query.pileId || (query.targetType === 'PILE' ? query.targetId : ''))
    const requestedStation = id(query.stationId)
    const requestedOperator = id(query.operatorId)
    const lookup = requestedGun && (!requestedStation || !requestedPile)
      ? getGun(requestedGun)
      : !requestedStation && requestedPile ? getPile(requestedPile) : null
    const [operatorRows, stationRows, item] = await Promise.all([
      readAll(listOperators), readAll(listStations), lookup
    ])
    if (!current()) return null
    operators.value = operatorRows
    stations.value = stationRows
    operatorId.value = operatorRows.some(row => row.id === requestedOperator) ? requestedOperator : ''
    const wantedStation = requestedStation || item?.stationId
    stationId.value = visibleStations.value.find(row => row.id === wantedStation)?.id
      ?? (wantedStation ? '' : visibleStations.value[0]?.id ?? '')
    return { pileId: requestedPile || item?.pileId, gunId: requestedGun }
  }

  function selectOperator(value) {
    operatorId.value = value
    if (!visibleStations.value.some(row => row.id === stationId.value)) {
      stationId.value = visibleStations.value[0]?.id ?? ''
    }
  }

  return { operators, operatorId, stationId, visibleStations, station, initialize, selectOperator }
}
