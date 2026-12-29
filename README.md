# deploy-platform

应用服务发布平台：将应用服务的制品（镜像、jar、二进制等原始产物）在目标机器（Pod）上正常更新版本。

## 仓库结构

```
deploy-platform/
├── deploy-backend/    # 后端服务（Maven 多模块）
├── deploy-frontend/   # 前端应用（Vue 3 + TS + Vite + Element Plus）
├── manifests/         # K8s 清单（Argo Rollouts 安装文件副本、CD 身份 RBAC）
├── scripts/           # 工具脚本（CRD → OpenAPI → Java 实体类生成）
└── docs/              # 设计文档
```

## deploy-backend

后端服务，基于 JDK 17 + Spring Boot 4 + MyBatis-Plus + MySQL 8 + Redis（Redisson，分布式锁），提供应用 / 集群 / 部署规格 / K8s 集群凭证等基础数据接口。访问 K8s 集群使用官方客户端 `io.kubernetes:client-java`（17.0.1），凭证按集群保存在 `kubernetes_cluster_credential` 表，`KubernetesClient` 按集群编码懒加载并缓存 `ApiClient`，供后续发布执行器复用。

发布策略采用 Argo Rollouts：`Rollout` 的强类型实体类由官方 CRD 生成（`scripts/crd-to-openapi.py` + openapi-generator，产物提交进 git），`RolloutAgent` 在 `service` 模块提供按集群编码的查询 / 暂停 / 晋级 / 中止 / 重试等操作，已在真实集群验证。

详细设计见 [docs/design/](./docs/design/)，建表脚本在 `deploy-backend/sql/`（聚合脚本 `init.sql`）。

### 本地运行

要求：JDK 17+、Maven 3.6.3+、MySQL 8（本地 `127.0.0.1:3306`，库名 `deploy`，账号 `root/admin`）、Redis（本地单机 `127.0.0.1:6379`，无密码；用于分布式锁）。连接信息按环境写在 `application-{profile}.yml` 中，公共 `application.yml` 不含任何连接信息，默认激活 `local` profile。

```bash
# 1. 初始化数据库
mysql -uroot -p < sql/init.sql

# 2. 编译打包
mvn clean package -DskipTests

# 3. 运行（默认端口 9001，默认 profile=local）
java -jar deploy-backend-service/target/deploy-backend-service-1.0.0.jar

# 生产环境：Redis Cluster / MySQL 连接信息通过环境变量注入（见 application-prod.yml）
SPRING_PROFILES_ACTIVE=prod java -jar deploy-backend-service/target/deploy-backend-service-1.0.0.jar
```

> 构建请使用 JDK 17（`mvn -version` 确认），JDK 8 下无法编译。

### 测试

```bash
# 单元测试 + 集成测试（DAO / 接口集成测试需连接本地 MySQL deploy 库；
# 分布式锁集成测试需连接本地 Redis 127.0.0.1:6379，Redis 不可达时自动跳过）
mvn test

# Argo Rollouts 集群集成测试（默认跳过；需本地 MySQL 中已为该集群配置 CD 凭证，且已 apply manifests/rollouts-cd-rbac.yml）
mvn -f deploy-backend/pom.xml -pl deploy-backend-service -am test \
    -Dtest=RolloutAgentClusterIT -Dcluster.it=true -Dcluster.code=k8s-master

# 只跑分布式锁相关测试（含连真实 Redis 的集成测试；可用 -Dredis.it.host / -Dredis.it.port 指定 Redis）
mvn -f deploy-backend/pom.xml -pl deploy-backend-common -am test -Dtest='*Lock*Test' -Dsurefire.failIfNoSpecifiedTests=false
```

### 分布式锁

基于 Redisson `RLock` 封装的通用分布式锁，位于 `deploy-backend-common` 的 `com.seayang.deploy.common.lock` 包，业务侧只依赖 `DistributedLockService`（编程式，推荐）或 `@DistributedLock` 注解，不直接接触 Redisson 类型。锁 key 统一加前缀 `deploy:lock:`，默认不传 leaseTime 走 watchdog 续期，默认 waitTime=0 只试一次，Redis 不可用时 fail-fast 抛 `LockAcquisitionException`（`BusinessException` 子类）。详细设计与使用规范见 [docs/design/分布式锁设计.md](./docs/design/分布式锁设计.md)。

### 重新生成 Argo Rollouts 实体类（CRD 升级时）

```bash
python3 scripts/crd-to-openapi.py                                             # CRD -> OpenAPI
mvn -f deploy-backend/pom.xml -pl deploy-backend-service -Pgen-crd openapi-generator:generate
python3 scripts/crd-to-openapi.py postprocess                                 # 后处理
```

日常构建不触发生成器；详见 [docs/design/Argo Rollouts 接入设计.md](./docs/design/Argo%20Rollouts%20接入设计.md)。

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
