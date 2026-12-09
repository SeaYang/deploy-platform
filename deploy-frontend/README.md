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
/api/xxx  →  http://localhost:8080/xxx
```

可通过环境变量 `VITE_DEV_PROXY_TARGET` 覆盖代理目标：

```bash
VITE_DEV_PROXY_TARGET=http://localhost:9000 npm run dev
```

## 目录结构

```
deploy-frontend/
├── public/                 # 静态资源
├── src/
│   ├── assets/             # 全局样式
│   ├── components/layout/  # 布局子组件（顶栏 / 侧栏 / 内容区）
│   ├── layouts/            # 页面布局壳
│   ├── router/             # 路由配置
│   ├── views/              # 页面
│   ├── App.vue
│   └── main.ts
├── index.html
├── package.json
└── vite.config.ts
```

## 常用脚本

| 命令 | 说明 |
| --- | --- |
| `npm run dev` | 启动开发服务器 |
| `npm run build` | 类型检查 + 构建生产包 |
| `npm run build-only` | 仅构建生产包（不做类型检查） |
| `npm run type-check` | 仅做类型检查 |
| `npm run preview` | 本地预览构建产物 |
| `npm run format` | 用 Prettier 格式化 `src/` |
