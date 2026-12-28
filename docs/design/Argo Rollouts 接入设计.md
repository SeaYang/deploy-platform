# Argo Rollouts 接入设计

## 目录

- [1. 概述](#1-概述)
  - [1.1 背景](#11-背景)
  - [1.2 结论先行](#12-结论先行)
  - [1.3 术语](#13-术语)
- [2. 设计决策](#2-设计决策)
- [3. 实体类生成](#3-实体类生成)
  - [3.1 目录结构](#31-目录结构)
  - [3.2 三步生成流程](#32-三步生成流程)
  - [3.3 CRD → OpenAPI（脚本第 1 步）](#33-crd--openapi脚本第-1-步)
  - [3.4 openapi-generator 7.29.0（第 2 步）](#34-openapi-generator-7290第-2-步)
  - [3.5 postprocess（第 3 步）](#35-postprocess第-3-步)
  - [3.6 生成产物](#36-生成产物)
  - [3.7 CRD 升级时如何重新生成](#37-crd-升级时如何重新生成)
- [4. 操作层设计](#4-操作层设计)
  - [4.1 RolloutAgent 接口](#41-rolloutagent-接口)
  - [4.2 按 clusterCode 取客户端](#42-按-clustercode-取客户端)
  - [4.3 异常模型](#43-异常模型)
  - [4.4 发布控制 patch 与 kubectl 插件的对应](#44-发布控制-patch-与-kubectl-插件的对应)
- [5. 集群验证中发现并修复的三个问题](#5-集群验证中发现并修复的三个问题)
- [6. 测试](#6-测试)
  - [6.1 单元测试](#61-单元测试)
  - [6.2 集群集成测试](#62-集群集成测试)
  - [6.3 默认不执行的双重保护](#63-默认不执行的双重保护)
- [7. 操作手册](#7-操作手册)
  - [7.1 集群侧：RBAC 与 Token](#71-集群侧rbac-与-token)
  - [7.2 平台侧：配置集群凭证](#72-平台侧配置集群凭证)
  - [7.3 验证 Token 对 Rollouts 的权限](#73-验证-token-对-rollouts-的权限)
  - [7.4 运行集群集成测试](#74-运行集群集成测试)
- [8. 已知限制与扩展点](#8-已知限制与扩展点)
- [9. 与其他设计文档的关系](#9-与其他设计文档的关系)
- [10. 验证记录](#10-验证记录)

---

## 1. 概述

### 1.1 背景

发布平台针对 K8s 集群的应用服务发布采用 **Argo Rollouts**：每个应用对应一个 `Rollout` 自定义资源，
灰度步骤（canary steps）、流量比例、暂停 / 晋级 / 中止等发布动作都由 Rollouts controller 驱动。
平台需要在发布单执行过程中**操作 Rollout**：查询状态、暂停、恢复、晋级、中止、重试、改副本数。

Argo Rollouts **官方没有 Java 客户端**（只有 Go 的 typed client），但 `Rollout` 是标准的 namespaced CRD
（`argoproj.io/v1alpha1`），API Server 对它提供的就是通用的 CRUD + watch 接口。
`io.kubernetes:client-java` 自带 `GenericKubernetesApi`，缺的只是**强类型的 Java 实体类**。

本文档给出发布平台（JDK 17 + Spring Boot 4）接入 Argo Rollouts 的完整设计：实体类如何从官方 CRD 生成、
操作层如何与平台的多集群接入方式衔接、发布控制如何与 kubectl 插件语义对齐、真实集群验证结果，
以及集群验证中发现并修复的 client-java 行为问题。

### 1.2 结论先行

| 问题 | 结论 |
|---|---|
| 用什么方式操作 Rollout？ | 走 K8s 通用 API（`GenericKubernetesApi` + `CustomObjectsApi`），不引入额外客户端；status / scale 子资源需要绕开 `GenericKubernetesApi` 的限制（见 5.3） |
| 实体类怎么来？ | 从 `manifests/argo-rollouts/v1.5.1/install.yaml` 抽出 CRD，经 `scripts/crd-to-openapi.py` + openapi-generator 7.29.0 生成，postprocess 后 **67 个类**提交进 git，日常构建不触发生成器 |
| 操作层长什么样？ | `RolloutAgent`（接口）+ `RolloutAgentImpl`（`@Component`），**每个方法以 `clusterCode` 为首参**，通过现有 `KubernetesClient` 按集群取缓存的 `ApiClient`，不持有固定连接 |
| 是否真正能操作 Rollouts？ | **是**。集群集成测试在真实集群 `192.168.10.130:6443` 上跑通 create → get → list → replace → pause → **Paused** → resume → **Healthy** → abort → retry → delete 全链路 |
| 是否提供 REST 接口？ | **本期不提供**。操作层作为后续"发布执行器"的基础能力，REST 接口在发布单执行设计中统一暴露 |

### 1.3 术语

| 术语 | 含义 |
|---|---|
| CRD | CustomResourceDefinition，K8s 自定义资源定义；本文特指 `rollouts.argoproj.io` |
| `GenericKubernetesApi` | client-java 提供的泛型 CRD 操作类，`get/list/create/update/patch/delete/watch` |
| `CustomObjectsApi` | client-java 的原始 CRD API 类，status / scale 子资源只能走它 |
| CD 身份 | 持续部署（CD）专用的 ServiceAccount `rollouts-cd-client`，与 CI 的 `argo-server` 分开 |
| 单测 | 单元测试 `RolloutAgentImplTest`：mock 掉 K8s API，不连集群，日常 `mvn test` 会跑 |
| IT | Integration Test，集成测试，特指 `RolloutAgentClusterIT`：连真实集群跑全链路，默认不执行（见 6.3） |
| postprocess | 生成后的确定性后处理脚本，把生成器的辅助类型替换为 client-java 类型、剥离死代码 |

---

## 2. 设计决策

### 2.1 环境约束

设计基于以下既定环境，后文的技术选择都以此为准：

| 项目 | 取值 | 对设计的影响 |
|---|---|---|
| JDK | 17 | openapi-generator 可用 7.x（需 JDK 11+）；`@javax.annotation.Generated` / `@Nullable` 不在 JDK 内，由 client-java 传递依赖的 `javax.annotation-api 1.3.2` / `jsr305 3.0.2` 提供，生成代码无需额外依赖即可编译 |
| Spring Boot | 4.x | 与 Rollouts 操作无关；仅注意 starter 名为 `spring-boot-starter-webmvc` / `webmvc-test` |
| client-java | 17.0.1 | `V1ObjectMeta.creationTimestamp` 等 `date-time` 字段是 `java.time.OffsetDateTime`（非 threeten-bp），与生成器 `dateLibrary=java8` 的产物**同类型**；`GenericKubernetesApi` **不支持** status / scale 子资源；`CustomObjectsApi.patchNamespacedCustomObject*` 对 merge patch 的 Content-Type 有缺陷（见 5.3） |
| 集群 | v1.23.3 + Argo Rollouts v1.5.1 | K8s 1.23 仍为 SA 自动生成 token Secret；CRD 以 `manifests/argo-rollouts/v1.5.1/install.yaml` 为准 |
| 集群接入方式 | 多集群，凭证在库，`KubernetesClient.getApiClient(clusterCode)` 懒加载缓存 | 操作层不能持有固定 `ApiClient`，必须按 `clusterCode` 取（见 4.2） |
| 异常模型 | 平台已有 `KubernetesClientException`（stage / httpStatus） | 操作层复用，不另起一套（见 4.3） |

### 2.2 决策清单

| 编号 | 决策 | 理由 |
|---|---|---|
| R1 | 实体类**提交进 git**，生成器只在手动 profile `gen-crd` 下运行 | 克隆即可编译；`mvn clean package` 日志中生成器出现 0 次 |
| R2 | 生成器用 **openapi-generator 7.29.0** | JDK 17 无 Java 8 限制，直接用当前维护的 7.x 最新版；`library=okhttp-gson` + `dateLibrary=java8` 与 client-java 的 Gson / `OffsetDateTime` 对齐 |
| R3 | `spec.selector` / `spec.template` 替换为 client-java 的 `V1LabelSelector` / `V1PodTemplateSpec` | 少生成 43 个类，且可直接复用已有 core/v1 构建逻辑（`V1Container` / `V1Volume` / `Quantity`） |
| R4 | 操作层 `RolloutAgentImpl` 是 `@Component`，但**不缓存任何与凭证绑定的状态**；每次调用按 `clusterCode` 临时构造 `GenericKubernetesApi` | 这两个对象只是 `ApiClient` 的薄封装（连接池在 `ApiClient` 的 OkHttp 里），构造成本可忽略，换来凭证变更后重启即生效的简单语义 |
| R5 | 异常统一为 `KubernetesClientException`：`401/403` → `ACCESS`，其他 HTTP 错误 → `REQUEST`，网络层 → `ACCESS`，本地参数错误 → `IllegalArgumentException` | 与平台已有 K8s 异常模型对齐 |
| R6 | 本期**不提供 REST 接口** | Rollout 操作是发布执行器的内部能力；对外接口随发布单执行设计一起出，避免先暴露一套临时 API |
| R7 | `status` 子资源 patch **重建 OkHttp 请求**，`force` 传 `null` | 绕开 `CustomObjectsApi` 的 Content-Type 缺陷与 apiserver 对非 apply patch 的 `force` 限制（见 5.3 / 5.2） |
| R8 | 集群集成测试用**临时 Service + 临时 Rollout**，随机后缀，`@AfterEach` 清理 | BlueGreen 策略要求 `activeService` / `previewService` 真实存在（见 5.1）；临时对象不碰集群里已有的 Rollout |
| R9 | 集群集成测试（IT，见 1.3）默认**不执行**，`*IT` 命名 + `-Dcluster.it=true` 双重保护 | 日常 `mvn test` 不依赖集群 |

---

## 3. 实体类生成

### 3.1 目录结构

```
deploy-platform/
├── manifests/                                        # ★ 新增：K8s 清单（随仓库管理）
│   ├── rollouts-cd-rbac.yml                          # CD 身份：SA / ClusterRole / ClusterRoleBinding
│   └── argo-rollouts/v1.5.1/install.yaml             # 官方安装文件副本（版本号在路径里）
├── scripts/
│   └── crd-to-openapi.py                             # CRD → OpenAPI + postprocess
├── .gitignore                                        # 新增 .openapi-generator/
└── deploy-backend/deploy-backend-service/
    ├── pom.xml                                       # 新增 profile gen-crd（仅手动）
    ├── src/main/resources/crd/
    │   ├── rollouts.argoproj.io_v1alpha1.yaml        # 从 install.yaml 抽出的 CRD（单文档）
    │   └── rollout-openapi.yaml                      # 脚本输出，插件 inputSpec
    └── src/main/java/com/seayang/deploy/service/k8s/argo/rollouts/
        ├── model/                                    # 【生成产物】67 个类，提交进 git
        ├── RolloutAgent.java                         # 操作层接口
        └── RolloutAgentImpl.java                     # 操作层实现
```

清单放仓库根的 `manifests/`（与 `deploy-backend/`、`deploy-frontend/` 平级，属于集群侧资产，不属于某个模块）；
模型包名 `com.seayang.deploy.service.k8s.argo.rollouts.model`，与现有 `service.k8s` 包形成 K8s 相关代码的聚集地。

### 3.2 三步生成流程

```bash
# 1. CRD -> OpenAPI（默认 v1.5.1；路径 manifests/argo-rollouts/<版本>/install.yaml）
python3 scripts/crd-to-openapi.py

# 2. 生成实体类（唯一触发方式；profile 默认不激活、不绑定 execution）
mvn -f deploy-backend/pom.xml -pl deploy-backend-service -Pgen-crd openapi-generator:generate

# 3. 后处理：替换辅助类型为 client-java 类型、剥离死代码
python3 scripts/crd-to-openapi.py postprocess
```

三条命令只在**手动重新生成**时运行；日常 `mvn clean package` / `install` / IDE 导入时生成器完全不参与。

### 3.3 CRD → OpenAPI（脚本第 1 步）

输出到 `deploy-backend-service/src/main/resources/crd/`：

1. 读多文档 YAML，定位 `kind: CustomResourceDefinition` 且 `metadata.name == rollouts.argoproj.io`，原样存为 `rollouts.argoproj.io_v1alpha1.yaml`。
2. 取 `spec.versions[name=v1alpha1].schema.openAPIV3Schema` 作为 `components.schemas.Rollout`；`metadata` 改为引用 `V1ObjectMeta`。
3. 追加 `RolloutList`、`Scale`、`V1ObjectMeta`、`V1ListMeta`、`IntOrString`、`Status` 六个辅助 schema。
4. 补 `paths`：list / create / get / replace / patch / delete + `/status` + `/scale` 子资源。
5. 38 处 `x-kubernetes-int-or-string` 改为引用 `IntOrString`（保留 `description` / `pattern`）。
6. `CORE_TYPE_REFS`：`spec.selector` → `V1LabelSelector`，`spec.template` → `V1PodTemplateSpec`（整个 PodSpec 子树，CRD 内联了 42 个类的量）。

### 3.4 openapi-generator 7.29.0（第 2 步）

`deploy-backend-service/pom.xml` 新增 profile `gen-crd`：

| 配置 | 值 | 原因 |
|---|---|---|
| 插件版本 | `7.29.0` | JDK 17 可用；7.x 需要 JDK 11+ |
| `library` | `okhttp-gson` | 生成 Gson 模型，与 client-java 的 `JSON` 类兼容 |
| `dateLibrary` | `java8` | `format: date-time` 字段生成为 `java.time.OffsetDateTime`，与 client-java 17.0.1 的 `V1ObjectMeta` 等类型**完全一致** |
| `generateApis` | `false` | 只生成 models，API 用 `GenericKubernetesApi` |
| `supportingFiles` | `false` | 不生成 `JSON.java` / pom / README / `.openapi-generator` 等 |
| `hideGenerationTimestamp` | `true` | 避免每次生成产生无意义 diff |

设计要点：profile 默认不激活；插件不绑定任何 `execution`，必须显式调用 goal；生成产物提交进 git。

### 3.5 postprocess（第 3 步）

openapi-generator 7.29.0 对 K8s 生态有几处不贴合的地方，用确定性后处理修正，不手改产物：

| 生成器行为 | 处理 |
|---|---|
| 为 `IntOrString` / `V1ObjectMeta` / `V1ListMeta` / `V1LabelSelector` / `V1PodTemplateSpec` 生成本地占位类 | 删除这 5 个本地文件，import 改指向 client-java 同名类（它们的 Gson 适配器已由 client-java 的 `JSON` 类注册） |
| 对这 5 个类型调用 `Xxx.validateJsonElement(jsonObj.get("f"))` 校验，而 client-java 的类没有该方法 | 这些调用全部位于死代码尾巴内，随尾巴一起剥离；首次运行时断言"确实匹配到了 ≥ 1 处"以发现模板变化 |
| 给每个模型类追加一段"校验尾巴"：`openapiFields` / `openapiRequiredFields` / `validateJsonElement()` / `CustomTypeAdapterFactory` / `fromJson()` / `toJson()` | **整段剥离**（从 `public static HashSet<String> openapiFields;` 起到类末尾）。它只服务于生成器自带的 `JSON.java`，而项目全程走 client-java 的 `apiClient.getJSON()`，从不执行；且其必填校验会拒绝一切 CRD 未列出的字段（包括 `x-kubernetes-preserve-unknown-fields` 允许的），误接上反而有害 |
| 生成 `JSON.java`（413 行） | pom 已配 `supportingFiles=false` 不生成；postprocess 若发现它存在视为配置失效，直接报错 |
| `@Generated(value = "...", comments = "Generator version: 7.29.0")` 带生成器版本号 | 只去掉 `comments` 参数，避免升级生成器产生无意义 diff；注解本身由 client-java 传递依赖的 `javax.annotation-api 1.3.2` 提供，JDK 17 下可编译 |
| 尾巴剥离后残留大量无用 import（`TypeAdapter` / `JsonReader` / `JsonObject` / `JsonNull` / `Map` / `Set` / `HashMap` / `HashSet` / `Arrays` 等） | 不动点迭代清理：每轮删除全部"代码区已无引用"的候选，直到一轮零删除；引用判定只看代码不看注释，避免 Javadoc 里的 "JSON" 字样导致误保留 |
| `GenericKubernetesApi` 要求模型 `implements KubernetesObject / KubernetesListObject`，生成器不知道这个约束 | 给 `Rollout` / `RolloutList` 补上 `implements` 声明（生成类已具备全部方法） |
| 顺手建一个空的 `auth/` 目录 | 删除 |

此外：（`IntOrString` / `V1ObjectMeta` / `V1ListMeta` / `V1LabelSelector` / `V1PodTemplateSpec`）、import 指向 client-java、剥离 `openapiFields` 起的整个尾巴、给 `Rollout` / `RolloutList` 补 `implements KubernetesObject / KubernetesListObject`、首次运行对每一步的命中数做严格断言（删了 5 个类、剥离了全部类的尾巴、补了 2 个 `implements`……），
任一不符立即失败，这样 openapi-generator 升级导致模板变化时会在 postprocess 阶段报错，而不是静默失效后到编译才炸。
幂等重跑时断言自动跳过，输出与首次一致。

> 为什么不在生成器里用 `schemaMappings` / `typeMappings` 一步到位：实测 `schemaMappings` 行为不稳定
> （`V1ObjectMeta` 仍被本地生成；`IntOrString` 映射后字段退化为 `Object`）。后处理是确定性的。

### 3.6 生成产物

- **67 个类、11225 行**。
- 6 个 `date-time` 字段全部是 `java.time.OffsetDateTime`：`spec.restartAt`、`status.abortedAt`、`status.restartedAt`、
  `conditions[].lastTransitionTime / lastUpdateTime`、`pauseConditions[].startTime`。
- `spec.selector` 是 `V1LabelSelector`，`spec.template` 是 `V1PodTemplateSpec`，其下 `containers` / `volumes` / `imagePullSecrets` / `resources`
  全部是 client-java 类型，可直接复用 `V1Container` / `V1Volume` / `Quantity` 等构建逻辑。
- 生成代码里 `com.google.gson` 的引用只剩 `@SerializedName`。

### 3.7 CRD 升级时如何重新生成

1. 获取新版 `install.yaml`（与集群实际安装版本一致），放到 `manifests/argo-rollouts/<新版本号>/install.yaml`，不覆盖旧版本目录。
2. `python3 scripts/crd-to-openapi.py <新版本号>`。若 CRD 调整了 `spec.selector` / `spec.template` 的位置，脚本会在 `CORE_TYPE_REFS` 定位时报错。
3. `mvn -f deploy-backend/pom.xml -pl deploy-backend-service -Pgen-crd openapi-generator:generate`。
4. `python3 scripts/crd-to-openapi.py postprocess`。**首次运行有严格断言**，生成器版本变化导致模板不同会直接失败并指出哪一项计数不符。
5. `mvn -f deploy-backend/pom.xml -pl deploy-backend-service -am test -Dtest=RolloutAgentImplTest`；有集群时再跑 `RolloutAgentClusterIT`（见 7.4）。
6. `git diff` 检查模型变化，提交。

---

## 4. 操作层设计

### 4.1 RolloutAgent 接口

底层两套 API，与现有 `KubernetesClient` 同风格：

- `GenericKubernetesApi<Rollout, RolloutList>`：CRUD + watch（client-java 17.0.1 自带）
- `CustomObjectsApi`：`status` / `scale` 子资源（17.0.1 的 `GenericKubernetesApi` 仍不支持子资源）

| 方法 | 底层调用 |
|---|---|
| `list(clusterCode, namespace, labelSelector, limit, continueToken)` / `listAll(...)` | `api.list(...)`，`listAll` 自动翻页（默认 100/页，上限 1000 页） |
| `get(clusterCode, namespace, name)` | `api.get()`，404 返回 null |
| `create(clusterCode, namespace, Rollout)` | `api.create(ns, rollout, new CreateOptions())`，自动补 apiVersion / kind；namespace 为空时回退 `metadata.namespace` |
| `replace(...)` / `replaceWithRetry(..., mutator, maxRetries)` | `api.update()`；`replaceWithRetry` 循环 get → mutator → update，HTTP 409 时重新 get 再提交（随机退避），mutator 返回 null 不提交 |
| `patch(..., patchJson)` | `api.patch(ns, name, JSON_MERGE_PATCH, V1Patch)` |
| `patchStatus(..., patchJson)` | `CustomObjectsApi.patchNamespacedCustomObjectStatusCall` 取 Call → **重建请求**（见 5.3） |
| `delete(...)` | `api.delete()`，404 视为成功 |
| `watch(clusterCode, namespace[, timeoutSeconds], handler)` | `api.watch()`，默认 30 秒超时，回调 `(ADDED/MODIFIED/DELETED, Rollout)` |
| `pause` / `resume` | patch `{"spec":{"paused":true/false}}` |
| `promote(..., full)` | patch status `{"status":{"promoteFull":true}}`；若 `spec.paused=true` 同时 `{"spec":{"paused":false}}` |
| `abort` / `retry` | patch status `{"status":{"abort":true/false}}` |
| `setScale(..., replicas)` | `CustomObjectsApi` 读 `Scale` 改 `spec.replicas` 后 PUT 回 |

`createRolloutsApi(clusterCode)` / `createCustomObjectsApi(clusterCode)` / `getApiClient(clusterCode)` / `executeStatusPatch(...)`
是包级方法，单测通过匿名子类覆写注入 mock。

### 4.2 按 clusterCode 取客户端

发布平台是多集群、凭证在库（见 [K8s 集群访问接入设计](./K8s%20集群访问接入设计.md) 4.3），
启动时无法确定连接参数，因此不能注册 Spring Bean 形态的 `ApiClient`，也不能让操作层持有固定连接。
做法是每个方法以 `clusterCode` 为首参，调用时再取缓存的 `ApiClient`：

```java
GenericKubernetesApi<Rollout, RolloutList> createRolloutsApi(String clusterCode) {
    ApiClient apiClient = kubernetesClient.getApiClient(clusterCode);   // 按 clusterCode 懒加载缓存
    return new GenericKubernetesApi<>(Rollout.class, RolloutList.class, GROUP, VERSION, PLURAL, apiClient);
}
```

- **凭证未配置**：`KubernetesClient` 抛 `BusinessException`（"集群 xxx 尚未配置 K8s 访问凭证"），与探测路径一致。
- **凭证变更后需重启服务**：与 `KubernetesClient` 的既有语义一致（进程内缓存不失效，多实例下重启统一生效）。
- **连接复用**：`GenericKubernetesApi` / `CustomObjectsApi` 不持有连接池，池在 `ApiClient` 的 OkHttp 里，按 `clusterCode` 复用。

### 4.3 异常模型

| 情形 | 异常 | `stage` | `httpStatus` |
|---|---|---|---|
| 凭证未配置 | `BusinessException` | — | — |
| 参数为空 / `maxRetries < 1` / `replicas < 0` | `IllegalArgumentException`（未发起请求） | — | — |
| API 返回 401 / 403 | `KubernetesClientException` | `ACCESS` | 401 / 403 |
| API 返回其他非 2xx（404 之外） | `KubernetesClientException` | `REQUEST` | 对应状态码 |
| get / delete 遇到 404 | 返回 null / true（不抛） | — | — |
| `replaceWithRetry` / `promote` 遇到 404 | `KubernetesClientException` | `REQUEST` | 404 |
| 网络层异常（连接拒绝 / 超时 / TLS） | `KubernetesClientException` | `ACCESS` | 0（client-java 把 `IOException` 包成 `ApiException(code=0)`） |
| `promote(full=false)` | `UnsupportedOperationException` | — | — |

安全约束：所有日志与异常信息只携带 `clusterCode` / `namespace` / `name` / HTTP 状态，**严禁携带 token**。

> 实现细节：`GenericKubernetesApi` 的 `get/list/create/update/patch/delete` **不抛受检 `ApiException`**
> （HTTP 错误以非成功的 `KubernetesApiResponse` 返回，网络异常以 `RuntimeException` 抛出），
> 只有 `watch` 与 `throwsApiException()` 抛。实现里前者走 `unwrap` + `translateRuntime`，后者直接 `catch (ApiException)`。

### 4.4 发布控制 patch 与 kubectl 插件的对应

patch 内容取自 kubectl 插件源码（`pkg/kubectl-argo-rollouts/cmd/{promote,abort,retry,pause}`），统一维护在
`ArgoRolloutsConstants`：

| 平台方法 | kubectl 插件 | patch |
|---|---|---|
| `pause` | `kubectl argo rollouts pause` | `{"spec":{"paused":true}}` |
| `resume` | `kubectl argo rollouts resume` | `{"spec":{"paused":false}}` |
| `promote(full=true)` | `kubectl argo rollouts promote --full` | `{"status":{"promoteFull":true}}`；若 `spec.paused=true` 则 `{"spec":{"paused":false},"status":{"promoteFull":true}}` |
| `abort` | `kubectl argo rollouts abort` | `{"status":{"abort":true}}` |
| `retry` | `kubectl argo rollouts retry rollout` | `{"status":{"abort":false}}` |

> **当前限制**：`promote(full=false)`（逐步晋级）未实现，调用抛 `UnsupportedOperationException`。
> 逐步晋级需要操作 `status.pauseConditions` 与 `currentStepIndex`，发布执行器需要时再补。

---

## 5. 集群验证中发现并修复的三个问题

这三个问题在单测（mock）下都不会暴露，是在真实集群上跑 `RolloutAgentClusterIT` 时才出现的。
记录下来供后续写执行器时参考。

### 5.1 BlueGreen 策略要求 `activeService` / `previewService` 真实存在

- **现象**：创建带 `blueGreen` 策略的 Rollout 后，phase 一直是 `Degraded`，Pod 根本不创建。
- **原因**：`status.message = InvalidSpec: spec.strategy.blueGreen.activeService: Invalid value: "...-active": service "…-active" not found`。
  Rollouts controller 会校验这两个 Service 必须存在。
- **处理**：集成测试在 `@BeforeEach` 先创建两个临时 Service（selector 匹配 Pod label，端口 80 → 8080），`@AfterEach` 一并删除。
  RBAC（`rollouts-cd-rbac.yml`）已含 `services` 的全部动词，无需改权限。
- **对执行器的启示**：发布执行器创建 Rollout 前，要确保目标 Service 已存在（或由执行器一并创建）。

### 5.2 `force` 对非 apply patch 必须是 unset

- **现象**：`abort` 返回 **422** `PatchOptions.meta.k8s.io "" is invalid: force: Forbidden: may not be specified for non-apply patch`。
- **原因**：`CustomObjectsApi.patchNamespacedCustomObjectStatus(..., force)` 的末参传了 `false`。client-java 会把它原样放进 query
  （`?force=false`），而 apiserver 对非 apply patch 拒绝**任何**显式的 `force` 值。client-java 的 Javadoc 也写明
  "Force flag must be unset for non-apply requests"。
- **处理**：`force` 传 `null`。单测用 `isNull()` 匹配器断言（`any()` 匹配不到 null）。

### 5.3 `CustomObjectsApi.patchNamespacedCustomObjectStatus` 对 merge patch 发错 Content-Type

- **现象**：修掉 5.2 后变成 **400** `json: cannot unmarshal object into Go value of type jsonpatch.Patch`。
- **原因**：用 OkHttp 拦截器抓包确认：`CustomObjectsApi.patchNamespacedCustomObject*` 的 content types 固定为
  `["application/json-patch+json", "application/merge-patch+json"]`，`selectHeaderContentType` 选**第一个**；
  同时 `body` 参数是 `Object`，client-java 用 Gson 序列化 `V1Patch` 对象。apiserver 收到 `json-patch` 的 Content-Type
  却是一个 object，按 JSON Patch（数组）解析就失败。
- **为什么 `GenericKubernetesApi.patch` 没问题**：它内部走 `PatchUtils.patch`，会用 `ProxyContentTypeRequestBody`
  重建请求、按 patch 格式覆盖 Content-Type。但它**不支持子资源**（`patch(ns, name, "status", ...)` 的第 3 参不是子资源，
  URL 不变），所以 `status` 子资源只能走 `CustomObjectsApi`。
- **处理**：照 `PatchUtils.patch` 的做法重建请求：

  ```java
  Call call = customObjectsApi.patchNamespacedCustomObjectStatusCall(GROUP, VERSION, ns, PLURAL, name,
          new V1Patch(patchJson), null, null, null, null);
  Request request = call.request().newBuilder()
          .patch(RequestBody.create(patchJson, MediaType.parse(V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH)))
          .build();
  return apiClient.execute(apiClient.getHttpClient().newCall(request), Object.class);
  ```

  单测通过覆写 `executeStatusPatch` 捕获重建后的 `Request`，断言 body 是 raw merge-patch、Content-Type 以
  `application/merge-patch+json` 开头、URL 以 `/status` 结尾。

> 这两条（5.2 / 5.3）都是 client-java 17.0.1 的实际行为，与 Javadoc / 直觉不符。
> **底层客户端的"看似无害"的参数不要想当然**（`force=false` 看起来等于不设置，实际不是），
> 凡是绕开 `GenericKubernetesApi` 直接调 `CustomObjectsApi` 的地方，都要在真实集群上验证，mock 测不出来。

---

## 6. 测试

### 6.1 单元测试

`RolloutAgentImplTest`（**30 个用例**，Mock `GenericKubernetesApi` / `CustomObjectsApi` / `KubernetesClient`，不连集群）：

| 分组 | 用例 | 要点 |
|---|---|---|
| 模型反序列化 | 3 | 集群返回的 JSON → `Rollout` / `RolloutList`，覆盖 `IntOrString` 三种形态（`"25%"` / `0` / `8080`）、`status.pauseConditions`、`OffsetDateTime`；`spec.template` 深处的 `readinessProbe.httpGet.port` 经 client-java 的 `V1Container` / `V1HTTPGetAction` 正确反序列化 |
| 序列化 round-trip | 1 | 集群 JSON → 反序列化 → 再序列化，逐路径比对 13 个关键字段（含 `V1PodTemplateSpec` 子树、时间点），确保字段名与 apiserver 期望一致 |
| list / 翻页 | 4 | 参数透传、无 namespace 时走全集群 list、`listAll` 自动翻页、403 → `stage=ACCESS` + `httpStatus=403` |
| get | 3 | 404 返回 null；其他错误抛 `KubernetesClientException`；网络异常（`RuntimeException` 包 `ApiException(code=0)`）→ `stage=ACCESS` |
| 参数校验 | 1 | namespace / name 为空、`maxRetries < 1`、`timeoutSeconds <= 0`、`replicas < 0` 在发起请求前抛 `IllegalArgumentException` |
| create | 2 | options 非 null、apiVersion/kind 自动补齐、namespace 为空时回退 `metadata.namespace` |
| replaceWithRetry | 6 | 首次成功 / 409 后重 get 成功（用最新 resourceVersion）/ 重试耗尽抛 409 / 非 409 不重试 / mutator 返回 null 不提交 / Rollout 不存在抛 404 |
| 发布控制 | 7 | `promote(full)` 在 `spec.paused` 为 true / false 时发出正确的 patch；`abort` / `retry` / `pause` / `resume` 的 patch 内容精确匹配；重建后的请求 body 为 raw merge-patch、Content-Type 为 merge-patch、URL 走 `/status`；`force` 为 null；`promote(full=false)` 抛 `UnsupportedOperationException`；`patchStatus` 的 `ApiException` 被包装为 `stage=REQUEST` |
| scale | 1 | 读 Scale → 改 `spec.replicas` → PUT → 重新 get |
| delete | 2 | 404 视为成功；其他错误抛异常 |

测试夹具：`deploy-backend-service/src/test/resources/argo-rollouts/`（来自集群返回，已脱敏镜像 / IP / hash / 时间戳）。

### 6.2 集群集成测试

`RolloutAgentClusterIT`（**3 个用例**），用随机后缀的临时 Rollout + 临时 Service 在真实集群上跑全链路，`@AfterEach` 清理：

| 用例 | 覆盖 |
|---|---|
| `createGetListReplaceDeleteShouldRoundTripThroughApiserver` | list（验证凭证对 rollouts 有读权限）→ create（`V1PodTemplateSpec` / `V1Container` / `Quantity` 序列化被 apiserver 接受并通过 CRD 校验）→ get（读回 `resources.requests.cpu=100m`）→ `listAll` 含新对象 → `replaceWithRetry`（改 `replicas=2` + `limits.memory=256Mi`，uid 不变）→ delete 后 get 返回 null |
| `pauseAndResumeShouldBeReflectedByRolloutsController` | 先等 phase=Healthy（Pod 可用）→ pause 后 `spec.paused=true` 且 phase 变 **Paused** → resume 后 phase 恢复 **Healthy** → abort 后 `status.abort=true` → retry 后 `status.abort=false` |
| `replaceWithRetryShouldNotSubmitWhenMutatorReturnsNull` | mutator 返回 null 时不提交，`replicas` 保持 1 |

集群编码默认 `k8s-master`，可用 `-Dcluster.code=` 覆盖；凭证从库中取（见 7.2）。

### 6.3 默认不执行的双重保护

1. 文件名 `*IT.java` 不在 surefire 默认 includes（`*Test` / `Test*` / `*Tests` / `*TestCase`）内，日常 `mvn test` 连类都不会加载。
2. 即使被 `-Dtest=` 点名，`@EnabledIfSystemProperty(named = "cluster.it", matches = "true")` 也会在没开开关时让 JUnit 跳过。

```bash
# 不开开关：3 个用例全部 Skipped
mvn -f deploy-backend/pom.xml -pl deploy-backend-service test -Dtest=RolloutAgentClusterIT
# Tests run: 3, Failures: 0, Errors: 0, Skipped: 3
```

---

## 7. 操作手册

### 7.1 集群侧：RBAC 与 Token

清单：`manifests/rollouts-cd-rbac.yml`（3 个对象：ServiceAccount `rollouts-cd-client`（ns=`argo-rollouts`）、
ClusterRole `rollouts-cd-client`、ClusterRoleBinding `rollouts-cd-client-binding`）。

CD 使用独立身份，不复用 CI 的 `argo-server`（它对 `argoproj.io/rollouts` 无权限，实测 403）：

| apiGroup | 资源 | 权限 | 用途 |
|---|---|---|---|
| `argoproj.io` | `rollouts`、`rollouts/status`、`rollouts/scale` | get / list / watch / create / update / patch / delete | 查询、创建、发布控制、改副本数 |
| `argoproj.io` | `analysisruns`、`experiments` | get / list / watch / delete | Rollout 分析步骤产生的对象 |
| `apps` | `deployments`、`replicasets` | 全部 | `workloadRef` 指向 Deployment 时需读写 |
| core | `services` | 全部 | BlueGreen 的 active / preview Service |
| core | `pods`、`pods/log`、`events` | get / list / watch | 查看发布过程、Pod 状态与日志 |
| `apiextensions.k8s.io` | `customresourcedefinitions` | get / list | 核对集群实际安装的 Rollout CRD 版本 |

```bash
# 1. 应用清单（需要 cluster-admin 权限的 kubeconfig）
kubectl apply -f manifests/rollouts-cd-rbac.yml

# 2. 确认 3 个对象已创建
kubectl -n argo-rollouts get sa rollouts-cd-client
kubectl get clusterrole rollouts-cd-client
kubectl get clusterrolebinding rollouts-cd-client-binding

# 3. 取 token
#    K8s 1.23 会为 SA 自动创建 Secret，名字形如 rollouts-cd-client-token-xxxxx（后缀随机）。
#    自动创建的 Secret 上 SA 名字是 annotation 而非 label，用 -l 过滤会得到 No resources found，
#    先列出名字再按名字取：
kubectl -n argo-rollouts get secret | grep rollouts-cd-client-token
kubectl -n argo-rollouts get secret rollouts-cd-client-token-xxxxx -o jsonpath='{.data.token}' | base64 -d
```

> K8s 1.24 起 SA 不再自动生成 token Secret，需手动 `kubectl create token` 或创建 `Secret`（type=`kubernetes.io/service-account-token`）。

### 7.2 平台侧：配置集群凭证

在「K8s 集群凭证」页面为**每个目标集群**保存上一步的 token（地址如 `https://192.168.10.130:6443`，自签名证书关闭「校验证书」）。
保存时平台会自动探测（`/version` + `listPods`），通过后 `kubernetes_cluster_credential` 表写入
`cluster_code` / `api_server_url` / `token` / `verify_ssl`。`RolloutAgent` 运行时按 `clusterCode` 从这张表取凭证。

### 7.3 验证 Token 对 Rollouts 的权限

```bash
TOKEN=<上一步取到的 token>
# 应返回 RolloutList JSON（空列表也算成功；403 则 RBAC 未生效或用错了 Token）
curl -sk -H "Authorization: Bearer $TOKEN" \
  "https://192.168.10.130:6443/apis/argoproj.io/v1alpha1/rollouts?limit=1"

# 可选：用 SelfSubjectAccessReview 确认写权限（allowed 应为 true）
curl -sk -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -X POST "https://192.168.10.130:6443/apis/authorization.k8s.io/v1/selfsubjectaccessreviews" \
  -d '{"apiVersion":"authorization.k8s.io/v1","kind":"SelfSubjectAccessReview","spec":{"resourceAttributes":{"group":"argoproj.io","resource":"rollouts","verb":"patch","namespace":"default"}}}'
```

### 7.4 运行集群集成测试

前置：本地 MySQL `deploy` 库中已为 `k8s-master` 配置 CD 凭证（7.2）；`manifests/rollouts-cd-rbac.yml` 已 apply 到集群。

```bash
mvn -f deploy-backend/pom.xml -pl deploy-backend-service -am test \
    -Dtest=RolloutAgentClusterIT -Dcluster.it=true -Dcluster.code=k8s-master
```

使用随机后缀的临时 Rollout 与临时 Service，`@AfterEach` 删除，不影响集群里已有的对象。
跑完后可用 `kubectl get rollouts,svc -A | grep rollout-it` 确认无残留。

---

## 8. 已知限制与扩展点

| 项 | 现状 | 说明 / 改法 |
|---|---|---|
| `promote(full=false)` 逐步晋级 | 未实现，抛 `UnsupportedOperationException` | 需要操作 `status.pauseConditions` + `currentStepIndex`；参考 kubectl 插件 `promote.go` 的 `skipCurrentStep` 分支 |
| 周边 CRD（`AnalysisRun` / `Experiment` / `AnalysisTemplate`） | 未生成实体类 | Rollout **spec 里对分析的引用**已内联生成；缺的是读取分析**结果**的对象。需要"哪个 metric 超阈值"诊断时，把脚本的 `CRD_NAME` 改成列表各生成一套（约半天）。RBAC 已含 `analysisruns` / `experiments` 读权限 |
| `watch` 固定超时 | 默认 30 秒，可指定 | 长时间监听由调用方管理生命周期（直接用 `GenericKubernetesApi.watch()` 拿 `Watchable`）；发布进度推送在执行器设计里做 |
| CRD 对 PodSpec 的固有限制 | `spec.template` 的 Java 类型是 client-java `V1PodSpec`（字段更全），但 apiserver 侧仍按 CRD 校验 | `schedulingGates`、`resources.claims`、`resizePolicy` 等 CRD 未列出的字段会被 apiserver 拒绝，只能等 Argo 升级 CRD |
| `trafficRouting.plugins` 等 `preserve-unknown-fields` 字段 | 生成为 `Object` | 需要透传时用 `Map` / Gson 补字段 |
| 偶发 TLS 握手失败 | 首次集群 IT 运行时出现过一次 `SSLHandshakeException: Remote host terminated the handshake`，重跑后未复现 | 与本方案无关（直连 curl / 独立程序均正常），是集群 API Server（v1.23.3 + JDK 17 TLS 1.3）的偶发行为；执行器对 `stage=ACCESS` 应做有限次重试 |
| REST 接口 | 本期不提供 | 操作层作为发布执行器的内部能力；对外接口随发布单执行设计一起出 |

---

## 9. 与其他设计文档的关系

- 是 [K8s 集群访问接入设计](./K8s%20集群访问接入设计.md) 第 9 章"扩展点 → 执行器复用"的落地：`RolloutAgent` 通过
  `KubernetesClient.getApiClient(clusterCode)` 复用按集群懒加载的 `ApiClient`，连接管理不再写一遍。
- 该文档 11.3 ⑥ 记录的 `rollouts-cd-client` CD Token 正是本文集成测试使用的凭证；
  11.3 的权限对照（CD Token 对 `rollouts` 200、CI Token 403）是"CI / CD 必须分开"的直接依据。
- `manifests/rollouts-cd-rbac.yml` 是该文档 11.3 所用 CD Token 对应的 RBAC 清单，已在集群 apply，无需重新 apply。

---

## 10. 验证记录

环境：集群 `https://192.168.10.130:6443`（v1.23.3，Argo Rollouts v1.5.1），JDK 17.0.21.1，Spring Boot 4.0.10，
client-java 17.0.1，openapi-generator 7.29.0。日期：2026-12-28。

### 10.1 生成

| 项 | 结果 |
|---|---|
| 第 1 步 | 改写 `x-kubernetes-int-or-string` 38 处，替换 core/v1 内联结构 2 处，paths 5 条，schemas 9 个 |
| 第 3 步（首次） | 删除本地类 5 个，修改文件 67 个，辅助类型校验调用 9 处（已随尾巴剥离），替换 import 8 处，剥离死代码尾巴 67 个，清理 import 1466 行，`@Generated` 去版本号 67 个，补 `implements` 声明 2 个；全部严格断言通过 |
| 幂等 | 两次完整生成（CRD → OpenAPI → generate → postprocess）+ 单独重跑 postprocess，67 个文件 md5 汇总一致（`9cc7c82b…`）；postprocess 重跑零改动 |
| 日常构建 | `mvn clean package`：BUILD SUCCESS，日志中 `openapi-generator` 出现 **0** 次，67 个模型类已打进 `deploy-backend-service-1.0.0.jar` |

### 10.2 测试

| 项 | 结果 |
|---|---|
| 单元测试 `RolloutAgentImplTest` | **30 / 30 通过** |
| 集群集成测试 `RolloutAgentClusterIT` | **3 / 3 通过**（`Tests run: 3, Failures: 0, Errors: 0`，约 5 秒） |
| 全量回归 `mvn clean package` | common 17 + dao 24 + service 116 = **157 个测试，0 失败**；5 个模块全部 SUCCESS |
| IT 默认不执行 | 点名但不加 `-Dcluster.it=true`：`Tests run: 3, Skipped: 3` |

### 10.3 真实集群全链路

| 操作 | 结果 |
|---|---|
| `list`（default） | ✅ 返回 `default/rollout-bluegreen phase=Healthy` |
| `create`（临时 Rollout + 临时 Service） | ✅ `V1PodTemplateSpec` / `V1Container` / `Quantity("100m")` 序列化被 apiserver 接受并通过 CRD 校验，返回 uid |
| `get` | ✅ `resources.requests.cpu` 读回 `100m` |
| `listAll`（labelSelector） | ✅ 含刚创建的对象 |
| `replaceWithRetry`（`replicas=2` + `limits.memory=256Mi`） | ✅ 读回一致，uid 不变 |
| 等 phase=Healthy | ✅ Pod 可用后 controller 置 Healthy |
| `pause` | ✅ `spec.paused=true`，phase → **Paused** |
| `resume` | ✅ `spec.paused=false`，phase → **Healthy** |
| `abort` / `retry` | ✅ `status.abort` 置 true 后清 false（经重建的 `/status` 子资源 patch） |
| `delete` | ✅ 之后 `get` 返回 null |
| 清理 | ✅ 集群无 `rollout-it-*` Rollout / Service 残留；原有 `rollout-bluegreen` 保持 Healthy、未暂停 |

### 10.4 过程中修复的问题

| # | 问题 | 发现方式 | 处理 |
|---|---|---|---|
| 1 | BlueGreen 的 `activeService` / `previewService` 必须存在 | IT phase 一直 Degraded，打印 `status.message` 后看到 `InvalidSpec` | IT 先建临时 Service（5.1） |
| 2 | `force=false` 对非 apply patch 返回 422 | IT `abort` 报 422 | `force` 传 null，单测用 `isNull()` 守住（5.2） |
| 3 | `patchNamespacedCustomObjectStatus` 发错 Content-Type 返回 400 | 修掉 2 后变 400；OkHttp 拦截器抓包确认 | 照 `PatchUtils.patch` 重建请求，单测断言重建后的 body / Content-Type / URL（5.3） |
| 4 | 集成测试用 `argoproj/rollouts-demo:blue` 镜像内网拉不到 | phase=Degraded，Pod `ImagePullBackOff` | 改用集群内已验证的 `hashicorp/http-echo:1.0.0`（与 `rollout-bluegreen` 一致） |
| 5 | 首次 IT 运行偶发 `SSLHandshakeException` | 直接 `create` 失败，先 `list` 的用例正常 | 重跑两次均未复现；独立程序 / curl 均正常，判定为集群 API Server 偶发行为，记入扩展点（执行器对 `ACCESS` 做有限重试） |
