# deploy-platform

应用服务发布平台：将应用服务的制品（镜像、jar、二进制等原始产物）在目标机器（Pod）上正常更新版本。

## 仓库结构

```
deploy-platform/
├── deploy-backend/     # Java 后端（Spring Cloud Alibaba）
└── deploy-frontend/    # Vue 前端（规划中）
```

## deploy-backend

基于 JDK 17 + Spring Boot 4.0 + Spring Cloud Alibaba 2025.1.0.0（Nacos 注册与发现）。

| 项 | 值 |
|---|---|
| JDK | 17 |
| Spring Boot | 4.0.10 |
| Spring Cloud | 2025.1.0 |
| Spring Cloud Alibaba | 2025.1.0.0 |
| 构建 | Maven 多模块 |

### 模块

| 模块 | 说明 |
|---|---|
| `deploy-backend-common` | 公共模块：常量、统一返回结果、异常定义 |
| `deploy-backend-dao` | 数据访问层：Entity、Mapper |
| `deploy-backend-facade` | 对外接口层：API 契约、DTO |
| `deploy-backend-service` | 业务层：Controller、Service、启动类、配置 |

依赖方向：`service → dao / facade → common`

### 本地运行

要求：JDK 17+、Maven 3.6.3+。无需 Nacos / 数据库即可启动。

```bash
cd deploy-backend

# 编译打包
mvn clean package -DskipTests

# 运行（默认端口 8081）
java -jar deploy-backend-service/target/deploy-backend-service-1.0.0.jar
```

### 健康检查

| 接口 | 说明 |
|---|---|
| `GET /admin/health` | 健康检查，返回 `Result<AdminResponse>` |
| `GET /admin/info` | 应用信息 |
| `GET /actuator/health` | Spring Boot Actuator |

```bash
curl http://localhost:8081/admin/health
# {"code":0,"message":"success","data":{"appId":"deploy-backend","status":"UP","version":"1.0.0","timestamp":...},"timestamp":...}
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
