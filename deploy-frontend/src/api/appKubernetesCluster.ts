import request from '@/utils/request'
import { unwrap, type ApiResult } from '@/api/common'
import type { PageResult } from '@/api/page'

// ==================== 类型定义 ====================

/** 应用-K8s 集群关联（对应后端 AppKubernetesClusterResponse） */
export interface AppKubernetesClusterInfo {
  id: number
  /** 应用名，引用 app.app_name */
  appName: string
  /** 集群编码，引用 cluster.code（必须为 kubernetes 类型） */
  clusterCode: string
  /** CPU 请求，K8s Quantity 格式，如 500m、2 */
  requestsCpu: string
  /** 内存请求，K8s Quantity 格式，如 512Mi */
  requestsMemory: string
  /** CPU 上限，K8s Quantity 格式，如 2、1000m */
  limitsCpu: string
  /** 内存上限，K8s Quantity 格式，如 2Gi */
  limitsMemory: string
  /** 副本数 */
  replicas: number
  /** 所属集群类型（派生自 cluster.type，关联表只允许 kubernetes） */
  clusterType?: string
  /** 所属集群环境（派生自 cluster.env） */
  clusterEnv?: string
  createTime?: string
  updateTime?: string
}

/** 分页查询条件（对应后端 AppKubernetesClusterQueryRequest） */
export interface AppKubernetesClusterQuery {
  /** 应用名（精确匹配） */
  appName?: string
  /** 集群编码（精确匹配） */
  clusterCode?: string
  /** 集群环境（精确匹配，按关联集群的 env 过滤） */
  env?: string
  pageNum: number
  pageSize: number
}

/** 新增入参（对应后端 AppKubernetesClusterCreateRequest） */
export interface AppKubernetesClusterCreate {
  appName: string
  clusterCode: string
  requestsCpu: string
  requestsMemory: string
  limitsCpu: string
  limitsMemory: string
  replicas: number
}

/** 修改入参（对应后端 AppKubernetesClusterUpdateRequest；业务键不可改） */
export interface AppKubernetesClusterUpdate {
  id: number
  requestsCpu: string
  requestsMemory: string
  limitsCpu: string
  limitsMemory: string
  replicas: number
}

// ==================== 接口函数 ====================

/** 分页查询：GET /app-kubernetes-cluster/page */
export async function pageAppKubernetesCluster(
  query: AppKubernetesClusterQuery,
): Promise<PageResult<AppKubernetesClusterInfo>> {
  const res = await request.get<unknown, ApiResult<PageResult<AppKubernetesClusterInfo>>>(
    '/app-kubernetes-cluster/page',
    { params: query },
  )
  return unwrap(res, '部署规格列表获取失败')
}

/** 按主键查询：GET /app-kubernetes-cluster/{id} */
export async function getAppKubernetesCluster(id: number): Promise<AppKubernetesClusterInfo> {
  const res = await request.get<unknown, ApiResult<AppKubernetesClusterInfo>>(
    `/app-kubernetes-cluster/${id}`,
  )
  return unwrap(res, '部署规格详情获取失败')
}

/** 某应用部署在哪些集群：GET /app-kubernetes-cluster/list */
export async function listAppKubernetesClusterByAppName(
  appName: string,
): Promise<AppKubernetesClusterInfo[]> {
  const res = await request.get<unknown, ApiResult<AppKubernetesClusterInfo[]>>(
    '/app-kubernetes-cluster/list',
    { params: { appName } },
  )
  return unwrap(res, '应用部署关系获取失败')
}

/** 某集群上有哪些应用：GET /app-kubernetes-cluster/list-by-cluster */
export async function listAppKubernetesClusterByClusterCode(
  clusterCode: string,
): Promise<AppKubernetesClusterInfo[]> {
  const res = await request.get<unknown, ApiResult<AppKubernetesClusterInfo[]>>(
    '/app-kubernetes-cluster/list-by-cluster',
    { params: { clusterCode } },
  )
  return unwrap(res, '集群部署关系获取失败')
}

/** 新增关联：POST /app-kubernetes-cluster */
export async function createAppKubernetesCluster(
  dto: AppKubernetesClusterCreate,
): Promise<AppKubernetesClusterInfo> {
  const res = await request.post<unknown, ApiResult<AppKubernetesClusterInfo>>(
    '/app-kubernetes-cluster',
    dto,
  )
  return unwrap(res, '新增部署规格失败')
}

/** 修改部署规格：PUT /app-kubernetes-cluster */
export async function updateAppKubernetesCluster(
  dto: AppKubernetesClusterUpdate,
): Promise<AppKubernetesClusterInfo> {
  const res = await request.put<unknown, ApiResult<AppKubernetesClusterInfo>>(
    '/app-kubernetes-cluster',
    dto,
  )
  return unwrap(res, '修改部署规格失败')
}

/** 解除关联（逻辑删除）：DELETE /app-kubernetes-cluster/{id} */
export async function deleteAppKubernetesCluster(id: number): Promise<void> {
  const res = await request.delete<unknown, ApiResult<void>>(`/app-kubernetes-cluster/${id}`)
  unwrap(res, '解除关联失败')
}
