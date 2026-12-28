package com.seayang.deploy.service.k8s.argo.rollouts;

import com.seayang.deploy.common.constants.ArgoRolloutsConstants;
import com.seayang.deploy.common.exception.KubernetesClientException;
import com.seayang.deploy.service.k8s.KubernetesClient;
import com.seayang.deploy.service.k8s.argo.rollouts.model.Rollout;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutList;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutSpec;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutStatus;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutSpecStrategyCanary;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutSpecStrategyCanaryStepsInnerPause;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.kubernetes.client.custom.V1Patch;
import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.apis.CustomObjectsApi;
import io.kubernetes.client.openapi.models.V1Container;
import io.kubernetes.client.openapi.models.V1HTTPGetAction;
import io.kubernetes.client.openapi.models.V1ListMeta;
import io.kubernetes.client.openapi.models.V1ObjectMeta;
import io.kubernetes.client.openapi.models.V1Status;
import io.kubernetes.client.util.generic.GenericKubernetesApi;
import io.kubernetes.client.util.generic.KubernetesApiResponse;
import io.kubernetes.client.util.generic.options.CreateOptions;
import io.kubernetes.client.util.generic.options.ListOptions;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * RolloutAgentImpl 单元测试：生成模型的反序列化（含 IntOrString）、序列化 round-trip、自动翻页、
 * 发布控制 patch 内容、异常翻译（stage / httpStatus）。不依赖真实集群，JSON 夹具来自集群返回（已脱敏）。
 * <p>
 * 通过覆写 createRolloutsApi / createCustomObjectsApi / getApiClient / executeStatusPatch 注入 mock，
 * KubernetesClient 也 mock 掉（不查库）。status 子资源 patch 会重建 OkHttp 请求，
 * 单测里捕获重建后的 Request 以校验 body 与 Content-Type。
 */
class RolloutAgentImplTest {

    private static final String CLUSTER = "k8s-master";

    private GenericKubernetesApi<Rollout, RolloutList> rolloutsApi;

    private CustomObjectsApi customObjectsApi;

    private ApiClient apiClient;

    private RolloutAgentImpl agent;

    /** executeStatusPatch 捕获到的重建请求，供断言 body / Content-Type / URL */
    private Request capturedStatusRequest;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        apiClient = new ApiClient();
        rolloutsApi = mock(GenericKubernetesApi.class);
        customObjectsApi = mock(CustomObjectsApi.class);
        KubernetesClient kubernetesClient = mock(KubernetesClient.class);
        agent = new RolloutAgentImpl() {
            @Override
            GenericKubernetesApi<Rollout, RolloutList> createRolloutsApi(String clusterCode) {
                assertEquals(CLUSTER, clusterCode, "应按传入的 clusterCode 取客户端");
                return rolloutsApi;
            }

            @Override
            CustomObjectsApi createCustomObjectsApi(String clusterCode) {
                assertEquals(CLUSTER, clusterCode);
                return customObjectsApi;
            }

            @Override
            ApiClient getApiClient(String clusterCode) {
                assertEquals(CLUSTER, clusterCode);
                return apiClient;
            }

            @Override
            Rollout executeStatusPatch(String clusterCode, Request request) {
                capturedStatusRequest = request;
                // 用真实的 Rollout 作为 apiserver 返回体，让 patchStatus 的反序列化路径也被覆盖
                return new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r"))
                        .status(new RolloutStatus().phase("Healthy").abort(false));
            }
        };
        ReflectionTestUtils.setField(agent, "kubernetesClient", kubernetesClient);
    }

    /**
     * 让 CustomObjectsApi 返回一个指向真实 URL 的 Call（实现会用它的 request().newBuilder() 重建），
     * 并校验调用方传给 Call 的 V1Patch 内容与 null options。
     */
    private void stubStatusPatchCall(String expectedPatchJson) throws ApiException {
        Request original = new Request.Builder()
                .url("https://apiserver.example/apis/argoproj.io/v1alpha1/namespaces/argo/rollouts/r/status")
                .patch(RequestBody.create("{}", MediaType.parse("application/json-patch+json")))
                .build();
        Call call = mock(Call.class);
        when(call.request()).thenReturn(original);
        when(customObjectsApi.patchNamespacedCustomObjectStatusCall(
                eq(ArgoRolloutsConstants.API_GROUP), eq(ArgoRolloutsConstants.API_VERSION), eq("argo"),
                eq(ArgoRolloutsConstants.PLURAL), eq("r"), any(V1Patch.class),
                isNull(), isNull(), isNull(), isNull()))
                .thenAnswer(inv -> {
                    assertEquals(expectedPatchJson, ((V1Patch) inv.getArgument(5)).getValue(), "传给子资源 patch 的 JSON 不符");
                    return call;
                });
    }

    private static String bodyOf(Request request) throws IOException {
        okio.Buffer buffer = new okio.Buffer();
        request.body().writeTo(buffer);
        return buffer.readUtf8();
    }

    // ------------------------------------------------------------------ 模型反序列化

    @Test
    void shouldDeserializeCanaryRolloutWithIntOrStringFields() throws IOException {
        String json = readFixture("argo-rollouts/rollout-canary-paused.json");
        Rollout rollout = apiClient.getJSON().deserialize(json, Rollout.class);

        assertEquals("argoproj.io/v1alpha1", rollout.getApiVersion());
        assertEquals("Rollout", rollout.getKind());
        assertEquals("rollout-canary", rollout.getMetadata().getName());
        assertEquals("default", rollout.getMetadata().getNamespace());
        assertEquals("42", rollout.getMetadata().getResourceVersion());

        RolloutSpecStrategyCanary canary = rollout.getSpec().getStrategy().getCanary();
        // IntOrString 三种形态：百分比字符串 / 整数 / 端口整数
        assertFalse(canary.getMaxSurge().isInteger());
        assertEquals("25%", canary.getMaxSurge().getStrValue());
        assertTrue(canary.getMaxUnavailable().isInteger());
        assertEquals(0, canary.getMaxUnavailable().getIntValue().intValue());
        V1Container container = rollout.getSpec().getTemplate().getSpec().getContainers().get(0);
        V1HTTPGetAction httpGet = container.getReadinessProbe().getHttpGet();
        assertTrue(httpGet.getPort().isInteger());
        assertEquals(8080, httpGet.getPort().getIntValue().intValue());

        // pause 步骤的 duration 是 IntOrString（"30s"）
        RolloutSpecStrategyCanaryStepsInnerPause pause =
                rollout.getSpec().getStrategy().getCanary().getSteps().get(1).getPause();
        assertFalse(pause.getDuration().isInteger());
        assertEquals("30s", pause.getDuration().getStrValue());

        assertEquals(Boolean.TRUE, rollout.getSpec().getPaused());
        assertEquals("Paused", rollout.getStatus().getPhase());
        assertEquals("StepBasedPause", rollout.getStatus().getPauseConditions().get(0).getReason());
        // client-java 17.0.1 与生成模型均为 java.time.OffsetDateTime
        assertEquals(OffsetDateTime.parse("2026-12-18T08:00:00Z").toInstant(),
                rollout.getStatus().getPauseConditions().get(0).getStartTime().toInstant());
    }

    @Test
    void shouldDeserializeBlueGreenRolloutList() throws IOException {
        String json = readFixture("argo-rollouts/rollout-list-bluegreen.json");
        RolloutList list = apiClient.getJSON().deserialize(json, RolloutList.class);

        assertEquals("RolloutList", list.getKind());
        assertEquals("1", list.getMetadata().getResourceVersion());
        assertEquals(1, list.getItems().size());
        Rollout rollout = list.getItems().get(0);
        assertEquals("rollout-bluegreen", rollout.getMetadata().getName());
        assertNotNull(rollout.getSpec().getStrategy().getBlueGreen());
        assertEquals("Healthy", rollout.getStatus().getPhase());
        assertEquals(3, rollout.getStatus().getReplicas().intValue());
    }

    @Test
    void shouldRoundTripRolloutThroughGson() throws IOException {
        String json = readFixture("argo-rollouts/rollout-canary-paused.json");
        Gson gson = apiClient.getJSON().getGson();
        Rollout rollout = gson.fromJson(json, Rollout.class);
        Rollout copy = gson.fromJson(gson.toJson(rollout), Rollout.class);
        assertEquals(rollout.getMetadata().getName(), copy.getMetadata().getName());
        assertEquals(rollout.getSpec().getStrategy().getCanary().getMaxSurge().getStrValue(),
                copy.getSpec().getStrategy().getCanary().getMaxSurge().getStrValue());
        assertEquals(rollout.getStatus().getPhase(), copy.getStatus().getPhase());
    }

    /**
     * 序列化方向的保护：spec.template 直接是 client-java 的 V1PodTemplateSpec，selector 是 V1LabelSelector，
     * 把集群返回的 JSON 反序列化再序列化回去，逐路径比对关键字段，确保字段名与 apiserver 期望一致。
     */
    @Test
    void shouldPreserveJsonPathsThroughClientJavaCoreTypes() throws IOException {
        String json = readFixture("argo-rollouts/rollout-canary-paused.json");
        Gson gson = apiClient.getJSON().getGson();
        JsonObject original = JsonParser.parseString(json).getAsJsonObject();
        JsonObject roundTripped = JsonParser.parseString(gson.toJson(gson.fromJson(json, Rollout.class))).getAsJsonObject();

        String[] paths = {
                "/spec/replicas", "/spec/paused",
                "/spec/selector/matchLabels/app",
                "/spec/template/metadata/labels/app",
                "/spec/template/spec/containers/0/name",
                "/spec/template/spec/containers/0/image",
                "/spec/template/spec/containers/0/readinessProbe/httpGet/port",
                "/spec/template/spec/containers/0/ports/0/containerPort",
                "/spec/strategy/canary/maxSurge",
                "/spec/strategy/canary/steps/1/pause/duration",
                "/status/phase", "/status/currentStepIndex", "/status/pauseConditions/0/startTime",
        };
        for (String path : paths) {
            JsonElement expected = jsonAt(original, path);
            JsonElement actual = jsonAt(roundTripped, path);
            assertNotNull(expected, "夹具中缺少路径: " + path);
            if (path.endsWith("Time") || path.endsWith("At")) {
                // OffsetDateTime 经 client-java 的 RFC3339MICRO 适配器输出固定 6 位小数（…T08:00:00.000000Z），
                // 与集群返回的 …T08:00:00Z 语义相同，按时间点比较而不按字符串比较
                assertEquals(OffsetDateTime.parse(expected.getAsString()).toInstant(),
                        OffsetDateTime.parse(actual.getAsString()).toInstant(), "round-trip 后时间点不一致: " + path);
            } else {
                assertEquals(expected, actual, "round-trip 后路径值不一致: " + path);
            }
        }
    }

    private static JsonElement jsonAt(JsonObject root, String path) {
        JsonElement cur = root;
        for (String seg : path.split("/")) {
            if (seg.isEmpty()) {
                continue;
            }
            if (cur == null) {
                return null;
            }
            if (cur.isJsonArray()) {
                cur = cur.getAsJsonArray().get(Integer.parseInt(seg));
            } else if (cur.isJsonObject() && cur.getAsJsonObject().has(seg)) {
                cur = cur.getAsJsonObject().get(seg);
            } else {
                return null;
            }
        }
        return cur;
    }

    // ------------------------------------------------------------------ list / 翻页

    @Test
    void listShouldPassNamespaceAndOptions() {
        RolloutList page = new RolloutList().items(new ArrayList<>());
        page.setMetadata(new V1ListMeta().resourceVersion("rv-1")._continue("tok-1"));
        when(rolloutsApi.list(eq("argo"), any(ListOptions.class))).thenReturn(new KubernetesApiResponse<>(page));

        RolloutAgent.RolloutListPage result = agent.list(CLUSTER, "argo", "app=foo", 50, "tok-0");

        ArgumentCaptor<ListOptions> captor = ArgumentCaptor.forClass(ListOptions.class);
        verify(rolloutsApi).list(eq("argo"), captor.capture());
        assertEquals("app=foo", captor.getValue().getLabelSelector());
        assertEquals(50, captor.getValue().getLimit());
        assertEquals("tok-0", captor.getValue().getContinue());
        assertEquals("rv-1", result.getResourceVersion());
        assertEquals("tok-1", result.getContinueToken());
    }

    @Test
    void listWithoutNamespaceShouldListAllNamespaces() {
        when(rolloutsApi.list(any(ListOptions.class)))
                .thenReturn(new KubernetesApiResponse<>(new RolloutList().items(new ArrayList<>())));

        agent.list(CLUSTER, null, null, 10, null);

        verify(rolloutsApi).list(any(ListOptions.class));
        verify(rolloutsApi, never()).list(anyString(), any(ListOptions.class));
    }

    @Test
    void listAllShouldFollowContinueTokensUntilExhausted() {
        Rollout page1 = new Rollout().metadata(new V1ObjectMeta().name("r1"));
        Rollout page2 = new Rollout().metadata(new V1ObjectMeta().name("r2"));
        Rollout page3 = new Rollout().metadata(new V1ObjectMeta().name("r3"));
        when(rolloutsApi.list(eq("argo"), any(ListOptions.class)))
                .thenReturn(new KubernetesApiResponse<>(new RolloutList()
                        .metadata(new V1ListMeta()._continue("tok-2")).items(listOf(page1))))
                .thenReturn(new KubernetesApiResponse<>(new RolloutList()
                        .metadata(new V1ListMeta()._continue("tok-3")).items(listOf(page2))))
                .thenReturn(new KubernetesApiResponse<>(new RolloutList()
                        .metadata(new V1ListMeta()).items(listOf(page3))));

        List<Rollout> all = agent.listAll(CLUSTER, "argo", null);

        assertEquals(3, all.size());
        assertEquals("r1", all.get(0).getMetadata().getName());
        assertEquals("r3", all.get(2).getMetadata().getName());
        ArgumentCaptor<ListOptions> captor = ArgumentCaptor.forClass(ListOptions.class);
        verify(rolloutsApi, times(3)).list(eq("argo"), captor.capture());
        List<ListOptions> options = captor.getAllValues();
        assertNull(options.get(0).getContinue());
        assertEquals("tok-2", options.get(1).getContinue());
        assertEquals("tok-3", options.get(2).getContinue());
    }

    @Test
    void listShouldThrowWithStageAndHttpStatusWhenApiReturnsError() {
        when(rolloutsApi.list(eq("argo"), any(ListOptions.class)))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(403).reason("Forbidden").message("denied"), 403));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.list(CLUSTER, "argo", null, null, null));

        assertEquals(ArgoRolloutsConstants.STAGE_ACCESS, ex.getStage());
        assertEquals(403, ex.getHttpStatus());
        assertTrue(ex.getMessage().contains("denied"));
        assertTrue(ex.getMessage().contains(CLUSTER));
    }

    @Test
    void getShouldReturnNullOn404() {
        when(rolloutsApi.get("argo", "missing"))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(404).reason("NotFound"), 404));

        assertNull(agent.get(CLUSTER, "argo", "missing"));
    }

    @Test
    void getShouldThrowOnOtherErrors() {
        when(rolloutsApi.get("argo", "r"))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(403).reason("Forbidden").message("denied"), 403));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.get(CLUSTER, "argo", "r"));
        assertEquals(ArgoRolloutsConstants.STAGE_ACCESS, ex.getStage());
        assertEquals(403, ex.getHttpStatus());
        assertTrue(ex.getMessage().contains("denied"));
    }

    @Test
    void getShouldTranslateNetworkFailureToAccessStage() {
        // client-java 把底层 IOException 包装成 ApiException(code=0) 再作为 RuntimeException 的 cause 抛出
        ApiException wrapped = new ApiException(new ConnectException("Connection refused"));
        when(rolloutsApi.get("argo", "r")).thenThrow(new RuntimeException("io error", wrapped));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.get(CLUSTER, "argo", "r"));

        assertEquals(ArgoRolloutsConstants.STAGE_ACCESS, ex.getStage());
        assertEquals(0, ex.getHttpStatus());
        assertTrue(ex.getMessage().contains("无法连接"));
    }

    @Test
    void shouldRejectBlankNamespaceOrNameBeforeCallingApi() {
        assertThrows(IllegalArgumentException.class, () -> agent.get(CLUSTER, " ", "r"));
        assertThrows(IllegalArgumentException.class, () -> agent.get(CLUSTER, "argo", null));
        assertThrows(IllegalArgumentException.class, () -> agent.replaceWithRetry(CLUSTER, null, "r", r -> r, 1));
        assertThrows(IllegalArgumentException.class, () -> agent.replaceWithRetry(CLUSTER, "argo", "r", r -> r, 0));
        assertThrows(IllegalArgumentException.class, () -> agent.watch(CLUSTER, "argo", 0, (t, r) -> { }));
        assertThrows(IllegalArgumentException.class, () -> agent.setScale(CLUSTER, "argo", "r", -1));
        verify(rolloutsApi, never()).get(anyString(), anyString());
    }

    // ------------------------------------------------------------------ create

    @Test
    void createShouldPassNonNullOptionsAndFillApiVersionKind() {
        Rollout input = new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r"));
        when(rolloutsApi.create(eq("argo"), any(Rollout.class), any(CreateOptions.class)))
                .thenAnswer(inv -> new KubernetesApiResponse<>((Rollout) inv.getArgument(1)));

        Rollout created = agent.create(CLUSTER, "argo", input);

        assertEquals("argoproj.io/v1alpha1", created.getApiVersion());
        assertEquals("Rollout", created.getKind());
        // GenericKubernetesApi 的带 options 重载会直接解引用 createOptions，传 null 会在真实调用时 NPE；
        // 这里用 any(CreateOptions.class) 匹配，null 不会被匹配到、返回 null 从而让上面的断言失败
        verify(rolloutsApi).create(eq("argo"), any(Rollout.class), any(CreateOptions.class));
    }

    @Test
    void createShouldFallBackToMetadataNamespaceWhenNamespaceBlank() {
        Rollout input = new Rollout().metadata(new V1ObjectMeta().namespace("from-meta").name("r"));
        when(rolloutsApi.create(eq("from-meta"), any(Rollout.class), any(CreateOptions.class)))
                .thenAnswer(inv -> new KubernetesApiResponse<>((Rollout) inv.getArgument(1)));

        agent.create(CLUSTER, null, input);

        verify(rolloutsApi).create(eq("from-meta"), any(Rollout.class), any(CreateOptions.class));
    }

    // ------------------------------------------------------------------ replaceWithRetry

    @Test
    void replaceWithRetryShouldSubmitMutatedObjectOnFirstTry() {
        Rollout current = new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r").resourceVersion("7"));
        when(rolloutsApi.get("argo", "r")).thenReturn(new KubernetesApiResponse<>(current));
        when(rolloutsApi.update(any(Rollout.class)))
                .thenAnswer(inv -> new KubernetesApiResponse<>((Rollout) inv.getArgument(0)));

        Rollout result = agent.replaceWithRetry(CLUSTER, "argo", "r", r -> {
            r.setSpec(new RolloutSpec().paused(true));
            return r;
        }, 3);

        assertTrue(result.getSpec().getPaused());
        verify(rolloutsApi, times(1)).get("argo", "r");
        verify(rolloutsApi, times(1)).update(any(Rollout.class));
    }

    @Test
    void replaceWithRetryShouldReGetAfter409AndSucceed() throws ApiException {
        Rollout stale = new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r").resourceVersion("7"));
        Rollout fresh = new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r").resourceVersion("8"));
        when(rolloutsApi.get("argo", "r"))
                .thenReturn(new KubernetesApiResponse<>(stale))
                .thenReturn(new KubernetesApiResponse<>(fresh));
        when(rolloutsApi.update(any(Rollout.class)))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(409).reason("Conflict"), 409))
                .thenAnswer(inv -> new KubernetesApiResponse<>((Rollout) inv.getArgument(0)));

        Rollout result = agent.replaceWithRetry(CLUSTER, "argo", "r", r -> {
            r.setSpec(new RolloutSpec().paused(true));
            return r;
        }, 3);

        // 第二次提交用的是重新 get 到的 fresh（resourceVersion=8）
        assertEquals("8", result.getMetadata().getResourceVersion());
        verify(rolloutsApi, times(2)).get("argo", "r");
        verify(rolloutsApi, times(2)).update(any(Rollout.class));
    }

    @Test
    void replaceWithRetryShouldGiveUpAfterMaxRetries() throws ApiException {
        Rollout current = new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r").resourceVersion("7"));
        when(rolloutsApi.get("argo", "r")).thenReturn(new KubernetesApiResponse<>(current));
        when(rolloutsApi.update(any(Rollout.class)))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(409).reason("Conflict"), 409));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.replaceWithRetry(CLUSTER, "argo", "r", r -> r, 3));

        assertEquals(409, ex.getHttpStatus());
        assertEquals(ArgoRolloutsConstants.STAGE_REQUEST, ex.getStage());
        assertTrue(ex.getMessage().contains("已重试 2 次"));
        verify(rolloutsApi, times(3)).update(any(Rollout.class));
    }

    @Test
    void replaceWithRetryShouldNotRetryOnNonConflictError() throws ApiException {
        Rollout current = new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r").resourceVersion("7"));
        when(rolloutsApi.get("argo", "r")).thenReturn(new KubernetesApiResponse<>(current));
        when(rolloutsApi.update(any(Rollout.class)))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(403).reason("Forbidden"), 403));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.replaceWithRetry(CLUSTER, "argo", "r", r -> r, 3));

        assertEquals(403, ex.getHttpStatus());
        verify(rolloutsApi, times(1)).update(any(Rollout.class));
    }

    @Test
    void replaceWithRetryShouldReturnCurrentWhenMutatorReturnsNull() {
        Rollout current = new Rollout().metadata(new V1ObjectMeta().namespace("argo").name("r").resourceVersion("7"));
        when(rolloutsApi.get("argo", "r")).thenReturn(new KubernetesApiResponse<>(current));

        Rollout result = agent.replaceWithRetry(CLUSTER, "argo", "r", r -> null, 3);

        assertSame(current, result);
        verify(rolloutsApi, never()).update(any(Rollout.class));
    }

    @Test
    void replaceWithRetryShouldThrowNotFoundWhenRolloutMissing() {
        when(rolloutsApi.get("argo", "missing"))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(404).reason("NotFound"), 404));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.replaceWithRetry(CLUSTER, "argo", "missing", r -> r, 3));

        assertEquals(404, ex.getHttpStatus());
        assertTrue(ex.getMessage().contains("Rollout 不存在"));
        verify(rolloutsApi, never()).update(any(Rollout.class));
    }

    // ------------------------------------------------------------------ 发布控制

    @Test
    void promoteFullShouldAlsoUnpauseWhenSpecPaused() throws Exception {
        Rollout current = new Rollout().metadata(new V1ObjectMeta().name("r")).spec(new RolloutSpec().paused(true));
        when(rolloutsApi.get("argo", "r")).thenReturn(new KubernetesApiResponse<>(current));
        stubStatusPatchCall(ArgoRolloutsConstants.PATCH_PROMOTE_FULL_WHILE_PAUSED);

        Rollout result = agent.promote(CLUSTER, "argo", "r", true);

        assertEquals("Healthy", result.getStatus().getPhase(), "应返回 apiserver 反序列化后的 Rollout");
        // 重建后的请求：raw merge-patch body + 正确的 Content-Type + 走 /status 子资源
        String patch = bodyOf(capturedStatusRequest);
        assertTrue(patch.contains("\"paused\":false"), patch);
        assertTrue(patch.contains("\"promoteFull\":true"), patch);
        // RequestBody.create(String, MediaType) 会追加 charset，只需确认是 merge-patch 而非 json-patch
        assertTrue(capturedStatusRequest.body().contentType().toString().startsWith(V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH),
                capturedStatusRequest.body().contentType().toString());
        assertTrue(capturedStatusRequest.url().toString().endsWith("/namespaces/argo/rollouts/r/status"),
                capturedStatusRequest.url().toString());
    }

    @Test
    void promoteFullShouldOnlySetStatusWhenNotPaused() throws Exception {
        Rollout current = new Rollout().metadata(new V1ObjectMeta().name("r")).spec(new RolloutSpec().paused(false));
        when(rolloutsApi.get("argo", "r")).thenReturn(new KubernetesApiResponse<>(current));
        stubStatusPatchCall(ArgoRolloutsConstants.PATCH_PROMOTE_FULL);

        agent.promote(CLUSTER, "argo", "r", true);

        String patch = bodyOf(capturedStatusRequest);
        assertFalse(patch.contains("paused"), patch);
        assertTrue(patch.contains("\"promoteFull\":true"), patch);
    }

    @Test
    void promoteShouldThrowNotFoundWhenRolloutMissing() throws ApiException {
        when(rolloutsApi.get("argo", "missing"))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(404).reason("NotFound"), 404));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.promote(CLUSTER, "argo", "missing", true));

        assertEquals(404, ex.getHttpStatus());
        verify(customObjectsApi, never()).patchNamespacedCustomObjectStatusCall(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void abortAndRetryShouldPatchStatus() throws Exception {
        stubStatusPatchCall(ArgoRolloutsConstants.PATCH_ABORT);
        agent.abort(CLUSTER, "argo", "r");
        String abortBody = bodyOf(capturedStatusRequest);
        assertTrue(capturedStatusRequest.body().contentType().toString().startsWith(V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH),
                capturedStatusRequest.body().contentType().toString());

        stubStatusPatchCall(ArgoRolloutsConstants.PATCH_RETRY);
        agent.retry(CLUSTER, "argo", "r");
        String retryBody = bodyOf(capturedStatusRequest);

        assertEquals(ArgoRolloutsConstants.PATCH_ABORT, abortBody);
        assertEquals(ArgoRolloutsConstants.PATCH_RETRY, retryBody);
    }

    @Test
    void pauseAndResumeShouldPatchSpec() {
        when(rolloutsApi.patch(eq("argo"), eq("r"),
                eq(V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH), any()))
                .thenReturn(new KubernetesApiResponse<>(new Rollout()));

        agent.pause(CLUSTER, "argo", "r");
        agent.resume(CLUSTER, "argo", "r");

        ArgumentCaptor<V1Patch> patches = ArgumentCaptor.forClass(V1Patch.class);
        verify(rolloutsApi, times(2)).patch(
                eq("argo"), eq("r"), eq(V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH), patches.capture());
        assertEquals(ArgoRolloutsConstants.PATCH_PAUSE, patches.getAllValues().get(0).getValue());
        assertEquals(ArgoRolloutsConstants.PATCH_RESUME, patches.getAllValues().get(1).getValue());
    }

    @Test
    void promoteWithoutFullShouldBeRejected() {
        assertThrows(UnsupportedOperationException.class, () -> agent.promote(CLUSTER, "argo", "r", false));
    }

    @Test
    void patchStatusShouldWrapApiExceptionWithStage() throws ApiException {
        when(customObjectsApi.patchNamespacedCustomObjectStatusCall(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new ApiException(422, null, "{\"reason\":\"Invalid\"}"));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.abort(CLUSTER, "argo", "r"));

        assertEquals(422, ex.getHttpStatus());
        assertEquals(ArgoRolloutsConstants.STAGE_REQUEST, ex.getStage());
        assertTrue(ex.getMessage().contains("Invalid"));
    }

    // ------------------------------------------------------------------ scale

    @Test
    @SuppressWarnings("unchecked")
    void setScaleShouldReadScalePutReplicasBackThenReloadRollout() throws ApiException {
        Map<String, Object> scale = new HashMap<>();
        Map<String, Object> spec = new HashMap<>();
        spec.put("replicas", 1);
        scale.put("spec", spec);
        when(customObjectsApi.getNamespacedCustomObjectScale("argoproj.io", "v1alpha1", "argo", "rollouts", "r"))
                .thenReturn(scale);
        Rollout reloaded = new Rollout().metadata(new V1ObjectMeta().name("r")).spec(new RolloutSpec().replicas(3));
        when(rolloutsApi.get("argo", "r")).thenReturn(new KubernetesApiResponse<>(reloaded));

        Rollout result = agent.setScale(CLUSTER, "argo", "r", 3);

        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(customObjectsApi).replaceNamespacedCustomObjectScale(
                eq("argoproj.io"), eq("v1alpha1"), eq("argo"), eq("rollouts"), eq("r"),
                body.capture(), any(), any());
        Map<String, Object> sentScale = (Map<String, Object>) body.getValue();
        assertEquals(3, ((Map<String, Object>) sentScale.get("spec")).get("replicas"));
        assertSame(reloaded, result);
    }

    // ------------------------------------------------------------------ delete

    @Test
    void deleteShouldTreat404AsSuccess() {
        when(rolloutsApi.delete("argo", "missing"))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(404).reason("NotFound"), 404));

        assertTrue(agent.delete(CLUSTER, "argo", "missing"));
    }

    @Test
    void deleteShouldThrowOnOtherErrors() {
        when(rolloutsApi.delete("argo", "r"))
                .thenReturn(new KubernetesApiResponse<>(new V1Status().code(403).reason("Forbidden"), 403));

        KubernetesClientException ex = assertThrows(KubernetesClientException.class,
                () -> agent.delete(CLUSTER, "argo", "r"));
        assertEquals(403, ex.getHttpStatus());
    }

    // ------------------------------------------------------------------ 辅助

    private static String readFixture(String path) throws IOException {
        try (InputStream in = RolloutAgentImplTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "夹具不存在: " + path);
            StringBuilder sb = new StringBuilder();
            InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8);
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) != -1) {
                sb.append(buf, 0, n);
            }
            return sb.toString();
        }
    }

    @SafeVarargs
    private static <T> List<T> listOf(T... items) {
        return new ArrayList<>(Arrays.asList(items));
    }
}
