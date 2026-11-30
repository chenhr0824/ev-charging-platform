// Invert the GCJ-02 offset for the station directory before placing a WGS84 marker.
function offset(lon, lat) {
  const x = lon - 105, y = lat - 35, pi = Math.PI
  const wave = n => Math.sin(n * pi)
  const shared = (20 * wave(6*x) + 20 * wave(2*x)) * 2/3
  let dy = -100 + 2*x + 3*y + .2*y*y + .1*x*y + .2*Math.sqrt(Math.abs(x)) + shared
  dy += (20*wave(y) + 40*wave(y/3) + 160*wave(y/12) + 320*wave(y/30))*2/3
  let dx = 300 + x + 2*y + .1*x*x + .1*x*y + .1*Math.sqrt(Math.abs(x)) + shared
  dx += (20*wave(x) + 40*wave(x/3) + 150*wave(x/12) + 300*wave(x/30))*2/3
  const rad = lat*pi/180, a=6378245, e=.006693421622965943
  const m=1-e*Math.sin(rad)**2
  return [dx*180*Math.sqrt(m)/(a*Math.cos(rad)*pi),dy*180*m**1.5/(a*(1-e)*pi)]
}
export function projectStation(station) {
  const lon=Number(station.longitude), lat=Number(station.latitude)
  let x=lon, y=lat
  if(lon>72 && lon<138 && lat>0.83 && lat<56) {
    for(let i=0;i<3;i++){const [dx,dy]=offset(x,y); x=lon-dx; y=lat-dy}
  }
  const latitude = Math.max(-85.0511, Math.min(85.0511, y)) * Math.PI / 180
  return { station, x: (x + 180) / 360, y: (1 - Math.asinh(Math.tan(latitude)) / Math.PI) / 2 }
}

// Tiles and markers share the same Web Mercator viewport.
export function stationOverview(stations, width, height, camera = null) {
  const points = stations.filter(s => [s.latitude, s.longitude].every(v =>
    v != null && v !== '' && Number.isFinite(Number(v))) &&
    Math.abs(Number(s.latitude)) <= 90 && Math.abs(Number(s.longitude)) <= 180).map(projectStation)
  if (!points.length || !width || !height) return { tiles: [], markers: [] }
  const xs = points.map(p => p.x), ys = points.map(p => p.y)
  const xmin = Math.min(...xs), xmax = Math.max(...xs), ymin = Math.min(...ys), ymax = Math.max(...ys)
  const fitScale = Math.max(256, Math.min(256 * 2 ** 16,
    Math.max(1, width - 88) / (xmax - xmin), Math.max(1, height - 96) / (ymax - ymin)))
  const scale = camera?.scale ?? fitScale
  const cx = camera?.x ?? (xmin + xmax) / 2
  const cy = camera?.y ?? (ymin + ymax) / 2
  const zoom = Math.floor(Math.log2(scale / 256))
  const count = 2 ** zoom, size = scale / count
  const left = cx * scale - width / 2
  const top = cy * scale - height / 2
  const tiles = []
  for (let y = Math.max(0, Math.floor(top / size)); y < Math.min(count, Math.ceil((top + height) / size)); y++) {
    for (let x = Math.floor(left / size); x < Math.ceil((left + width) / size); x++) {
      const column = ((x % count) + count) % count
      tiles.push({ key: [zoom,x,y].join("/"), url: `https://tile.openstreetmap.org/${zoom}/${column}/${y}.png`,
        left: x * size - left, top: y * size - top, size })
    }
  }
  const markers = points.map(p => ({ station: p.station, left: p.x * scale - left, top: p.y * scale - top }))
  return { tiles, markers, camera: { x: cx, y: cy, scale } }
}
