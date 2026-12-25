package com.seayang.deploy.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.dao.entity.AppKubernetesCluster;
import com.seayang.deploy.dao.entity.AppKubernetesClusterDetail;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 应用-K8s 集群关联 Mapper
 */
public interface AppKubernetesClusterMapper extends BaseMapper<AppKubernetesCluster> {

    /**
     * 关联 + 集群信息查询结果（JOIN cluster 派生 cluster_type / cluster_env）
     */
    List<AppKubernetesClusterDetail> selectDetailList(@Param("appName") String appName,
                                                      @Param("clusterCode") String clusterCode,
                                                      @Param("env") String env);

    /**
     * 关联 + 集群信息分页查询（JOIN cluster，用于列表展示 env / type）
     */
    IPage<AppKubernetesClusterDetail> selectDetailPage(IPage<AppKubernetesClusterDetail> page,
                                                       @Param("appName") String appName,
                                                       @Param("clusterCode") String clusterCode,
                                                       @Param("env") String env);

    /**
     * 关联 + 集群信息详情
     */
    AppKubernetesClusterDetail selectDetailById(@Param("id") Long id);
}

