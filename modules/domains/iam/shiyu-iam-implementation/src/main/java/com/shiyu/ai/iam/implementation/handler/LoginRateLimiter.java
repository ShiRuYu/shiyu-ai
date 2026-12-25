package com.shiyu.ai.iam.implementation.handler;

import com.shiyu.ai.common.storage.api.RateLimitStore;
import com.shiyu.ai.common.storage.rate.LocalRateLimitStore;
import com.shiyu.ai.common.web.auth.ClientIpResolver;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;
import java.util.Random;

/**
 * 按客户端 IP 的登录频率限流：60 秒滑动窗口内同一 IP 最多尝试
 * 5 次，超限后临时封禁约 60 秒（带 ±10 秒随机抖动，避免封禁
 * 到期时刻可预测）。
 *
 * <p>计数底座下沉 common-storage 的 {@link RateLimitStore} 滑动窗：
 * Redis provider 启用时跨实例共享计数与封禁，未启用时进程内本地
 * 计数（过期条目由底座 @Scheduled 周期清理）；本类只保留登录场景
 * 的窗口/上限/封禁参数与抖动，不再自建计数 map 与清理线程。
 */
@Slf4j
@Component
public class LoginRateLimiter {

    /** 滑动窗口内最大尝试次数 */
    private static final long MAX_ATTEMPTS = 5;

    /** 滑动窗口时长 */
    private static final Duration WINDOW = Duration.ofSeconds(60);

    /** 基础封禁时长（秒） */
    private static final long BASE_LOCK_DURATION_SECONDS = 60;

    /** 随机抖动范围（秒）+/- 10秒 */
    private static final long JITTER_RANGE_SECONDS = 10;

    private final Random random = new Random();
    private final ClientIpResolver clientIpResolver;
    private final RateLimitStore rateLimitStore;

    /**
     * 构造登录限流器：客户端 IP 由注入的解析器从请求中提取（处理代理转发头），
     * 计数与封禁状态存入注入的限流底座。
     *
     * @param clientIpResolver 客户端 IP 解析器，必填
     * @param rateLimitStore 限流计数底座（本地或 Redis 实现），必填
     */
    @Autowired
    public LoginRateLimiter(ClientIpResolver clientIpResolver, RateLimitStore rateLimitStore) {
        this.clientIpResolver =
                Objects.requireNonNull(clientIpResolver, "clientIpResolver must not be null");
        this.rateLimitStore =
                Objects.requireNonNull(rateLimitStore, "rateLimitStore must not be null");
        log.info(
                "登录限流器已初始化: 滑动窗口={}ms, 最大尝试={}, 封禁={}s±{}s, 底座={}",
                WINDOW.toMillis(),
                MAX_ATTEMPTS,
                BASE_LOCK_DURATION_SECONDS,
                JITTER_RANGE_SECONDS,
                rateLimitStore.getClass().getSimpleName());
    }

    /**
     * 仅注入 IP 解析器的构造：计数退化为进程内本地底座，供测试与无容器环境使用。
     *
     * @param clientIpResolver 客户端 IP 解析器，必填
     */
    public LoginRateLimiter(ClientIpResolver clientIpResolver) {
        this(clientIpResolver, new LocalRateLimitStore());
    }

    /**
     * 无参构造：IP 解析恒返回 "unknown"，限流退化为按账号维度，
     * 计数用进程内本地底座，供测试与无 Web 环境使用。
     */
    public LoginRateLimiter() {
        this(() -> "unknown");
    }

    /**
     * 判断该 IP 本次登录尝试是否放行，并把本次尝试计入窗口
     * （调用即计数，与登录成败无关）。封禁期内直接拒绝且不计数；
     * 窗口内尝试超过 5 次时触发约 60 秒（±10 秒抖动）封禁并拒绝
     * 本次尝试。抖动在每次调用时预先算入封禁时长，底座只在
     * 触发封禁时才采用该时长。
     *
     * @param ip 客户端 IP
     * @return 允许本次尝试返回 {@code true}；处于封禁期或本次超限
     *         触发封禁时返回 {@code false}
     */
    public boolean isAllowed(String ip) {
        long jitterMillis =
                (long)
                        (random.nextDouble() * 2 * JITTER_RANGE_SECONDS * 1000
                                - JITTER_RANGE_SECONDS * 1000);
        Duration lockDuration =
                Duration.ofMillis(BASE_LOCK_DURATION_SECONDS * 1000 + jitterMillis);
        RateLimitStore.Decision decision =
                rateLimitStore.consumeSlidingWindow(ip, MAX_ATTEMPTS, WINDOW, lockDuration);
        if (!decision.allowed()) {
            log.warn(
                    "登录频率超限或封禁中，IP: {}, 封禁剩余={}ms",
                    ip,
                    decision.lockRemainingMillis());
            return false;
        }
        return true;
    }

    /**
     * 清除该 IP 的尝试记录与封禁状态，之后按全新 IP 计数。
     * 供登录成功后重置限流时调用。
     *
     * @param ip 要重置限流状态的客户端 IP
     */
    public void reset(String ip) {
        rateLimitStore.reset(ip);
    }

    /**
     * 取当前请求的客户端 IP，作为限流计数的键。
     *
     * @return 当前请求解析出的客户端 IP；无请求上下文时由解析器
     *         返回其兜底值
     */
    public String getClientIp() {
        return clientIpResolver.currentClientIp();
    }
}
