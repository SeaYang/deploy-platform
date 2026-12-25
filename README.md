# deploy-platform

应用服务发布平台：将应用服务的制品（镜像、jar、二进制等原始产物）在目标机器（Pod）上正常更新版本。

## 仓库结构

```
deploy-platform/
├── deploy-backend/
│   ├── deploy-backend-common/   # 公共模块：常量、枚举、工具类、统一返回结果、异常定义、登录态校验（auth 包）
│   ├── deploy-backend-dao/       # 数据访问层：Entity、Mapper、Repository
│   ├── deploy-backend-facade/    # 对外接口层：API 契约、请求 / 响应 DTO
│   ├── deploy-backend-service/   # 业务层：Controller、Service、启动类、配置
│   └── sql/                     # 建表脚本（聚合脚本 init.sql）
└── deploy-frontend/    # Vue 前端（Vue 3 + TS + Vite + Element Plus，含登录页）
```

## deploy-backend

基于 JDK 17 + Spring Boot 4.0 + Spring Cloud Alibaba 2025.1.0.0（Nacos 注册与发现）+ MyBatis-Plus + MySQL 8。

| 项 | 值 |
|---|---|
| JDK | 17 |
| Spring Boot | 4.0.10 |
| Spring Cloud | 2025.1.0 |
| Spring Cloud Alibaba | 2025.1.0.0 |
| ORM | MyBatis-Plus 3.5.19（`mybatis-plus-spring-boot4-starter`） |
| 数据库 | MySQL 8（库名 `deploy`） |
| 连接池 | Druid 1.2.28（`druid-spring-boot-3-starter`） |
| 构建 | Maven 多模块 |

### 模块

| 模块 | 说明 |
|---|---|
| `deploy-backend-common` | 公共模块：常量、枚举、工具类、统一返回结果、异常定义 |
| `deploy-backend-dao` | 数据访问层：Entity、Mapper、Repository、MyBatis-Plus 配置 |
| `deploy-backend-facade` | 对外接口层：API 契约、请求 / 响应 DTO |
| `deploy-backend-service` | 业务层：Controller、Service、启动类、配置 |

依赖方向：`service → dao / facade → common`

### 数据模型

应用与集群基础数据模型见 [docs/design/应用集群基础数据模型设计.md](./docs/design/应用集群基础数据模型设计.md)，建表脚本在 `deploy-backend/sql/`（聚合脚本 `init.sql`）。

| 表 | 说明 | 操作范围 |
|---|---|---|
| `app` | 应用基本信息 | 只新增、查询 |
| `cluster` | 集群基本信息（类型 kubernetes / vm / bare_metal，环境 test / prod） | 只新增、查询 |
| `app_kubernetes_cluster` | 应用 × K8s 集群的部署规格（M:N 连接点） | 增删改查（解除为逻辑删除） |

三张表均为逻辑删除（`deleted`），业务键唯一性由服务层校验，不使用数据库唯一索引与物理外键。

### 登录态校验

与 pipeline-server 保持一致，采用「请求头透传账号 + 注解式校验」的轻量方案（mock 登录态，无 token / 密码 / 过期时间）：

| 组件 | 位置 | 说明 |
|---|---|---|
| `UserIdFilter` | `deploy-backend-common/.../common/auth` | 最高优先级 Filter，从请求头 `x-user-id`（缺失时回退同名 query param）提取账号写入 `UserContext`（ThreadLocal），`finally` 中清除 |
| `@RequireLogin` | 同上 | 可加在类 / 方法上；方法级优先于类级，`@RequireLogin(false)` 显式放开 |
| `LoginAspect` | 同上 | AOP 切面拦截标注了 `@RequireLogin` 的 Controller，`UserContext.isLogin()` 为 false 时抛 `UnauthorizedException` |
| `UnauthorizedException` | `.../common/exception` | 业务码 **401**，由 `GlobalExceptionHandler` 转为 `Result.fail(401, "未登录或登录态已过期")` |

- 已标注 `@RequireLogin`：`AppController`、`ClusterController`、`AppKubernetesClusterController`（即 `/app/**`、`/cluster/**`、`/app-kubernetes-cluster/**` 全部需要登录）。
- 不要求登录：`AdminController`（`/admin/health`、`/admin/info`）与 Actuator（`/actuator/health`），供探活使用。
- 未登录时 **HTTP 状态仍为 200**，由 `code=401` 区分（与其它业务异常一致）；前端 `src/utils/request.ts` 据此清除本地账号并跳转登录页。

```bash
# 未登录 → code=401
curl http://localhost:9001/app/page
# {"code":401,"message":"未登录或登录态已过期","data":null,...}

# 带账号 → 正常返回
curl -H 'x-user-id: alice' http://localhost:9001/app/languages
```

> 依赖说明：Spring Boot 4 已将 `spring-boot-starter-aop` 更名为 `spring-boot-starter-aspectj`，common 模块引入的是后者。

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

### 健康检查

| 接口 | 说明 |
|---|---|
| `GET /admin/health` | 健康检查，返回 `Result<AdminResponse>` |
| `GET /admin/info` | 应用信息 |
| `GET /actuator/health` | Spring Boot Actuator |

```bash
curl http://localhost:9001/admin/health
# {"code":200,"message":"success","data":{"appId":"deploy-backend","status":"UP","version":"1.0.0","timestamp":...},"timestamp":...}
```

### 应用 / 集群 / 部署规格接口

以下接口均需登录态（请求头 `x-user-id`），未登录返回 `code=401`。

统一返回 `Result<T>`（`code` 200 成功、500 失败，与 pipeline-server 一致），分页返回 `Result<PageResponse<T>>`。

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/app` | 新增应用（`appName` 唯一；不提供修改 / 删除） |
| `GET` | `/app/{id}` | 按主键查询应用 |
| `GET` | `/app/detail?appName=` | 按应用名查询 |
| `GET` | `/app/page` | 分页查询（`appName` 模糊、`programmingLanguage` 精确） |
| `GET` | `/app/options` | 应用下拉选项 |
| `GET` | `/app/languages` | 编程语言枚举选项（Java / Go / JavaScript） |
| `POST` | `/cluster` | 新增集群（`code` 唯一；`type` / `env` 以枚举校验） |
| `GET` | `/cluster/{id}` | 按主键查询集群 |
| `GET` | `/cluster/detail?code=` | 按编码查询 |
| `GET` | `/cluster/page` | 分页查询（`code` 模糊、`type` / `env` 精确） |
| `GET` | `/cluster/options?type=` | 集群下拉选项 |
| `GET` | `/cluster/types` / `/cluster/envs` | 集群类型 / 环境枚举选项 |
| `POST` | `/app-kubernetes-cluster` | 绑定应用到 K8s 集群并记录部署规格（五个规格字段 + replicas 必填） |
| `PUT` | `/app-kubernetes-cluster` | 修改部署规格（业务键不可改） |
| `DELETE` | `/app-kubernetes-cluster/{id}` | 解除关联（逻辑删除，可重新绑定） |
| `GET` | `/app-kubernetes-cluster/{id}` | 关联详情（附带所属集群 `env` / `type`） |
| `GET` | `/app-kubernetes-cluster/page` | 分页查询（`appName` / `clusterCode` / `env` 精确） |
| `GET` | `/app-kubernetes-cluster/list?appName=` | 某应用部署在哪些集群 |
| `GET` | `/app-kubernetes-cluster/list-by-cluster?clusterCode=` | 某集群上有哪些应用 |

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
