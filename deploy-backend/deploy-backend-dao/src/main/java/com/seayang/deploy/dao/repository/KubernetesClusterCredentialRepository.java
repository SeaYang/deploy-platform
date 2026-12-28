package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.seayang.deploy.dao.entity.KubernetesClusterCredential;
import com.seayang.deploy.dao.entity.KubernetesClusterCredentialDetail;
import com.seayang.deploy.dao.mapper.KubernetesClusterCredentialMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * K8s 集群访问凭证 Repository（瘦封装，MP wrapper 查询自动追加逻辑删除条件）
 * <p>
 * 引用完整性（cluster_code 存在、未删除且 type = kubernetes）由 Service 层保证，不使用物理外键。
 * 一个集群最多一条凭证：uk_cluster_code 唯一索引兜底，重复插入由 MyBatis 抛 DuplicateKeyException。
 */
@Repository
public class KubernetesClusterCredentialRepository {

    @Autowired
    private KubernetesClusterCredentialMapper kubernetesClusterCredentialMapper;

    /**
     * 根据主键查询（仅未删除）
     */
    public KubernetesClusterCredential selectById(Long id) {
        return kubernetesClusterCredentialMapper.selectById(id);
    }

    /**
     * 根据集群编码查询凭证（含 token 明文，仅供 Service 内部 / 执行器使用，仅未删除记录）
     */
    public KubernetesClusterCredential selectByClusterCode(String clusterCode) {
        return kubernetesClusterCredentialMapper.selectOne(new LambdaQueryWrapper<KubernetesClusterCredential>()
                .eq(KubernetesClusterCredential::getClusterCode, clusterCode)
                .last("LIMIT 1"));
    }

    /**
     * 凭证列表：以 K8s 集群为主表 LEFT JOIN 凭证表，未配置的集群也返回；token 已脱敏
     */
    public List<KubernetesClusterCredentialDetail> listDetail() {
        return kubernetesClusterCredentialMapper.selectDetailList();
    }

    /**
     * 单个集群的凭证详情（LEFT JOIN，token 已脱敏）；集群不存在 / 非 K8s 时返回 null
     */
    public KubernetesClusterCredentialDetail selectDetailByClusterCode(String clusterCode) {
        return kubernetesClusterCredentialMapper.selectDetailByClusterCode(clusterCode);
    }

    /**
     * 新增；cluster_code 重复时抛 DuplicateKeyException（uk_cluster_code）
     */
    public int insert(KubernetesClusterCredential entity) {
        return kubernetesClusterCredentialMapper.insert(entity);
    }

    /**
     * 根据主键更新（null 字段不参与更新）
     */
    public int updateById(KubernetesClusterCredential entity) {
        return kubernetesClusterCredentialMapper.updateById(entity);
    }
}
