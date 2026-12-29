package com.seayang.deploy.common.lock;

import org.junit.jupiter.api.Assumptions;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * 集成测试共用的本地 Redis 连接支持。
 *
 * <p>连接 {@code redis.it.host:port}（默认 127.0.0.1:6379，可用系统属性覆盖）。Redis 不可达时
 * 测试类用 {@link #assumeRedisAvailable()} 跳过，而不是让 mvn test 直接失败——本地有 Redis 就自动跑。</p>
 */
public final class RedisTestSupport {

    public static final String HOST = System.getProperty("redis.it.host", "127.0.0.1");

    public static final int PORT = Integer.getInteger("redis.it.port", 6379);

    private static volatile Boolean available;

    private RedisTestSupport() {
    }

    /** 探测一次并缓存结果：整个 JVM 内只探测一次 */
    public static boolean available() {
        Boolean cached = available;
        if (cached == null) {
            synchronized (RedisTestSupport.class) {
                cached = available;
                if (cached == null) {
                    cached = probe();
                    available = cached;
                }
            }
        }
        return cached;
    }

    private static boolean probe() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(HOST, PORT), 500);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** 构建直连本地 Redis 的 RedissonClient（不经 Spring 容器） */
    public static RedissonClient newClient() {
        Config config = new Config();
        config.useSingleServer()
                .setAddress("redis://" + HOST + ":" + PORT)
                .setConnectionMinimumIdleSize(1)
                .setConnectionPoolSize(8)
                .setSubscriptionConnectionMinimumIdleSize(1)
                .setSubscriptionConnectionPoolSize(8);
        return Redisson.create(config);
    }

    /** 供 {@code @BeforeAll} 用的跳过判断：Redis 不可达时跳过整个类 */
    public static void assumeRedisAvailable() {
        Assumptions.assumeTrue(available(),
                "本地 Redis 不可达 (" + HOST + ":" + PORT + ")，跳过集成测试；可通过 -Dredis.it.host / -Dredis.it.port 指定");
    }
}
