package com.seayang.deploy.service.bootstrap;

import com.alibaba.druid.spring.boot3.autoconfigure.DruidDataSourceAutoConfigure;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Deploy Platform Backend 启动类
 * <p>
 * 排除 Druid 的自动配置：druid-spring-boot-3-starter 面向 Boot 3，其自动配置类引用的
 * {@code org.springframework.boot.autoconfigure.jdbc.DataSourceProperties} 在 Boot 4 中已迁移包路径，
 * 直接加载会抛 ClassNotFoundException；数据源改由 dao 模块的 MybatisPlusConfig 手动装配。
 * <p>
 * {@link EnableScheduling}：开启 Spring 调度能力，供定时任务模块的 {@code CronJobScheduler#scan()}
 * 每秒扫描 cron_job 表中到期的任务（任务本身由线程池异步执行，不占用调度线程）。
 */
@ComponentScan(basePackages = "com.seayang.deploy")
@MapperScan("com.seayang.deploy.dao.mapper")
@SpringBootApplication(exclude = DruidDataSourceAutoConfigure.class)
@EnableScheduling
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
