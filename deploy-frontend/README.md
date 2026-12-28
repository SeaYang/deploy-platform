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

## 登录

参照 pipeline-frontend 实现，为 **mock 登录态**：输入小写英文字母账号即可登录，没有密码 / token / 过期时间。

| 文件 | 说明 |
| --- | --- |
| `src/views/LoginView.vue` | 登录页（独立路由 `/login`，不套布局壳）；账号仅允许小写英文字母，输入时自动转小写 |
| `src/utils/auth.ts` | 账号持久化入口：localStorage key `deploy_user_account`，是登录态的唯一数据源 |
| `src/stores/user.ts` | Pinia store，`account` 初值取自 localStorage（刷新不掉线），提供 `login` / `logout` |
| `src/router/index.ts` | 全局前置守卫：未登录访问受保护页面 → `/login?redirect=原路径`；已登录访问 `/login` → 回 `/` |
| `src/utils/request.ts` | 请求拦截：**所有接口固定带请求头 `x-user-id`**；响应 `code=401` 时清除账号并跳登录页（兜底） |
| `src/components/layout/AppHeader.vue` | 顶栏展示当前账号，下拉可「退出登录」 |

登录流程：

```
访问受保护页面（未登录）
  → 守卫跳转 /login?redirect=/app
  → 输入账号（如 alice）登录，localStorage 写入 deploy_user_account
  → router.replace(redirect) 回到原页面
  → 之后每个请求自动带 x-user-id: alice（后端 @RequireLogin 据此放行）
```

退出登录：清除 localStorage 中的账号并跳转 `/login`；若后端某次返回 `code=401`（登录态失效），`request.ts` 会自动做同样的处理。

## 目录结构

```
deploy-frontend/
├── public/                 # 静态资源
├── src/
│   ├── api/                # 后端接口封装（按模块拆分：app / cluster / appKubernetesCluster / kubernetesClusterCredential）
│   ├── assets/             # 全局样式
│   ├── components/layout/  # 布局子组件（顶栏 / 侧栏 / 内容区）
│   ├── layouts/            # 页面布局壳
│   ├── router/             # 路由配置（含登录守卫）
│   ├── stores/             # Pinia store（user：登录账号）
│   ├── utils/              # request（axios 实例）、auth（账号持久化）
│   ├── views/              # 页面（按模块分目录；LoginView.vue 为登录页）
│   ├── App.vue
│   └── main.ts
├── index.html
├── package.json
└── vite.config.ts
```

## 已实现页面

| 菜单 | 路由 | 说明 |
| --- | --- | --- |
| （无，独立页） | `/login` | 登录页，输入小写英文字母账号 |
| 后台配置 → 应用管理 | `/app` | 应用新增 / 查询（分页、按应用名模糊 / 编程语言筛选）；应用只增删不提供修改、删除。登录后默认落地页 |
| 后台配置 → 集群管理 | `/cluster` | 集群新增 / 查询（按编码模糊 / 类型 / 环境筛选）；类型与环境选项来自后端枚举接口 |
| 后台配置 → 应用集群管理 | `/app-kubernetes-cluster` | 应用在 K8s 集群上的部署规格增删改查；支持从应用 / 集群页跳入并按 `?appName=` / `?clusterCode=` 预过滤。集群管理页的「部署规格」按钮只对 `kubernetes` 类型集群显示，`vm` / `bare_metal` 行显示 `-` |
| 后台配置 → K8s 集群凭证 | `/kubernetes-cluster-credential` | 为 K8s 集群配置 API Server 地址与 ServiceAccount Token（Upsert）；「测试连接」就地展示结果（成功显示版本与耗时，失败按 CONNECT / AUTH / FORBIDDEN 给出可读提示，地址可达时附版本号）；保存前服务端强制探测，失败拒绝落库；Token 永不回显明文，列表只显示末 4 位脱敏值。设计见 [docs/design/k8s访问接入.md](../docs/design/k8s访问接入.md) |

## 接口约定

后端统一返回 `Result<T>`：`{ code, message, data }`，**成功码为 200**、失败码为 500（与 pipeline-server 一致；业务失败时 HTTP 状态仍为 200）。`src/api/common.ts` 的 `unwrap()` 按 `code` 判断并把后端 `message` 抛为 `Error`，页面层统一 `ElMessage.error((e as Error).message)` 展示。

**登录态**：后端应用 / 集群 / 部署规格接口均要求请求头 `x-user-id`（非空账号），未登录返回 `code=401`。`src/utils/request.ts` 的请求拦截器会自动从 localStorage 读取账号并加到每个请求上，页面代码无需关心。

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
