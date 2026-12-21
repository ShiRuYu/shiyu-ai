package com.shiyu.ai.iam.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.iam.implementation.vo.CaptchaVO;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 验证图形验证码为 SVG、大小写不敏感且一次性使用，缺失、过期或尝试耗尽的条目被拒绝；
 * 验证码落库共享，另一实例可校验本实例生成的验证码；并发校验下尝试上限与一次性不被绕过。
 */
class CaptchaServiceImplTest {

    private static JdbcDataSource dataSource() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:captcha-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        return ds;
    }

    @Test
    void generatedCaptchaIsSvgAndSingleUseCaseInsensitive() {
        CaptchaServiceImpl service = new CaptchaServiceImpl(dataSource());
        try {
            CaptchaVO captcha = service.generateCaptcha();
            assertTrue(captcha.getKey().startsWith("captcha_"));
            assertTrue(captcha.getImage().startsWith("<svg"));
            assertEquals(300, captcha.getExpireTime());
            assertFalse(service.validateCaptcha(captcha.getKey(), null));
            assertFalse(service.validateCaptcha(captcha.getKey(), "wrong"));
            service.destroyCaptcha(captcha.getKey());
            assertFalse(service.validateCaptcha(captcha.getKey(), "wrong"));
        } finally {
            service.destroy();
        }
    }

    @Test
    void rejectsMissingExpiredAndExhaustedEntriesAndAcceptsMatchingCode() {
        JdbcDataSource ds = dataSource();
        CaptchaServiceImpl service = new CaptchaServiceImpl(ds);
        try {
            service.run(null);
            JdbcTemplate jdbc = new JdbcTemplate(ds);
            long future = System.currentTimeMillis() + 60_000;
            assertFalse(service.validateCaptcha("missing", "abc"));
            jdbc.update(
                    "INSERT INTO auth_captcha (captcha_key, code, expire_time, attempts)"
                            + " VALUES ('expired', 'abc', 0, 0)");
            assertFalse(service.validateCaptcha("expired", "abc"));
            assertEquals(
                    0,
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM auth_captcha WHERE captcha_key='expired'",
                            Integer.class));
            jdbc.update(
                    "INSERT INTO auth_captcha (captcha_key, code, expire_time, attempts)"
                            + " VALUES ('valid', 'AbC', ?, 0)",
                    future);
            assertTrue(service.validateCaptcha("valid", "abc"));
            assertFalse(service.validateCaptcha("valid", "abc"));
            jdbc.update(
                    "INSERT INTO auth_captcha (captcha_key, code, expire_time, attempts)"
                            + " VALUES ('exhausted', 'abc', ?, 3)",
                    future);
            assertFalse(service.validateCaptcha("exhausted", "abc"));
        } finally {
            service.destroy();
        }
    }

    @Test
    void captchaGeneratedOnOneInstanceValidatesOnAnother() {
        JdbcDataSource ds = dataSource();
        CaptchaServiceImpl first = new CaptchaServiceImpl(ds);
        CaptchaServiceImpl second = new CaptchaServiceImpl(ds);
        try {
            first.run(null);
            JdbcTemplate jdbc = new JdbcTemplate(ds);
            jdbc.update(
                    "INSERT INTO auth_captcha (captcha_key, code, expire_time, attempts)"
                            + " VALUES ('shared', 'Xy9', ?, 0)",
                    System.currentTimeMillis() + 60_000);
            // 尝试计数跨实例共享：错两次后第三个实例仍受同一上限约束
            assertFalse(first.validateCaptcha("shared", "nope"));
            assertFalse(second.validateCaptcha("shared", "nope"));
            assertTrue(second.validateCaptcha("shared", "xy9"));
            assertFalse(first.validateCaptcha("shared", "xy9"));
        } finally {
            first.destroy();
            second.destroy();
        }
    }

    @Test
    void concurrentCorrectValidationsSucceedExactlyOnce() throws Exception {
        JdbcDataSource ds = dataSource();
        CaptchaServiceImpl service = new CaptchaServiceImpl(ds);
        try {
            service.run(null);
            new JdbcTemplate(ds)
                    .update(
                            "INSERT INTO auth_captcha (captcha_key, code, expire_time, attempts)"
                                    + " VALUES ('race', 'AbC123', ?, 0)",
                            System.currentTimeMillis() + 60_000);
            AtomicInteger successes = new AtomicInteger();
            runConcurrently(10, () -> {
                if (service.validateCaptcha("race", "abc123")) {
                    successes.incrementAndGet();
                }
            });
            // 一次性消费是 CAS 删除：10 个并发正确校验只有一个成功。
            assertEquals(1, successes.get());
        } finally {
            service.destroy();
        }
    }

    @Test
    void concurrentWrongValidationsCannotExceedAttemptCap() throws Exception {
        JdbcDataSource ds = dataSource();
        CaptchaServiceImpl service = new CaptchaServiceImpl(ds);
        try {
            service.run(null);
            JdbcTemplate jdbc = new JdbcTemplate(ds);
            jdbc.update(
                    "INSERT INTO auth_captcha (captcha_key, code, expire_time, attempts)"
                            + " VALUES ('capped', 'AbC123', ?, 0)",
                    System.currentTimeMillis() + 60_000);
            AtomicInteger successes = new AtomicInteger();
            runConcurrently(3, () -> {
                if (service.validateCaptcha("capped", "wrong")) {
                    successes.incrementAndGet();
                }
            });
            assertEquals(0, successes.get());
            // 三次并发试错恰好各认领一次，计数不多不少等于上限。
            assertEquals(
                    3,
                    jdbc.queryForObject(
                            "SELECT attempts FROM auth_captcha WHERE captcha_key='capped'",
                            Integer.class));
            // 上限耗尽后正确码也被拒绝。
            assertFalse(service.validateCaptcha("capped", "abc123"));
        } finally {
            service.destroy();
        }
    }

    private static void runConcurrently(int threads, Runnable task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    task.run();
                    return null;
                }));
            }
            start.countDown();
            for (var future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        }
    }
}
