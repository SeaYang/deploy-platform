package com.seayang.deploy.service.k8s.argo.rollouts;

import com.seayang.deploy.common.constants.ArgoRolloutsConstants;
import com.seayang.deploy.common.exception.KubernetesClientException;
import com.seayang.deploy.service.k8s.KubernetesClient;
import com.seayang.deploy.service.k8s.argo.rollouts.model.Rollout;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutList;
import io.kubernetes.client.common.KubernetesType;
import io.kubernetes.client.custom.V1Patch;
import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.ApiResponse;
import io.kubernetes.client.openapi.apis.CustomObjectsApi;
import io.kubernetes.client.openapi.models.V1Status;
import io.kubernetes.client.util.Watch;
import io.kubernetes.client.util.Watchable;
import io.kubernetes.client.util.generic.GenericKubernetesApi;
import io.kubernetes.client.util.generic.KubernetesApiResponse;
import io.kubernetes.client.util.generic.options.CreateOptions;
import io.kubernetes.client.util.generic.options.ListOptions;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;

/**
 * Argo Rollouts 操作实现（基于 K8s 通用 API，CD 身份）
 * <p>
 * 每次调用按 clusterCode 从 {@link KubernetesClient} 取缓存的 ApiClient，再临时构造
 * {@code GenericKubernetesApi} / {@code CustomObjectsApi}：这两个对象本身只是 ApiClient 的薄封装
 * （不持有连接池，连接池在 ApiClient 的 OkHttpClient 里），构造成本可忽略，换来"不缓存任何与凭证绑定的状态"。
 * <p>
 * 异常约定：API 调用失败统一抛 {@link KubernetesClientException}（stage / httpStatus）；
 * 凭证未配置由 {@link KubernetesClient} 抛 {@code BusinessException}。
 * 日志只记 clusterCode / namespace / name / HTTP 状态，<b>严禁携带 token</b>。
 */
@Slf4j
@Component
public class RolloutAgentImpl implements RolloutAgent {

    @Autowired
    private KubernetesClient kubernetesClient;

    /**
     * 按集群编码创建 Rollout 的通用 API（子类可覆写以便测试注入 mock）
     */
    GenericKubernetesApi<Rollout, RolloutList> createRolloutsApi(String clusterCode) {
        ApiClient apiClient = kubernetesClient.getApiClient(clusterCode);
        return new GenericKubernetesApi<>(Rollout.class, RolloutList.class,
                ArgoRolloutsConstants.API_GROUP, ArgoRolloutsConstants.API_VERSION, ArgoRolloutsConstants.PLURAL, apiClient);
    }

    /**
     * 按集群编码创建 CustomObjectsApi（status / scale 子资源在 GenericKubernetesApi 中未支持）
     * （子类可覆写以便测试注入 mock）
     */
    CustomObjectsApi createCustomObjectsApi(String clusterCode) {
        return new CustomObjectsApi(kubernetesClient.getApiClient(clusterCode));
    }

    /** 取集群的 ApiClient（用于 JSON 序列化 status 子资源的返回值；子类可覆写） */
    ApiClient getApiClient(String clusterCode) {
        return kubernetesClient.getApiClient(clusterCode);
    }

    // ------------------------------------------------------------------ 基础 CRUD

    @Override
    public RolloutListPage list(String clusterCode, String namespace, String labelSelector, Integer limit, String continueToken) {
        ListOptions options = new ListOptions();
        options.setLabelSelector(labelSelector);
        options.setLimit(limit);
        options.setContinue(continueToken);
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        String ns = namespaceForLog(namespace);
        try {
            KubernetesApiResponse<RolloutList> response = isBlank(namespace)
                    ? api.list(options)
                    : api.list(namespace, options);
            RolloutList list = unwrap(response, "列出 Rollout", clusterCode, ns, null);
            RolloutListPage page = new RolloutListPage();
            if (list.getMetadata() != null) {
                page.setResourceVersion(list.getMetadata().getResourceVersion());
                page.setContinueToken(list.getMetadata().getContinue());
            }
            page.setItems(list.getItems() == null ? Collections.<Rollout>emptyList() : list.getItems());
            return page;
        } catch (RuntimeException e) {
            throw translateRuntime("列出 Rollout", clusterCode, ns, null, e);
        }
    }

    @Override
    public List<Rollout> listAll(String clusterCode, String namespace, String labelSelector) {
        List<Rollout> result = new ArrayList<>();
        String continueToken = null;
        for (int page = 0; page < ArgoRolloutsConstants.MAX_PAGES; page++) {
            RolloutListPage listPage = list(clusterCode, namespace, labelSelector,
                    ArgoRolloutsConstants.DEFAULT_PAGE_SIZE, continueToken);
            result.addAll(listPage.getItems());
            continueToken = listPage.getContinueToken();
            if (isBlank(continueToken)) {
                return result;
            }
        }
        log.warn(ArgoRolloutsConstants.MSG_TOO_MANY_PAGES, namespace, result.size());
        return result;
    }

    @Override
    public Rollout get(String clusterCode, String namespace, String name) {
        checkNamespaceName(namespace, name);
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        try {
            KubernetesApiResponse<Rollout> response = api.get(namespace, name);
            if (!response.isSuccess() && response.getHttpStatusCode() == ArgoRolloutsConstants.HTTP_NOT_FOUND) {
                return null;
            }
            return unwrap(response, "读取 Rollout", clusterCode, namespace, name);
        } catch (RuntimeException e) {
            throw translateRuntime("读取 Rollout", clusterCode, namespace, name, e);
        }
    }

    @Override
    public Rollout create(String clusterCode, String namespace, Rollout rollout) {
        if (rollout.getApiVersion() == null) {
            rollout.setApiVersion(ArgoRolloutsConstants.API_VERSION_KIND);
        }
        if (rollout.getKind() == null) {
            rollout.setKind(ArgoRolloutsConstants.KIND);
        }
        if (isBlank(namespace) && rollout.getMetadata() != null) {
            namespace = rollout.getMetadata().getNamespace();
        }
        checkNamespaceName(namespace, rollout.getMetadata() == null ? null : rollout.getMetadata().getName());
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        try {
            // GenericKubernetesApi 的带 options 重载内部直接解引用 createOptions，不能传 null
            return unwrap(api.create(namespace, rollout, new CreateOptions()), "创建 Rollout", clusterCode, namespace,
                    rollout.getMetadata() == null ? null : rollout.getMetadata().getName());
        } catch (RuntimeException e) {
            throw translateRuntime("创建 Rollout", clusterCode, namespace,
                    rollout.getMetadata() == null ? null : rollout.getMetadata().getName(), e);
        }
    }

    @Override
    public Rollout replace(String clusterCode, String namespace, String name, Rollout rollout) {
        checkNamespaceName(namespace, name);
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        try {
            return unwrap(api.update(rollout), "替换 Rollout", clusterCode, namespace, name);
        } catch (RuntimeException e) {
            throw translateRuntime("替换 Rollout", clusterCode, namespace, name, e);
        }
    }

    @Override
    public Rollout replaceWithRetry(String clusterCode, String namespace, String name, UnaryOperator<Rollout> mutator, int maxRetries) {
        checkNamespaceName(namespace, name);
        if (maxRetries < 1) {
            throw new IllegalArgumentException(ArgoRolloutsConstants.MSG_MAX_RETRIES_INVALID);
        }
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                Rollout current = get(clusterCode, namespace, name);
                if (current == null) {
                    throw notFound(namespace, name);
                }
                Rollout mutated = mutator.apply(current);
                if (mutated == null) {
                    return current;
                }
                // 不走 unwrap：需要拿到原始 ApiException 以识别 409
                return api.update(mutated).throwsApiException().getObject();
            } catch (ApiException e) {
                if (e.getCode() != ArgoRolloutsConstants.HTTP_CONFLICT || attempt == maxRetries) {
                    throw wrap("替换 Rollout(已重试 " + (attempt - 1) + " 次)", clusterCode, namespace, name, e);
                }
                log.warn("resourceVersion 冲突, 第 {}/{} 次重试, clusterCode={}, namespace={}, name={}",
                        attempt, maxRetries - 1, clusterCode, namespace, name);
                sleepBackoff(attempt);
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private static void sleepBackoff(int attempt) {
        try {
            Thread.sleep(Math.min(1000L, 50L * attempt) + ThreadLocalRandom.current().nextLong(50));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new KubernetesClientException(ArgoRolloutsConstants.STAGE_ARGUMENT, "替换 Rollout 被中断", ie);
        }
    }

    @Override
    public Rollout patch(String clusterCode, String namespace, String name, String patchJson) {
        checkNamespaceName(namespace, name);
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        try {
            return unwrap(api.patch(namespace, name, V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH, new V1Patch(patchJson)),
                    "Patch Rollout", clusterCode, namespace, name);
        } catch (RuntimeException e) {
            throw translateRuntime("Patch Rollout", clusterCode, namespace, name, e);
        }
    }

    @Override
    public Rollout patchStatus(String clusterCode, String namespace, String name, String patchJson) {
        checkNamespaceName(namespace, name);
        CustomObjectsApi customObjectsApi = createCustomObjectsApi(clusterCode);
        try {
            // GenericKubernetesApi 在 client-java 17.0.1 仍不支持子资源，只能走 CustomObjectsApi；
            // 但 CustomObjectsApi.patchNamespacedCustomObjectStatus 会把 V1Patch 交给 Gson 序列化、且 Content-Type
            // 固定选 application/json-patch+json，apiserver 会按 JSON Patch（数组）解析而返回 400。
            // 这里照 client-java 自身 PatchUtils.patch 的做法：取底层 Call，用 raw merge-patch body 重建请求。
            // dryRun / fieldManager / force 均传 null：force 对非 apply patch 必须是 unset，传 false 会被 422 拒绝。
            Call call = customObjectsApi.patchNamespacedCustomObjectStatusCall(
                    ArgoRolloutsConstants.API_GROUP, ArgoRolloutsConstants.API_VERSION, namespace,
                    ArgoRolloutsConstants.PLURAL, name, new V1Patch(patchJson), null, null, null, null);
            Request request = call.request().newBuilder()
                    .patch(RequestBody.create(patchJson, MediaType.parse(V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH)))
                    .build();
            return executeStatusPatch(clusterCode, request);
        } catch (ApiException e) {
            throw wrap("Patch Rollout status", clusterCode, namespace, name, e);
        }
    }

    /** 执行重建后的 status 子资源 patch 请求并反序列化为 Rollout（子类可覆写以便测试注入） */
    Rollout executeStatusPatch(String clusterCode, Request request) throws ApiException {
        ApiClient apiClient = getApiClient(clusterCode);
        ApiResponse<Object> response = apiClient.execute(apiClient.getHttpClient().newCall(request), Object.class);
        return apiClient.getJSON().deserialize(apiClient.getJSON().serialize(response.getData()), Rollout.class);
    }

    @Override
    public boolean delete(String clusterCode, String namespace, String name) {
        checkNamespaceName(namespace, name);
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        try {
            KubernetesApiResponse<Rollout> response = api.delete(namespace, name);
            if (!response.isSuccess() && response.getHttpStatusCode() == ArgoRolloutsConstants.HTTP_NOT_FOUND) {
                return true;
            }
            unwrap(response, "删除 Rollout", clusterCode, namespace, name);
            return true;
        } catch (RuntimeException e) {
            throw translateRuntime("删除 Rollout", clusterCode, namespace, name, e);
        }
    }

    // ------------------------------------------------------------------ watch

    @Override
    public void watch(String clusterCode, String namespace, BiConsumer<String, Rollout> eventHandler) {
        watch(clusterCode, namespace, ArgoRolloutsConstants.WATCH_TIMEOUT_SECONDS, eventHandler);
    }

    @Override
    public void watch(String clusterCode, String namespace, int timeoutSeconds, BiConsumer<String, Rollout> eventHandler) {
        if (timeoutSeconds <= 0) {
            throw new IllegalArgumentException(ArgoRolloutsConstants.MSG_WATCH_TIMEOUT_INVALID);
        }
        ListOptions options = new ListOptions();
        options.setTimeoutSeconds(timeoutSeconds);
        GenericKubernetesApi<Rollout, RolloutList> api = createRolloutsApi(clusterCode);
        String ns = namespaceForLog(namespace);
        try (Watchable<Rollout> watchable = isBlank(namespace)
                ? api.watch(options)
                : api.watch(namespace, options)) {
            for (Watch.Response<Rollout> response : watchable) {
                switch (response.type) {
                    case ArgoRolloutsConstants.EVENT_ADDED:
                    case ArgoRolloutsConstants.EVENT_MODIFIED:
                    case ArgoRolloutsConstants.EVENT_DELETED:
                        eventHandler.accept(response.type, response.object);
                        break;
                    default:
                        log.debug("忽略 Rollout watch 事件, type={}", response.type);
                }
            }
        } catch (ApiException e) {
            throw wrap("Watch Rollout", clusterCode, ns, null, e);
        } catch (Exception e) {
            // Watchable 迭代期间的 RuntimeException（含反序列化失败），统一包装以便调用方按 stage 处理
            throw new KubernetesClientException(ArgoRolloutsConstants.STAGE_REQUEST,
                    String.format(ArgoRolloutsConstants.MSG_OPERATION_NETWORK_FAILED, "Watch Rollout", clusterCode, ns, null), e);
        }
    }

    // ------------------------------------------------------------------ 发布控制

    @Override
    public Rollout pause(String clusterCode, String namespace, String name) {
        return patch(clusterCode, namespace, name, ArgoRolloutsConstants.PATCH_PAUSE);
    }

    @Override
    public Rollout resume(String clusterCode, String namespace, String name) {
        return patch(clusterCode, namespace, name, ArgoRolloutsConstants.PATCH_RESUME);
    }

    @Override
    public Rollout promote(String clusterCode, String namespace, String name, boolean full) {
        if (!full) {
            throw new UnsupportedOperationException(ArgoRolloutsConstants.MSG_PROMOTE_FULL_ONLY);
        }
        Rollout current = get(clusterCode, namespace, name);
        if (current == null) {
            throw notFound(namespace, name);
        }
        boolean paused = current.getSpec() != null && Boolean.TRUE.equals(current.getSpec().getPaused());
        // 与 kubectl argo rollouts promote --full 的 patch 一致：
        // 若 spec.paused=true 需同时取消暂停，否则只打 status.promoteFull
        return patchStatus(clusterCode, namespace, name, paused
                ? ArgoRolloutsConstants.PATCH_PROMOTE_FULL_WHILE_PAUSED
                : ArgoRolloutsConstants.PATCH_PROMOTE_FULL);
    }

    @Override
    public Rollout abort(String clusterCode, String namespace, String name) {
        return patchStatus(clusterCode, namespace, name, ArgoRolloutsConstants.PATCH_ABORT);
    }

    @Override
    public Rollout retry(String clusterCode, String namespace, String name) {
        return patchStatus(clusterCode, namespace, name, ArgoRolloutsConstants.PATCH_RETRY);
    }

    @Override
    public Rollout setScale(String clusterCode, String namespace, String name, int replicas) {
        checkNamespaceName(namespace, name);
        if (replicas < 0) {
            throw new IllegalArgumentException(ArgoRolloutsConstants.MSG_REPLICAS_INVALID);
        }
        CustomObjectsApi customObjectsApi = createCustomObjectsApi(clusterCode);
        try {
            Object scale = customObjectsApi.getNamespacedCustomObjectScale(
                    ArgoRolloutsConstants.API_GROUP, ArgoRolloutsConstants.API_VERSION, namespace,
                    ArgoRolloutsConstants.PLURAL, name);
            // Scale 对象是 Map，直接改 spec.replicas 后整体 PUT 回去
            @SuppressWarnings("unchecked")
            Map<String, Object> scaleMap = scale instanceof Map ? (Map<String, Object>) scale : new HashMap<>();
            @SuppressWarnings("unchecked")
            Map<String, Object> spec = scaleMap.get("spec") instanceof Map ? (Map<String, Object>) scaleMap.get("spec") : null;
            if (spec == null) {
                spec = new HashMap<>();
                scaleMap.put("spec", spec);
            }
            spec.put("replicas", replicas);
            customObjectsApi.replaceNamespacedCustomObjectScale(
                    ArgoRolloutsConstants.API_GROUP, ArgoRolloutsConstants.API_VERSION, namespace,
                    ArgoRolloutsConstants.PLURAL, name, scaleMap, null, null);
            return get(clusterCode, namespace, name);
        } catch (ApiException e) {
            throw wrap("更新 Rollout scale", clusterCode, namespace, name, e);
        }
    }

    // ------------------------------------------------------------------ 辅助

    private <T extends KubernetesType> T unwrap(KubernetesApiResponse<T> response, String operation,
                                                String clusterCode, String namespace, String name) {
        if (response.isSuccess()) {
            return response.getObject();
        }
        V1Status status = response.getStatus();
        String detail = status == null ? "" : " reason=" + status.getReason() + ", message=" + status.getMessage();
        int httpStatus = response.getHttpStatusCode();
        log.error("{}, clusterCode={}, namespace={}, name={}, httpStatus={}{}", operation, clusterCode,
                namespaceForLog(namespace), name, httpStatus, detail);
        throw new KubernetesClientException(stageFor(httpStatus), httpStatus,
                String.format(ArgoRolloutsConstants.MSG_OPERATION_FAILED, operation, clusterCode,
                        namespaceForLog(namespace), name, httpStatus) + detail,
                null);
    }

    private KubernetesClientException wrap(String operation, String clusterCode, String namespace, String name, ApiException e) {
        // 只记 URL 与 HTTP 状态，不记 token
        log.error("{}, clusterCode={}, namespace={}, name={}, httpStatus={}", operation, clusterCode,
                namespaceForLog(namespace), name, e.getCode(), e);
        int code = e.getCode();
        if (code <= 0) {
            // client-java 把底层 IOException 包装成 ApiException 且 code=0：连接拒绝 / 超时 / TLS
            return new KubernetesClientException(ArgoRolloutsConstants.STAGE_ACCESS,
                    String.format(ArgoRolloutsConstants.MSG_OPERATION_NETWORK_FAILED, operation, clusterCode,
                            namespaceForLog(namespace), name), e);
        }
        return new KubernetesClientException(stageFor(code), code,
                String.format(ArgoRolloutsConstants.MSG_OPERATION_FAILED, operation, clusterCode,
                        namespaceForLog(namespace), name, code)
                        + (e.getResponseBody() != null ? " " + e.getResponseBody() : ""),
                e);
    }

    /**
     * GenericKubernetesApi 的 get/list/create/update/patch/delete 不抛受检 ApiException：
     * HTTP 错误以非成功的 KubernetesApiResponse 返回（由 unwrap 处理），网络层异常以 RuntimeException 抛出
     * （client-java 把 IOException 包成 ApiException 且 code=0，再作为 RuntimeException 的 cause）。
     * 这里把 RuntimeException 统一翻译为 KubernetesClientException。
     */
    private KubernetesClientException translateRuntime(String operation, String clusterCode, String namespace,
                                                      String name, RuntimeException e) {
        if (e instanceof KubernetesClientException) {
            return (KubernetesClientException) e;
        }
        ApiException apiException = findApiException(e);
        if (apiException != null) {
            return wrap(operation, clusterCode, namespace, name, apiException);
        }
        log.error("{}, clusterCode={}, namespace={}, name={}", operation, clusterCode, namespaceForLog(namespace), name, e);
        return new KubernetesClientException(ArgoRolloutsConstants.STAGE_ACCESS,
                String.format(ArgoRolloutsConstants.MSG_OPERATION_NETWORK_FAILED, operation, clusterCode,
                        namespaceForLog(namespace), name), e);
    }

    private static ApiException findApiException(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth++ < 10) {
            if (cur instanceof ApiException) {
                return (ApiException) cur;
            }
            cur = cur.getCause();
        }
        return null;
    }

    /** 访问层问题（认证 / 权限 / 不可达）归 ACCESS，其余 HTTP 错误归 REQUEST */
    private static String stageFor(int httpStatus) {
        return httpStatus == 401 || httpStatus == 403 ? ArgoRolloutsConstants.STAGE_ACCESS
                : ArgoRolloutsConstants.STAGE_REQUEST;
    }

    private static KubernetesClientException notFound(String namespace, String name) {
        return new KubernetesClientException(ArgoRolloutsConstants.STAGE_REQUEST,
                ArgoRolloutsConstants.HTTP_NOT_FOUND,
                String.format(ArgoRolloutsConstants.MSG_ROLLOUT_NOT_FOUND, namespace, name),
                null);
    }

    private static void checkNamespaceName(String namespace, String name) {
        if (isBlank(namespace)) {
            throw new IllegalArgumentException(ArgoRolloutsConstants.MSG_NAMESPACE_REQUIRED);
        }
        if (isBlank(name)) {
            throw new IllegalArgumentException(ArgoRolloutsConstants.MSG_NAME_REQUIRED);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String namespaceForLog(String namespace) {
        return isBlank(namespace) ? "<all>" : namespace;
    }
}
