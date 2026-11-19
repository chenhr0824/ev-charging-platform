import http from './http.js'

export const login = (username, password) => http.post('/auth/login', { username, password })
export const getCurrentActor = () => http.get('/me')
export const logout = () => http.post('/auth/logout', {})
