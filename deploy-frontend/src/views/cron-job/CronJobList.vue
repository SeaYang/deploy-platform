<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Edit, Delete, VideoPlay, VideoPause, Refresh, CaretRight, SwitchButton } from '@element-plus/icons-vue'
import {
  pageCronJob,
  deleteCronJob,
  enableCronJob,
  disableCronJob,
  triggerCronJob,
  pageCronJobLog,
  stopCronJobLog,
  type CronJobInfo,
  type CronJobLogInfo,
  type CronJobQuery,
  type CronJobLogQuery,
} from '@/api/cronJob'
import CronJobDialog from './components/CronJobDialog.vue'

// ==================== 常量 / 展示映射 ====================

const STATUS_TAG: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
  running: 'primary',
  succeeded: 'success',
  failed: 'danger',
}

const STATUS_LABEL: Record<string, string> = {
  running: '执行中',
  succeeded: '成功',
  failed: '失败',
}

const MISFIRE_LABEL: Record<string, string> = {
  fire_now: '立即补跑',
  fire_once: '仅补偿一次',
  skip: '跳过',
}

/** 失败日志里的并发拒绝 / 未获锁 / 线程池打满属于"被跳过"而非真正失败，用不同颜色区分 */
const SKIPPED_PREFIXES = ['已有执行中的记录', '未能获取执行锁', '执行线程池已满']

function isSkipped(message?: string | null): boolean {
  if (!message) return false
  return SKIPPED_PREFIXES.some((p) => message.startsWith(p))
}

/** 异常堆栈可能很长，列表里只显示首行；完整内容在详情里看 */
function shortMessage(message?: string | null): string {
  if (!message) return '-'
  const firstLine = message.split('\n')[0] ?? message
  return firstLine.length > 80 ? firstLine.slice(0, 80) + '…' : firstLine
}

function costText(ms?: number | null): string {
  if (ms == null) return '-'
  if (ms < 1000) return `${ms} ms`
  if (ms < 60_000) return `${(ms / 1000).toFixed(2)} s`
  return `${Math.floor(ms / 60_000)} min ${Math.round((ms % 60_000) / 1000)} s`
}

// ==================== 任务列表 ====================

const loading = ref(false)
const list = ref<CronJobInfo[]>([])
const total = ref(0)

const query = reactive<CronJobQuery>({
  name: '',
  enabled: undefined,
  pageNum: 1,
  pageSize: 15,
})

async function fetchData() {
  loading.value = true
  try {
    const res = await pageCronJob(query)
    list.value = res.records ?? []
    total.value = res.total ?? 0
  } catch (e) {
    ElMessage.error((e as Error)?.message || '定时任务列表获取失败')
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

// ==================== 新增 / 修改 ====================

const dialogVisible = ref(false)
const editingJob = ref<CronJobInfo | undefined>()

function openCreate() {
  editingJob.value = undefined
  dialogVisible.value = true
}

function openEdit(row: CronJobInfo) {
  editingJob.value = row
  dialogVisible.value = true
}

// ==================== 启用 / 停用 ====================

async function handleToggleEnabled(row: CronJobInfo) {
  const enable = row.enabled !== 1
  try {
    if (enable) {
      await enableCronJob(row.id)
      ElMessage.success('已启用，下次触发时间已重新计算')
    } else {
      await disableCronJob(row.id)
      ElMessage.success('已停用，调度器不再扫描该任务')
    }
    fetchData()
    // 正在查看该任务日志时同步刷新
    if (logQuery.jobId === row.id) fetchLogs()
  } catch (e) {
    ElMessage.error((e as Error)?.message || (enable ? '启用失败' : '停用失败'))
  }
}

// ==================== 手动触发 ====================

const triggeringId = ref<number | undefined>()

async function handleTrigger(row: CronJobInfo) {
  triggeringId.value = row.id
  try {
    const logId = await triggerCronJob(row.id)
    ElMessage.success(`已触发，执行日志 #${logId}`)
    // 打开该任务的日志抽屉并高亮本次执行
    openLogs(row)
    // 手动触发不改 cron_job 的 last_fire_time（只由调度扫描写入），但刷新一次保持列表新鲜
    fetchData()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '触发失败')
  } finally {
    triggeringId.value = undefined
  }
}

// ==================== 删除 ====================

async function handleDelete(row: CronJobInfo) {
  try {
    await ElMessageBox.confirm(
      `确定要删除任务「${row.name}」吗？删除后不再调度，历史执行日志保留。`,
      '删除定时任务',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteCronJob(row.id)
    ElMessage.success('已删除')
    fetchData()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '删除失败')
  }
}

// ==================== 执行日志抽屉 ====================

const logDrawerVisible = ref(false)
const logLoading = ref(false)
const logList = ref<CronJobLogInfo[]>([])
const logTotal = ref(0)
const logCurrentJob = ref<CronJobInfo | undefined>()
const stoppingId = ref<number | undefined>()

const logQuery = reactive<CronJobLogQuery>({
  jobId: undefined,
  status: undefined,
  pageNum: 1,
  pageSize: 15,
})

/** 有 running 日志时自动轮询刷新（3s），全部进入终态后停止 */
let pollTimer: ReturnType<typeof setInterval> | undefined
const POLL_INTERVAL_MS = 3000

async function fetchLogs() {
  logLoading.value = true
  try {
    const res = await pageCronJobLog(logQuery)
    logList.value = res.records ?? []
    logTotal.value = res.total ?? 0
  } catch (e) {
    ElMessage.error((e as Error)?.message || '执行日志获取失败')
    logList.value = []
    logTotal.value = 0
  } finally {
    logLoading.value = false
  }
  syncPolling()
}

function syncPolling() {
  const hasRunning = logList.value.some((l) => l.status === 'running')
  if (hasRunning && !pollTimer) {
    pollTimer = setInterval(fetchLogs, POLL_INTERVAL_MS)
  } else if (!hasRunning && pollTimer) {
    clearInterval(pollTimer)
    pollTimer = undefined
  }
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = undefined
  }
}

function openLogs(row: CronJobInfo) {
  logCurrentJob.value = row
  logQuery.jobId = row.id
  logQuery.status = undefined
  logQuery.pageNum = 1
  logDrawerVisible.value = true
  fetchLogs()
}

function handleLogSearch() {
  logQuery.pageNum = 1
  fetchLogs()
}

function handleLogPageChange() {
  fetchLogs()
}

function handleLogSizeChange() {
  logQuery.pageNum = 1
  fetchLogs()
}

/** 当前页全部日志（跨任务）：从表头按钮进入 */
function openAllLogs() {
  logCurrentJob.value = undefined
  logQuery.jobId = undefined
  logQuery.status = undefined
  logQuery.pageNum = 1
  logDrawerVisible.value = true
  fetchLogs()
}

async function handleStop(log: CronJobLogInfo) {
  try {
    await ElMessageBox.confirm(
      '停止会尝试中断执行线程。如果任务正在等待外部响应（如 HTTP 请求），可能需要等待其自然完成。确定停止吗？',
      '停止任务',
      { type: 'warning', confirmButtonText: '停止', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  stoppingId.value = log.id
  try {
    const stopped = await stopCronJobLog(log.id)
    if (stopped) {
      ElMessage.success('已发送停止指令')
    } else {
      ElMessage.info('该任务已不在执行中')
    }
    fetchLogs()
  } catch (e) {
    ElMessage.error((e as Error)?.message || '停止失败')
  } finally {
    stoppingId.value = undefined
  }
}

// ==================== 日志详情 ====================

const detailVisible = ref(false)
const detailLog = ref<CronJobLogInfo | undefined>()

function openDetail(log: CronJobLogInfo) {
  detailLog.value = log
  detailVisible.value = true
}

// ==================== 生命周期 ====================

onMounted(() => {
  fetchData()
})

onBeforeUnmount(() => {
  stopPolling()
})
</script>

<template>
  <div class="cron-job-list">
    <div class="list-header">
      <h3 class="title">定时任务</h3>
      <div class="header-tip">
        基于 cron_job 表自研调度：每秒扫描到期任务，多实例通过乐观锁抢占，执行期间由 Redisson 锁兜底；支持动态增删改、启停、手动触发与停止。
      </div>
    </div>

    <div class="search-bar">
      <el-input
        v-model="query.name"
        placeholder="任务名称"
        clearable
        class="search-input"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select
        v-model="query.enabled"
        placeholder="状态"
        clearable
        class="search-select"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <el-option label="启用" :value="1" />
        <el-option label="停用" :value="0" />
      </el-select>
      <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
      <el-button :icon="Refresh" @click="openAllLogs">全部执行日志</el-button>
      <el-button type="primary" :icon="Plus" class="create-btn" @click="openCreate">新增定时任务</el-button>
    </div>

    <el-table v-loading="loading" :data="list" border stripe style="width: 100%" empty-text="暂无定时任务">
      <el-table-column label="ID" prop="id" width="70" />
      <el-table-column label="任务名称" prop="name" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link type="primary" underline="never" @click="openLogs(row)">{{ row.name }}</el-link>
        </template>
      </el-table-column>
      <el-table-column label="调用目标" min-width="240" show-overflow-tooltip>
        <template #default="{ row }">
          <code class="mono">{{ row.beanName }}.{{ row.methodName }}()</code>
          <div v-if="row.methodParams" class="sub-text mono">{{ row.methodParams }}</div>
        </template>
      </el-table-column>
      <el-table-column label="CRON 表达式" prop="cronExpr" min-width="150">
        <template #default="{ row }">
          <code class="mono">{{ row.cronExpr }}</code>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'info'" size="small" effect="dark">
            {{ row.enabled === 1 ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="并发" width="80" align="center">
        <template #default="{ row }">
          <el-tag :type="row.concurrent === 1 ? 'warning' : 'info'" size="small">
            {{ row.concurrent === 1 ? '允许' : '禁止' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="错过策略" width="110" align="center">
        <template #default="{ row }">{{ MISFIRE_LABEL[row.misfirePolicy] ?? row.misfirePolicy }}</template>
      </el-table-column>
      <el-table-column label="下次触发" width="170">
        <template #default="{ row }">{{ row.nextFireTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="上次触发" width="170">
        <template #default="{ row }">{{ row.lastFireTime || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="290" fixed="right">
        <template #default="{ row }">
          <el-button
            link
            :type="row.enabled === 1 ? 'warning' : 'success'"
            :icon="row.enabled === 1 ? VideoPause : VideoPlay"
            @click="handleToggleEnabled(row)"
          >
            {{ row.enabled === 1 ? '停用' : '启用' }}
          </el-button>
          <el-button
            link
            type="primary"
            :icon="CaretRight"
            :loading="triggeringId === row.id"
            @click="handleTrigger(row)"
            >触发</el-button
          >
          <el-button link type="primary" :icon="Edit" @click="openEdit(row)">修改</el-button>
          <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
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
    <CronJobDialog v-model="dialogVisible" :job="editingJob" @saved="fetchData" />

    <!-- 执行日志抽屉 -->
    <el-drawer
      v-model="logDrawerVisible"
      :title="logCurrentJob ? `执行日志 · ${logCurrentJob.name}` : '全部执行日志'"
      size="72%"
      destroy-on-close
      @closed="stopPolling"
    >
      <div class="log-toolbar">
        <el-select
          v-model="logQuery.status"
          placeholder="执行状态"
          clearable
          class="search-select"
          @change="handleLogSearch"
          @clear="handleLogSearch"
        >
          <el-option label="执行中" value="running" />
          <el-option label="成功" value="succeeded" />
          <el-option label="失败" value="failed" />
        </el-select>
        <el-button :icon="Refresh" @click="fetchLogs">刷新</el-button>
        <span v-if="logList.some((l) => l.status === 'running')" class="polling-tip">
          有执行中的任务，每 3 秒自动刷新
        </span>
      </div>

      <el-table v-loading="logLoading" :data="logList" border stripe size="small" empty-text="暂无执行日志">
        <el-table-column label="日志ID" prop="id" width="80" />
        <el-table-column v-if="!logCurrentJob" label="任务" prop="jobName" min-width="140" show-overflow-tooltip />
        <el-table-column label="调用目标" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            <code class="mono">{{ row.beanName }}.{{ row.methodName }}()</code>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="STATUS_TAG[row.status] ?? 'info'" size="small" effect="dark">
              {{ STATUS_LABEL[row.status] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="结果" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag v-if="isSkipped(row.message)" type="info" size="small" effect="plain">跳过</el-tag>
            <span :class="{ 'msg-failed': row.status === 'failed' && !isSkipped(row.message) }">
              {{ shortMessage(row.message) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="开始时间" width="170">
          <template #default="{ row }">{{ row.startTime || '-' }}</template>
        </el-table-column>
        <el-table-column label="耗时" width="110" align="right">
          <template #default="{ row }">{{ costText(row.costMs) }}</template>
        </el-table-column>
        <el-table-column label="实例" prop="instanceIp" width="130">
          <template #default="{ row }">{{ row.instanceIp || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'running'"
              link
              type="danger"
              :icon="SwitchButton"
              :loading="stoppingId === row.id"
              @click="handleStop(row)"
              >停止</el-button
            >
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination">
        <el-pagination
          v-model:current-page="logQuery.pageNum"
          v-model:page-size="logQuery.pageSize"
          :total="logTotal"
          :page-sizes="[15, 30, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="handleLogPageChange"
          @size-change="handleLogSizeChange"
        />
      </div>
    </el-drawer>

    <!-- 日志详情 -->
    <el-dialog v-model="detailVisible" title="执行日志详情" width="720px">
      <el-descriptions v-if="detailLog" :column="2" border size="small">
        <el-descriptions-item label="日志ID">{{ detailLog.id }}</el-descriptions-item>
        <el-descriptions-item label="任务">{{ detailLog.jobName }} (#{{ detailLog.jobId }})</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="STATUS_TAG[detailLog.status] ?? 'info'" size="small" effect="dark">
            {{ STATUS_LABEL[detailLog.status] ?? detailLog.status }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="耗时">{{ costText(detailLog.costMs) }}</el-descriptions-item>
        <el-descriptions-item label="Bean">{{ detailLog.beanName }}</el-descriptions-item>
        <el-descriptions-item label="方法">{{ detailLog.methodName }}</el-descriptions-item>
        <el-descriptions-item label="参数" :span="2">
          <code class="mono">{{ detailLog.methodParams || '-' }}</code>
        </el-descriptions-item>
        <el-descriptions-item label="开始时间">{{ detailLog.startTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="结束时间">{{ detailLog.endTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="执行实例">{{ detailLog.instanceIp || '-' }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ detailLog.createTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="结果信息" :span="2">
          <pre v-if="detailLog.message" class="message-pre">{{ detailLog.message }}</pre>
          <span v-else>-</span>
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<style scoped>
.cron-job-list {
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
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.sub-text {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.log-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.polling-tip {
  font-size: 12px;
  color: var(--el-color-primary);
}
.msg-failed {
  color: var(--el-color-danger);
}
.message-pre {
  margin: 0;
  max-height: 320px;
  overflow: auto;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
