import { createRouter, createWebHistory } from 'vue-router'
import ConnectionView from '../views/ConnectionView.vue'
import { bootState, restoreSession, setBootState, signedInDestination } from '../session.js'

const moduleRoutes = import.meta.glob('./modules/*.js', { eager: true, import: 'default' })

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/connection', name: 'connection', component: ConnectionView, meta: { public: true, title: '开发联调' } },
    ...Object.values(moduleRoutes).flat(),
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('../views/membership/NotFoundView.vue'), meta: { public: true, title: '页面不存在' } }
  ]
})

router.beforeEach(async (to) => {
  let currentActor
  try {
    currentActor = await restoreSession()
  } catch {
    if (bootState.value !== 'ready') setBootState('error')
    return false
  }
  if (to.name === 'login' && currentActor) return signedInDestination(router, to.query.redirect)
  if (to.meta.public) return true
  if (!currentActor) return { name: 'login', query: { redirect: to.fullPath } }
  const required = to.meta.permission ?? (to.path === '/billing/summary' ? 'billing:manage' : null)
  if (required && !currentActor.permissions.includes(required)) {
    return { name: 'forbidden' }
  }
})

router.afterEach((to, from, failure) => {
  if (failure) return
  setBootState('ready')
  document.title = to.meta.title
    ? `${to.meta.title} · 充电桩运营服务平台`
    : '充电桩运营服务平台'
})

export default router
