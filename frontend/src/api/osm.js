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
export function osmEmbed(station) {
  const lon=Number(station.longitude), lat=Number(station.latitude)
  let x=lon, y=lat
  if(lon>72 && lon<138 && lat>0.83 && lat<56) {
    for(let i=0;i<3;i++){const [dx,dy]=offset(x,y); x=lon-dx; y=lat-dy}
  }
  const params=new URLSearchParams({bbox:[x-.016,y-.009,x+.016,y+.009].join(','),layer:'mapnik',marker:[y,x].join(',')})
  return 'https://www.openstreetmap.org/export/embed.html?'+params
}
