<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search, Edit } from '@element-plus/icons-vue'
import {
  listKubernetesClusterCredential,
  testKubernetesConnection,
  type KubernetesClusterCredentialInfo,
} from '@/api/kubernetesClusterCredential'
import { listClusterEnvs } from '@/api/cluster'
import type { EnumOption } from '@/api/common'
import CredentialDialog from './components/CredentialDialog.vue'

const router = useRouter()

// ==================== 枚举选项 ====================
const envOptions = ref<EnumOption[]>([])

/** 环境 → el-tag 颜色，与集群管理页配色一致 */
const ENV_TAG: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
  prod: 'danger',
  test: 'success',
}

function envLabel(code?: string): string {
  if (!code) return '-'
  return envOptions.value.find((e) => e.code === code)?.description ?? code
}

// ==================== 列表数据 ====================
// K8s 集群数量是个位数到十几个，接口返回全量列表，搜索栏只做本地过滤
const loading = ref(false)
const list = ref<KubernetesClusterCredentialInfo[]>([])

const filter = reactive({
  clusterCode: '',
  env: undefined as string | undefined,
})

async function fetchData() {
  loading.value = true
  try {
    list.value = (await listKubernetesClusterCredential()) ?? []
  } catch (e) {
    ElMessage.error((e as Error)?.message || '凭证列表获取失败')
    list.value = []
  } finally {
    loading.value = false
  }
}

/** 本地过滤：集群编码包含、环境相等 */
const filteredList = computed(() => {
  const code = filter.clusterCode.trim().toLowerCase()
  return list.value.filter(
    (row) =>
      (!code || row.clusterCode.toLowerCase().includes(code)) &&
      (!filter.env || row.clusterEnv === filter.env),
  )
})

function resetFilter() {
  filter.clusterCode = ''
  filter.env = undefined
}

onMounted(async () => {
  try {
    envOptions.value = (await listClusterEnvs()) ?? []
  } catch (e) {
    ElMessage.error((e as Error)?.message || '环境选项获取失败')
  }
  fetchData()
})

// ==================== 弹框 ====================
const dialogVisible = ref(false)
const dialogRow = ref<KubernetesClusterCredentialInfo | null>(null)

/** 「配置」（未配置行）/「编辑」（已配置行）：打开同一个弹框，按 configured 区分标题与 token 必填 */
function openDialog(row: KubernetesClusterCredentialInfo) {
  dialogRow.value = row
  dialogVisible.value = true
}

function onSaved() {
  fetchData()
}

// ==================== 行级测试连接 ====================
/** 行级测试用库中已保存的凭证（只传 clusterCode + 库中 verifySsl），不刷新列表：测试接口不写库 */
const testingCode = ref<string | null>(null)

async function handleRowTest(row: KubernetesClusterCredentialInfo) {
  testingCode.value = row.clusterCode
  try {
    const res = await testKubernetesConnection({
      clusterCode: row.clusterCode,
      verifySsl: row.verifySsl ?? true,
    })
    if (res.success) {
      ElMessage.success(`${row.clusterCode} 连接成功 ${res.serverVersion ?? ''}（${res.costMs}ms）`)
    } else {
      ElMessage.error({
        message: `${row.clusterCode}：${res.message}`,
        duration: 8000,
        showClose: true,
      })
    }
  } catch (e) {
    ElMessage.error((e as Error)?.message || '连接测试请求失败')
  } finally {
    testingCode.value = null
  }
}

/** 点击集群编码 → 跳转「应用集群管理」并按 clusterCode 预过滤 */
function goRelation(clusterCode: string) {
  router.push({ path: '/app-kubernetes-cluster', query: { clusterCode } })
}
</script>

<template>
  <div class="credential-list">
    <div class="list-header">
      <h3 class="title">K8s 集群凭证</h3>
      <div class="header-tip">
        为 K8s 集群配置 API Server 地址与访问 Token；保存前会先测试连接，测试通过才会落库。Token
        不会回显明文。
      </div>
    </div>

    <div class="search-bar">
      <el-input
        v-model="filter.clusterCode"
        placeholder="集群编码"
        clearable
        class="search-input"
      />
      <el-select v-model="filter.env" placeholder="环境" clearable class="search-select">
        <el-option v-for="e in envOptions" :key="e.code" :label="e.description" :value="e.code" />
      </el-select>
      <el-button :icon="Search" @click="resetFilter">重置</el-button>
    </div>

    <el-table
      v-loading="loading"
      :data="filteredList"
      border
      stripe
      style="width: 100%"
      empty-text="暂无 K8s 集群"
    >
      <el-table-column label="集群编码" prop="clusterCode" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link type="primary" underline="never" @click="goRelation(row.clusterCode)">
            {{ row.clusterCode }}
          </el-link>
        </template>
      </el-table-column>
      <el-table-column label="环境" prop="clusterEnv" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="ENV_TAG[row.clusterEnv] ?? 'info'" size="small" effect="dark">
            {{ envLabel(row.clusterEnv) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" prop="configured" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="row.configured ? 'success' : 'info'" size="small">
            {{ row.configured ? '已配置' : '未配置' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="API Server" prop="apiServerUrl" min-width="240" show-overflow-tooltip>
        <template #default="{ row }">{{ row.apiServerUrl || '-' }}</template>
      </el-table-column>
      <el-table-column label="Token" prop="tokenMasked" width="110" align="center">
        <template #default="{ row }">{{ row.tokenMasked || '-' }}</template>
      </el-table-column>
      <el-table-column label="校验证书" width="90" align="center">
        <template #default="{ row }">
          <span v-if="row.configured">{{ row.verifySsl ? '是' : '否' }}</span>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="版本" prop="serverVersion" width="110" align="center">
        <template #default="{ row }">{{ row.serverVersion || '-' }}</template>
      </el-table-column>
      <el-table-column label="上次验证" prop="lastCheckTime" min-width="170">
        <template #default="{ row }">{{ row.lastCheckTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="170" fixed="right">
        <template #default="{ row }">
          <template v-if="row.configured">
            <el-button link type="primary" :icon="Edit" @click="openDialog(row)">编辑</el-button>
            <el-button
              link
              type="primary"
              :loading="testingCode === row.clusterCode"
              :disabled="testingCode !== null && testingCode !== row.clusterCode"
              @click="handleRowTest(row)"
              >测试连接</el-button
            >
          </template>
          <el-button v-else link type="primary" @click="openDialog(row)">配置</el-button>
        </template>
      </el-table-column>
    </el-table>

    <CredentialDialog v-if="dialogRow" v-model="dialogVisible" :row="dialogRow" @saved="onSaved" />
  </div>
</template>

<style scoped>
.credential-list {
  padding: 16px 20px;
}
.list-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
  gap: 16px;
}
.title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  white-space: nowrap;
}
.header-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.search-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.search-input {
  width: 220px;
}
.search-select {
  width: 160px;
}
</style>
