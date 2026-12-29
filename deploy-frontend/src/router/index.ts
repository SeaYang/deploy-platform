import { createRouter, createWebHistory } from 'vue-router'
import { getAccount } from '@/utils/auth'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      // 登录页：独立路由，不套布局壳（无顶栏 / 侧栏）
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true },
    },
    {
      // 主布局：顶部栏 + 左侧菜单栏 + 右侧内容区，业务页面均作为其子路由
      path: '/',
      component: () => import('@/layouts/DefaultLayout.vue'),
      redirect: '/app',
      children: [
        {
          // 应用管理（后台配置）：只新增、查询
          path: 'app',
          name: 'app',
          component: () => import('@/views/app/AppList.vue'),
        },
        {
          // 集群管理（后台配置）：只新增、查询
          path: 'cluster',
          name: 'cluster',
          component: () => import('@/views/cluster/ClusterList.vue'),
        },
        {
          // 应用集群管理（后台配置）：部署规格增删改查，支持 ?appName= / ?clusterCode= 预过滤
          path: 'app-kubernetes-cluster',
          name: 'app-kubernetes-cluster',
          component: () => import('@/views/app-kubernetes-cluster/AppKubernetesClusterList.vue'),
        },
        {
          // K8s 集群凭证（后台配置）：为 K8s 集群配置 API Server 地址与 Token，保存前强制测试连接
          path: 'kubernetes-cluster-credential',
          name: 'kubernetes-cluster-credential',
          component: () =>
            import('@/views/kubernetes-cluster-credential/KubernetesClusterCredentialList.vue'),
        },
        {
          // 定时任务（后台配置）：基于 cron_job 表自研调度，任务增删改 / 启停 / 手动触发 / 停止 / 执行日志
          path: 'cron-job',
          name: 'cron-job',
          component: () => import('@/views/cron-job/CronJobList.vue'),
        },
      ],
    },
    {
      // 404 兜底：独立路由，不套布局壳
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('@/views/NotFoundView.vue'),
      meta: { public: true },
    },
  ],
})

/**
 * 全局前置守卫：登录态判断（主机制）。
 *
 * - 未登录访问受保护页面 → 跳登录页，并携带 redirect 回跳地址；
 * - 已登录访问登录页 → 直接回首页（/app），避免重复登录。
 *
 * 请求拦截器（src/utils/request.ts）作为兜底：后端返回 code=401 时同样清账号并跳登录页。
 */
router.beforeEach((to) => {
  const account = getAccount()
  if (!to.meta.public && !account) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (to.name === 'login' && account) {
    return { path: '/' }
  }
})

export default router
