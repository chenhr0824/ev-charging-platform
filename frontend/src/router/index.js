import { createRouter, createWebHistory } from 'vue-router'
import ConnectionView from '../views/ConnectionView.vue'
import { restoreSession, signedInDestination } from '../session.js'

const moduleRoutes = import.meta.glob('./modules/*.js', { eager: true, import: 'default' })

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/connection', name: 'connection', component: ConnectionView, meta: { public: true, title: '开发联调' } },
    ...Object.values(moduleRoutes).flat(),
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('../views/NotFound.vue'), meta: { public: true, title: '页面不存在' } }
  ]
})

router.beforeEach(async (to) => {
  const currentActor = await restoreSession().catch(() => null)
  if (to.name === 'login' && currentActor) return signedInDestination(router, to.query.redirect)
  if (to.meta.public) return true
  if (!currentActor) return { name: 'login', query: { redirect: to.fullPath } }
  if (to.meta.permission && !(to.meta.anyPermissions ?? [to.meta.permission]).some(p => currentActor.permissions.includes(p))) {
    return { name: 'forbidden' }
  }
})

router.afterEach((to) => {
  document.title = to.meta.title
    ? `${to.meta.title} · 充电桩运营服务平台`
    : '充电桩运营服务平台'
})

export default router
