package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.seayang.deploy.dao.entity.App;
import com.seayang.deploy.dao.mapper.AppMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 应用基本信息 Repository（瘦封装，MP wrapper 查询自动追加逻辑删除条件）
 */
@Repository
public class AppRepository {

    @Autowired
    private AppMapper appMapper;

    /**
     * 根据主键查询（仅未删除）
     */
    public App selectById(Long id) {
        return appMapper.selectById(id);
    }

    /**
     * 根据应用名查询（仅未删除记录）
     */
    public App selectByAppName(String appName) {
        return appMapper.selectOne(new LambdaQueryWrapper<App>()
                .eq(App::getAppName, appName)
                .last("LIMIT 1"));
    }

    /**
     * 按应用名模糊匹配，分页查询（wrapper 由调用方构造）
     */
    public IPage<App> pageQuery(long pageNum, long pageSize, LambdaQueryWrapper<App> wrapper) {
        return appMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    /**
     * 按条件查询全部未删除应用（wrapper 由调用方构造），用于下拉选项
     */
    public List<App> listByWrapper(LambdaQueryWrapper<App> wrapper) {
        return appMapper.selectList(wrapper);
    }

    /**
     * 新增
     */
    public int insert(App entity) {
        return appMapper.insert(entity);
    }
}
