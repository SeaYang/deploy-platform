package com.seayang.deploy.service.k8s.argo.rollouts;

import com.seayang.deploy.common.constants.ArgoRolloutsConstants;
import com.seayang.deploy.service.bootstrap.Application;
import com.seayang.deploy.service.k8s.KubernetesClient;
import com.seayang.deploy.service.k8s.argo.rollouts.model.Rollout;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutSpec;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutSpecStrategy;
import com.seayang.deploy.service.k8s.argo.rollouts.model.RolloutSpecStrategyBlueGreen;
import io.kubernetes.client.custom.IntOrString;
import io.kubernetes.client.custom.Quantity;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.apis.CoreV1Api;
import io.kubernetes.client.openapi.models.V1Container;
import io.kubernetes.client.openapi.models.V1LabelSelector;
import io.kubernetes.client.openapi.models.V1ObjectMeta;
import io.kubernetes.client.openapi.models.V1PodTemplateSpec;
import io.kubernetes.client.openapi.models.V1PodSpec;
import io.kubernetes.client.openapi.models.V1ResourceRequirements;
import io.kubernetes.client.openapi.models.V1Service;
import io.kubernetes.client.openapi.models.V1ServicePort;
import io.kubernetes.client.openapi.models.V1ServiceSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 连真实集群的集成测试：验证生成模型（spec.template 为 client-java 的 V1PodTemplateSpec）
 * 经 create → get → list → pause / resume → replaceWithRetry → delete 全链路后，
 * 序列化结果能被 apiserver 接受并原样读回，发布控制 patch 能被 Rollouts controller 正确响应。
 * <p>
 * 默认跳过；需要集群时显式开启（同时需要本地 MySQL 中已为该集群配置 CD 凭证）：
 * <pre>mvn -f deploy-backend/pom.xml -pl deploy-backend-service -am test -Dtest=RolloutAgentClusterIT -Dcluster.it=true -Dcluster.code=k8s-master</pre>
 * 使用随机后缀的临时 Rollout，结束后删除，不影响集群里已有的对象。
 * <p>
 * 双重保护：① 文件名 {@code *IT} 不在 surefire 默认 includes（{@code *Test} / {@code Test*}）内，
 * 日常 {@code mvn test} 连类都不会加载；② 即使被点名，{@code @EnabledIfSystemProperty} 也会在没开开关时跳过。
 */
@SpringBootTest(classes = Application.class)
@EnabledIfSystemProperty(named = "cluster.it", matches = "true")
class RolloutAgentClusterIT {

    /** 从库里取凭证所用的集群编码，可用 -Dcluster.code 覆盖 */
    private static final String CLUSTER = System.getProperty("cluster.code", "k8s-master");

    private static final String NAMESPACE = "default";

    private static final String NAME = "rollout-it-" + System.currentTimeMillis();

    private static final String ACTIVE_SERVICE = NAME + "-active";

    private static final String PREVIEW_SERVICE = NAME + "-preview";

    @Autowired
    private RolloutAgent rolloutAgent;

    @Autowired
    private KubernetesClient kubernetesClient;

    /**
     * BlueGreen 策略要求 activeService / previewService 指向真实存在的 Service，
     * 否则 controller 判 InvalidSpec → Degraded，Pod 根本不会创建。所以每个用例前先建两个临时 Service。
     */
    @BeforeEach
    void createServices() throws ApiException {
        CoreV1Api coreV1Api = new CoreV1Api(kubernetesClient.getApiClient(CLUSTER));
        for (String serviceName : new String[]{ACTIVE_SERVICE, PREVIEW_SERVICE}) {
            coreV1Api.createNamespacedService(NAMESPACE, new V1Service()
                    .metadata(new V1ObjectMeta().namespace(NAMESPACE).name(serviceName).labels(Collections.singletonMap("app", NAME)))
                    .spec(new V1ServiceSpec()
                            .selector(Collections.singletonMap("app", NAME))
                            .ports(Collections.singletonList(new V1ServicePort().port(80).targetPort(new IntOrString(8080))))),
                    null, null, null, null);
        }
    }

    @AfterEach
    void cleanup() {
        rolloutAgent.delete(CLUSTER, NAMESPACE, NAME);
        CoreV1Api coreV1Api = new CoreV1Api(kubernetesClient.getApiClient(CLUSTER));
        for (String serviceName : new String[]{ACTIVE_SERVICE, PREVIEW_SERVICE}) {
            try {
                coreV1Api.deleteNamespacedService(serviceName, NAMESPACE, null, null, null, null, null, null);
            } catch (ApiException e) {
                if (e.getCode() != ArgoRolloutsConstants.HTTP_NOT_FOUND) {
                    throw new IllegalStateException("删除临时 Service 失败: " + serviceName + " HTTP " + e.getCode(), e);
                }
            }
        }
    }

    @Test
    void createGetListReplaceDeleteShouldRoundTripThroughApiserver() {
        Rollout rollout = buildRollout();

        // ---- list：集群可达且凭证对 rollouts 有读权限（CI 身份会在此 403）
        RolloutAgent.RolloutListPage page = rolloutAgent.list(CLUSTER, NAMESPACE, null, null, null);
        assertNotNull(page.getItems());

        // ---- create：V1PodTemplateSpec 序列化 → apiserver 反序列化并校验 CRD
        Rollout created = rolloutAgent.create(CLUSTER, NAMESPACE, rollout);
        assertNotNull(created.getMetadata());
        assertEquals(NAME, created.getMetadata().getName());
        assertNotNull(created.getMetadata().getUid());
        assertEquals(ArgoRolloutsConstants.API_VERSION_KIND, created.getApiVersion());
        assertEquals(ArgoRolloutsConstants.KIND, created.getKind());
        assertTemplateRoundTripped(created);

        // ---- get：apiserver 返回 → client-java Gson 反序列化（V1PodTemplateSpec / V1Container / Quantity）
        Rollout fetched = rolloutAgent.get(CLUSTER, NAMESPACE, NAME);
        assertNotNull(fetched);
        assertEquals(created.getMetadata().getUid(), fetched.getMetadata().getUid());
        assertTemplateRoundTripped(fetched);

        // ---- list 应包含刚创建的对象
        assertTrue(rolloutAgent.listAll(CLUSTER, NAMESPACE, "app=" + NAME).stream()
                .anyMatch(r -> NAME.equals(r.getMetadata().getName())));

        // ---- replaceWithRetry：读-改-写，经 PUT 全量替换（含 template 子树）
        Rollout replaced = rolloutAgent.replaceWithRetry(CLUSTER, NAMESPACE, NAME, r -> {
            r.getSpec().setReplicas(2);
            Map<String, Quantity> limits = new HashMap<>();
            limits.put("memory", new Quantity("256Mi"));
            Map<String, Quantity> requests = new HashMap<>();
            requests.put("memory", new Quantity("128Mi"));
            r.getSpec().getTemplate().getSpec().getContainers().get(0)
                    .setResources(new V1ResourceRequirements().limits(limits).requests(requests));
            return r;
        }, 3);
        assertEquals(Integer.valueOf(2), replaced.getSpec().getReplicas());
        assertEquals("256Mi", replaced.getSpec().getTemplate().getSpec().getContainers().get(0)
                .getResources().getLimits().get("memory").toSuffixedString());

        Rollout afterReplace = rolloutAgent.get(CLUSTER, NAMESPACE, NAME);
        assertEquals(Integer.valueOf(2), afterReplace.getSpec().getReplicas());
        assertEquals("256Mi", afterReplace.getSpec().getTemplate().getSpec().getContainers().get(0)
                .getResources().getLimits().get("memory").toSuffixedString());
        assertEquals(created.getMetadata().getUid(), afterReplace.getMetadata().getUid(), "replace 不应改变 uid");

        // ---- delete：之后 get 返回 null
        assertTrue(rolloutAgent.delete(CLUSTER, NAMESPACE, NAME));
        assertNull(rolloutAgent.get(CLUSTER, NAMESPACE, NAME));
    }

    @Test
    void pauseAndResumeShouldBeReflectedByRolloutsController() throws InterruptedException {
        rolloutAgent.create(CLUSTER, NAMESPACE, buildRollout());
        try {
            // 先等 Pod 可用、phase=Healthy：若 Pod 未就绪就 pause，controller 会把 phase 判为 Degraded（优先于 Paused），
            // 断言就测不出 "pause → Paused" 这条语义
            waitForPhase("Healthy", 60_000);

            // ---- pause：spec.paused=true，controller 稍后把 phase 置为 Paused
            Rollout paused = rolloutAgent.pause(CLUSTER, NAMESPACE, NAME);
            assertEquals(Boolean.TRUE, paused.getSpec().getPaused());
            waitForPhase("Paused", 15_000);

            // ---- resume：spec.paused=false，phase 恢复 Healthy
            Rollout resumed = rolloutAgent.resume(CLUSTER, NAMESPACE, NAME);
            assertEquals(Boolean.FALSE, resumed.getSpec().getPaused());
            waitForPhase("Healthy", 15_000);

            // ---- abort → retry：status.abort 置位与清除均经 status 子资源生效
            Rollout aborted = rolloutAgent.abort(CLUSTER, NAMESPACE, NAME);
            assertEquals(Boolean.TRUE, aborted.getStatus().getAbort());
            Rollout retried = rolloutAgent.retry(CLUSTER, NAMESPACE, NAME);
            assertEquals(Boolean.FALSE, retried.getStatus().getAbort());
        } finally {
            rolloutAgent.delete(CLUSTER, NAMESPACE, NAME);
        }
    }

    @Test
    void replaceWithRetryShouldNotSubmitWhenMutatorReturnsNull() {
        rolloutAgent.create(CLUSTER, NAMESPACE, buildRollout());
        AtomicInteger calls = new AtomicInteger();
        Rollout result = rolloutAgent.replaceWithRetry(CLUSTER, NAMESPACE, NAME, r -> {
            calls.incrementAndGet();
            return null;
        }, 3);
        assertEquals(1, calls.get());
        assertNotNull(result.getMetadata().getUid());
        // 没有提交，replicas 保持创建时的 1
        assertEquals(Integer.valueOf(1), rolloutAgent.get(CLUSTER, NAMESPACE, NAME).getSpec().getReplicas());
    }

    // ------------------------------------------------------------------ 辅助

    /** 轮询等待 controller 把 phase 推进到期望值（临时 Rollout 用集群内可拉取的镜像，Healthy 表示 Pod 已可用） */
    private void waitForPhase(String expected, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String last = null;
        Rollout lastRollout = null;
        while (System.currentTimeMillis() < deadline) {
            Rollout r = rolloutAgent.get(CLUSTER, NAMESPACE, NAME);
            lastRollout = r;
            last = r == null || r.getStatus() == null ? null : r.getStatus().getPhase();
            if (expected.equals(last)) {
                return;
            }
            Thread.sleep(500);
        }
        String message = lastRollout == null || lastRollout.getStatus() == null ? "" : lastRollout.getStatus().getMessage();
        assertEquals(expected, last, "等待 phase 超时, last message=" + message);
    }

    private static Rollout buildRollout() {
        Map<String, String> labels = new HashMap<>();
        labels.put("app", NAME);

        Map<String, Quantity> cpuRequest = new HashMap<>();
        cpuRequest.put("cpu", new Quantity("100m"));
        // 镜像选集群内已验证可拉取的 hashicorp/http-echo（与 default/rollout-bluegreen 一致）；
        // 若用内网拉不到的镜像，Pod 会 ImagePullBackOff，phase 直接 Degraded，pause/resume 语义就测不出来
        V1Container container = new V1Container()
                .name(NAME)
                .image("hashicorp/http-echo:1.0.0")
                .args(Arrays.asList("-listen=:8080", "-text=it"))
                .imagePullPolicy("IfNotPresent")
                .resources(new V1ResourceRequirements().requests(cpuRequest));

        V1PodTemplateSpec template = new V1PodTemplateSpec()
                .metadata(new V1ObjectMeta().labels(labels))
                .spec(new V1PodSpec()
                        .containers(Collections.singletonList(container))
                        .restartPolicy("Always"));

        RolloutSpec spec = new RolloutSpec()
                .replicas(1)
                .selector(new V1LabelSelector().matchLabels(labels))
                .template(template)
                .strategy(new RolloutSpecStrategy().blueGreen(new RolloutSpecStrategyBlueGreen()
                        .activeService(ACTIVE_SERVICE)
                        .previewService(PREVIEW_SERVICE)));

        return new Rollout()
                .apiVersion(ArgoRolloutsConstants.API_VERSION_KIND)
                .kind(ArgoRolloutsConstants.KIND)
                .metadata(new V1ObjectMeta().namespace(NAMESPACE).name(NAME).labels(labels))
                .spec(spec);
    }

    /** 从 apiserver 读回的 template 子树必须是 client-java 类型，且关键字段原样保留 */
    private static void assertTemplateRoundTripped(Rollout rollout) {
        V1PodTemplateSpec t = rollout.getSpec().getTemplate();
        assertNotNull(t);
        assertEquals(1, t.getSpec().getContainers().size());
        V1Container c = t.getSpec().getContainers().get(0);
        assertEquals(NAME, c.getName());
        assertEquals("hashicorp/http-echo:1.0.0", c.getImage());
        assertEquals("Always", t.getSpec().getRestartPolicy());
        Quantity cpu = c.getResources().getRequests().get("cpu");
        assertNotNull(cpu, "resources.requests.cpu 应原样读回");
        assertEquals("100m", cpu.toSuffixedString());
        assertEquals(NAME, rollout.getSpec().getSelector().getMatchLabels().get("app"));
    }
}
