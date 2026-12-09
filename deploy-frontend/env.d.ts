/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** axios 实例的 baseURL，默认 /api（由 vite 代理转发到后端） */
  readonly VITE_API_BASE_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
