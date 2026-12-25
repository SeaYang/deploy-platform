import { createRouter, createWebHistory } from 'vue-router'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      // 主布局：顶部栏 + 左侧菜单栏 + 右侧内容区，业务页面均作为其子路由
      path: '/',
      component: () => import('@/layouts/DefaultLayout.vue'),
      redirect: '/home',
      children: [
        {
          path: 'home',
          name: 'home',
          component: () => import('@/views/home/HomeView.vue'),
        },
        {
          path: 'deploy-record',
          name: 'deploy-record',
          component: () => import('@/views/deploy-record/DeployRecordView.vue'),
        },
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
      ],
    },
    {
      // 404 兜底：独立路由，不套布局壳
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('@/views/NotFoundView.vue'),
    },
  ],
})

export default router
