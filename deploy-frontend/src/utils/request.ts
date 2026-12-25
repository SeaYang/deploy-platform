import axios from 'axios'
import router from '@/router'
import { clearAccount, getAccount } from '@/utils/auth'
import { UNAUTHORIZED_CODE } from '@/api/common'

/**
 * 全局 axios 实例。
 *
 * baseURL 默认为 /api，开发期由 vite.config.ts 的 server.proxy 转发到本地后端
 * （http://localhost:9001），从而规避浏览器跨域。生产环境可通过 VITE_API_BASE_URL
 * 指向后端网关地址。
 */
const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? '/api',
  timeout: 30000,
})

// 请求拦截：固定带上当前登录账号（x-user-id）——后端 @RequireLogin 的业务接口都以此判断登录态；
// 拿不到账号则兜底跳登录页。直接读 localStorage（经 auth.ts），不引入 Pinia 实例，避免循环依赖。
request.interceptors.request.use((config) => {
  const account = getAccount()
  if (account) {
    config.headers['x-user-id'] = account
  } else if (!config.url?.startsWith('/admin/')) {
    // 理论上路由守卫已拦截未登录场景；这里做一层防御性兜底。
    router.replace({ name: 'login' })
  }
  return config
})

// 响应拦截：直接返回后端统一封装体 Result<T>（{ code, message, data }）。
// 后端业务失败时 HTTP 状态仍为 200，需按 code 判断；其中 code=401 表示未登录 / 登录态失效，
// 此时清除本地账号并跳转登录页（登录页会通过 redirect 回到原页面）。
request.interceptors.response.use(
  (response) => {
    const res = response.data
    if (res && typeof res === 'object' && res.code === UNAUTHORIZED_CODE) {
      handleUnauthorized()
    }
    return res
  },
  (error) => {
    // 网关 / 代理层直接返回 HTTP 401 的情况，同样按未登录处理
    if (error?.response?.status === 401) {
      handleUnauthorized()
    }
    console.error('[request error]', error)
    return Promise.reject(error)
  },
)

/**
 * 登录态失效的统一处理：清除本地账号并跳转登录页。
 * 多个并发请求同时返回 401 时，router.replace 的重复调用是幂等的（同一目标）。
 */
function handleUnauthorized(): void {
  clearAccount()
  const current = router.currentRoute.value
  if (current.name === 'login') return
  router.replace({ name: 'login', query: { redirect: current.fullPath } })
}

export default request
