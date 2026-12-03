import axios from 'axios'
import { ElMessage } from 'element-plus'

/** 统一请求：自动带 JWT；后端 Result.code !== 0 或 401 时在这里处理。 */
const http = axios.create({
  baseURL: '/',
  timeout: 20000
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (res) => {
    if (res.config.responseType === 'blob') {
      return res
    }
    const body = res.data
    if (body && typeof body.code === 'number' && body.code !== 0) {
      if (!res.config.silent) ElMessage.error(body.message || '请求失败')
      const error=new Error(body.message);error.handled=true;return Promise.reject(error)
    }
    return body
  },
  (err) => {
    const status = err.response?.status
    const msg = err.response?.data?.message || err.message || '网络错误'
    if (status === 401) {
      localStorage.removeItem('token')
      localStorage.removeItem('user')
      if (!location.hash.includes('/login') && !location.pathname.includes('/login')) {
        location.href = '/login'
      }
    } else if (!err.config?.silent) {
      ElMessage.error(msg)
    }
    err.handled=true
    return Promise.reject(err)
  }
)

export default http
