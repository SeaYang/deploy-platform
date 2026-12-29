<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

defineProps<{ isCollapse: boolean }>()

const route = useRoute()
const router = useRouter()

/**
 * 菜单项：index 与路由路径保持一致，便于高亮与跳转。
 * 顶层菜单：后台配置（含应用管理 / 集群管理 / 应用集群管理 / K8s 集群凭证 / 定时任务）。
 */
interface MenuItem {
  index: string
  title: string
  icon: string
  children?: MenuItem[]
}

const menus: MenuItem[] = [
  {
    index: '/config',
    title: '后台配置',
    icon: 'Setting',
    children: [
      { index: '/app', title: '应用管理', icon: '' },
      { index: '/cluster', title: '集群管理', icon: '' },
      { index: '/app-kubernetes-cluster', title: '应用集群管理', icon: '' },
      { index: '/kubernetes-cluster-credential', title: 'K8s 集群凭证', icon: '' },
      { index: '/cron-job', title: '定时任务', icon: '' },
    ],
  },
]

/**
 * 根据当前路由路径计算高亮的菜单 index。
 * 子菜单项（如 /app）需作为 default-active，父分组由 el-menu 自动展开高亮。
 */
const activeMenu = computed(() => route.path)

const handleMenuSelect = (index: string) => {
  router.push(index)
}
</script>

<template>
  <el-aside class="side-aside" :width="isCollapse ? '64px' : '200px'">
    <div
      class="aside-title"
      :class="{ 'is-collapse': isCollapse }"
      title="返回应用管理"
      @click="router.push('/app')"
    >
      <span v-if="!isCollapse">发布平台</span>
      <span v-else>发布</span>
    </div>
    <el-menu
      :collapse="isCollapse"
      :collapse-transition="false"
      :default-active="activeMenu"
      :default-openeds="['/config']"
      @select="handleMenuSelect"
    >
      <template v-for="item in menus" :key="item.index">
        <!-- 有子菜单：渲染为可展开分组 -->
        <el-sub-menu v-if="item.children?.length" :index="item.index">
          <template #title>
            <el-icon><component :is="item.icon" /></el-icon>
            <span>{{ item.title }}</span>
          </template>
          <el-menu-item v-for="child in item.children" :key="child.index" :index="child.index">
            <template #title>{{ child.title }}</template>
          </el-menu-item>
        </el-sub-menu>
        <!-- 无子菜单：普通菜单项 -->
        <el-menu-item v-else :index="item.index">
          <el-icon><component :is="item.icon" /></el-icon>
          <template #title>{{ item.title }}</template>
        </el-menu-item>
      </template>
    </el-menu>
  </el-aside>
</template>

<style scoped>
.side-aside {
  height: 100%;
  overflow: hidden;
  background: #fff;
  display: flex;
  flex-direction: column;
  border-right: 1px solid var(--el-border-color-light);
}

.aside-title {
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  font-weight: bold;
  color: var(--el-text-color-primary);
  border-bottom: 1px solid var(--el-border-color-light);
  white-space: nowrap;
  overflow: hidden;
  cursor: pointer;
  user-select: none;
  transition: color 0.2s;
}

.aside-title:hover {
  color: var(--el-color-primary);
}

/* 折叠态：侧栏只有 64px 宽，需缩小字号避免溢出 */
.aside-title.is-collapse {
  font-size: 15px;
}

.side-aside :deep(.el-menu) {
  background: #fff;
  border-right: none;
  flex: 1;
  overflow-y: auto;
}
</style>
