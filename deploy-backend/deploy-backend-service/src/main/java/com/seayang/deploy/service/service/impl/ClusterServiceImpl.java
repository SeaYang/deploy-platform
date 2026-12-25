package com.seayang.deploy.service.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.common.constants.ClusterConstants;
import com.seayang.deploy.common.constants.CommonConstants;
import com.seayang.deploy.common.enums.ClusterTypeEnum;
import com.seayang.deploy.common.enums.EnvEnum;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.util.ValidationUtil;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.repository.ClusterRepository;
import com.seayang.deploy.facade.request.ClusterCreateRequest;
import com.seayang.deploy.facade.request.ClusterQueryRequest;
import com.seayang.deploy.facade.response.ClusterResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.service.ClusterService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 集群基础信息服务实现
 * <p>
 * 集群只新增、查询（决策 D7）：不提供修改与删除，code 为不可变业务键（决策 R1）。
 * code 不做格式校验（决策 D4），只校验非空与长度；type / env 以枚举 code 校验。
 */
@Slf4j
@Service
public class ClusterServiceImpl implements ClusterService {

    @Autowired
    private ClusterRepository clusterRepository;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ClusterResponse create(ClusterCreateRequest request) {
        String code = ValidationUtil.checkBusinessKey(request.getCode(),
                ClusterConstants.MSG_CLUSTER_CODE_REQUIRED, ClusterConstants.MSG_CLUSTER_CODE_TOO_LONG);
        if (!ClusterTypeEnum.isValidCode(request.getType())) {
            throw new BusinessException(String.format(ClusterConstants.MSG_CLUSTER_TYPE_INVALID, request.getType()));
        }
        if (!EnvEnum.isValidCode(request.getEnv())) {
            throw new BusinessException(String.format(ClusterConstants.MSG_CLUSTER_ENV_INVALID, request.getEnv()));
        }

        // 唯一性校验：code 在未删除记录中唯一（决策 R2）
        if (clusterRepository.selectByCode(code) != null) {
            throw new BusinessException(String.format(ClusterConstants.MSG_CLUSTER_CODE_DUPLICATED, code));
        }

        Cluster entity = new Cluster();
        entity.setCode(code);
        entity.setType(request.getType());
        entity.setEnv(request.getEnv());
        clusterRepository.insert(entity);
        log.info("新增集群成功, code={}, type={}, env={}, id={}", code, request.getType(), request.getEnv(), entity.getId());
        return toResponse(clusterRepository.selectById(entity.getId()));
    }

    @Override
    public ClusterResponse getById(Long id) {
        if (id == null) {
            throw new BusinessException(ClusterConstants.MSG_CLUSTER_ID_REQUIRED);
        }
        Cluster entity = clusterRepository.selectById(id);
        if (entity == null) {
            throw new BusinessException(ClusterConstants.MSG_CLUSTER_NOT_EXIST);
        }
        return toResponse(entity);
    }

    @Override
    public ClusterResponse getByCode(String code) {
        Cluster entity = clusterRepository.selectByCode(code);
        if (entity == null) {
            throw new BusinessException(ClusterConstants.MSG_CLUSTER_NOT_EXIST);
        }
        return toResponse(entity);
    }

    @Override
    public PageResponse<ClusterResponse> page(ClusterQueryRequest query) {
        long pageNum = query.getPageNum() == null ? CommonConstants.DEFAULT_PAGE_NUM : query.getPageNum();
        long pageSize = query.getPageSize() == null ? CommonConstants.DEFAULT_PAGE_SIZE : query.getPageSize();

        // 先 trim 再判断，避免 wrapper 参数在条件为 false 时仍被求值导致 NPE；
        // 非法的 type / env 过滤值直接按字面匹配（查不到结果），不报错，保持查询接口宽松
        String code = trimToNull(query.getCode());
        String type = trimToNull(query.getType());
        String env = trimToNull(query.getEnv());

        LambdaQueryWrapper<Cluster> wrapper = new LambdaQueryWrapper<Cluster>()
                .like(code != null, Cluster::getCode, code)
                .eq(type != null, Cluster::getType, type)
                .eq(env != null, Cluster::getEnv, env)
                .orderByAsc(Cluster::getCode);
        IPage<Cluster> pageResult = clusterRepository.pageQuery(pageNum, pageSize, wrapper);

        List<ClusterResponse> records = pageResult.getRecords().stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        return PageResponse.of(records, pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), pageResult.getPages());
    }

    @Override
    public List<ClusterResponse> listOptions(String type) {
        String typeFilter = trimToNull(type);
        LambdaQueryWrapper<Cluster> wrapper = new LambdaQueryWrapper<Cluster>()
                .eq(typeFilter != null, Cluster::getType, typeFilter)
                .orderByAsc(Cluster::getCode);
        return clusterRepository.listByWrapper(wrapper).stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private ClusterResponse toResponse(Cluster entity) {
        if (entity == null) {
            return null;
        }
        ClusterResponse response = new ClusterResponse();
        BeanUtils.copyProperties(entity, response);
        return response;
    }
}
