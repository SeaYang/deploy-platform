package com.seayang.deploy.dao.config;

import com.alibaba.druid.pool.DruidDataSource;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * MyBatis-Plus 与数据源配置
 * <p>
 * 逻辑删除（deleted 字段）由 application.yml 的 mybatis-plus.global-config.db-config 统一接管，
 * BaseMapper 的查询/更新会自动追加 deleted = 0，删除自动转为 UPDATE SET deleted = 1。
 * <p>
 * Druid 数据源手动装配：druid-spring-boot-3-starter 的自动配置类引用了 Boot 3 的
 * {@code org.springframework.boot.autoconfigure.jdbc.DataSourceProperties}（Boot 4 已迁移到
 * {@code org.springframework.boot.jdbc.autoconfigure}），与 Spring Boot 4 不兼容，
 * 因此在启动类排除其自动配置，并在此按同样的 spring.datasource.druid.* 属性手动构建连接池。
 */
@Configuration
@EnableTransactionManagement
public class MybatisPlusConfig {

    /**
     * 分页插件配置
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * Druid 连接池。
     * <p>
     * 直接以 {@code spring.datasource.druid} 为前缀绑定：url / username / password 使用 DruidDataSource
     * 自身的 setter，与 initial-size / max-active / validation-query 等池参数一并绑定，
     * 因此 yml 中连接信息需要写在 spring.datasource.druid 下（见 application.yml）。
     */
    @Bean
    @Primary
    @ConfigurationProperties("spring.datasource.druid")
    public DruidDataSource dataSource() {
        return new DruidDataSource();
    }
}

