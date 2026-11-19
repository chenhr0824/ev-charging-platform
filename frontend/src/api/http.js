import axios from 'axios'

const apiBase = '/api'
const http = axios.create({ baseURL: apiBase, timeout: 8000, allowAbsoluteUrls: false })
let csrfRequest

function requestCsrf() {
  csrfRequest ??= http.get('/auth/csrf').then(({ data }) => data.data).finally(() => {
    csrfRequest = undefined
  })
  return csrfRequest
}

http.interceptors.request.use(async (config) => {
  if (config.baseURL !== apiBase || config.allowAbsoluteUrls !== false) {
    throw new Error('Shared API requests must use the same-origin /api base')
  }
  if (['post', 'put', 'patch', 'delete'].includes(config.method?.toLowerCase())) {
    const { headerName, token } = await requestCsrf()
    config.headers.set(headerName, token)
  }
  return config
})

http.interceptors.response.use(
  (response) => response,
  (error) => {
    const url = error.config?.url ?? ''
    const sessionProbe = url === '/me' || url === '/auth/csrf' || url.startsWith('/auth/login')
    if (error.response?.status === 401 && !sessionProbe && typeof window !== 'undefined') {
      window.dispatchEvent(new Event('ev:session-expired'))
    }
    return Promise.reject(error)
  }
)

export default http
