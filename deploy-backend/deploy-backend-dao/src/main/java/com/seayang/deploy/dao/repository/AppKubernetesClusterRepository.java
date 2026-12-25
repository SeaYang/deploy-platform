package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.seayang.deploy.dao.entity.AppKubernetesCluster;
import com.seayang.deploy.dao.entity.AppKubernetesClusterDetail;
import com.seayang.deploy.dao.mapper.AppKubernetesClusterMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 应用-K8s 集群关联 Repository（瘦封装，MP wrapper 查询自动追加逻辑删除条件）
 * <p>
 * 引用完整性（app / cluster 存在且未删除）由 Service 层保证，不使用物理外键。
 */
@Repository
public class AppKubernetesClusterRepository {

    @Autowired
    private AppKubernetesClusterMapper appKubernetesClusterMapper;

    /**
     * 根据主键查询（仅未删除）
     */
    public AppKubernetesCluster selectById(Long id) {
        return appKubernetesClusterMapper.selectById(id);
    }

    /**
     * 根据业务键 (app_name, cluster_code) 查询（仅未删除记录）
     */
    public AppKubernetesCluster selectByAppNameAndClusterCode(String appName, String clusterCode) {
        return appKubernetesClusterMapper.selectOne(new LambdaQueryWrapper<AppKubernetesCluster>()
                .eq(AppKubernetesCluster::getAppName, appName)
                .eq(AppKubernetesCluster::getClusterCode, clusterCode)
                .last("LIMIT 1"));
    }

    /**
     * 查询某应用部署在哪些集群（正向查询，仅未删除记录），按 id 升序
     */
    public List<AppKubernetesCluster> listByAppName(String appName) {
        return appKubernetesClusterMapper.selectList(new LambdaQueryWrapper<AppKubernetesCluster>()
                .eq(AppKubernetesCluster::getAppName, appName)
                .orderByAsc(AppKubernetesCluster::getId));
    }

    /**
     * 查询某集群上有哪些应用（反向查询，仅未删除记录），按 id 升序
     */
    public List<AppKubernetesCluster> listByClusterCode(String clusterCode) {
        return appKubernetesClusterMapper.selectList(new LambdaQueryWrapper<AppKubernetesCluster>()
                .eq(AppKubernetesCluster::getClusterCode, clusterCode)
                .orderByAsc(AppKubernetesCluster::getId));
    }

    /**
     * 分页查询（wrapper 由调用方构造）
     */
    public IPage<AppKubernetesCluster> pageQuery(long pageNum, long pageSize,
                                                 LambdaQueryWrapper<AppKubernetesCluster> wrapper) {
        return appKubernetesClusterMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    /**
     * 关联 + 集群信息（env / type）列表查询，JOIN 的 cluster 需未删除（决策 R6）
     *
     * @param appName     应用名（精确，可为 null）
     * @param clusterCode 集群编码（精确，可为 null）
     * @param env         集群环境（精确，可为 null；按关联集群的 env 过滤）
     */
    public List<AppKubernetesClusterDetail> listDetail(String appName, String clusterCode, String env) {
        return appKubernetesClusterMapper.selectDetailList(appName, clusterCode, env);
    }

    /**
     * 关联 + 集群信息分页查询，JOIN 的 cluster 需未删除（决策 R6）
     */
    public IPage<AppKubernetesClusterDetail> pageDetail(long pageNum, long pageSize,
                                                        String appName, String clusterCode, String env) {
        return appKubernetesClusterMapper.selectDetailPage(new Page<>(pageNum, pageSize),
                appName, clusterCode, env);
    }

    /**
     * 关联 + 集群信息详情，JOIN 的 cluster 需未删除（决策 R6）
     */
    public AppKubernetesClusterDetail selectDetailById(Long id) {
        return appKubernetesClusterMapper.selectDetailById(id);
    }

    /**
     * 统计某集群上的未删除关联数（用于集群引用校验）
     */
    public long countByClusterCode(String clusterCode) {
        return appKubernetesClusterMapper.selectCount(new LambdaQueryWrapper<AppKubernetesCluster>()
                .eq(AppKubernetesCluster::getClusterCode, clusterCode));
    }

    /**
     * 统计某应用的未删除关联数
     */
    public long countByAppName(String appName) {
        return appKubernetesClusterMapper.selectCount(new LambdaQueryWrapper<AppKubernetesCluster>()
                .eq(AppKubernetesCluster::getAppName, appName));
    }

    /**
     * 新增
     */
    public int insert(AppKubernetesCluster entity) {
        return appKubernetesClusterMapper.insert(entity);
    }

    /**
     * 根据主键更新（null 字段不参与更新）
     */
    public int updateById(AppKubernetesCluster entity) {
        return appKubernetesClusterMapper.updateById(entity);
    }

    /**
     * 根据主键逻辑删除（MP 自动转为 UPDATE SET deleted=1 WHERE id=? AND deleted=0）
     */
    public int deleteById(Long id) {
        return appKubernetesClusterMapper.deleteById(id);
    }
}
