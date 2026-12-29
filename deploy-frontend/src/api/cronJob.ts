import request from '@/utils/request'
import { unwrap, type ApiResult, type EnumOption } from '@/api/common'
import type { PageResult } from '@/api/page'

// ==================== 类型定义 ====================

/** 错过执行策略（对应后端 MisfirePolicyEnum，数据库存储 code 字符串） */
export type MisfirePolicy = 'fire_now' | 'fire_once' | 'skip'

/** 执行状态（对应后端 CronJobConstants） */
export type CronJobLogStatus = 'running' | 'succeeded' | 'failed'

/** 定时任务（对应后端 CronJobResponse） */
export interface CronJobInfo {
  id: number
  /** 任务名称 */
  name: string
  /** 目标 Spring Bean 名称 */
  beanName: string
  /** 目标方法名称 */
  methodName: string
  /** 方法参数，JSON 数组字符串，如 ["daily", 500]，无参为 null */
  methodParams?: string | null
  /** CRON 表达式（6 位：秒 分 时 日 月 周） */
  cronExpr: string
  /** 是否启用：0 停用，1 启用 */
  enabled: number
  /** 错过执行策略：fire_now / fire_once / skip */
  misfirePolicy: MisfirePolicy | string
  /** 是否允许并发执行：0 禁止，1 允许 */
  concurrent: number
  /** 下一次触发时间（停用后为 null） */
  nextFireTime?: string | null
  /** 上一次触发时间 */
  lastFireTime?: string | null
  createTime?: string
  updateTime?: string
}

/** 执行日志（对应后端 CronJobLogResponse） */
export interface CronJobLogInfo {
  id: number
  jobId: number
  /** 任务名称快照 */
  jobName: string
  /** Bean 名称快照 */
  beanName: string
  /** 方法名称快照 */
  methodName: string
  /** 方法参数快照 */
  methodParams?: string | null
  /** 执行状态：running / succeeded / failed */
  status: CronJobLogStatus | string
  /** 结果信息：失败异常堆栈 / 停止原因等 */
  message?: string | null
  /** 执行实例 IP */
  instanceIp?: string | null
  startTime?: string
  endTime?: string | null
  /** 执行耗时（毫秒） */
  costMs?: number | null
  createTime?: string
}

/** CRON 预览结果（对应后端 CronPreviewResponse） */
export interface CronPreview {
  valid: boolean
  nextFireTime?: string | null
  upcomingFireTimes: string[]
}

/** 任务分页查询条件（对应后端 CronJobQueryRequest） */
export interface CronJobQuery {
  /** 任务名称（模糊匹配） */
  name?: string
  /** 是否启用（精确匹配） */
  enabled?: number
  pageNum: number
  pageSize: number
}

/** 任务新增入参（对应后端 CronJobCreateRequest） */
export interface CronJobCreate {
  name: string
  beanName: string
  methodName: string
  /** JSON 数组字符串，如 '["daily", 500, true]'；无参留空 */
  methodParams?: string
  cronExpr: string
  enabled?: number
  misfirePolicy: string
  concurrent: number
}

/** 任务修改入参（对应后端 CronJobUpdateRequest，启用状态走 enable / disable） */
export interface CronJobUpdate extends CronJobCreate {
  id: number
}

/** 日志分页查询条件（对应后端 CronJobLogQueryRequest） */
export interface CronJobLogQuery {
  jobId?: number
  status?: string
  pageNum: number
  pageSize: number
}

// ==================== 接口函数 ====================

/** 分页查询任务：GET /cron-job/page */
export async function pageCronJob(query: CronJobQuery): Promise<PageResult<CronJobInfo>> {
  const res = await request.get<unknown, ApiResult<PageResult<CronJobInfo>>>('/cron-job/page', {
    params: query,
  })
  return unwrap(res, '定时任务列表获取失败')
}

/** 任务详情：GET /cron-job/{id} */
export async function getCronJob(id: number): Promise<CronJobInfo> {
  const res = await request.get<unknown, ApiResult<CronJobInfo>>(`/cron-job/${id}`)
  return unwrap(res, '定时任务详情获取失败')
}

/** 新增任务：POST /cron-job */
export async function createCronJob(dto: CronJobCreate): Promise<CronJobInfo> {
  const res = await request.post<unknown, ApiResult<CronJobInfo>>('/cron-job', dto)
  return unwrap(res, '新增定时任务失败')
}

/** 修改任务：PUT /cron-job */
export async function updateCronJob(dto: CronJobUpdate): Promise<CronJobInfo> {
  const res = await request.put<unknown, ApiResult<CronJobInfo>>('/cron-job', dto)
  return unwrap(res, '修改定时任务失败')
}

/** 删除任务：DELETE /cron-job/{id} */
export async function deleteCronJob(id: number): Promise<void> {
  const res = await request.delete<unknown, ApiResult<void>>(`/cron-job/${id}`)
  unwrap(res, '删除定时任务失败')
}

/** 启用任务：PUT /cron-job/{id}/enable */
export async function enableCronJob(id: number): Promise<void> {
  const res = await request.put<unknown, ApiResult<void>>(`/cron-job/${id}/enable`)
  unwrap(res, '启用定时任务失败')
}

/** 停用任务：PUT /cron-job/{id}/disable */
export async function disableCronJob(id: number): Promise<void> {
  const res = await request.put<unknown, ApiResult<void>>(`/cron-job/${id}/disable`)
  unwrap(res, '停用定时任务失败')
}

/** 手动触发一次（停用任务也可触发），返回本次执行的日志 ID：POST /cron-job/{id}/trigger */
export async function triggerCronJob(id: number): Promise<number> {
  const res = await request.post<unknown, ApiResult<number>>(`/cron-job/${id}/trigger`)
  return unwrap(res, '手动触发失败')
}

/** 预览 CRON 表达式（合法性 + 未来几次触发时间）：GET /cron-job/preview */
export async function previewCronExpr(cronExpr: string): Promise<CronPreview> {
  const res = await request.get<unknown, ApiResult<CronPreview>>('/cron-job/preview', {
    params: { cronExpr },
  })
  return unwrap(res, 'CRON 表达式预览失败')
}

/** 错过执行策略下拉选项：GET /cron-job/misfire-policies */
export async function listMisfirePolicies(): Promise<EnumOption[]> {
  const res = await request.get<unknown, ApiResult<EnumOption[]>>('/cron-job/misfire-policies')
  return unwrap(res, '错过执行策略获取失败')
}

/** 分页查询执行日志：GET /cron-job/log/page */
export async function pageCronJobLog(query: CronJobLogQuery): Promise<PageResult<CronJobLogInfo>> {
  const res = await request.get<unknown, ApiResult<PageResult<CronJobLogInfo>>>('/cron-job/log/page', {
    params: query,
  })
  return unwrap(res, '执行日志获取失败')
}

/** 执行日志详情：GET /cron-job/log/{id} */
export async function getCronJobLog(id: number): Promise<CronJobLogInfo> {
  const res = await request.get<unknown, ApiResult<CronJobLogInfo>>(`/cron-job/log/${id}`)
  return unwrap(res, '执行日志详情获取失败')
}

/** 停止执行中的任务（按日志 ID），返回当时是否处于 running：POST /cron-job/log/{id}/stop */
export async function stopCronJobLog(id: number): Promise<boolean> {
  const res = await request.post<unknown, ApiResult<boolean>>(`/cron-job/log/${id}/stop`)
  return unwrap(res, '停止任务失败')
}
