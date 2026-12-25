<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Edit, Delete } from '@element-plus/icons-vue'
import {
  pageAppKubernetesCluster,
  createAppKubernetesCluster,
  updateAppKubernetesCluster,
  deleteAppKubernetesCluster,
  type AppKubernetesClusterInfo,
  type AppKubernetesClusterQuery,
} from '@/api/appKubernetesCluster'
import { listAppOptions, type AppInfo } from '@/api/app'
import { listClusterOptions, listClusterEnvs, type ClusterInfo } from '@/api/cluster'
import type { EnumOption } from '@/api/common'

const route = useRoute()
const router = useRouter()

// ==================== 下拉选项 ====================
const appOptions = ref<AppInfo[]>([])
/** 全部集群（含类型），用于按编码回显集群信息 */
const allClusterOptions = ref<ClusterInfo[]>([])
/** 仅 K8s 集群：新增关联时的可选目标（决策 R3：只允许 kubernetes 类型） */
const k8sClusterOptions = ref<ClusterInfo[]>([])
const envOptions = ref<EnumOption[]>([])

const ENV_TAG: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
  prod: 'danger',
  test: 'success',
}

function envLabel(code?: string): string {
  if (!code) return '-'
  return envOptions.value.find((e) => e.code === code)?.description ?? code
}

async function loadOptions() {
  try {
    const [apps, allClusters, k8sClusters, envs] = await Promise.all([
      listAppOptions(),
      listClusterOptions(),
      listClusterOptions('kubernetes'),
      listClusterEnvs(),
    ])
    appOptions.value = apps ?? []
    allClusterOptions.value = allClusters ?? []
    k8sClusterOptions.value = k8sClusters ?? []
    envOptions.value = envs ?? []
  } catch (e) {
    ElMessage.error((e as Error)?.message || '下拉选项获取失败')
  }
}

// ==================== 列表数据 ====================
const loading = ref(false)
const list = ref<AppKubernetesClusterInfo[]>([])
const total = ref(0)

const query = reactive<AppKubernetesClusterQuery>({
  appName: undefined,
  clusterCode: undefined,
  env: undefined,
  pageNum: 1,
  pageSize: 15,
})

/**
 * 从路由 query 读取预过滤条件（由应用管理 / 集群管理页跳转带入）。
 * query 变化时同步到筛选条件并刷新（如从「部署规格」链接再次跳入）。
 */
function applyRouteQuery() {
  const appName = typeof route.query.appName === 'string' ? route.query.appName : undefined
  const clusterCode =
    typeof route.query.clusterCode === 'string' ? route.query.clusterCode : undefined
  query.appName = appName
  query.clusterCode = clusterCode
}

watch(
  () => route.query,
  () => {
    applyRouteQuery()
    query.pageNum = 1
    fetchData()
  },
)

async function fetchData() {
  loading.value = true
  try {
    const res = await pageAppKubernetesCluster(query)
    list.value = res.records ?? []
    total.value = res.total ?? 0
  } catch (e) {
    ElMessage.error((e as Error)?.message || '部署规格列表获取失败')
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  query.pageNum = 1
  fetchData()
}

function handleReset() {
  query.appName = undefined
  query.clusterCode = undefined
  query.env = undefined
  // URL 上带预过滤参数时，只做路由跳转：route.query 变化会触发上面的 watch，
  // 由它同步筛选条件并刷新，避免这里与 watch 各发一次请求
  if (route.query.appName || route.query.clusterCode) {
    router.replace({ path: route.path })
    return
  }
  handleSearch()
}

function handlePageChange() {
  fetchData()
}

function handleSizeChange() {
  query.pageNum = 1
  fetchData()
}

/** 筛选栏是否带有预过滤 / 已选条件，用于显示「清除筛选」 */
const hasFilter = computed(() => !!(query.appName || query.clusterCode || query.env))

/** 当前筛选的应用名提示（来自跳转时显示，便于用户理解列表为何被过滤） */
const filterTip = computed(() => {
  if (query.appName && query.clusterCode)
    return `应用「${query.appName}」在集群「${query.clusterCode}」上的部署规格`
  if (query.appName) return `应用「${query.appName}」的部署规格`
  if (query.clusterCode) return `集群「${query.clusterCode}」上部署的应用`
  return ''
})

onMounted(() => {
  loadOptions()
  applyRouteQuery()
  fetchData()
})

// ==================== K8s Quantity 校验 ====================
/**
 * 与后端 QuantityUtil 一致的基本格式校验（不做数值换算）。
 * 语法：<signedNumber><suffix>，suffix 为二进制(Ki~Ei) / 十进制指数(e/E) / 十进制 SI(n u m k M G T P E) 三选一。
 */
const QUANTITY_PATTERN = /^[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+|[KMGTPE]i|[numkKMGTPE])?$/

function validateQuantity(_rule: unknown, value: string, callback: (err?: Error) => void) {
  const v = (value ?? '').trim()
  if (!v) {
    callback(new Error('不能为空'))
    return
  }
  if (!QUANTITY_PATTERN.test(v)) {
    callback(new Error('K8s Quantity 格式不合法，如 500m、2、512Mi、2Gi'))
    return
  }
  callback()
}

// ==================== 新增 / 修改弹框 ====================
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const submitting = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  id: undefined as number | undefined,
  appName: '',
  clusterCode: '',
  requestsCpu: '500m',
  requestsMemory: '512Mi',
  limitsCpu: '2',
  limitsMemory: '2Gi',
  replicas: 1,
})

const rules: FormRules = {
  appName: [{ required: true, message: '请选择应用', trigger: 'change' }],
  clusterCode: [{ required: true, message: '请选择 K8s 集群', trigger: 'change' }],
  requestsCpu: [{ required: true, validator: validateQuantity, trigger: 'blur' }],
  requestsMemory: [{ required: true, validator: validateQuantity, trigger: 'blur' }],
  limitsCpu: [{ required: true, validator: validateQuantity, trigger: 'blur' }],
  limitsMemory: [{ required: true, validator: validateQuantity, trigger: 'blur' }],
  replicas: [{ required: true, message: '请输入副本数', trigger: 'blur' }],
}

function resetForm() {
  form.id = undefined
  form.appName = ''
  form.clusterCode = ''
  form.requestsCpu = '500m'
  form.requestsMemory = '512Mi'
  form.limitsCpu = '2'
  form.limitsMemory = '2Gi'
  form.replicas = 1
}

function openCreate() {
  resetForm()
  // 从列表筛选条件带入默认值，减少重复选择
  if (query.appName && appOptions.value.some((a) => a.appName === query.appName)) {
    form.appName = query.appName
  }
  if (query.clusterCode && k8sClusterOptions.value.some((c) => c.code === query.clusterCode)) {
    form.clusterCode = query.clusterCode
  }
  dialogMode.value = 'create'
  dialogVisible.value = true
}

function openEdit(row: AppKubernetesClusterInfo) {
  resetForm()
  dialogMode.value = 'edit'
  form.id = row.id
  form.appName = row.appName
  form.clusterCode = row.clusterCode
  form.requestsCpu = row.requestsCpu
  form.requestsMemory = row.requestsMemory
  form.limitsCpu = row.limitsCpu
  form.limitsMemory = row.limitsMemory
  form.replicas = row.replicas
  dialogVisible.value = true
}

async function submitForm() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const spec = {
      requestsCpu: form.requestsCpu.trim(),
      requestsMemory: form.requestsMemory.trim(),
      limitsCpu: form.limitsCpu.trim(),
      limitsMemory: form.limitsMemory.trim(),
      replicas: form.replicas,
    }
    if (dialogMode.value === 'create') {
      await createAppKubernetesCluster({
        appName: form.appName,
        clusterCode: form.clusterCode,
        ...spec,
      })
      ElMessage.success('新增成功')
    } else {
      await updateAppKubernetesCluster({ id: form.id!, ...spec })
      ElMessage.success('修改成功，仅影响之后创建的发布单')
    }
    dialogVisible.value = false
    fetchData()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '保存失败')
  } finally {
    submitting.value = false
  }
}

// ==================== 解除关联 ====================
async function handleDelete(row: AppKubernetesClusterInfo) {
  try {
    await ElMessageBox.confirm(
      `确定要解除应用「${row.appName}」与集群「${row.clusterCode}」的关联吗？解除后该部署目标不再可用，同一应用与集群可重新绑定。`,
      '解除关联',
      { type: 'warning', confirmButtonText: '解除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteAppKubernetesCluster(row.id)
    ElMessage.success('已解除关联')
    fetchData()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '解除关联失败')
  }
}

/** 快捷：只看该应用的部署规格 */
function filterByApp(appName: string) {
  query.appName = appName
  query.clusterCode = undefined
  handleSearch()
}

/** 快捷：只看该集群上的部署规格 */
function filterByCluster(clusterCode: string) {
  query.clusterCode = clusterCode
  query.appName = undefined
  handleSearch()
}
</script>

<template>
  <div class="relation-list">
    <div class="list-header">
      <h3 class="title">应用集群管理</h3>
      <div class="header-tip">
        应用在 K8s 集群上的部署规格（requests / limits /
        replicas）。修改只影响之后创建的发布单，进行中的发布使用建单时的快照。
      </div>
    </div>

    <div class="search-bar">
      <el-select
        v-model="query.appName"
        placeholder="应用"
        clearable
        filterable
        class="search-select"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <el-option v-for="a in appOptions" :key="a.id" :label="a.appName" :value="a.appName" />
      </el-select>
      <el-select
        v-model="query.clusterCode"
        placeholder="集群"
        clearable
        filterable
        class="search-select"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <el-option v-for="c in allClusterOptions" :key="c.id" :label="c.code" :value="c.code" />
      </el-select>
      <el-select
        v-model="query.env"
        placeholder="环境"
        clearable
        class="search-select"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <el-option v-for="e in envOptions" :key="e.code" :label="e.description" :value="e.code" />
      </el-select>
      <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
      <el-button v-if="hasFilter" :icon="Delete" @click="handleReset">清除筛选</el-button>
      <el-button type="primary" :icon="Plus" class="create-btn" @click="openCreate"
        >新增部署规格</el-button
      >
    </div>

    <el-alert
      v-if="filterTip"
      :title="filterTip"
      type="info"
      :closable="false"
      class="filter-tip"
    />

    <el-table
      v-loading="loading"
      :data="list"
      border
      stripe
      style="width: 100%"
      empty-text="暂无部署规格"
    >
      <el-table-column label="ID" prop="id" width="80" />
      <el-table-column label="应用" prop="appName" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link type="primary" underline="never" @click="filterByApp(row.appName)">
            {{ row.appName }}
          </el-link>
        </template>
      </el-table-column>
      <el-table-column label="集群" prop="clusterCode" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link type="primary" underline="never" @click="filterByCluster(row.clusterCode)">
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
      <el-table-column label="CPU 请求" prop="requestsCpu" width="100" align="center" />
      <el-table-column label="CPU 上限" prop="limitsCpu" width="100" align="center" />
      <el-table-column label="内存请求" prop="requestsMemory" width="110" align="center" />
      <el-table-column label="内存上限" prop="limitsMemory" width="110" align="center" />
      <el-table-column label="副本数" prop="replicas" width="80" align="center" />
      <el-table-column label="更新时间" prop="updateTime" min-width="170">
        <template #default="{ row }">{{ row.updateTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" :icon="Edit" @click="openEdit(row)">修改</el-button>
          <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">解除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pagination">
      <el-pagination
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :total="total"
        :page-sizes="[15, 30, 50, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </div>

    <!-- 新增 / 修改弹框 -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新增部署规格' : '修改部署规格'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="应用" prop="appName">
          <el-select
            v-model="form.appName"
            :disabled="dialogMode === 'edit'"
            filterable
            placeholder="选择应用"
            style="width: 100%"
          >
            <el-option v-for="a in appOptions" :key="a.id" :label="a.appName" :value="a.appName" />
          </el-select>
        </el-form-item>
        <el-form-item label="K8s 集群" prop="clusterCode">
          <el-select
            v-model="form.clusterCode"
            :disabled="dialogMode === 'edit'"
            filterable
            placeholder="选择 K8s 集群"
            style="width: 100%"
          >
            <el-option v-for="c in k8sClusterOptions" :key="c.id" :label="c.code" :value="c.code">
              <span>{{ c.code }}</span>
              <el-tag :type="ENV_TAG[c.env] ?? 'info'" size="small" class="cluster-env-tag">
                {{ envLabel(c.env) }}
              </el-tag>
            </el-option>
          </el-select>
          <div class="form-tip">只有 kubernetes 类型的集群可绑定</div>
        </el-form-item>
        <el-divider content-position="left">部署规格</el-divider>
        <el-form-item label="CPU 请求" prop="requestsCpu">
          <el-input v-model="form.requestsCpu" placeholder="如 500m、2" style="width: 180px" />
        </el-form-item>
        <el-form-item label="内存请求" prop="requestsMemory">
          <el-input v-model="form.requestsMemory" placeholder="如 512Mi" style="width: 180px" />
        </el-form-item>
        <el-form-item label="CPU 上限" prop="limitsCpu">
          <el-input v-model="form.limitsCpu" placeholder="如 2、1000m" style="width: 180px" />
        </el-form-item>
        <el-form-item label="内存上限" prop="limitsMemory">
          <el-input v-model="form.limitsMemory" placeholder="如 2Gi" style="width: 180px" />
        </el-form-item>
        <el-form-item label="副本数" prop="replicas">
          <el-input-number v-model="form.replicas" :min="0" :max="1000" :step="1" />
          <span class="form-tip"
            >执行器固定发布到集群的 default namespace，工作负载名 = 应用名</span
          >
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.relation-list {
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
.search-select {
  width: 200px;
}
.create-btn {
  margin-left: auto;
}
.filter-tip {
  margin-bottom: 12px;
}
.pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.form-tip {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
}
.cluster-env-tag {
  margin-left: 8px;
}
</style>
