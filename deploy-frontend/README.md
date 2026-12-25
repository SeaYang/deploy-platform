# deploy-frontend

发布平台前端，基于 Vue 3 + TypeScript + Vite + Element Plus。

## 技术栈

| 分类 | 技术 |
| --- | --- |
| 框架 | Vue 3 + TypeScript |
| 构建工具 | Vite |
| UI 组件库 | Element Plus |
| 状态管理 | Pinia |
| 路由 | Vue Router |
| HTTP 请求 | Axios |

## 环境要求

- **Node.js**：`^20.19.0` 或 `>=22.12.0`（见 `package.json` 中的 `engines` 字段）
- **npm**：随 Node.js 安装（也可使用 pnpm / yarn）

## 本地开发

```bash
npm install
npm run dev
```

启动后，终端会输出本地访问地址（默认 <http://localhost:5173>，如端口被占用会自动切换）。

## 后端代理

前端所有 API 请求以 `/api` 开头，Vite 开发服务器会自动将其代理到后端服务：

```
/api/xxx  →  http://localhost:9001/xxx
```

可通过环境变量 `VITE_DEV_PROXY_TARGET` 覆盖代理目标：

```bash
VITE_DEV_PROXY_TARGET=http://localhost:9001 npm run dev
```

> 注意：Vite 8 默认只监听 `localhost`（可能是 IPv6 `::1`），浏览器访问 `http://localhost:5173` 即可；若需用 `127.0.0.1` 访问，启动时加 `--host 127.0.0.1`。

## 目录结构

```
deploy-frontend/
├── public/                 # 静态资源
├── src/
│   ├── api/                # 后端接口封装（按模块拆分：app / cluster / appKubernetesCluster）
│   ├── assets/             # 全局样式
│   ├── components/layout/  # 布局子组件（顶栏 / 侧栏 / 内容区）
│   ├── layouts/            # 页面布局壳
│   ├── router/             # 路由配置
│   ├── utils/              # request（axios 实例）
│   ├── views/              # 页面（按模块分目录）
│   ├── App.vue
│   └── main.ts
├── index.html
├── package.json
└── vite.config.ts
```

## 已实现页面

| 菜单 | 路由 | 说明 |
| --- | --- | --- |
| 后台配置 → 应用管理 | `/app` | 应用新增 / 查询（分页、按应用名模糊 / 编程语言筛选）；应用只增删不提供修改、删除 |
| 后台配置 → 集群管理 | `/cluster` | 集群新增 / 查询（按编码模糊 / 类型 / 环境筛选）；类型与环境选项来自后端枚举接口 |
| 后台配置 → 应用集群管理 | `/app-kubernetes-cluster` | 应用在 K8s 集群上的部署规格增删改查；支持从应用 / 集群页跳入并按 `?appName=` / `?clusterCode=` 预过滤 |

## 接口约定

后端统一返回 `Result<T>`：`{ code, message, data }`，**成功码为 200**、失败码为 500（与 pipeline-server 一致；业务失败时 HTTP 状态仍为 200）。`src/api/common.ts` 的 `unwrap()` 按 `code` 判断并把后端 `message` 抛为 `Error`，页面层统一 `ElMessage.error((e as Error).message)` 展示。

时间字段（`createTime` / `updateTime`）后端已按 `yyyy-MM-dd HH:mm:ss` 序列化，前端直接展示，不做转换。

编程语言为后端枚举（`GET /app/languages`，当前 Java / Go / JavaScript），前端下拉选项从该接口获取，不允许自由输入。

## 常用脚本

| 命令 | 说明 |
| --- | --- |
| `npm run dev` | 启动开发服务器 |
| `npm run build` | 类型检查 + 构建生产包 |
| `npm run build-only` | 仅构建生产包（不做类型检查） |
| `npm run type-check` | 仅做类型检查 |
| `npm run preview` | 本地预览构建产物 |
| `npm run format` | 用 Prettier 格式化 `src/` |
