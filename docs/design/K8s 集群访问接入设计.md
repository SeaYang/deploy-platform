# K8s 集群访问接入设计

## 目录

- [1. 概述](#1-概述)
  - [1.1 背景](#11-背景)
  - [1.2 范围](#12-范围)
  - [1.3 术语](#13-术语)
- [2. 设计决策](#2-设计决策)
- [3. 数据模型](#3-数据模型)
  - [3.1 实体关系](#31-实体关系)
  - [3.2 kubernetes_cluster_credential（K8s 集群访问凭证）](#32-kubernetes_cluster_credentialk8s-集群访问凭证)
  - [3.3 索引与唯一性](#33-索引与唯一性)
- [4. 后端设计](#4-后端设计)
  - [4.1 模块与包结构](#41-模块与包结构)
  - [4.2 依赖引入](#42-依赖引入)
  - [4.3 K8s 客户端装配](#43-k8s-客户端装配)
  - [4.4 连接探测流程](#44-连接探测流程)
  - [4.5 接口设计](#45-接口设计)
  - [4.6 服务层规则](#46-服务层规则)
  - [4.7 异常与错误码](#47-异常与错误码)
- [5. 前端设计](#5-前端设计)
  - [5.1 页面形态](#51-页面形态)
  - [5.2 页面结构](#52-页面结构)
  - [5.3 新增 / 编辑弹框](#53-新增--编辑弹框)
  - [5.4 交互规则](#54-交互规则)
- [6. 安全设计](#6-安全设计)
- [7. 业务规则汇总](#7-业务规则汇总)
- [8. 测试要点](#8-测试要点)
- [9. 扩展点](#9-扩展点)
- [10. 与其他设计文档的关系](#10-与其他设计文档的关系)
- [11. 实现落地与真实集群验证记录](#11-实现落地与真实集群验证记录)
  - [11.1 与设计稿的差异](#111-与设计稿的差异)
  - [11.2 client-java 的两个实际行为（已修正）](#112-client-java-的两个实际行为已修正)
  - [11.3 真实集群验证结果](#113-真实集群验证结果)

---

## 1. 概述

### 1.1 背景

`cluster` 表只记录了集群的编码、类型与环境，没有任何"怎么连上去"的信息。发布平台要真正把工作负载下发到 K8s 集群，必须拿到该集群 API Server 的地址与访问凭证。

实际公司里，K8s 集群由运维 SRE 团队创建并维护，kubeconfig、ServiceAccount Token 等凭证也由其分发，发布平台通常从配置中心或密钥管理系统读取。本项目是开源项目，没有上游系统，因此**在平台内直接维护每个 K8s 集群的访问凭证**，作为执行器访问集群 API 的唯一数据来源。

### 1.2 范围

| 事项 | 本期是否包含 | 说明 |
|---|---|---|
| 凭证表 `kubernetes_cluster_credential` | **包含** | 一个 K8s 集群一条记录，保存 API Server 地址与 Token |
| 凭证的新增、修改、查询 | **包含** | 对外是"配置连接"一个动作，服务层按 Upsert 处理 |
| 连接测试 | **包含** | 独立接口；保存前服务端强制测试，失败拒绝落库 |
| K8s 客户端封装 `KubernetesClient` | **包含** | 按集群编码从库中取凭证、建立连接；本期只提供版本查询，供执行器复用 |
| 凭证的删除 | **不包含** | 凭证与集群同生命周期，集群本身不可删除，凭证也不提供删除 |
| Token 加密存储 | **不包含** | 本期明文落库，接口永不回显明文；加密留作扩展（见第 9 章） |
| 使用凭证下发工作负载 | **不包含** | 属于发布执行器，本期只打通"连得上" |

### 1.3 术语

| 术语 | 含义 |
|---|---|
| API Server | K8s 集群的入口组件，所有 kubectl、客户端 SDK 的请求都经它认证鉴权后再处理（或转发给其他组件） |
| ServiceAccount Token | JWT 形式的身份凭证，放在请求头 `Authorization: Bearer <token>` 中 |
| RBAC | 基于角色的访问控制：Token 决定"你是谁"，RBAC 决定"你能做什么"。一个 token 可能认证通过（身份合法）但访问某资源被拒（403） |
| client-java | Kubernetes 官方 Java 客户端（`io.kubernetes:client-java`）。它是客户端库，通过 HTTP 调 K8s REST API，与集群版本是两个独立的版本线 |
| 凭证（credential） | 本文指 API Server 地址 + Token（+ 是否校验证书）的组合 |

---

## 2. 设计决策

| # | 决策点 | 结论 | 理由 |
|---|---|---|---|
| C1 | 凭证放哪里 | **独立表 `kubernetes_cluster_credential`**，`cluster_code` 关联 `cluster.code` | 不往 `cluster` 加字段：`cluster` 是所有类型集群的通用表，URL / Token 只对 K8s 有意义；独立表让"K8s 专属"这件事在模型上显式表达，将来主机集群的 SSH 凭证等另建表，互不干扰 |
| C2 | 表的粒度 | **一个集群一条凭证**（`cluster_code` 唯一） | 一个集群只有一个 API Server 入口；多套凭证（如只读账号 / 发布账号）本期不需要，需要时再加 `purpose` 字段区分 |
| C3 | 新增还是修改 | **对外一个"保存"动作，服务层 Upsert** | 用户心智是"给这个集群配一下连接"，不该关心库里有没有记录；页面也只有一个编辑入口 |
| C4 | Token 存储 | **明文落库，接口永不回显明文** | 执行器需要拿明文去调 K8s API，加密需要额外的密钥管理（密钥放哪、怎么轮换），本期不做；通过"列表、详情均不返回明文，编辑时留空表示沿用"把泄露面压到最小（见第 6 章） |
| C5 | 连接测试的探测方式 | **两步：`GET /version` + `CoreV1Api.listPodForAllNamespaces(limit=1)`** | `/version` 匿名可访问，只能证明"地址通、证书通"，token 错了也返回 200；`listPods` 需要认证，无效 token 得到 401，权限不足得到 403。两步合起来同时回答"地址对不对、证书通不通、token 有效不有效、权限够不够"。选 pods 而非 nodes：发布平台的 CD 身份（`rollouts-cd-client`）按 RBAC 没有 nodes 读权限，但有 pods 读权限（执行发布必然需要），用 nodes 会把合法 CD Token 误判为 403。不依赖新版集群才有的 API，1.23 等旧版本集群同样可用（见 4.4） |
| C6 | 保存前是否强制测试 | **服务端强制**：保存接口内部先探测，失败则拒绝落库 | 不能只靠前端：绕过前端直接调接口就能存进一条坏配置，到发布时才暴露；服务端强制保证库里的凭证一定是"保存那一刻连得上"的 |
| C7 | 证书校验 | 提供 `verify_ssl` 开关，**默认开启** | 自签名证书的集群很常见，但默认关掉不安全；默认开启则自签名集群连不上，所以让用户在页面上显式选择放宽。开关存在库里，测试与执行器共用同一配置，避免"测试通了、执行时证书报错" |
| C8 | 客户端装配方式 | **不注册 Spring Bean；`KubernetesClient` 内部按 `clusterCode` 懒加载并缓存 `ApiClient`** | 凭证在库里、集群有多个，启动时无法确定连接参数，也不能在启动时预热；首次访问某集群时按库中凭证构建 `ApiClient` 并缓存，之后复用同一个连接池。缓存不提供进程内失效：平台多实例部署，本地失效只对当前实例生效，其他实例仍持旧凭证；且凭证几乎不变，变更后重启服务即可（见 4.3） |
| C9 | 页面形态 | **独立页面「K8s 集群凭证」**，挂在后台配置菜单下 | 集群管理页是所有类型集群的通用列表，把只对 K8s 行生效的按钮混进去很别扭，要看配了什么地址、什么版本还得逐个点开弹框；独立页面把语境限定在 K8s，URL / 状态 / 版本直接作为列展示（见 5.1） |
| C10 | client-java 版本 | **17.0.1**，版本由父 POM `dependencyManagement` 统一管理 | client-java 是客户端库，通过 HTTP 调 K8s REST API，**与集群版本是两条独立的版本线**，对旧版集群向后兼容良好。选 17.0.1 是因为它对应 K8s 1.23 的 API 模型，本期只用 `VersionApi` / `CoreV1Api`，任何近几年的版本都能满足；若后续引入 Argo Rollouts 客户端，以其传递依赖为准对齐（见 4.2） |

---

## 3. 数据模型

### 3.1 实体关系

```mermaid
erDiagram
    CLUSTER ||--o| KUBERNETES_CLUSTER_CREDENTIAL : "拥有访问凭证"

    CLUSTER {
        bigint id PK
        varchar code "业务键"
        varchar type "kubernetes / vm / bare_metal"
        varchar env
        tinyint deleted
    }
    KUBERNETES_CLUSTER_CREDENTIAL {
        bigint id PK
        varchar cluster_code FK "引用 cluster.code，唯一"
        varchar api_server_url "API Server 地址"
        text token "ServiceAccount Token，明文"
        tinyint verify_ssl "是否校验证书"
        varchar server_version "最近一次探测到的版本，展示用"
        datetime last_check_time "最近一次连接测试时间"
        datetime create_time
        datetime update_time
        tinyint deleted
    }
```

说明：

- **一个 `cluster` 最多对应一条 `kubernetes_cluster_credential`，一条凭证必然对应一个 `cluster`**。未配置凭证的集群没有记录；`vm` / `bare_metal` 集群永远没有凭证记录。
- 关联键是 `cluster_code` 而不是 `cluster.id`，与 `app_kubernetes_cluster` 保持一致：整个模型以业务键串联，`code` 不可变，引用稳定。
- 不使用物理外键，引用完整性由服务层保证（与现有三张表一致）：保存时校验 `cluster` 存在、未删除且 `type = kubernetes`。
- 凭证表不做逻辑删除业务：`deleted` 字段只是与其他表保持结构统一，本期没有任何接口会把它置 1。

### 3.2 kubernetes_cluster_credential（K8s 集群访问凭证）

| 字段 | 类型 | 必填 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | `BIGINT` | 是 | 自增 | 主键 |
| `cluster_code` | `VARCHAR(200)` | 是 | — | 集群编码，引用 `cluster.code`（必须为 `kubernetes` 类型），未删除记录中唯一 |
| `api_server_url` | `VARCHAR(500)` | 是 | — | API Server 地址，如 `https://192.168.10.130:6443`。必须以 `http://` 或 `https://` 开头，末尾 `/` 入库前去掉 |
| `token` | `TEXT` | 是 | — | ServiceAccount Token（不含 `Bearer ` 前缀）。K8s 的 SA Token 是 JWT，常见长度 900~1100 字符，`VARCHAR` 不好估上限，用 `TEXT` |
| `verify_ssl` | `TINYINT(1)` | 是 | `1` | 是否校验 API Server 证书：1 校验，0 不校验（自签名证书集群用） |
| `server_version` | `VARCHAR(50)` | 否 | `NULL` | 最近一次**保存**时探测到的 `gitVersion`，如 `v1.23.3`。纯展示用，执行器不依赖 |
| `last_check_time` | `DATETIME` | 否 | `NULL` | 最近一次**保存**时探测成功的时间。用于列表展示"上次验证于"；行级「测试连接」不更新此字段 |
| `create_time` | `DATETIME` | 是 | `CURRENT_TIMESTAMP` | 创建时间 |
| `update_time` | `DATETIME` | 是 | `CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP` | 更新时间 |
| `deleted` | `TINYINT(1)` | 是 | `0` | 与其他表统一；本期恒为 0 |

说明：

- **`server_version` / `last_check_time` 只在保存时探测成功才写入**（保存前的强制探测与写库在同一动作里）。单独的「测试连接」接口不写库，测试失败也不改这两个字段，这样列表上看到的版本一定是"某次保存时真的连上拿到的"，而不是半截数据。
- **`api_server_url` 的规范化**在服务层完成：trim、去掉末尾所有 `/`。`https://a:6443/` 与 `https://a:6443` 视为同一个地址，避免用户重复配置时因末尾斜杠产生两份记录。
- **`token` 入库前去掉可能误带的 `Bearer ` 前缀**并 trim。用户从 kubeconfig 复制时偶尔会连前缀一起复制，服务层兜一层，client 侧统一按 `setApiKeyPrefix("Bearer")` 拼接。

### 3.3 索引与唯一性

| 索引 | 类型 | 用途 |
|---|---|---|
| `PRIMARY KEY (id)` | 主键 | — |
| `UNIQUE KEY uk_cluster_code (cluster_code)` | **唯一** | 一个集群一条凭证；Upsert 的"查有无"走这里 |

**这张表用数据库唯一索引，与现有三张表"业务键不建唯一索引"的做法不同**，原因：

1. 本表**没有逻辑删除业务**（凭证与集群同生命周期，集群不可删），不存在"软删后同名重建撞唯一键"的问题，现有三张表不建唯一索引的顾虑在这里不成立。
2. Upsert 是"先查后插/更新"，并发下两次保存同一集群可能都查到"无记录"然后都插入；唯一索引让第二条直接失败，由服务层捕获后转为友好提示，比静默产生两条记录好。

---

## 4. 后端设计

### 4.1 模块与包结构

```
deploy-backend/
├── pom.xml                                              # 父 POM：dependencyManagement 增加 client-java 版本
├── sql/
│   ├── kubernetes_cluster_credential.sql                # 单表 DDL
│   └── init.sql                                         # 聚合脚本同步追加
├── deploy-backend-common/
│   └── com/seayang/deploy/common/
│       ├── constants/KubernetesClusterCredentialConstants.java
│       └── exception/KubernetesClientException.java     # K8s 调用失败（区别于 BusinessException）
├── deploy-backend-dao/
│   └── com/seayang/deploy/dao/
│       ├── entity/KubernetesClusterCredential.java
│       ├── mapper/KubernetesClusterCredentialMapper.java
│       └── repository/KubernetesClusterCredentialRepository.java
│   resources/mapper/KubernetesClusterCredentialMapper.xml
├── deploy-backend-facade/
│   └── com/seayang/deploy/facade/
│       ├── api/KubernetesClusterCredentialApi.java
│       ├── request/KubernetesClusterCredentialSaveRequest.java
│       ├── request/KubernetesClusterCredentialTestRequest.java
│       └── response/
│           ├── KubernetesClusterCredentialResponse.java
│           └── KubernetesConnectionTestResponse.java
└── deploy-backend-service/
    └── com/seayang/deploy/service/
        ├── controller/KubernetesClusterCredentialController.java
        ├── service/
        │   ├── KubernetesClusterCredentialService.java
        │   └── impl/KubernetesClusterCredentialServiceImpl.java
        └── k8s/                                        # ★ 新增包
            ├── KubernetesClientFactory.java            # 按连接参数构建 ApiClient
            ├── KubernetesClient.java                   # 按集群编码懒加载 + 缓存 ApiClient
            └── KubernetesConnectionTester.java         # 连接探测（临时 ApiClient，不走缓存）
```

**为什么放 `service` 模块的 `k8s` 包**：`client-java` 是对外部系统的调用库，和 MyBatis、Druid 一样属于"基础设施客户端"，不是领域模型（不该进 `dao`），也不是通用工具（不该进 `common`）。它是执行器的基础能力，和 Controller / Service 同在业务层最自然；后续 Argo Rollouts 执行器也放这个包下，形成 `service.k8s` 这一个 K8s 相关的聚集地。

### 4.2 依赖引入

父 POM `deploy-backend/pom.xml` 的 `<properties>` 增加：

```xml
<kubernetes-client.version>17.0.1</kubernetes-client.version>
```

`<dependencyManagement>` 增加：

```xml
<dependency>
    <groupId>io.kubernetes</groupId>
    <artifactId>client-java</artifactId>
    <version>${kubernetes-client.version}</version>
</dependency>
```

`deploy-backend-service/pom.xml` 增加：

```xml
<dependency>
    <groupId>io.kubernetes</groupId>
    <artifactId>client-java</artifactId>
</dependency>
```

**client-java 版本与集群版本的关系**：两者是独立的版本线。client-java 只是把 K8s REST API 用 Java 封装了一层，HTTP 协议（路径、JSON 结构）是稳定的，K8s 自身也严格保证 API 向后兼容，因此**较新的 client-java 可以调较旧的集群，较旧的 client-java 也可以调较新的集群**（只要不涉及新版本才有的 API 或字段）。K8s 官方给每个 client-java 版本标注"对应"的集群版本，含义是"生成的模型与该版本一致"，不是"只能调该版本"。本项目按 1.23 选 17.0.1，但本期用到的 `VersionApi` / `CoreV1Api.listPodForAllNamespaces` 自 1.x 早期就有，换任何近期版本都不影响功能。

client-java 17.0.1 的要点：

- 要求 **Java 8+**，本项目 JDK 17 满足。
- API 为直接方法调用风格：`new VersionApi(apiClient).getCode()` 返回 `VersionInfo`；`new CoreV1Api(apiClient).listPodForAllNamespaces(allowWatchBookmarks, continue, fieldSelector, labelSelector, limit, pretty, resourceVersion, resourceVersionMatch, timeoutSeconds, watch)`。注意各 list 方法的参数顺序并不一致（`listNode` 的 `pretty` 在首位、`limit` 第 6 位；`listPodForAllNamespaces` 的 `limit` 在第 5 位、`pretty` 为第 6 位的 String），调用时需按 javap 核对。
- 底层 HTTP 客户端是 OkHttp，由 `ApiClient` 内部持有；`setVerifyingSsl(false)` 时 `ApiClient` 自行装配 trust-all 的 `TrustManager` 与放宽的 `HostnameVerifier`，业务代码不需要手写 `SSLContext`。
- 传递依赖包含 okhttp、gson、swagger-annotations 等，与 Spring Boot 4 的依赖树无冲突（Spring Boot 不管理这些坐标）。
- **与 Argo 客户端共存**：若将来引入 Argo Workflows / Rollouts 的 Java 客户端（如 `argo-client-java`），其模型类是针对特定 client-java 版本编译的，必须以其传递依赖为准锁定 client-java 版本，否则运行期会出现 `NoSuchMethodError`。本期不涉及，到时再对齐。

### 4.3 K8s 客户端装配

多集群 + 凭证在库，决定了**不能在 Spring 启动时注册固定的 `ApiClient` Bean**，也不能在启动时预热（启动时库里有哪些集群、凭证是否已配置都不确定）。做法是：**按 `clusterCode` 懒加载，首次访问时构建并缓存，之后复用**。

拆成两个类：

#### KubernetesClientFactory

无状态 `@Component`，输入连接参数，输出配置完成的 `ApiClient`：

```java
public ApiClient create(String apiServerUrl, String token, boolean verifySsl) {
    ApiClient client = new ApiClient();
    client.setBasePath(apiServerUrl);
    client.setApiKey(token);                    // 不含 "Bearer " 前缀
    client.setApiKeyPrefix("Bearer");
    client.setVerifyingSsl(verifySsl);           // false 时自动 trust-all + 放宽 hostname 校验
    client.setConnectTimeout(properties.getConnectTimeoutMs()); // 默认 10_000
    client.setReadTimeout(properties.getReadTimeoutMs());       // 默认 30_000
    client.setUserAgent("deploy-platform");
    return client;
}
```

- 超时参数由 `application.yml` 的 `kubernetes.client.connect-timeout-ms` / `read-timeout-ms` 提供，带默认值，所有集群共用一套（本期不做按集群的超时配置）。
- `ApiClient` 内部持有一个 `OkHttpClient`（含连接池与调度器）和一个 Gson 实例，构造成本不高但也不是零：**每个集群只构建一次，长期复用**，让同一集群的多次请求共享 TCP 连接。

#### KubernetesClient

面向业务的门面，`@Component`，按**集群编码**工作，内部维护缓存：

```java
public class KubernetesClient {

    /** clusterCode → ApiClient，懒加载 */
    private final ConcurrentHashMap<String, ApiClient> clients = new ConcurrentHashMap<>();

    /** 取或建：缓存命中直接返回；未命中则查库取凭证 → factory.create → 放入缓存 */
    public ApiClient getApiClient(String clusterCode);

    /** 便捷方法：查询集群版本 */
    public String getServerVersion(String clusterCode);
}
```

- **`getApiClient` 的流程**：`clients.computeIfAbsent(clusterCode, code -> build(code))`。`build` 从 `KubernetesClusterCredentialRepository` 取凭证；凭证不存在抛 `BusinessException`（"集群 xxx 尚未配置 K8s 访问凭证"），存在则调 `factory.create(...)`。
- **缓存 key 用 `clusterCode`** 而不是 URL：URL 会随凭证修改而变，集群编码不变。
- **凭证变更后需重启服务**：缓存随进程生命周期存在，不提供 `evict` 之类的进程内失效接口。原因：平台多实例部署，进程内失效只对处理保存请求的那个实例生效，其他实例仍持有旧 `ApiClient`，机制本身就不完整；而凭证变更频率极低，重启一次即可让所有实例统一用新凭证重建。
- **并发**：`ConcurrentHashMap.computeIfAbsent` 对同一 key 的构建是**原子**的（Javadoc：*"The entire method invocation is performed atomically"*），多个线程同时首次访问同一集群只会构建一次，后到的线程阻塞等待前者算完后直接取结果，**不需要额外加锁**。三个注意点：
  1. 锁粒度是哈希槽（bin）而非 key，同一槽内不同 `clusterCode` 的首次访问也会串行。`build` 里有一次 DB 查询，若 DB 响应慢会短暂阻塞同槽的其他集群；集群数量为个位数到十几个、且仅首次访问触发，可接受。
  2. 映射函数内不得再操作同一个 map（会死锁或抛 `IllegalStateException`），`build` 只做"查库 → `factory.create`"，不碰 `clients`。
  3. 凭证不存在时 `build` 抛 `BusinessException` 而非返回 `null`：异常从 `computeIfAbsent` 原样抛出，map 不留任何痕迹，配置好凭证后再访问会重新构建。
- 本期只提供 `getServerVersion`；后续执行器需要的 `AppsV1Api`（Deployment）、`Argo Rollouts` 自定义资源等，直接 `new AppsV1Api(kubernetesClient.getApiClient(clusterCode))` 即可，连接管理不用再写一遍。`getServerVersion` 内部调用 `new VersionApi(apiClient).getCode().getGitVersion()`。

**连接测试不走缓存**：测试接口要用"表单里正在填的参数"建连，而不是库里的凭证，所以 `KubernetesConnectionTester` 自己调 `factory.create(...)` 建临时 `ApiClient`，用完丢弃。这类调用只在用户配置时发生，频率极低，不需要缓存。

### 4.4 连接探测流程

连接测试接口与保存接口共用同一段探测逻辑 `KubernetesConnectionTester.test(url, token, verifySsl)`，分两步。探测用**表单参数**建临时 `ApiClient`（经 `KubernetesClientFactory.create`），不走 `KubernetesClient` 的缓存——缓存里的 `ApiClient` 绑定的是库中旧凭证，不是用户正在填的：

```mermaid
sequenceDiagram
    participant T as KubernetesConnectionTester
    participant F as KubernetesClientFactory
    participant K as K8s API Server

    T->>F: create(url, token, verifySsl)
    F-->>T: ApiClient（临时，探测后丢弃）

    rect rgb(245, 245, 245)
    Note over T,K: 第一步：GET /version（匿名接口）
    T->>K: GET /version
    K-->>T: 200 VersionInfo（gitVersion 等）
    end

    rect rgb(245, 245, 245)
    Note over T,K: 第二步：GET /api/v1/pods?limit=1（需认证 + pods 读权限）
    T->>K: GET /api/v1/pods?limit=1（Authorization: Bearer token）
    K-->>T: 200 V1PodList
    end

    T->>T: 两步都通过 → 测试成功
```

| 步骤 | 调用 | 能证明什么 | 失败时意味着 |
|---|---|---|---|
| ① | `VersionApi.getCode()` | 地址可达、端口对、TLS 握手通过（或已放宽）；顺带拿到版本号 | 地址写错 / 网络不通 / 证书不被信任 |
| ② | `CoreV1Api.listPodForAllNamespaces(..., limit=1, ...)` | token 有效（能通过认证）；token 对应的身份有 `pods` 的 list 权限 | `401` token 无效 / 过期；`403` token 有效但 RBAC 不足 |

**为什么必须两步**：`/version` 是匿名接口，**不带 token 时返回 200**，单靠它测不出凭证问题；`listPods` 需要认证，无效 token 会得到 `401`、权限不足得到 `403`。两者组合才能完整回答用户最关心的四个问题——地址对不对、证书通不通、token 有效不有效、权限够不够。

**为什么选 `listPods` 而不是其他需认证的接口**：

探测用的资源必须是**发布平台真正会用的权限**，否则会把配置正确的 CD Token 误判为 403。发布平台的 CD 身份由 `deploy/k8s/rollouts-cd-rbac.yml` 定义（`argo-rollouts/rollouts-cd-client`），其 ClusterRole 授予的是 `argoproj.io/rollouts`、`apps/deployments|replicasets`、`core/services|pods|pods/log|events`、`apiextensions.k8s.io/customresourcedefinitions`（只读）的 cluster 级权限，**不含 `nodes`**。CI 身份（`argo/argo-server`）则相反：有 `nodes` / `pods` 但没有 `rollouts`。两者的权限是刻意分开的（审计可区分身份、token 可独立轮换、权限互不膨胀），探测不应要求 CD Token 具备它本来就不该有的权限。

| 候选 | 结论 |
|---|---|
| `listNamespace` | ✗ 需要 `namespaces` 权限；CD SA 没有，会误报 403 |
| `listNode(limit=1)` | ✗ `nodes` 不在 CD RBAC 内，`rollouts-cd-client` 实测 403（见 11.3）。初版设计选了它，验证后改为 pods |
| `listRollouts`（`argoproj.io/v1alpha1`） | ✗ 依赖 Rollouts CRD 已安装；能区分 CD / CI 身份，但探测的是"是否 Rollouts 集群"而非"token 能否用"，若目标集群未装 CRD 会 404 误导。可留作执行器阶段的二次校验 |
| `SelfSubjectReview`（`authentication.k8s.io/v1`） | ✗ 理论上最合适（任何合法 token 都能调、无需 RBAC），但它是 **K8s 1.28 才有的稳定版 API**，1.23 等旧版本集群不存在该端点，会直接 404。本期目标集群含 1.23，不能用 |
| **`listPodForAllNamespaces(limit=1)`** | ✓ **采用**。`pods` 在 CD RBAC 内（执行发布必须读 Pod 状态），也是 CI 身份有的权限；cluster-scope、1.x 全版本可用；`limit=1` 开销极小。CD Token 实测 200，无效 Token 实测 401 |

**403 的处理**：`listPods` 返回 `403` 说明 token **认证通过但 RBAC 不足**——这是一个有价值的区分：地址对、证书通、token 对，只是这个 token 没有 `pods` 读权限。本期把 403 归为**失败**：`pods` 读权限是 CD 执行发布的必要权限（`rollouts-cd-rbac.yml` 已授予），连 `pods` 都读不了通常意味着 token 配错了（比如用成了其他 namespace 的只读账号）或授错了角色；但提示信息要明确告诉用户是权限问题而非 token 错误：**"Token 认证通过，但缺少 pods 读取权限（403）。请为该 ServiceAccount 授予 pods 的 get/list 权限，或改用权限更全的 Token。"** 响应体中的 `reason: Forbidden` 原样带出，便于定位。若将来目标集群出现只给 namespace 级 `Role`（而非 ClusterRole）的 SA，`listPodForAllNamespaces` 也会 403，届时需把探测改为 `listNamespacedPod` 按指定 namespace 探测，或把 403 降级为警告。

**为什么不用 1.28 的 `SelfSubjectReview` 作为可选加速路径**：为旧集群做分支（先试 SelfSubjectReview，404 再回落 listPods）会让探测逻辑变复杂，且两条路径的失败语义不同。本期统一用 `listPods`，等所有目标集群都 ≥ 1.28 后再切换。

**失败时的错误分类**（服务层把 `ApiException` / `IOException` 翻译成可读提示，见 4.7）：

| 现象 | 归类 | 提示 |
|---|---|---|
| 连接超时 / 连接拒绝 / DNS 失败 | 地址不可达 | "无法连接到 API Server，请检查地址、网络与防火墙" |
| `SSLHandshakeException` | 证书问题 | "证书校验失败，若为自签名证书请关闭「校验证书」" |
| `listPods` HTTP `401` | token 无效 | "Token 无效或已过期" |
| `listPods` HTTP `403` | 权限不足 | "Token 认证通过，但缺少 pods 读取权限（403），请为该 ServiceAccount 授予 pods 的 get/list 权限" |
| 其他 HTTP 状态 / 响应解析失败 | 服务端异常 | "API Server 返回异常（HTTP xxx）"。`/version` 返回 `401` / `403` 时单独提示："API Server 拒绝匿名访问 /version，请确认集群是否关闭了匿名访问，或改用带 token 的探测方式"——默认集群的 `/version` 通过 `system:public-info-viewer` 对匿名开放，加固集群可能关闭。**实测注意**：本期目标集群不带 token 访问 `/version` 为 200，但带**无效** token 访问则直接 401（K8s 对"提供了凭证但无效"返回 401，不降级为匿名），因此无效 Token 的失败会落在第一步、归类 `CONNECT`，而非设计初稿预期的第二步 `AUTH`（见 11.3 ③） |

### 4.5 接口设计

统一前缀 `/cluster/credential`，挂在现有 `ClusterApi` 之外的独立 API 接口 `KubernetesClusterCredentialApi`，由 `KubernetesClusterCredentialController` 实现。类上标注 `@RequireLogin`，所有接口需登录态。

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/cluster/credential/list` | 凭证列表：返回所有 `type = kubernetes` 的集群，附带凭证信息（有 / 无、地址、版本、上次验证时间）；token 不回显 |
| `GET` | `/cluster/credential/detail` | 单个集群的凭证详情，`?clusterCode=`；token 不回显 |
| `POST` | `/cluster/credential/test` | 测试连接：入参 `apiServerUrl`（条件必填）、`token`（可空）、`verifySsl`、`clusterCode`（可空）；返回是否成功、失败阶段、版本、耗时。**只探测、不写库** |
| `PUT` | `/cluster/credential` | 保存（Upsert）：内部先测试，失败拒绝落库；`token` 为空表示沿用库中旧 token |

#### 列表：`GET /cluster/credential/list`

以 **K8s 集群为主表左连接凭证表**，这样"还没配置凭证的集群"也会出现在列表里，用户才知道有哪些集群需要配。

```sql
SELECT c.code, c.env, k.api_server_url, k.server_version, k.last_check_time, ...
FROM cluster c
LEFT JOIN kubernetes_cluster_credential k ON k.cluster_code = c.code AND k.deleted = 0
WHERE c.deleted = 0 AND c.type = 'kubernetes'
ORDER BY c.code
```

响应 `KubernetesClusterCredentialResponse`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `clusterCode` | `String` | 集群编码 |
| `clusterEnv` | `String` | 环境（来自 `cluster.env`，便于列表直接展示） |
| `configured` | `Boolean` | 是否已配置凭证 |
| `apiServerUrl` | `String` | API Server 地址，未配置为 `null` |
| `tokenMasked` | `String` | 脱敏后的 token：仅保留末 4 位，前缀 `****`，如 `****9fAb`；未配置为 `null` |
| `tokenConfigured` | `Boolean` | 是否已设置 token。因 `token` 列非空且新增时必填，本字段与 `configured` 恒等，仅为前端语义清晰而保留 |
| `verifySsl` | `Boolean` | 是否校验证书 |
| `serverVersion` | `String` | 最近一次保存时探测成功拿到的版本 |
| `lastCheckTime` | `Date` | 最近一次保存时探测成功的时间 |
| `updateTime` | `Date` | 凭证最后修改时间 |

#### 详情：`GET /cluster/credential/detail?clusterCode=`

返回同一条 `KubernetesClusterCredentialResponse`。未配置时 `configured = false`，其余字段为 `null`——**不抛"不存在"**，前端据此直接展示空表单。

#### 测试连接：`POST /cluster/credential/test`

入参 `KubernetesClusterCredentialTestRequest`：

| 字段 | 必填 | 说明 |
|---|---|---|
| `clusterCode` | 否 | 编辑态 / 行级测试传入。传了则允许 `apiServerUrl` / `token` 留空，留空的从库中该集群的已保存凭证取 |
| `apiServerUrl` | 条件 | 本次要测试的地址。**与 `clusterCode` 至少一个非空**；`apiServerUrl` 为空时必须传 `clusterCode`，按库中值取地址 |
| `token` | 否 | 本次要测试的 token；为空时按 `clusterCode` 取库中旧值；两者都没有则报错 |
| `verifySsl` | 是 | 是否校验证书。行级测试时前端传库中值（列表已返回 `verifySsl`） |

> 三种典型入参组合：① 新增态 `clusterCode` + `apiServerUrl` + `token`；② 编辑态只改地址 `clusterCode` + `apiServerUrl`，`token` 留空；③ 行级测试只传 `clusterCode`，地址 / token 都留空。`clusterCode` 与 `apiServerUrl` 都为空、或 `clusterCode` 为空且 `token` 为空，均抛 `BusinessException`。

响应 `KubernetesConnectionTestResponse`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `success` | `Boolean` | 两步是否都通过 |
| `stage` | `String` | 失败发生在哪一步：`CONNECT`（地址 / 证书）/ `AUTH`（token 无效）/ `FORBIDDEN`（token 有效但权限不足）/ `OK` |
| `message` | `String` | 成功时为"连接成功"；失败时为 4.4 表中的可读提示 |
| `serverVersion` | `String` | 第一步拿到的 `gitVersion`（第一步通过即有值，即便第二步失败） |
| `costMs` | `Long` | 两步总耗时 |

> 测试接口**不抛业务异常**来表示"连不上"：连不上是测试的正常结果之一，用 `success=false` + `stage` + `message` 表达，HTTP 200、`Result.code = 200`。只有入参非法（`clusterCode` 与 `apiServerUrl` 都为空、token 无来源、地址格式错误）才抛 `BusinessException`。
>
> `serverVersion` 在第二步失败时也可能有值（第一步已通过），前端可据此提示"地址通了、版本是 v1.23.3，但 Token 有问题"，比单纯报错更有帮助。

#### 保存：`PUT /cluster/credential`

入参 `KubernetesClusterCredentialSaveRequest`：

| 字段 | 必填 | 说明 |
|---|---|---|
| `clusterCode` | 是 | 集群编码，必须是 `type = kubernetes` 且未删除的集群 |
| `apiServerUrl` | 是 | API Server 地址 |
| `token` | 否 | 新增时必填；修改时为空表示沿用旧 token |
| `verifySsl` | 是 | 是否校验证书 |

处理顺序：

1. 校验 `clusterCode` 存在、未删除、`type = kubernetes`（否则 `BusinessException`）。
2. 规范化 `apiServerUrl`（trim、去末尾 `/`、校验 `http(s)://` 前缀、长度 ≤ 500）与 `token`（trim、去 `Bearer ` 前缀）。
3. 决定本次生效的 token：请求非空用请求的；为空则取库中旧值；旧值也没有则报"Token 不能为空"。
4. **调用探测逻辑**（4.4）；失败则抛 `BusinessException`，提示信息 = `message`，前端直接展示。
5. 探测成功 → 按 `cluster_code` 查有无记录：无则 `INSERT`，有则 `UPDATE`（只 SET `api_server_url`、`token`、`verify_ssl`、`server_version`、`last_check_time`）。
6. 返回保存后的 `KubernetesClusterCredentialResponse`（token 脱敏）。

> **凭证变更后需重启服务**：`KubernetesClient` 内缓存的 `ApiClient` 不会因保存而失效（多实例下进程内失效不完整，见 4.3）。修改凭证后重启各实例，访问时才会按新凭证重建客户端。

> **探测在事务外执行，`@Transactional` 只包裹第 5 步的写库**。不要把探测放进事务方法：Spring 事务一开始（`doBegin`）就从数据源取走连接，而探测最长要等 connect + read 两段超时（默认 10s + 30s），放在事务里会把这条连接占住这么久。实现上 Service 的保存方法不加事务注解，内部调用一个带 `@Transactional` 的 `upsert(...)` 私有/代理方法完成写库（注意自调用不走代理，需通过注入的自身 Bean 或 `TransactionTemplate` 触发）。

### 4.6 服务层规则

| 编号 | 规则 |
|---|---|
| K1 | `clusterCode` 引用的集群必须存在、`deleted = 0` 且 `type = kubernetes` |
| K2 | `api_server_url` 必填、以 `http://` 或 `https://` 开头、长度 ≤ 500；入库前 trim 并去掉末尾所有 `/` |
| K3 | `token` 入库前 trim 并去掉 `Bearer ` 前缀（大小写不敏感）；新增时必填，修改时为空表示沿用旧值 |
| K4 | 保存前必须探测成功；探测使用的参数 = 即将落库的参数，保证"库里的 = 测过的" |
| K5 | 一个集群最多一条凭证：`uk_cluster_code` 唯一索引兜底；捕获 `DuplicateKeyException` 转为"凭证已存在，请刷新后重试" |
| K6 | 列表、详情、保存接口的响应均**不包含 token 明文**，只返回 `tokenMasked`（末 4 位） |
| K7 | `server_version` / `last_check_time` 只在**保存**时探测成功才写入；单独的测试接口不写库，探测失败也不修改 |
| K8 | 凭证不提供删除接口 |

### 4.7 异常与错误码

| 异常 | 何时抛 | HTTP / code | 前端处理 |
|---|---|---|---|
| `BusinessException` | 入参校验失败、集群不存在 / 非 K8s、保存前探测失败 | 200 / `500` | `ElMessage.error(message)` |
| `KubernetesClientException`（新增，`common` 模块） | **执行器路径**：`KubernetesClient.getServerVersion` 等方法调用 K8s 失败（`ApiException` / `IOException`）时包装后**原样抛给调用方**，本期由后续执行器统一处理。**探测路径不走它**：`KubernetesConnectionTester` 自己把 `ApiException` / `IOException` 翻译成 `stage` + `message` 填进 `KubernetesConnectionTestResponse`，不抛此异常 | 200 / `500` | 本期无调用方；执行器接入时统一处理 |
| 测试接口的"连不上" | 探测失败 | 200 / `200`，`data.success = false` | 弹框内红字展示 `message` |

`KubernetesClientException` 携带 `stage`（`CONNECT` / `AUTH` / `FORBIDDEN` / `UNKNOWN`）与原始 `ApiException` / `IOException`，便于日志排查；日志只记 URL 与 HTTP 状态，**不记 token**。

---

## 5. 前端设计

### 5.1 页面形态

**独立页面「K8s 集群凭证」**，路由 `/kubernetes-cluster-credential`，菜单挂在「后台配置」下，与「集群管理」「应用集群管理」并列。

没有采用"在集群管理页操作列加按钮 + 弹框"的原因：

| 维度 | 集群管理页加按钮 | 独立页面（采用） |
|---|---|---|
| 语境 | 集群管理是**所有类型**集群的通用页，按钮只对 `kubernetes` 行显示，`vm` / `bare_metal` 行要么空着要么显示 `-` | 页面本身只列 K8s 集群，语境纯粹 |
| 查看 | 要看某个集群配了什么地址、什么版本，必须逐个点开弹框 | 地址 / 版本 / 上次验证时间直接是列，一眼扫完 |
| 一致性 | — | 与「应用集群管理」（`app_kubernetes_cluster` 同样是 K8s 专属、独立成页）做法一致 |
| 演进 | 弹框承载不了更多内容 | 以后要加多凭证、CA 证书、连接历史，直接在页面里长 |

### 5.2 页面结构

```
┌─ 后台配置 › K8s 集群凭证 ──────────────────────────────────────────────────────────┐
│  K8s 集群凭证                                                                      │
│  为 K8s 集群配置 API Server 地址与访问 Token；保存前会先测试连接，                    │
│  测试通过才会落库。Token 不会回显明文。                                             │
│                                                                                   │
│  [集群编码 ______] [环境 ▾] [搜索]                                                  │
│  ┌──────────────────────────────────────────────────────────────────────────────┐ │
│  │ 集群编码          │ 环境 │ 状态   │ API Server       │ 版本    │ 上次验证             │ 操作 │
│  ├──────────────────────────────────────────────────────────────────────────────┤ │
│  │ k8s-hz-a-prod-01 │ 生产 │ 已配置 │ https://10.0.0.1 │ v1.23.3 │ 2026-12-27 10:00:00 │ 编辑 │
│  │ k8s-hz-a-test-01 │ 测试 │ 已配置 │ https://10.0.0.2 │ v1.23.3 │ 2026-12-26 18:12:00 │ 编辑 │
│  │ k8s-sh-a-prod-01 │ 生产 │ 未配置 │ -                │ -       │ -                    │ 配置 │
│  └──────────────────────────────────────────────────────────────────────────────┘ │
│                                                                      共 3 条  < 1 >  │
└───────────────────────────────────────────────────────────────────────────────────┘
```

| 列 | 内容 |
|---|---|
| 集群编码 | `clusterCode`，点击可跳转「应用集群管理」并按 `clusterCode` 预过滤（沿用现有 `goRelation` 做法） |
| 环境 | `clusterEnv`，`el-tag`：`prod` 红色、`test` 绿色（与集群管理页配色一致） |
| 状态 | `configured` → `已配置`（`success` tag）/ `未配置`（`info` tag） |
| API Server | `apiServerUrl`，`show-overflow-tooltip`；未配置显示 `-` |
| 版本 | `serverVersion`；未配置或未测过显示 `-` |
| 上次验证 | `lastCheckTime`，`yyyy-MM-dd HH:mm:ss`（后端已格式化）；显示 `-` 时表示未测过 |
| 操作 | 已配置行：「编辑」+「测试连接」；未配置行：「配置」 |

**为什么列表不做分页**：K8s 集群数量是个位数到十几个的量级，一页全展示比翻页更好用；接口返回全量列表，前端用 `el-table` 直接渲染。搜索栏只做本地过滤（集群编码包含、环境相等）。

### 5.3 新增 / 编辑弹框

独立组件 `src/views/kubernetes-cluster-credential/components/CredentialDialog.vue`，`width="600px"`，`destroy-on-close`。

| 表单项 | 控件 | 校验 | 说明 |
|---|---|---|---|
| 集群编码 | `el-input`，**disabled** | — | 从列表行带入，只展示；凭证永远跟随集群，不可在弹框里换集群 |
| 环境 | 文本 | — | 只展示，帮助用户确认"改的是生产还是测试" |
| API Server 地址 | `el-input` | 必填；`^https?://`；≤ 500 | placeholder：`https://192.168.10.130:6443` |
| Token | `el-input type="password" show-password` | 新增必填；编辑可空 | placeholder：新增 `ServiceAccount Token，不含 Bearer 前缀`；编辑 `留空表示沿用已保存的 Token（****9fAb）` |
| 校验证书 | `el-switch` | — | 默认开；下方灰字提示：`自签名证书的集群可关闭` |
| 连通性 | 「测试连接」按钮 + 结果区 | — | 点击调用测试接口，结果就地展示（见 5.4） |

````
┌─ 编辑 K8s 凭证 ─────────────────────────────────────────────┐
│  集群编码    k8s-hz-a-prod-01（生产）                        │
│  API Server  [https://10.0.0.1:6443                     ]  │
│  Token       [•••••••••••••••••••••••••••••••••••••  👁]  │
│              留空表示沿用已保存的 Token（****9fAb）           │
│  校验证书    (●)  自签名证书的集群可关闭                      │
│  连通性      [测试连接]  ✓ 连接成功 v1.23.3（326ms）         │
│                                             [取消] [保存]  │
└─────────────────────────────────────────────────────────────┘
````

### 5.4 交互规则

**列表页**

- 「配置」→ 打开弹框，表单为空（地址 / token 空、校验证书默认开），标题「配置 K8s 凭证」。
- 「编辑」→ 打开弹框，地址与校验证书回显，token 留空并在 placeholder 里显示脱敏值，标题「编辑 K8s 凭证」。
- 「测试连接」（行级）→ 直接用库中已有凭证调测试接口，按钮 `loading`；结果用 `ElMessage`（成功 `success`，失败 `error` + `message`）。**不刷新列表**：测试接口只探测、不写库，「版本 / 上次验证」两列只在保存时更新。

**弹框内**

- 「测试连接」：先做表单校验（地址必填、格式正确；新增态 token 必填），通过后调测试接口，带 `clusterCode` + 当前表单的地址 / token / 校验证书。编辑态 token 留空时后端自动用旧值。
- 测试结果区：
  - 成功：绿色 `✓ 连接成功 v1.23.3（326ms）`
  - 失败：红色 `✗ <message>`（如 `Token 无效或已过期`、`Token 认证通过，但缺少 pods 读取权限（403）…`）；若后端返回了 `serverVersion`（第一步已通），在失败信息前附一句 `地址可达（v1.23.3），但 …`，帮助用户定位是地址问题还是 token 问题
- **修改表单任意字段后，测试结果清空**——避免"改了地址但旁边还显示上一次的成功"误导用户。
- 「保存」：
  1. 表单校验；
  2. **若本次尚未测试成功**，先自动调一次测试接口（不让用户必须先手点）；失败则红字提示并中止；
  3. 调保存接口（后端仍会再测一次，见 K4，这是双保险，不是冗余——前端这一次是为了给用户即时反馈，后端那一次是安全兜底）；
  4. 成功 → `ElMessage.success('保存成功')`、关闭弹框、刷新列表。
- 「取消」直接关闭，不提示未保存。

**行级「测试连接」与弹框内「测试连接」的区别**：前者测的是**库里已保存的**凭证（用来确认"现在还连不连得上"，比如证书过期后排查），后者测的是**表单里正在填的**凭证。两者都走 `POST /cluster/credential/test`，前者不传 `apiServerUrl` / `token`、只传 `clusterCode`，后端按 `clusterCode` 取库中值测试。

> 行级测试的入参规则见 4.5：`clusterCode` 与 `apiServerUrl` 至少一个非空，留空的地址 / token 按 `clusterCode` 从库中取。

---

## 6. 安全设计

| 风险 | 措施 |
|---|---|
| Token 从接口泄露 | 列表 / 详情 / 保存接口的响应对象 `KubernetesClusterCredentialResponse` **没有 `token` 字段**，只有 `tokenMasked`（末 4 位）。明文只存在于 DAO 实体与 Service 内部 |
| Token 进日志 | 所有日志只打 `clusterCode`、`apiServerUrl`、HTTP 状态；`KubernetesClientException` 的 `getMessage()` 不含 token；禁止对 `KubernetesClusterCredentialSaveRequest` 使用 `log.info("{}", request)` 这类整体打印 |
| Token 进浏览器 | 前端只在用户**主动输入**时持有 token，提交后不缓存；弹框关闭即销毁（`destroy-on-close`）；列表从不接收明文 |
| 坏凭证入库 | 保存前服务端强制探测（K4），探测参数 = 落库参数 |
| 中间人 | 默认 `verify_ssl = true`；关闭校验需用户显式操作，页面上有提示 |
| 权限 | 接口要求登录态（`@RequireLogin`）；本期无角色区分，所有登录用户均可配置——与现有应用 / 集群管理接口一致 |
| 明文落库 | 本期接受。数据库本身的访问控制（账号最小权限、网络隔离）由部署方保障；加密存储见第 9 章 |

---

## 7. 业务规则汇总

| 编号 | 规则 |
|---|---|
| K1 | `clusterCode` 引用的集群必须存在、未删除且 `type = kubernetes` |
| K2 | `api_server_url` 必填、`http(s)://` 开头、≤ 500；入库前 trim 并去末尾 `/` |
| K3 | `token` 入库前 trim 并去 `Bearer ` 前缀；新增必填，修改可空（沿用旧值） |
| K4 | 保存前必须探测成功，探测参数 = 落库参数 |
| K5 | 一个集群最多一条凭证，`uk_cluster_code` 唯一索引兜底 |
| K6 | 所有响应不含 token 明文，只返回末 4 位脱敏 |
| K7 | `server_version` / `last_check_time` 只在**保存**时探测成功才写入；单独的测试接口不写库 |
| K8 | 凭证不提供删除 |
| K9 | 测试接口的"连不上"是正常结果（`success=false`），不是异常；只有入参非法才抛异常 |
| K10 | 测试接口只探测、不写库：`clusterCode` 与 `apiServerUrl` 至少一个非空；地址 / token 留空时按 `clusterCode` 取库中旧值；`clusterCode` 为空且 `token` 也为空则报错 |
| K11 | 列表以 K8s 集群为主表左连接凭证，未配置的集群也出现 |

---

## 8. 测试要点

### 8.1 后端

| 层 | 测试 | 要点 |
|---|---|---|
| DAO | `KubernetesClusterCredentialRepositoryIntegrationTest` | 插入 / 按编码查询 / 更新；`uk_cluster_code` 重复插入抛 `DuplicateKeyException`；逻辑删除过滤 |
| Service | `KubernetesClusterCredentialServiceImplTest`（Mock Repository + Mock `KubernetesConnectionTester`） | 新增：探测失败 → 不落库、抛 `BusinessException`；探测成功 → 落库且 `serverVersion` / `lastCheckTime` 写入。修改：`token` 为空 → 用旧 token 探测且落库不变；`token` 非空 → 用新 token。校验：非 K8s 集群拒绝、地址格式错误拒绝、`Bearer ` 前缀被剥离、末尾 `/` 被去掉 |
| Service | 测试接口 | 探测失败 → `success=false`、`stage` 正确、`message` 可读；`clusterCode` 与 `apiServerUrl` 都空 → 抛异常；只传 `clusterCode` → 用库中地址 / token 探测且**不写库**（`server_version` / `last_check_time` 不变） |
| 客户端 | `KubernetesClientFactoryTest` | `verifySsl=false` 时 `ApiClient.isVerifyingSsl()` 为 false；`apiKey` / `apiKeyPrefix` / `basePath` / 超时设置正确 |
| 客户端 | `KubernetesClientTest`（Mock Repository + Factory） | 同一 `clusterCode` 两次 `getApiClient` 只构建一次且返回同一对象；凭证不存在抛 `BusinessException`；`getServerVersion` 调用失败抛 `KubernetesClientException`（含 `stage` 与原始异常，`getMessage()` 不含 token） |
| 探测 | `KubernetesConnectionTesterTest`（OkHttp MockWebServer 模拟 `/version` 与 `/api/v1/pods`） | `/version` 连接拒绝 → `stage=CONNECT`；`/version` 通、`pods` 401 → `stage=AUTH`；`pods` 403 → `stage=FORBIDDEN`（带 reason）；全部通过 → `stage=OK` 且解析出 `serverVersion`；第一步通过、第二步失败时 `serverVersion` 仍有值；`/version` 返回 401 → `stage=CONNECT` 且提示匿名访问被禁；`ApiException.code=0`（client-java 包装的网络异常）→ `CONNECT` |
| 接口 | `KubernetesClusterCredentialApiIntegrationTest`（`RestTestClient`） | 未登录 401；列表不返回 token 字段；保存成功后详情 `configured=true`、`tokenMasked` 形如 `****xxxx`；保存前探测失败时 HTTP 200 / `code=500` 且库里无记录 |

> 探测逻辑的测试不依赖真实集群：`KubernetesClientFactory` 返回的 `ApiClient` 底层是 OkHttp，测试里把 `basePath` 指向本地 WireMock / MockWebServer 即可模拟 API Server 的两种响应。

### 8.2 前端

手动验证清单：

1. 菜单出现「K8s 集群凭证」，列表列出所有 `kubernetes` 集群，`vm` 集群不出现。
2. 未配置行显示「未配置」+「配置」按钮；已配置行显示地址 / 版本 / 上次验证 +「编辑」「测试连接」。
3. 弹框新增：token 留空 → 校验拦截；地址不带 `http(s)://` → 拦截。
4. 测试连接：错 token → 红字「Token 无效或已过期」；错地址 → 红字「无法连接到 API Server」；正确 → 绿字「连接成功 v1.23.3（xxx ms）」。
5. 改地址后，之前的测试结果消失。
6. 不点测试直接保存：自动测试，失败则不保存；成功则保存并刷新列表，「版本 / 上次验证」两列更新。
7. 编辑：地址回显、token 为空且 placeholder 含脱敏值；只改地址不填 token → 保存成功，旧 token 不变（用旧 token 仍能通过测试接口验证）。
8. 行级「测试连接」：成功 / 失败均只弹 `ElMessage`，列表「版本 / 上次验证」不变（测试接口不写库）。
9. `npm run build` 类型检查通过。

---

## 9. 扩展点

| 扩展 | 做法 |
|---|---|
| Token 加密存储 | 增加 `KubernetesCredentialCrypto`（AES-GCM），密钥来自环境变量或配置中心；读时解密、写时加密，Service 层无感；配套密钥轮换（存 `key_id` 列、双写迁移） |
| CA 证书 | 表增加 `ca_cert TEXT NULL`，`KubernetesClientFactory` 用 `client.setSslCaCert(...)` 信任自签 CA，替代整体关闭校验 |
| 多套凭证 | 表增加 `purpose VARCHAR(50)`（如 `deploy` / `readonly`），唯一索引改为 `(cluster_code, purpose)`；页面按用途分组 |
| 定期健康检查 | 定时任务对所有已配置集群跑一遍探测，刷新 `server_version` / `last_check_time`，列表增加"最近一次连通性"状态列 |
| 凭证删除 / 重置 | 需要时增加 `DELETE /cluster/credential/{clusterCode}`，做物理删除（凭证无审计价值） |
| 按集群超时 | 表增加 `connect_timeout_ms` / `read_timeout_ms`，`KubernetesClientFactory.create` 多接两个参数 |
| 执行器复用 | `KubernetesClient` 增加 `getAppsV1Api(clusterCode)`、`getCustomObjectsApi(clusterCode)` 等方法，Argo Rollouts 执行器基于它操作 `Rollout` 资源 |

---

## 10. 与其他设计文档的关系

本文档是[应用与集群基础数据模型设计](./应用集群基础数据模型设计.md)第 8 章"扩展点 → 集群连接信息"的落地，但做法与该处原先的设想不同：

| 原设想 | 本文做法 | 原因 |
|---|---|---|
| 在 `cluster` 表增加 `api_server_url`、`token` 字段，非 K8s 集群为 NULL | 独立表 `kubernetes_cluster_credential` | `cluster` 是通用表，URL / Token 只对 K8s 有意义；独立表避免通用表出现大量 NULL 列，并为将来主机集群的凭证留出独立建模空间（决策 C1） |

对[平台概要设计](./平台概要设计.md) 4.1 节的补充：集群的**纳管**包含"登记集群基础信息"（已有）与"配置访问凭证"（本文）两步，两者都完成后，集群才成为可被发布单选为目标的"可用集群"。发布单建单时对目标集群的校验应包含"凭证已配置"，该规则在发布单设计中落地。

与数据模型设计文档保持不变的约定：主键 `BIGINT AUTO_INCREMENT`、逻辑删除字段、不用物理外键、`utf8mb4`。本文新增的例外：凭证表的 `cluster_code` 建数据库唯一索引（见 3.3）。

---

## 11. 实现落地与真实集群验证记录

本章记录实现过程中与设计稿的差异修正，以及在真实集群 `https://192.168.10.130:6443`（v1.23.3）上的验证结果，供后续执行器接入时参考。

### 11.1 与设计稿的差异

| 项 | 设计稿 | 实现 | 原因 |
|---|---|---|---|
| `KubernetesClientException` 对 `ApiException` 状态码的识别 | 直接读 `getCode()` | common 模块不引入 client-java，改为反射读取 `getCode()`；读不到视为网络层异常（-1） | common 模块保持零第三方客户端依赖 |
| 事务包裹方式 | 注入自身 Bean 或 `TransactionTemplate` | 注入 `TransactionOperations` 接口（`TransactionTemplate` 的实现接口） | 依赖接口而非具体类，单元测试可注入空实现不开事务 |
| 列表 / 详情的 token 脱敏位置 | Service 层脱敏 | **SQL 层** `CONCAT('****', RIGHT(k.token, 4))` 直接产出 `token_masked`，Mapper XML 不映射 `token` 列 | 明文不出 DAO，Service 的列表 / 详情路径根本拿不到 token |
| `verifySsl` 未配置时的默认值 | — | 详情接口对未配置集群返回 `verifySsl = true` | 与决策 C7 "默认开启" 一致，前端弹框的开关初值直接取该字段 |
| 403 提示带 reason | "响应体中的 reason 原样带出" | 提示末尾追加 `（reason=Forbidden）` | 不引入 JSON 解析依赖，正则截取 `Status.reason` 足够 |
| **第二步探测资源** | `listNode(limit=1)` | **`listPodForAllNamespaces(limit=1)`**（C5 / 4.4 已同步改写） | 真实集群验证发现 CD 身份 `rollouts-cd-client` 按 `rollouts-cd-rbac.yml` 没有 `nodes` 权限（403），而有 `pods` 权限（200）。探测资源必须是发布平台真正持有的权限，否则合法 CD Token 无法保存；无需修改 RBAC |
| 前端弹框回显时机 | "打开时回显" | `watch(visible, …, { immediate: true })` + `watch(() => props.row, resetForm)` 兜底 | 列表页用 `v-if="dialogRow"` 挂载弹框组件，首次点「编辑」时组件在 `visible` 已为 `true` 的状态下创建，普通 watch 不会触发 false→true，表现为"第一次不回显、第二次才回显"；`immediate` 让挂载时也执行一次。同时把 `testing` / `testResult` 的声明挪到 `resetForm` 之前，避免 immediate 回调在声明前访问到 TDZ |

### 11.2 client-java 的两个实际行为（已修正）

实现时用 OkHttp `MockWebServer` 与真实集群验证，发现 client-java 17.0.1 的两个行为与直觉不同，均已在 `KubernetesErrorTranslator` 中处理：

1. **底层 `IOException` 会被包装成 `ApiException`，且 `getCode() == 0`**。连接拒绝 / 超时 / DNS 失败 / TLS 握手失败时，`VersionApi.getCode()` 抛出的是 `ApiException`（不是 `IOException`），HTTP 状态码为 0。若只按 `ApiException` 分支处理，会归类为 `UNKNOWN` 并提示 "API Server 返回异常（HTTP 0）"。修正：`code <= 0` 视为网络层异常，归 `CONNECT`，再按 cause 链是否含 `SSLException` 区分"证书校验失败"与"无法连接"。
2. **请求路径会带末尾 `/`**：`basePath = https://host:6443` 时实际请求 `GET /version/`、`GET /api/v1/pods?limit=1`。对真实 API Server 无影响，但测试里的 MockWebServer 路径匹配需用 `startsWith` 而非 `equals`。

### 11.3 真实集群验证结果（探测改为 `listPods` 后）

集群 `https://192.168.10.130:6443`（v1.23.3），探测资源已改为 `pods`。

**探测结果**：

| # | 场景 | 结果 | 说明 |
|---|---|---|---|
| ① | **`argo-rollouts/rollouts-cd-client` SA Token（CD 身份，发布平台应使用的 Token）** | `stage=OK`，`v1.23.3`，约 200ms | `pods` 在 `rollouts-cd-rbac.yml` 内，两步探测全部通过。**这是改用 pods 的直接验证**：同一 Token 在初版 `listNode` 探测下为 403 |
| ② | `argo/argo-server` SA Token（CI 身份，仅作对照） | `stage=OK` | 该 SA 也有 `pods` 读权限，探测同样通过。探测只能验证"Token 可用"，**无法区分 CI / CD 身份**——身份是否正确由执行器阶段调 `rollouts` 资源来保证（CI Token 调 `rollouts` 为 403，见下表 ④） |
| ③ | 任意无效 Token | `stage=CONNECT`，提示 "API Server 拒绝匿名访问 /version（HTTP 401）" | **该集群与 4.4 初稿的假设不同**：不带 Token 访问 `/version` 为 200，但带**无效** Token 访问直接 401（K8s 对"提供了凭证但无效"返回 401，不降级为匿名）。因此无效 Token 在第一步即失败、归类 `CONNECT`，而非 `AUTH`；设计稿 4.4 已为此单列提示，实现无需改动 |
| ④ | `verifySsl=true`（自签名证书） | `stage=CONNECT`，"证书校验失败，若为自签名证书请关闭「校验证书」" | 自签名场景正确识别 |
| ⑤ | 错误端口 `:9999` | `stage=CONNECT`，"无法连接到 API Server"（约 1s） | `ApiException.code=0` 正确翻译为网络异常（见 11.2） |

**权限对照（curl 直连 API Server，确认探测结论）**：

| 资源 | `rollouts-cd-client`（CD） | `argo-server`（CI） |
|---|---|---|
| `GET /api/v1/pods?limit=1` | **200** | 200 |
| `GET /apis/argoproj.io/v1alpha1/rollouts?limit=1` | **200** | **403** |
| `GET /api/v1/nodes?limit=1` | **403** | 200 |

**保存流程**：

| # | 场景 | 结果 | 说明 |
|---|---|---|---|
| ⑥ | 保存 `k8s-master`，Token 从 argo（908 字符）改为 `rollouts-cd-client`（960 字符），地址带末尾 `/` | 成功 | 入库已规范化：`https://192.168.10.130:6443`，token 长度 960，`verify_ssl=0`，`server_version=v1.23.3`；响应 `tokenMasked=****Y8Ig`，无 `token` 字段 |
| ⑦ | 修改只改地址到错误端口，token 留空 | 拒绝，库中地址不变 | 探测参数 = 落库参数（K4）；留空 token 复用旧值（K3） |
| ⑧ | 保存 `vm` 类型集群 | 拒绝："集群不是 K8s 类型，无法配置凭证：vm（type=vm）" | K1 |
| ⑨ | 行级「测试连接」只传 `clusterCode` | 成功，`last_check_time` 不变 | 测试接口不写库（K7） |

**前端验证**（浏览器实测）：页面刷新后首次点「编辑」，API Server 与校验证书均正确回显（修复前第一次为空）；配置弹框内测试连接成功 / 失败（含 `地址可达（v1.23.3），但 …` 前缀）文案正确；修改任一字段后上次测试结果被清空；集群管理页 `vm` 行不再显示「部署规格」按钮。

> 关于 CI / CD 身份：探测（`listPods`）通过只说明 Token 有效且有 pods 读权限，CI 与 CD Token 都能通过。要确保配置的是 CD Token，需在**执行器**阶段通过操作 `rollouts` 资源来体现——CI Token 会在那时 403。本期范围为"连得上"，不做身份区分；若需在保存时就拦住 CI Token，可在探测里追加第三步 `listRollouts`（代价是依赖 Rollouts CRD 已安装）。
