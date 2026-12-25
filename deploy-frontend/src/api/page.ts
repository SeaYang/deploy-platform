/**
 * 分页结果通用封装（对应后端 com.seayang.deploy.facade.response.PageResponse）。
 */
export interface PageResult<T> {
  records: T[]
  total: number
  current: number
  size: number
  pages: number
}
