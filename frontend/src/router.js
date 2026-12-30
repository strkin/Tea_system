import { createRouter, createWebHashHistory } from 'vue-router'
import Login from './views/Login.vue'
import ForgotPassword from './views/ForgotPassword.vue'
import Admin from './views/Admin.vue'
import Customer from './views/Customer.vue'
import Messages from './views/Messages.vue'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', redirect: '/login' },
    { path: '/login', component: Login },
    { path: '/forgot-password', component: ForgotPassword },
    { path: '/admin', component: Admin, meta: { role: 'STAFF' } },
    { path: '/admin/messages', component: Messages, meta: { role: 'STAFF' } },
    { path: '/customer', component: Customer, meta: { role: 'CUSTOMER' } },
    { path: '/customer/messages', component: Messages, meta: { role: 'CUSTOMER' } }
  ]
})

router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('tea_token')
  const role = localStorage.getItem('tea_role')
  if (to.path === '/login' || to.path === '/forgot-password') return next()
  if (!token) return next('/login')
  if (to.meta.role === 'STAFF' && role === 'CUSTOMER') return next('/customer')
  if (to.meta.role === 'CUSTOMER' && role !== 'CUSTOMER') return next('/admin')
  next()
})

export default router
