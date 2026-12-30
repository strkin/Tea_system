import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from './router'

const api = axios.create({ baseURL: '/api', timeout: 20000 })

api.interceptors.request.use(config => {
  const token = localStorage.getItem('tea_token')
  if (token) config.headers.Authorization = 'Bearer ' + token
  return config
})

api.interceptors.response.use(
  res => {
    const body = res.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 0) return body.data
      if (body.code === 401) {
        localStorage.removeItem('tea_token')
        router.push('/login')
      }
      if (body.code === 422) {
        // 消息内容审核未通过：不弹普通错误提示，交由调用方弹出“审核警告”
        const err = new Error(body.message || '内容审核未通过')
        err.code = 422
        err.moderated = true
        return Promise.reject(err)
      }
      if (!res.config?.silent) ElMessage.error(body.message || '请求失败')
      return Promise.reject(new Error(body.message || '请求失败'))
    }
    return body
  },
  err => {
    const msg = err?.response?.data?.message || err.message || '网络异常'
    if (!err?.config?.silent) ElMessage.error(msg)
    return Promise.reject(err)
  }
)

export default api
