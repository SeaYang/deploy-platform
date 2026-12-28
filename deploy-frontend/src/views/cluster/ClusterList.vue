<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Link } from '@element-plus/icons-vue'
import {
  pageCluster,
  createCluster,
  listClusterTypes,
  listClusterEnvs,
  type ClusterInfo,
  type ClusterQuery,
} from '@/api/cluster'
import type { EnumOption } from '@/api/common'

const router = useRouter()

// ==================== 枚举选项 ====================
const typeOptions = ref<EnumOption[]>([])
const envOptions = ref<EnumOption[]>([])

/** 类型 → el-tag 颜色，便于列表快速区分 */
const TYPE_TAG: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
  kubernetes: 'primary',
  vm: 'success',
  bare_metal: 'warning',
}

/** 环境 → el-tag 颜色：生产用红色强调 */
const ENV_TAG: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
  prod: 'danger',
  test: 'success',
}

function typeLabel(code: string): string {
  return typeOptions.value.find((t) => t.code === code)?.description ?? code
}

function envLabel(code: string): string {
  return envOptions.value.find((e) => e.code === code)?.description ?? code
}

async function loadEnums() {
  try {
    const [types, envs] = await Promise.all([listClusterTypes(), listClusterEnvs()])
    typeOptions.value = types ?? []
    envOptions.value = envs ?? []
  } catch (e) {
    ElMessage.error((e as Error)?.message || '枚举选项获取失败')
  }
}

// ==================== 列表数据 ====================
const loading = ref(false)
const list = ref<ClusterInfo[]>([])
const total = ref(0)

const query = reactive<ClusterQuery>({
  code: '',
  type: undefined,
  env: undefined,
  pageNum: 1,
  pageSize: 15,
})

async function fetchData() {
  loading.value = true
  try {
    const res = await pageCluster(query)
    list.value = res.records ?? []
    total.value = res.total ?? 0
  } catch (e) {
    ElMessage.error((e as Error)?.message || '集群列表获取失败')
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

function handlePageChange() {
  fetchData()
}

function handleSizeChange() {
  query.pageNum = 1
  fetchData()
}

/** 点击集群编码 → 查看该集群上部署了哪些应用 */
function goRelation(clusterCode: string) {
  router.push({ path: '/app-kubernetes-cluster', query: { clusterCode } })
}

/** 只有 kubernetes 类型的集群可绑定部署规格，其他类型（vm / bare_metal）不展示「部署规格」按钮 */
function isKubernetes(type: string): boolean {
  return type === 'kubernetes'
}

onMounted(() => {
  loadEnums()
  fetchData()
})

// ==================== 新增 ====================
const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  code: '',
  type: 'kubernetes' as string,
  env: 'test' as string,
})

const rules: FormRules = {
  code: [
    { required: true, message: '请输入集群编码', trigger: 'blur' },
    { max: 200, message: '长度不能超过 200 个字符', trigger: 'blur' },
  ],
  type: [{ required: true, message: '请选择集群类型', trigger: 'change' }],
  env: [{ required: true, message: '请选择环境', trigger: 'change' }],
}

function resetForm() {
  form.code = ''
  form.type = typeOptions.value[0]?.code ?? 'kubernetes'
  form.env = envOptions.value[0]?.code ?? 'test'
}

function openCreate() {
  resetForm()
  dialogVisible.value = true
}

async function submitForm() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    await createCluster({
      code: form.code.trim(),
      type: form.type,
      env: form.env,
    })
    ElMessage.success('新增成功')
    dialogVisible.value = false
    handleSearch()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '新增失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="cluster-list">
    <div class="list-header">
      <h3 class="title">集群管理</h3>
      <div class="header-tip">
        集群是发布的落地目标，只支持新增与查询（编码创建后不可修改，不可删除）；一个集群只属于一个环境。
      </div>
    </div>

    <div class="search-bar">
      <el-input
        v-model="query.code"
        placeholder="集群编码"
        clearable
        class="search-input"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select
        v-model="query.type"
        placeholder="集群类型"
        clearable
        class="search-select"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <el-option
          v-for="t in typeOptions"
          :key="t.code"
          :label="`${t.description}（${t.code}）`"
          :value="t.code"
        />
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
      <el-button type="primary" :icon="Plus" class="create-btn" @click="openCreate"
        >新增集群</el-button
      >
    </div>

    <el-table
      v-loading="loading"
      :data="list"
      border
      stripe
      style="width: 100%"
      empty-text="暂无集群"
    >
      <el-table-column label="ID" prop="id" width="80" />
      <el-table-column label="集群编码" prop="code" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link type="primary" underline="never" @click="goRelation(row.code)">
            {{ row.code }}
          </el-link>
        </template>
      </el-table-column>
      <el-table-column label="类型" prop="type" width="140">
        <template #default="{ row }">
          <el-tag :type="TYPE_TAG[row.type] ?? 'info'" size="small">
            {{ typeLabel(row.type) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="环境" prop="env" width="110">
        <template #default="{ row }">
          <el-tag :type="ENV_TAG[row.env] ?? 'info'" size="small" effect="dark">
            {{ envLabel(row.env) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" prop="createTime" min-width="170">
        <template #default="{ row }">{{ row.createTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="更新时间" prop="updateTime" min-width="170">
        <template #default="{ row }">{{ row.updateTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <!-- 部署规格只对 K8s 集群有意义（只有 kubernetes 类型可被应用绑定），其他类型不展示按钮 -->
          <el-button
            v-if="isKubernetes(row.type)"
            link
            type="primary"
            :icon="Link"
            @click="goRelation(row.code)"
            >部署规格</el-button
          >
          <span v-else class="no-action">-</span>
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

    <!-- 新增弹框 -->
    <el-dialog v-model="dialogVisible" title="新增集群" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="集群编码" prop="code">
          <el-input
            v-model="form.code"
            maxlength="200"
            placeholder="推荐 k8s-hz-a-prod-01（{type}-{region}[-{az}]-{env}-{seq}）"
          />
          <div class="form-tip">编码创建后不可修改；命名规范仅为建议，平台不做格式校验</div>
        </el-form-item>
        <el-form-item label="集群类型" prop="type">
          <el-select v-model="form.type" style="width: 100%">
            <el-option
              v-for="t in typeOptions"
              :key="t.code"
              :label="`${t.description}（${t.code}）`"
              :value="t.code"
            />
          </el-select>
          <div class="form-tip">只有 K8s 集群可以被应用绑定部署规格</div>
        </el-form-item>
        <el-form-item label="环境" prop="env">
          <el-select v-model="form.env" style="width: 100%">
            <el-option
              v-for="e in envOptions"
              :key="e.code"
              :label="e.description"
              :value="e.code"
            />
          </el-select>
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
.cluster-list {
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
.create-btn {
  margin-left: auto;
}
.pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.form-tip {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
}
.no-action {
  color: var(--el-text-color-placeholder);
}
</style>
