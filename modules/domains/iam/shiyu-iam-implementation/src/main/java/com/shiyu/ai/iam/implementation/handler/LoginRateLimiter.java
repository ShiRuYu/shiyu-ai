package com.shiyu.ai.iam.implementation.handler;

import com.shiyu.ai.common.web.auth.ClientIpResolver;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 按客户端 IP 的登录频率限流：60 秒滑动窗口内同一 IP 最多尝试
 * 5 次，超限后临时封禁约 60 秒（带 ±10 秒随机抖动，避免封禁
 * 到期时刻可预测）。状态保存在本机内存中，仅对单实例有效；
 * 过期条目由后台线程每 5 分钟清理。
 */
@Slf4j
@Component
public class LoginRateLimiter {

    private final Map<String, RateLimitEntry> attempts = new ConcurrentHashMap<>();

    /** 滑动窗口内最大尝试次数 */
    private final int maxAttempts = 5;

    /** 滑动窗口时间（毫秒） */
    private final long windowMs = 60_000;

    /** 基础封禁时长（秒） */
    private static final long BASE_LOCK_DURATION_SECONDS = 60;

    /** 随机抖动范围（秒）+/- 10秒 */
    private static final long JITTER_RANGE_SECONDS = 10;

    private final Random random = new Random();
    private final ScheduledExecutorService cleanupScheduler =
            Executors.newSingleThreadScheduledExecutor(
                    r -> {
                        Thread t = new Thread(r, "login-rate-limiter-cleanup");
                        t.setDaemon(true);
                        return t;
                    });

    private final ClientIpResolver clientIpResolver;

    /**
     * 构造登录限流器，客户端 IP 由注入的解析器从请求中提取（处理代理转发头）。
     *
     * @param clientIpResolver 客户端 IP 解析器，必填
     */
    @Autowired
    public LoginRateLimiter(ClientIpResolver clientIpResolver) {
        this.clientIpResolver =
                Objects.requireNonNull(clientIpResolver, "clientIpResolver must not be null");
    }

    /**
     * 无参构造：IP 解析恒返回 "unknown"，限流退化为按账号维度，供测试与无 Web 环境使用。
     */
    public LoginRateLimiter() {
        this(() -> "unknown");
    }

    /**
     * 容器初始化后启动过期条目清理：首次延迟 5 分钟，之后每
     * 5 分钟清理一次封禁已过期或窗口内无记录的 IP 条目。
     */
    @PostConstruct
    public void init() {
        cleanupScheduler.scheduleAtFixedRate(
                () -> {
                    try {
                        cleanupExpiredEntries();
                    } catch (Exception e) {
                        // 周期任务抛错会让后续执行全部取消，必须在这里兜住并留堆栈。
                        log.error("登录限流过期条目清理失败", e);
                    }
                },
                5,
                5,
                TimeUnit.MINUTES);
        log.info(
                "登录限流器已初始化: 滑动窗口={}ms, 最大尝试={}, 封禁={}s±{}s",
                windowMs,
                maxAttempts,
                BASE_LOCK_DURATION_SECONDS,
                JITTER_RANGE_SECONDS);
    }

    /**
     * 容器销毁时关闭清理线程池，最多等待 5 秒其正常结束；
     * 等待被中断时恢复当前线程的中断标记。
     */
    @PreDestroy
    public void destroy() {
        cleanupScheduler.shutdownNow();
        try {
            if (!cleanupScheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("LoginRateLimiter 定时清理线程池未能正常关闭");
            }
        } catch (InterruptedException e) {
            cleanupScheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log.info("LoginRateLimiter 定时清理线程池已关闭");
    }

    /**
     * 判断该 IP 本次登录尝试是否放行，并把本次尝试计入窗口
     * （调用即计数，与登录成败无关）。封禁期内直接拒绝且不计数；
     * 窗口内尝试超过 5 次时触发约 60 秒（±10 秒抖动）封禁并拒绝
     * 本次尝试。
     *
     * @param ip 客户端 IP
     * @return 允许本次尝试返回 {@code true}；处于封禁期或本次超限
     *         触发封禁时返回 {@code false}
     */
    public boolean isAllowed(String ip) {
        long now = System.currentTimeMillis();
        RateLimitEntry entry = attempts.computeIfAbsent(ip, k -> new RateLimitEntry());

        synchronized (entry) {
            // 检查是否在封禁中
            if (entry.lockedUntil > now) {
                log.warn("IP 已被临时封禁至 {}, IP: {}", new java.util.Date(entry.lockedUntil), ip);
                return false;
            }

            // 滑动窗口清理：移除窗口外的记录
            while (!entry.attempts.isEmpty() && entry.attempts.peek() < now - windowMs) {
                entry.attempts.poll();
            }

            entry.attempts.add(now);
            if (entry.attempts.size() > maxAttempts) {
                // 添加随机抖动封禁时间
                long jitter =
                        (long)
                                (random.nextDouble() * 2 * JITTER_RANGE_SECONDS * 1000
                                        - JITTER_RANGE_SECONDS * 1000);
                entry.lockedUntil = now + BASE_LOCK_DURATION_SECONDS * 1000 + jitter;
                log.warn(
                        "登录频率超限，IP 已封禁 {}s±{}s: {}, 实际封禁={}ms",
                        BASE_LOCK_DURATION_SECONDS,
                        JITTER_RANGE_SECONDS,
                        ip,
                        BASE_LOCK_DURATION_SECONDS * 1000 + jitter);
                return false;
            }
            return true;
        }
    }

    /**
     * 清除该 IP 的尝试记录与封禁状态，之后按全新 IP 计数。
     * 供登录成功后重置限流时调用。
     *
     * @param ip 要重置限流状态的客户端 IP
     */
    public void reset(String ip) {
        attempts.remove(ip);
    }

    /** 定期清理已过期的限流条目 */
    private void cleanupExpiredEntries() {
        long now = System.currentTimeMillis();
        int before = attempts.size();
        attempts.values()
                .removeIf(
                        entry -> {
                            synchronized (entry) {
                                // 封禁已过期的条目可以移除
                                if (entry.lockedUntil > 0 && entry.lockedUntil < now) {
                                    return true;
                                }
                                // 窗口内无记录的可以移除
                                entry.attempts.removeIf(t -> t < now - windowMs);
                                return entry.attempts.isEmpty() && entry.lockedUntil < now;
                            }
                        });
        int after = attempts.size();
        if (before != after) {
            log.debug("登录限流器清理过期条目: {} → {}", before, after);
        }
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

    /**
     * 单个 IP 的限流状态：窗口内尝试时间戳队列与封禁截止时刻。
     * 读写均在该对象上同步，保证计数与封禁判定原子。
     */
    private static class RateLimitEntry {
        /** 尝试时间戳 EvictingQueue（自动淘汰最旧记录，容量=maxAttempts+1） */
        final java.util.Queue<Long> attempts = new java.util.concurrent.ConcurrentLinkedDeque<>();

        /** 封禁截止时间（毫秒） */
        long lockedUntil;
    }
}
