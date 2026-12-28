package com.seayang.deploy.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seayang.deploy.dao.entity.KubernetesClusterCredential;
import com.seayang.deploy.dao.entity.KubernetesClusterCredentialDetail;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * K8s 集群访问凭证 Mapper
 */
public interface KubernetesClusterCredentialMapper extends BaseMapper<KubernetesClusterCredential> {

    /**
     * 凭证列表：以 K8s 集群为主表 LEFT JOIN 凭证表（未配置凭证的集群也返回），按 cluster.code 升序
     */
    List<KubernetesClusterCredentialDetail> selectDetailList();

    /**
     * 单个集群的凭证详情（LEFT JOIN，集群不存在 / 非 K8s 时返回 null）
     */
    KubernetesClusterCredentialDetail selectDetailByClusterCode(@Param("clusterCode") String clusterCode);
}
