# deploy-platform

应用服务发布平台：将应用服务的制品（镜像、jar、二进制等原始产物）在目标机器（Pod）上正常更新版本。

## 仓库结构

```
deploy-platform/
├── deploy-backend/    # 后端服务（Maven 多模块）
├── deploy-frontend/   # 前端应用（Vue 3 + TS + Vite + Element Plus）
└── docs/              # 设计文档
```

## deploy-backend

后端服务，基于 JDK 17 + Spring Boot 4 + MyBatis-Plus + MySQL 8，提供应用 / 集群 / 部署规格 / K8s 集群凭证等基础数据接口。访问 K8s 集群使用官方客户端 `io.kubernetes:client-java`（17.0.1），凭证按集群保存在 `kubernetes_cluster_credential` 表，`KubernetesClient` 按集群编码懒加载并缓存 `ApiClient`，供后续发布执行器复用。

详细设计见 [docs/design/](./docs/design/)，建表脚本在 `deploy-backend/sql/`（聚合脚本 `init.sql`）。

### 本地运行

要求：JDK 17+、Maven 3.6.3+、MySQL 8（本地 `127.0.0.1:3306`，库名 `deploy`，账号 `root/admin`，见 `application.yml`）。

```bash
# 1. 初始化数据库
mysql -uroot -p < sql/init.sql

# 2. 编译打包
mvn clean package -DskipTests

# 3. 运行（默认端口 9001）
java -jar deploy-backend-service/target/deploy-backend-service-1.0.0.jar
```

### 测试

```bash
# 单元测试 + 集成测试（DAO / 接口集成测试需连接本地 MySQL deploy 库）
mvn test
```

### 启用 Nacos 注册

默认 `spring.cloud.nacos.discovery.enabled=false`。需要注册时在配置中打开并指定 Nacos 地址：

```yaml
spring:
  cloud:
    nacos:
      discovery:
        enabled: true
        server-addr: 127.0.0.1:8848
```

## deploy-frontend

前端应用，基于 Vue 3 + TypeScript + Vite + Element Plus，包含登录页以及应用 / 集群 / 部署规格（应用 × K8s 集群）/ K8s 集群凭证管理页面。

开发模式下所有 `/api` 请求由 Vite 代理到本地后端 `http://localhost:9001`（可用环境变量 `VITE_DEV_PROXY_TARGET` 覆盖）。

```bash
# 要求 Node.js ^20.19.0 或 >=22.12.0
npm install
npm run dev    # 默认 http://localhost:5173
npm run build  # 类型检查 + 构建
```

登录为 mock 登录态（输入账号即可，无密码 / token），更多说明见 [deploy-frontend/README.md](./deploy-frontend/README.md)。
