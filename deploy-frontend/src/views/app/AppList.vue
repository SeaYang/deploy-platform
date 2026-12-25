<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Link } from '@element-plus/icons-vue'
import { pageApp, createApp, listAppLanguages, type AppInfo, type AppQuery } from '@/api/app'
import type { EnumOption } from '@/api/common'

const router = useRouter()

// ==================== 编程语言选项（后端枚举，筛选与新增共用） ====================
const languageOptions = ref<EnumOption[]>([])

async function loadLanguages() {
  try {
    languageOptions.value = await listAppLanguages()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '编程语言选项获取失败')
  }
}

/** 编程语言显示名：code 即显示名（Java / Go / JavaScript），查不到时原样回显 */
function languageLabel(code?: string | null): string {
  if (!code) return '-'
  return languageOptions.value.find((l) => l.code === code)?.description ?? code
}

// ==================== 列表数据 ====================
const loading = ref(false)
const list = ref<AppInfo[]>([])
const total = ref(0)

/** 当前页中出现过的应用名，作为筛选下拉的建议项（应用名筛选为模糊匹配，也可直接输入任意值） */
const appFilterOptions = ref<string[]>([])

const query = reactive<AppQuery>({
  appName: '',
  programmingLanguage: undefined,
  pageNum: 1,
  pageSize: 15,
})

async function fetchData() {
  loading.value = true
  try {
    const res = await pageApp(query)
    list.value = res.records ?? []
    total.value = res.total ?? 0
    // 应用名筛选建议项：以接口返回的数据为准，去重后排序
    const apps = new Set<string>()
    for (const item of list.value) {
      apps.add(item.appName)
    }
    appFilterOptions.value = [...apps].sort()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '应用列表获取失败')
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

/** 点击应用名 → 查看该应用在哪些集群上的部署规格 */
function goRelation(appName: string) {
  router.push({ path: '/app-kubernetes-cluster', query: { appName } })
}

onMounted(() => {
  loadLanguages()
  fetchData()
})

// ==================== 新增 ====================
const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  appName: '',
  programmingLanguage: '',
})

const rules: FormRules = {
  appName: [
    { required: true, message: '请输入应用名', trigger: 'blur' },
    { max: 200, message: '长度不能超过 200 个字符', trigger: 'blur' },
  ],
}

function resetForm() {
  form.appName = ''
  form.programmingLanguage = ''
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
    await createApp({
      appName: form.appName.trim(),
      // 空串转 null，与后端可空字段语义一致；值必须为枚举 code（下拉已限定）
      programmingLanguage: form.programmingLanguage || null,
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
  <div class="app-list">
    <div class="list-header">
      <h3 class="title">应用管理</h3>
      <div class="header-tip">
        应用是发布的基本单元，只支持新增与查询（应用名创建后不可修改，不可删除）。
      </div>
    </div>

    <div class="search-bar">
      <el-select
        v-model="query.appName"
        placeholder="应用名"
        clearable
        filterable
        allow-create
        default-first-option
        class="search-input"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <el-option v-for="opt in appFilterOptions" :key="opt" :label="opt" :value="opt" />
      </el-select>
      <el-select
        v-model="query.programmingLanguage"
        placeholder="编程语言"
        clearable
        class="search-select"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <el-option
          v-for="lang in languageOptions"
          :key="lang.code"
          :label="lang.description"
          :value="lang.code"
        />
      </el-select>
      <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
      <el-button type="primary" :icon="Plus" class="create-btn" @click="openCreate"
        >新增应用</el-button
      >
    </div>

    <el-table
      v-loading="loading"
      :data="list"
      border
      stripe
      style="width: 100%"
      empty-text="暂无应用"
    >
      <el-table-column label="ID" prop="id" width="80" />
      <el-table-column label="应用名" prop="appName" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link type="primary" underline="never" @click="goRelation(row.appName)">
            {{ row.appName }}
          </el-link>
        </template>
      </el-table-column>
      <el-table-column label="编程语言" prop="programmingLanguage" min-width="120">
        <template #default="{ row }">{{ languageLabel(row.programmingLanguage) }}</template>
      </el-table-column>
      <el-table-column label="创建时间" prop="createTime" min-width="170">
        <template #default="{ row }">{{ row.createTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="更新时间" prop="updateTime" min-width="170">
        <template #default="{ row }">{{ row.updateTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" :icon="Link" @click="goRelation(row.appName)"
            >部署规格</el-button
          >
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
    <el-dialog v-model="dialogVisible" title="新增应用" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="应用名" prop="appName">
          <el-input
            v-model="form.appName"
            maxlength="200"
            placeholder="如 order-service，创建后不可修改"
          />
        </el-form-item>
        <el-form-item label="编程语言" prop="programmingLanguage">
          <el-select
            v-model="form.programmingLanguage"
            placeholder="可选，选择编程语言"
            clearable
            style="width: 100%"
          >
            <el-option
              v-for="lang in languageOptions"
              :key="lang.code"
              :label="lang.description"
              :value="lang.code"
            />
          </el-select>
          <div class="form-tip">
            填语言本身，不填框架或运行时（Node.js / Vue.js 统一填 JavaScript）
          </div>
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
.app-list {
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
</style>
