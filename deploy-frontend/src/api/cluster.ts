import request from '@/utils/request'
import { unwrap, type ApiResult, type EnumOption } from '@/api/common'
import type { PageResult } from '@/api/page'

// ==================== 类型定义 ====================

/** 集群类型（对应后端 ClusterTypeEnum，数据库存储 code 字符串） */
export type ClusterType = 'kubernetes' | 'vm' | 'bare_metal'

/** 环境（对应后端 EnvEnum） */
export type ClusterEnv = 'test' | 'prod'

/** 集群信息（对应后端 ClusterResponse） */
export interface ClusterInfo {
  id: number
  /** 集群编码，业务键，不可变 */
  code: string
  /** 集群类型：kubernetes / vm / bare_metal */
  type: ClusterType | string
  /** 环境：test / prod */
  env: ClusterEnv | string
  createTime?: string
  updateTime?: string
}

/** 分页查询条件（对应后端 ClusterQueryRequest） */
export interface ClusterQuery {
  /** 集群编码（模糊匹配） */
  code?: string
  /** 集群类型（精确匹配） */
  type?: string
  /** 环境（精确匹配） */
  env?: string
  pageNum: number
  pageSize: number
}

/** 新增入参（对应后端 ClusterCreateRequest） */
export interface ClusterCreate {
  code: string
  type: string
  env: string
}

// ==================== 接口函数 ====================
// 集群只提供新增、查询，不提供修改 / 删除（设计决策 D7）

/** 分页查询：GET /cluster/page */
export async function pageCluster(query: ClusterQuery): Promise<PageResult<ClusterInfo>> {
  const res = await request.get<unknown, ApiResult<PageResult<ClusterInfo>>>('/cluster/page', {
    params: query,
  })
  return unwrap(res, '集群列表获取失败')
}

/** 按主键查询：GET /cluster/{id} */
export async function getCluster(id: number): Promise<ClusterInfo> {
  const res = await request.get<unknown, ApiResult<ClusterInfo>>(`/cluster/${id}`)
  return unwrap(res, '集群详情获取失败')
}

/** 按编码查询：GET /cluster/detail */
export async function getClusterByCode(code: string): Promise<ClusterInfo> {
  const res = await request.get<unknown, ApiResult<ClusterInfo>>('/cluster/detail', {
    params: { code },
  })
  return unwrap(res, '集群详情获取失败')
}

/** 集群下拉选项：GET /cluster/options（type 为空返回全部） */
export async function listClusterOptions(type?: string): Promise<ClusterInfo[]> {
  const res = await request.get<unknown, ApiResult<ClusterInfo[]>>('/cluster/options', {
    params: { type },
  })
  return unwrap(res, '集群选项获取失败')
}

/** 集群类型枚举选项：GET /cluster/types */
export async function listClusterTypes(): Promise<EnumOption[]> {
  const res = await request.get<unknown, ApiResult<EnumOption[]>>('/cluster/types')
  return unwrap(res, '集群类型获取失败')
}

/** 环境枚举选项：GET /cluster/envs */
export async function listClusterEnvs(): Promise<EnumOption[]> {
  const res = await request.get<unknown, ApiResult<EnumOption[]>>('/cluster/envs')
  return unwrap(res, '环境选项获取失败')
}

/** 新增集群：POST /cluster */
export async function createCluster(dto: ClusterCreate): Promise<ClusterInfo> {
  const res = await request.post<unknown, ApiResult<ClusterInfo>>('/cluster', dto)
  return unwrap(res, '新增集群失败')
}
