import request from '@/utils/request'
import { unwrap, type ApiResult } from '@/api/common'
import type { ClusterEnv } from '@/api/cluster'

// ==================== 类型定义 ====================

/** 连接测试失败阶段（对应后端 KubernetesClusterCredentialConstants.STAGE_*） */
export type ConnectionTestStage = 'CONNECT' | 'AUTH' | 'FORBIDDEN' | 'OK'

/** K8s 集群访问凭证（对应后端 KubernetesClusterCredentialResponse；不含 token 明文） */
export interface KubernetesClusterCredentialInfo {
  /** 集群编码 */
  clusterCode: string
  /** 集群环境（来自 cluster.env） */
  clusterEnv: ClusterEnv | string
  /** 是否已配置凭证 */
  configured: boolean
  /** API Server 地址，未配置为 null */
  apiServerUrl?: string | null
  /** 脱敏后的 token：**** + 末 4 位；未配置为 null */
  tokenMasked?: string | null
  /** 是否已设置 token（与 configured 恒等） */
  tokenConfigured: boolean
  /** 是否校验证书 */
  verifySsl?: boolean | null
  /** 最近一次保存时探测成功拿到的版本 */
  serverVersion?: string | null
  /** 最近一次保存时探测成功的时间 */
  lastCheckTime?: string | null
  /** 凭证最后修改时间 */
  updateTime?: string | null
}

/** 连接测试结果（对应后端 KubernetesConnectionTestResponse） */
export interface KubernetesConnectionTestResult {
  /** 两步是否都通过 */
  success: boolean
  /** 失败发生在哪一步：CONNECT / AUTH / FORBIDDEN / OK */
  stage: ConnectionTestStage
  /** 成功时为"连接成功"；失败时为可读提示 */
  message: string
  /** 第一步拿到的 gitVersion（第一步通过即有值，即便第二步失败） */
  serverVersion?: string | null
  /** 两步总耗时（毫秒） */
  costMs: number
}

/** 连接测试入参（对应后端 KubernetesClusterCredentialTestRequest；只探测、不写库） */
export interface KubernetesCredentialTestPayload {
  /** 编辑态 / 行级测试传入；留空的地址 / token 从库中该集群的已保存凭证取 */
  clusterCode?: string
  /** 本次要测试的地址；与 clusterCode 至少一个非空 */
  apiServerUrl?: string
  /** 本次要测试的 token；为空时按 clusterCode 取库中旧值 */
  token?: string
  /** 是否校验证书 */
  verifySsl: boolean
}

/** 保存入参（对应后端 KubernetesClusterCredentialSaveRequest；Upsert） */
export interface KubernetesCredentialSavePayload {
  clusterCode: string
  apiServerUrl: string
  /** 新增时必填；修改时为空表示沿用旧 token */
  token?: string
  verifySsl: boolean
}

// ==================== 接口函数 ====================
// 统一前缀 /cluster/credential；不提供删除接口；所有响应不含 token 明文

/** 凭证列表：GET /cluster/credential/list（全量，不分页；含未配置的 K8s 集群） */
export async function listKubernetesClusterCredential(): Promise<
  KubernetesClusterCredentialInfo[]
> {
  const res = await request.get<unknown, ApiResult<KubernetesClusterCredentialInfo[]>>(
    '/cluster/credential/list',
  )
  return unwrap(res, '凭证列表获取失败')
}

/** 单个集群的凭证详情：GET /cluster/credential/detail（未配置时 configured=false，不抛不存在） */
export async function getKubernetesClusterCredential(
  clusterCode: string,
): Promise<KubernetesClusterCredentialInfo> {
  const res = await request.get<unknown, ApiResult<KubernetesClusterCredentialInfo>>(
    '/cluster/credential/detail',
    { params: { clusterCode } },
  )
  return unwrap(res, '凭证详情获取失败')
}

/** 测试连接：POST /cluster/credential/test（只探测、不写库） */
export async function testKubernetesConnection(
  payload: KubernetesCredentialTestPayload,
): Promise<KubernetesConnectionTestResult> {
  const res = await request.post<unknown, ApiResult<KubernetesConnectionTestResult>>(
    '/cluster/credential/test',
    payload,
  )
  return unwrap(res, '连接测试请求失败')
}

/** 保存（Upsert）：PUT /cluster/credential（服务端保存前强制探测，失败拒绝落库） */
export async function saveKubernetesClusterCredential(
  payload: KubernetesCredentialSavePayload,
): Promise<KubernetesClusterCredentialInfo> {
  const res = await request.put<unknown, ApiResult<KubernetesClusterCredentialInfo>>(
    '/cluster/credential',
    payload,
  )
  return unwrap(res, '保存失败')
}
