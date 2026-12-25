package com.seayang.deploy.service.bootstrap;

import com.alibaba.druid.spring.boot3.autoconfigure.DruidDataSourceAutoConfigure;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

/**
 * Deploy Platform Backend 启动类
 * <p>
 * 排除 Druid 的自动配置：druid-spring-boot-3-starter 面向 Boot 3，其自动配置类引用的
 * {@code org.springframework.boot.autoconfigure.jdbc.DataSourceProperties} 在 Boot 4 中已迁移包路径，
 * 直接加载会抛 ClassNotFoundException；数据源改由 dao 模块的 MybatisPlusConfig 手动装配。
 */
@ComponentScan(basePackages = "com.seayang.deploy")
@MapperScan("com.seayang.deploy.dao.mapper")
@SpringBootApplication(exclude = DruidDataSourceAutoConfigure.class)
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
