package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.mapper.ClusterMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 集群基本信息 Repository（瘦封装，MP wrapper 查询自动追加逻辑删除条件）
 */
@Repository
public class ClusterRepository {

    @Autowired
    private ClusterMapper clusterMapper;

    /**
     * 根据主键查询（仅未删除）
     */
    public Cluster selectById(Long id) {
        return clusterMapper.selectById(id);
    }

    /**
     * 根据集群编码查询（仅未删除记录）
     */
    public Cluster selectByCode(String code) {
        return clusterMapper.selectOne(new LambdaQueryWrapper<Cluster>()
                .eq(Cluster::getCode, code)
                .last("LIMIT 1"));
    }

    /**
     * 按编码模糊匹配、类型/环境精确匹配，分页查询（wrapper 由调用方构造）
     */
    public IPage<Cluster> pageQuery(long pageNum, long pageSize, LambdaQueryWrapper<Cluster> wrapper) {
        return clusterMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    /**
     * 按条件查询全部未删除集群（wrapper 由调用方构造），用于下拉选项
     */
    public List<Cluster> listByWrapper(LambdaQueryWrapper<Cluster> wrapper) {
        return clusterMapper.selectList(wrapper);
    }

    /**
     * 新增
     */
    public int insert(Cluster entity) {
        return clusterMapper.insert(entity);
    }
}
