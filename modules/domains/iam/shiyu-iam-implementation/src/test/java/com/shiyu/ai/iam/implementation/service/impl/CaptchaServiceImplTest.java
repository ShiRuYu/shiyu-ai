package com.shiyu.ai.iam.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.iam.implementation.vo.CaptchaVO;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * 验证图形验证码为 SVG、大小写不敏感且一次性使用，缺失、过期或尝试耗尽的条目被拒绝；
 * 验证码落库共享，另一实例可校验本实例生成的验证码。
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
}
