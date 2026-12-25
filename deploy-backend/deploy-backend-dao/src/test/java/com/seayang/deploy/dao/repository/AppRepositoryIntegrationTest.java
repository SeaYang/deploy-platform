package com.seayang.deploy.dao.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.dao.BaseDaoIntegrationTest;
import com.seayang.deploy.dao.entity.App;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AppRepository 集成测试（真实 MySQL，验证 CRUD 与逻辑删除）
 */
class AppRepositoryIntegrationTest extends BaseDaoIntegrationTest {

    @Autowired
    private AppRepository appRepository;

    private String appName;

    @BeforeEach
    void init() {
        cleanupTestData();
        appName = unique("order-service");
    }

    @AfterEach
    void tearDown() {
        cleanupTestData();
    }

    @Test
    void insertAndSelectById() {
        App app = new App();
        app.setAppName(appName);
        app.setProgrammingLanguage("Java");
        int rows = appRepository.insert(app);

        assertEquals(1, rows);
        assertNotNull(app.getId());

        App loaded = appRepository.selectById(app.getId());
        assertNotNull(loaded);
        assertEquals(appName, loaded.getAppName());
        assertEquals("Java", loaded.getProgrammingLanguage());
        assertEquals(0, loaded.getDeleted());
        assertNotNull(loaded.getCreateTime());
        assertNotNull(loaded.getUpdateTime());
    }

    @Test
    void insertShouldStoreNullLanguage() {
        App app = new App();
        app.setAppName(appName);
        app.setProgrammingLanguage(null);
        appRepository.insert(app);

        App loaded = appRepository.selectById(app.getId());
        assertNotNull(loaded);
        assertNull(loaded.getProgrammingLanguage());
    }

    @Test
    void selectByAppNameShouldReturnOnlyNotDeleted() {
        App app = new App();
        app.setAppName(appName);
        appRepository.insert(app);

        assertNotNull(appRepository.selectByAppName(appName));

        // 逻辑删除后查不到
        jdbcTemplate.update("UPDATE app SET deleted = 1 WHERE id = ?", app.getId());
        assertNull(appRepository.selectByAppName(appName));
        assertNull(appRepository.selectById(app.getId()));
    }

    @Test
    void selectByAppNameShouldReturnNullWhenNotExist() {
        assertNull(appRepository.selectByAppName(unique("ghost")));
    }

    @Test
    void pageQueryShouldFilterAndPaginate() {
        String base = unique("page-app");
        for (int i = 1; i <= 15; i++) {
            App app = new App();
            app.setAppName(base + "-" + String.format("%02d", i));
            appRepository.insert(app);
        }
        // 噪音数据：不匹配过滤条件
        App noise = new App();
        noise.setAppName(unique("noise"));
        appRepository.insert(noise);

        LambdaQueryWrapper<App> wrapper = new LambdaQueryWrapper<App>()
                .likeRight(App::getAppName, base)
                .orderByAsc(App::getAppName);
        IPage<App> page1 = appRepository.pageQuery(1, 10, wrapper);
        IPage<App> page2 = appRepository.pageQuery(2, 10, wrapper);

        assertEquals(15, page1.getTotal());
        assertEquals(10, page1.getRecords().size());
        assertEquals(5, page2.getRecords().size());
        assertEquals(2, page1.getPages());
        // 排序：第一页第一条应是最小序号
        assertTrue(page1.getRecords().get(0).getAppName().endsWith("-01"));
        // 第二页第一条应为 -11
        assertTrue(page2.getRecords().get(0).getAppName().endsWith("-11"));
    }

    @Test
    void pageQueryShouldExcludeLogicallyDeleted() {
        String base = unique("del-app");
        App keep = new App();
        keep.setAppName(base + "-keep");
        appRepository.insert(keep);
        App removed = new App();
        removed.setAppName(base + "-removed");
        appRepository.insert(removed);
        jdbcTemplate.update("UPDATE app SET deleted = 1 WHERE id = ?", removed.getId());

        IPage<App> page = appRepository.pageQuery(1, 10,
                new LambdaQueryWrapper<App>().likeRight(App::getAppName, base));

        assertEquals(1, page.getTotal());
        assertEquals(keep.getId(), page.getRecords().get(0).getId());
    }

    @Test
    void listByWrapperShouldRespectOrder() {
        String base = unique("list-app");
        App b = new App();
        b.setAppName(base + "-b");
        appRepository.insert(b);
        App a = new App();
        a.setAppName(base + "-a");
        appRepository.insert(a);

        List<App> list = appRepository.listByWrapper(new LambdaQueryWrapper<App>()
                .likeRight(App::getAppName, base)
                .orderByAsc(App::getAppName));

        assertEquals(2, list.size());
        assertTrue(list.get(0).getAppName().endsWith("-a"));
        assertTrue(list.get(1).getAppName().endsWith("-b"));
    }
}
