<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()

function goHome() {
  router.push('/app')
}
</script>

<template>
  <div class="not-found">
    <div class="not-found__code">404</div>
    <div class="not-found__title">页面不存在</div>
    <div class="not-found__desc">抱歉，您访问的页面走丢了。</div>
    <el-button type="primary" @click="goHome">返回应用管理</el-button>
  </div>
</template>

<style scoped>
.not-found {
  height: 100vh;
  width: 100vw;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 16px;
  background: #fff;
}

.not-found__code {
  font-size: 120px;
  font-weight: bold;
  line-height: 1;
  color: var(--el-color-primary);
}

.not-found__title {
  font-size: 24px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.not-found__desc {
  font-size: 14px;
  color: var(--el-text-color-secondary);
  margin-bottom: 8px;
}
</style>
