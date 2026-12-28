package com.seayang.deploy.service.k8s.argo.rollouts;

import com.seayang.deploy.service.k8s.argo.rollouts.model.Rollout;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;

/**
 * Argo Rollouts 操作接口（基于 K8s 通用 API，CD 身份）
 * <p>
 * 底层走 {@code io.kubernetes.client.util.generic.GenericKubernetesApi}，
 * 对应 REST 路径 {@code /apis/argoproj.io/v1alpha1/namespaces/{ns}/rollouts[/{name}]}。
 * <p>
 * 发布平台是多集群、凭证在库：每个方法都以 {@code clusterCode} 为首参，由
 * {@link com.seayang.deploy.service.k8s.KubernetesClient} 按集群编码取缓存的 ApiClient，
 * 不持有固定连接。集群凭证未配置时抛 {@code BusinessException}；API 调用失败抛
 * {@link com.seayang.deploy.common.exception.KubernetesClientException}（stage / httpStatus，不含 token）。
 */
public interface RolloutAgent {

    /**
     * 分页列出 Rollout
     *
     * @param clusterCode    集群编码
     * @param namespace      命名空间，为空时列出所有命名空间
     * @param labelSelector  标签选择器，可为空
     * @param limit          单页条数，为空时由 API Server 决定
     * @param continueToken  分页 continuation token，首页传 null
     * @return Rollout 列表页
     */
    RolloutListPage list(String clusterCode, String namespace, String labelSelector, Integer limit, String continueToken);

    /**
     * 列出全部 Rollout（自动翻页）
     *
     * @param clusterCode    集群编码
     * @param namespace      命名空间，为空时列出所有命名空间
     * @param labelSelector  标签选择器，可为空
     * @return 全部 Rollout
     */
    List<Rollout> listAll(String clusterCode, String namespace, String labelSelector);

    /**
     * 读取单个 Rollout
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @return Rollout；不存在时返回 null
     */
    Rollout get(String clusterCode, String namespace, String name);

    /**
     * 创建 Rollout
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间；为空时回退到 rollout.metadata.namespace
     * @param rollout     Rollout 对象（apiVersion/kind 由底层补齐）
     * @return 创建后的 Rollout
     */
    Rollout create(String clusterCode, String namespace, Rollout rollout);

    /**
     * 整体替换 Rollout（PUT）
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @param rollout     完整 Rollout 对象
     * @return 更新后的 Rollout
     */
    Rollout replace(String clusterCode, String namespace, String name, Rollout rollout);

    /**
     * 读-改-写 Rollout，遇到 resourceVersion 冲突（HTTP 409）自动重新读取后重试
     * <p>
     * 适用于发布过程中修改 spec：Rollouts controller 会高频更新 status，
     * {@link #replace} 的 get → update 窗口内很容易撞上 409。
     *
     * @param clusterCode  集群编码
     * @param namespace    命名空间
     * @param name         Rollout 名称
     * @param mutator      对最新对象的修改函数；返回 null 表示无需修改、直接返回当前对象
     * @param maxRetries   最大尝试次数（含首次），&gt;= 1
     * @return 更新后的 Rollout
     */
    Rollout replaceWithRetry(String clusterCode, String namespace, String name, UnaryOperator<Rollout> mutator, int maxRetries);

    /**
     * 合并补丁（merge patch）Rollout
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @param patchJson   merge patch JSON，例如 {@code {"spec":{"paused":true}}}
     * @return 更新后的 Rollout
     */
    Rollout patch(String clusterCode, String namespace, String name, String patchJson);

    /**
     * 合并补丁（merge patch）Rollout 的 status 子资源
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @param patchJson   merge patch JSON，例如 {@code {"status":{"abort":true}}}
     * @return 更新后的 Rollout
     */
    Rollout patchStatus(String clusterCode, String namespace, String name, String patchJson);

    /**
     * 删除 Rollout
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @return 是否删除成功（不存在也视为成功）
     */
    boolean delete(String clusterCode, String namespace, String name);

    /**
     * 监听指定命名空间的 Rollout 变更事件，默认 30 秒后自动断开
     * （见 {@link com.seayang.deploy.common.constants.ArgoRolloutsConstants#WATCH_TIMEOUT_SECONDS}）
     *
     * @param clusterCode   集群编码
     * @param namespace     命名空间，为空时监听所有命名空间
     * @param eventHandler  事件回调，参数为 (事件类型 ADDED/MODIFIED/DELETED, Rollout 对象)
     */
    void watch(String clusterCode, String namespace, BiConsumer<String, Rollout> eventHandler);

    /**
     * 监听指定命名空间的 Rollout 变更事件，指定超时后自动断开
     *
     * @param clusterCode     集群编码
     * @param namespace       命名空间，为空时监听所有命名空间
     * @param timeoutSeconds  超时秒数，&gt; 0
     * @param eventHandler    事件回调，参数为 (事件类型 ADDED/MODIFIED/DELETED, Rollout 对象)
     */
    void watch(String clusterCode, String namespace, int timeoutSeconds, BiConsumer<String, Rollout> eventHandler);

    /**
     * 暂停 Rollout（等价 kubectl argo rollouts pause）
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @return 更新后的 Rollout
     */
    Rollout pause(String clusterCode, String namespace, String name);

    /**
     * 恢复被 pause 的 Rollout（等价 kubectl argo rollouts resume）
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @return 更新后的 Rollout
     */
    Rollout resume(String clusterCode, String namespace, String name);

    /**
     * 晋级到下一步；full=true 时跳过剩余所有步骤直接全量（等价 kubectl argo rollouts promote [--full]）
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @param full        是否全量晋级
     * @return 更新后的 Rollout
     */
    Rollout promote(String clusterCode, String namespace, String name, boolean full);

    /**
     * 中止当前发布并回退到 stable 版本（等价 kubectl argo rollouts abort）
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @return 更新后的 Rollout
     */
    Rollout abort(String clusterCode, String namespace, String name);

    /**
     * 在 abort 之后重试当前发布（等价 kubectl argo rollouts retry rollout）
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @return 更新后的 Rollout
     */
    Rollout retry(String clusterCode, String namespace, String name);

    /**
     * 修改副本数（通过 rollouts/scale 子资源）
     *
     * @param clusterCode 集群编码
     * @param namespace   命名空间
     * @param name        Rollout 名称
     * @param replicas    目标副本数，&gt;= 0
     * @return 更新后的 Rollout
     */
    Rollout setScale(String clusterCode, String namespace, String name, int replicas);

    /**
     * Rollout 列表分页结果
     */
    class RolloutListPage {

        private String resourceVersion;

        private String continueToken;

        private List<Rollout> items;

        public String getResourceVersion() {
            return resourceVersion;
        }

        public String getContinueToken() {
            return continueToken;
        }

        public List<Rollout> getItems() {
            return items;
        }

        public void setResourceVersion(String resourceVersion) {
            this.resourceVersion = resourceVersion;
        }

        public void setContinueToken(String continueToken) {
            this.continueToken = continueToken;
        }

        public void setItems(List<Rollout> items) {
            this.items = items;
        }
    }
}
