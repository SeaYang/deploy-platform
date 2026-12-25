import request from '@/utils/request'
import { unwrap, type ApiResult, type EnumOption } from '@/api/common'
import type { PageResult } from '@/api/page'

// ==================== 类型定义 ====================

/** 应用信息（对应后端 AppResponse） */
export interface AppInfo {
  id: number
  /** 应用名，业务键，不可变 */
  appName: string
  /** 编程语言（枚举 code：Java / Go / JavaScript） */
  programmingLanguage?: string | null
  /** 后端已按 yyyy-MM-dd HH:mm:ss 序列化，直接展示即可 */
  createTime?: string
  updateTime?: string
}

/** 分页查询条件（对应后端 AppQueryRequest） */
export interface AppQuery {
  /** 应用名（模糊匹配） */
  appName?: string
  /** 编程语言（精确匹配） */
  programmingLanguage?: string
  pageNum: number
  pageSize: number
}

/** 新增入参（对应后端 AppCreateRequest） */
export interface AppCreate {
  appName: string
  programmingLanguage?: string | null
}

// ==================== 接口函数 ====================
// 应用只提供新增、查询，不提供修改 / 删除（设计决策 D7）

/** 分页查询：GET /app/page */
export async function pageApp(query: AppQuery): Promise<PageResult<AppInfo>> {
  const res = await request.get<unknown, ApiResult<PageResult<AppInfo>>>('/app/page', {
    params: query,
  })
  return unwrap(res, '应用列表获取失败')
}

/** 按主键查询：GET /app/{id} */
export async function getApp(id: number): Promise<AppInfo> {
  const res = await request.get<unknown, ApiResult<AppInfo>>(`/app/${id}`)
  return unwrap(res, '应用详情获取失败')
}

/** 按应用名查询：GET /app/detail */
export async function getAppByAppName(appName: string): Promise<AppInfo> {
  const res = await request.get<unknown, ApiResult<AppInfo>>('/app/detail', { params: { appName } })
  return unwrap(res, '应用详情获取失败')
}

/** 应用下拉选项：GET /app/options */
export async function listAppOptions(): Promise<AppInfo[]> {
  const res = await request.get<unknown, ApiResult<AppInfo[]>>('/app/options')
  return unwrap(res, '应用选项获取失败')
}

/** 新增应用：POST /app */
export async function createApp(dto: AppCreate): Promise<AppInfo> {
  const res = await request.post<unknown, ApiResult<AppInfo>>('/app', dto)
  return unwrap(res, '新增应用失败')
}

/** 编程语言枚举选项：GET /app/languages */
export async function listAppLanguages(): Promise<EnumOption[]> {
  const res = await request.get<unknown, ApiResult<EnumOption[]>>('/app/languages')
  return unwrap(res, '编程语言选项获取失败')
}
