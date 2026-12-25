/**
 * 后端统一返回结果封装 Result<T>（对应后端 com.seayang.deploy.common.result.Result）。
 * 成功码为 200、失败码为 500（与 pipeline-server 一致）；业务失败时 HTTP 状态仍为 200，需按 code 判断。
 */
export interface ApiResult<T> {
  code: number
  message: string
  data: T
}

/** 成功状态码 */
export const SUCCESS_CODE = 200

/** 未登录 / 登录态失效状态码（后端 @RequireLogin 校验失败时返回，HTTP 状态仍为 200） */
export const UNAUTHORIZED_CODE = 401

/** 枚举选项（对应后端 EnumOptionResponse，供集群类型 / 环境 / 编程语言等下拉使用） */
export interface EnumOption {
  code: string
  description: string
}

/**
 * 断言后端返回成功并取出 data；失败时抛出带后端 message 的 Error。
 *
 * 所有 api 函数统一经此处理，页面层只需 try/catch 展示 (e as Error).message。
 */
export function unwrap<T>(res: ApiResult<T>, fallbackMessage: string): T {
  if (res.code !== SUCCESS_CODE) {
    throw new Error(res.message || fallbackMessage)
  }
  return res.data
}
