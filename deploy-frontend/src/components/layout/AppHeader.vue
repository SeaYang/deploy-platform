<script setup lang="ts">
import { Fold, Expand } from '@element-plus/icons-vue'

defineProps<{ isCollapse: boolean }>()
const emit = defineEmits<{ (e: 'toggle-collapse'): void }>()
</script>

<template>
  <el-header height="60px" class="app-header">
    <div class="header-left">
      <el-icon class="collapse-icon" @click="emit('toggle-collapse')">
        <Fold v-if="!isCollapse" />
        <Expand v-else />
      </el-icon>
    </div>
  </el-header>
</template>

<style scoped>
.app-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background-color: #fff;
  color: var(--el-text-color-primary);
  padding: 0 20px;
  /* 白底与主内容区的分界线 */
  border-bottom: 1px solid var(--el-border-color-light);
}

.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.collapse-icon {
  font-size: 20px;
  cursor: pointer;
}

.collapse-icon:hover {
  color: var(--el-color-primary);
}
</style>
