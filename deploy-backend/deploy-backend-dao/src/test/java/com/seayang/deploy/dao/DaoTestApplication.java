package com.seayang.deploy.dao;

import com.alibaba.druid.spring.boot3.autoconfigure.DruidDataSourceAutoConfigure;
import com.seayang.deploy.dao.config.MybatisPlusConfig;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

/**
 * DAO 集成测试专用启动配置：启用 MyBatis-Plus / JDBC 自动配置，
 * 装配 {@link MybatisPlusConfig}（分页插件 + Druid 数据源），扫描 Mapper 与 Repository。
 * <p>
 * 与正式启动类一致，排除 Druid 自带的自动配置（与 Boot 4 不兼容），数据源由 MybatisPlusConfig 手动装配。
 * 仅在 test classpath 下生效，不影响 service 模块的正式启动类。
 */
@SpringBootConfiguration
@EnableAutoConfiguration(exclude = DruidDataSourceAutoConfigure.class)
@Import(MybatisPlusConfig.class)
@MapperScan("com.seayang.deploy.dao.mapper")
@ComponentScan("com.seayang.deploy.dao.repository")
public class DaoTestApplication {
}
