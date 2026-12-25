package com.seayang.deploy.service.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.common.constants.AppKubernetesClusterConstants;
import com.seayang.deploy.common.constants.CommonConstants;
import com.seayang.deploy.common.enums.ClusterTypeEnum;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.util.QuantityUtil;
import com.seayang.deploy.common.util.ValidationUtil;
import com.seayang.deploy.dao.entity.AppKubernetesCluster;
import com.seayang.deploy.dao.entity.AppKubernetesClusterDetail;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.repository.AppKubernetesClusterRepository;
import com.seayang.deploy.dao.repository.AppRepository;
import com.seayang.deploy.dao.repository.ClusterRepository;
import com.seayang.deploy.facade.request.AppKubernetesClusterCreateRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterQueryRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterUpdateRequest;
import com.seayang.deploy.facade.response.AppKubernetesClusterResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.service.AppKubernetesClusterService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 应用-K8s 集群关联服务实现
 * <p>
 * 引用完整性由服务层保证（不使用物理外键）：
 * <ul>
 *   <li>app_name 引用的应用必须存在且未删除（决策 R3）</li>
 *   <li>cluster_code 引用的集群必须存在、未删除且 type = kubernetes（决策 R3）</li>
 *   <li>(app_name, cluster_code) 在未删除记录中唯一（决策 R2）</li>
 * </ul>
 * 部署规格修改只影响之后创建的发布单（决策 D8 / R9）；解除为逻辑删除，解绑后可重新绑定（决策 R5）。
 */
@Slf4j
@Service
public class AppKubernetesClusterServiceImpl implements AppKubernetesClusterService {

    @Autowired
    private AppKubernetesClusterRepository appKubernetesClusterRepository;

    @Autowired
    private AppRepository appRepository;

    @Autowired
    private ClusterRepository clusterRepository;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AppKubernetesClusterResponse create(AppKubernetesClusterCreateRequest request) {
        String appName = ValidationUtil.checkBusinessKey(request.getAppName(),
                AppKubernetesClusterConstants.MSG_APP_NAME_REQUIRED, AppKubernetesClusterConstants.MSG_APP_NAME_TOO_LONG);
        String clusterCode = ValidationUtil.checkBusinessKey(request.getClusterCode(),
                AppKubernetesClusterConstants.MSG_CLUSTER_CODE_REQUIRED, AppKubernetesClusterConstants.MSG_CLUSTER_CODE_TOO_LONG);

        // 引用完整性：应用存在且未删除（决策 R3）
        if (appRepository.selectByAppName(appName) == null) {
            throw new BusinessException(String.format(AppKubernetesClusterConstants.MSG_APP_NOT_EXIST, appName));
        }
        // 引用完整性：集群存在、未删除且为 kubernetes 类型（决策 R3）
        Cluster cluster = clusterRepository.selectByCode(clusterCode);
        if (cluster == null) {
            throw new BusinessException(String.format(AppKubernetesClusterConstants.MSG_CLUSTER_NOT_EXIST, clusterCode));
        }
        if (!ClusterTypeEnum.KUBERNETES.getCode().equals(cluster.getType())) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_CLUSTER_NOT_KUBERNETES, clusterCode, cluster.getType()));
        }
        // 唯一性校验：(app_name, cluster_code) 在未删除记录中唯一（决策 R2）
        if (appKubernetesClusterRepository.selectByAppNameAndClusterCode(appName, clusterCode) != null) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_RELATION_DUPLICATED, appName, clusterCode));
        }

        AppKubernetesCluster entity = new AppKubernetesCluster();
        entity.setAppName(appName);
        entity.setClusterCode(clusterCode);
        applySpec(entity, request.getRequestsCpu(), request.getRequestsMemory(),
                request.getLimitsCpu(), request.getLimitsMemory(), request.getReplicas());
        appKubernetesClusterRepository.insert(entity);
        log.info("新增应用集群关联成功, appName={}, clusterCode={}, id={}", appName, clusterCode, entity.getId());
        return toResponse(appKubernetesClusterRepository.selectDetailById(entity.getId()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AppKubernetesClusterResponse update(AppKubernetesClusterUpdateRequest request) {
        if (request.getId() == null) {
            throw new BusinessException(AppKubernetesClusterConstants.MSG_RELATION_ID_REQUIRED);
        }
        AppKubernetesCluster existing = appKubernetesClusterRepository.selectById(request.getId());
        if (existing == null) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_RELATION_NOT_EXIST, request.getId()));
        }

        // 只更新部署规格，业务键 app_name / cluster_code 不可修改（决策 R1）。
        // 部分更新：只 SET 本次请求明确修改的列，不回写查询快照（避免压住 ON UPDATE CURRENT_TIMESTAMP、覆盖并发修改）。
        AppKubernetesCluster update = new AppKubernetesCluster();
        update.setId(existing.getId());
        applySpec(update, request.getRequestsCpu(), request.getRequestsMemory(),
                request.getLimitsCpu(), request.getLimitsMemory(), request.getReplicas());
        appKubernetesClusterRepository.updateById(update);
        log.info("修改部署规格成功, appName={}, clusterCode={}", existing.getAppName(), existing.getClusterCode());
        return toResponse(appKubernetesClusterRepository.selectDetailById(existing.getId()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Long id) {
        if (id == null) {
            throw new BusinessException(AppKubernetesClusterConstants.MSG_RELATION_ID_REQUIRED);
        }
        AppKubernetesCluster existing = appKubernetesClusterRepository.selectById(id);
        if (existing == null) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_RELATION_NOT_EXIST, id));
        }
        // 逻辑删除：解绑后同一 (app_name, cluster_code) 可重新绑定（决策 R5）。
        // 发布单功能上线后，解除前需在此校验该部署目标无进行中的发布单。
        appKubernetesClusterRepository.deleteById(id);
        log.info("解除应用集群关联成功, appName={}, clusterCode={}", existing.getAppName(), existing.getClusterCode());
    }

    @Override
    public AppKubernetesClusterResponse getById(Long id) {
        if (id == null) {
            throw new BusinessException(AppKubernetesClusterConstants.MSG_RELATION_ID_REQUIRED);
        }
        // 走 JOIN 查询：所属集群已逻辑删除时视为不存在（决策 R6）
        AppKubernetesClusterDetail detail = appKubernetesClusterRepository.selectDetailById(id);
        if (detail == null) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_RELATION_NOT_EXIST, id));
        }
        return toResponse(detail);
    }

    @Override
    public PageResponse<AppKubernetesClusterResponse> page(AppKubernetesClusterQueryRequest query) {
        long pageNum = query.getPageNum() == null ? CommonConstants.DEFAULT_PAGE_NUM : query.getPageNum();
        long pageSize = query.getPageSize() == null ? CommonConstants.DEFAULT_PAGE_SIZE : query.getPageSize();

        IPage<AppKubernetesClusterDetail> pageResult = appKubernetesClusterRepository.pageDetail(
                pageNum, pageSize,
                trimToNull(query.getAppName()),
                trimToNull(query.getClusterCode()),
                trimToNull(query.getEnv()));
        List<AppKubernetesClusterResponse> records = pageResult.getRecords().stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        return PageResponse.of(records, pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), pageResult.getPages());
    }

    @Override
    public List<AppKubernetesClusterResponse> listByAppName(String appName) {
        String name = ValidationUtil.requireText(appName, AppKubernetesClusterConstants.MSG_APP_NAME_REQUIRED);
        return appKubernetesClusterRepository.listDetail(name, null, null).stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Override
    public List<AppKubernetesClusterResponse> listByClusterCode(String clusterCode) {
        String code = ValidationUtil.requireText(clusterCode, AppKubernetesClusterConstants.MSG_CLUSTER_CODE_REQUIRED);
        return appKubernetesClusterRepository.listDetail(null, code, null).stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    /**
     * 部署规格校验并赋值：五个字段全部必填（决策 R8），Quantity 只做基本格式校验（决策 R7），replicas ≥ 0
     */
    private void applySpec(AppKubernetesCluster target, String requestsCpu, String requestsMemory,
                           String limitsCpu, String limitsMemory, Integer replicas) {
        String cpu = requireSpecText("requestsCpu", requestsCpu);
        String mem = requireSpecText("requestsMemory", requestsMemory);
        String lcpu = requireSpecText("limitsCpu", limitsCpu);
        String lmem = requireSpecText("limitsMemory", limitsMemory);
        if (replicas == null) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_SPEC_FIELD_REQUIRED, "replicas"));
        }
        if (replicas < 0) {
            throw new BusinessException(AppKubernetesClusterConstants.MSG_REPLICAS_INVALID);
        }
        QuantityUtil.checkQuantity("requestsCpu", cpu);
        QuantityUtil.checkQuantity("requestsMemory", mem);
        QuantityUtil.checkQuantity("limitsCpu", lcpu);
        QuantityUtil.checkQuantity("limitsMemory", lmem);

        target.setRequestsCpu(cpu);
        target.setRequestsMemory(mem);
        target.setLimitsCpu(lcpu);
        target.setLimitsMemory(lmem);
        target.setReplicas(replicas);
    }

    private String requireSpecText(String fieldName, String value) {
        if (!StringUtils.hasText(value)) {
            throw new BusinessException(String.format(
                    AppKubernetesClusterConstants.MSG_SPEC_FIELD_REQUIRED, fieldName));
        }
        return value.trim();
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private AppKubernetesClusterResponse toResponse(AppKubernetesCluster entity) {
        if (entity == null) {
            return null;
        }
        AppKubernetesClusterResponse response = new AppKubernetesClusterResponse();
        BeanUtils.copyProperties(entity, response);
        if (entity instanceof AppKubernetesClusterDetail) {
            AppKubernetesClusterDetail detail = (AppKubernetesClusterDetail) entity;
            response.setClusterType(detail.getClusterType());
            response.setClusterEnv(detail.getClusterEnv());
        }
        return response;
    }
}
