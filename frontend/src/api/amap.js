let loading

export function loadAmap() {
  if (window.AMap?.Map) return Promise.resolve(window.AMap)
  if (loading) return loading
  const key = import.meta.env.VITE_AMAP_KEY
  if (!key) return Promise.reject(new Error('未配置高德 Web Key，当前显示站点坐标图。'))
  loading = new Promise((resolve, reject) => {
    window._AMapSecurityConfig = { securityJsCode: import.meta.env.VITE_AMAP_SECURITY_CODE }
    const script = document.createElement('script')
    const timer = setTimeout(() => fail(), 10000)
    function fail() {
      clearTimeout(timer)
      script.remove()
      delete window.evStationMapReady
      reject(new Error('高德地图加载失败，请检查网络和 Web Key。'))
    }
    window.evStationMapReady = () => {
      clearTimeout(timer)
      delete window.evStationMapReady
      resolve(window.AMap)
    }
    script.onerror = fail
    script.src = 'https://webapi.amap.com/maps?' + new URLSearchParams({
      v: '2.0', key, callback: 'evStationMapReady'
    })
    document.head.appendChild(script)
  }).catch(error => { loading = undefined; throw error })
  return loading
}
