import { createRouter, createWebHistory } from 'vue-router'
import ConnectionView from '../views/ConnectionView.vue'

const moduleRoutes = import.meta.glob('./modules/*.js', { eager: true, import: 'default' })

export default createRouter({
  history: createWebHistory(),
  routes: [{ path: '/', component: ConnectionView }, ...Object.values(moduleRoutes).flat()]
})
