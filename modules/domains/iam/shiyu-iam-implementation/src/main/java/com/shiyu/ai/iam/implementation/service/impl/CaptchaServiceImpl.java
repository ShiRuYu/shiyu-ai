package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.iam.implementation.service.CaptchaService;
import com.shiyu.ai.iam.implementation.vo.CaptchaVO;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

/**
 * 图形验证码：生成 6 位排除易混字符的 SVG 验证码，有效期 5 分钟，
 * 每个 key 最多尝试 3 次、验证成功立即销毁防重放。验证码与尝试计数落业务库
 * {@code auth_captcha} 表（启动时幂等建表），多实例部署共享同一存储，
 * 在任一实例生成均可在其他实例校验；过期数据由定时任务清理。
 */
@Slf4j
@Service
public class CaptchaServiceImpl implements CaptchaService, ApplicationRunner {

    /** 业务库 JDBC 入口，验证码表与业务数据同库以便多实例共享。 */
    private final JdbcTemplate jdbc;

    /**
     * 注入业务数据源，验证码读写都走该库的 {@code auth_captcha} 表。
     *
     * @param dataSource 业务数据库
     */
    public CaptchaServiceImpl(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /**
     * 基线初始化后幂等创建验证码表（基础设施自建表，不进 baseline 清单）。
     *
     * @param args 启动参数，未使用
     */
    @Override
    public void run(ApplicationArguments args) {
        ensureTable();
    }

    /** 幂等建表：key 主键、明文码、过期时刻与尝试计数，H2/PostgreSQL 通用 DDL。 */
    private void ensureTable() {
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS auth_captcha ("
                        + "captcha_key VARCHAR(64) PRIMARY KEY, "
                        + "code VARCHAR(16) NOT NULL, "
                        + "expire_time BIGINT NOT NULL, "
                        + "attempts INT NOT NULL DEFAULT 0)");
    }

    /** 每个验证码 key 允许的最大验证尝试次数 */
    private static final int MAX_ATTEMPTS = 3;

    /** 验证码过期时间（5 分钟） */
    private static final long CAPTCHA_EXPIRE_TIME = 5 * 60 * 1000;

    /** 验证码字符集（排除容易混淆的字符：0, O, 1, I, l） */
    private static final String CAPTCHA_CHARS =
            "23456789abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ";

    /** 验证码长度 */
    private static final int CAPTCHA_LENGTH = 6;

    /** 定时清理过期验证码 */
    private final ScheduledExecutorService cleanupScheduler =
            Executors.newSingleThreadScheduledExecutor(
                    r -> {
                        Thread thread = new Thread(r, "captcha-cleanup");
                        thread.setDaemon(true);
                        return thread;
                    });

    /** 图片宽度 */
    private static final int WIDTH = 150;

    /** 图片高度 */
    private static final int HEIGHT = 40;

    /** 随机数生成器 */
    private final Random random = new Random();

    /**
     * 单个验证码的明文码与过期时刻（epoch 毫秒），不可变。
     */
    private static class CaptchaData {
        /** 验证码明文，校验时与用户输入比对。 */
        private final String code;
        /** 过期时刻（epoch 毫秒），超过后校验拒绝并被清理线程回收。 */
        private final long expireTime;
        /** 已尝试校验次数，达到上限即销毁。 */
        private final int attempts;

        /**
         * 创建验证码记录。
         *
         * @param code 验证码明文
         * @param expireTime 过期时刻，epoch 毫秒
         * @param attempts 已尝试校验次数
         */
        public CaptchaData(String code, long expireTime, int attempts) {
            this.code = code;
            this.expireTime = expireTime;
            this.attempts = attempts;
        }

        /**
         * 返回验证码明文。
         *
         * @return 验证码明文
         */
        public String getCode() {
            return code;
        }

        /**
         * 返回过期时刻。
         *
         * @return 过期时刻，epoch 毫秒
         */
        public long getExpireTime() {
            return expireTime;
        }

        /**
         * 返回已尝试校验次数。
         *
         * @return 已尝试次数
         */
        public int getAttempts() {
            return attempts;
        }

    }

    /**
     * 启动守护清理线程：每 5 分钟删除过期验证码行，防止表无限增长。
     */
    @PostConstruct
    public void init() {
        // 每 5 分钟清理过期验证码和尝试计数，防止内存泄漏
        cleanupScheduler.scheduleAtFixedRate(
                () -> {
                    try {
                        ensureTable();
                        jdbc.update(
                                "DELETE FROM auth_captcha WHERE expire_time < ?",
                                System.currentTimeMillis());
                    } catch (Exception e) {
                        log.warn("清理过期验证码失败", e);
                    }
                },
                5,
                5,
                TimeUnit.MINUTES);
    }

    /**
     * 关停清理线程（最多等待 5 秒）；库中验证码行保留到过期清理，多实例共享不受单机停机影响。
     */
    @PreDestroy
    public void destroy() {
        cleanupScheduler.shutdownNow();
        try {
            if (!cleanupScheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("验证码清理线程池未能正常关闭");
            }
        } catch (InterruptedException exception) {
            cleanupScheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 生成新验证码：随机 6 位字符、UUID 唯一 key、带干扰线/点/曲线的 SVG 图片，落库并设 5 分钟过期。
     *
     * @return 验证码 key、SVG 图片与有效秒数
     */
    @Override
    public CaptchaVO generateCaptcha() {
        // 生成随机验证码
        String code = generateRandomCode();

        // 生成唯一 key
        String key = generateCaptchaKey();

        // 生成 SVG 图片
        String svgImage = generateSvgCaptcha(code);

        // 存储验证码信息（落库，多实例共享）
        long expireTime = System.currentTimeMillis() + CAPTCHA_EXPIRE_TIME;
        ensureTable();
        jdbc.update(
                "INSERT INTO auth_captcha (captcha_key, code, expire_time, attempts)"
                        + " VALUES (?, ?, ?, 0)",
                key,
                code,
                expireTime);

        log.info("生成验证码：key={}, expireTime={}", key, expireTime);

        // 返回 CaptchaVO 对象
        return new CaptchaVO(key, svgImage, CAPTCHA_EXPIRE_TIME / 1000); // 转换为秒
    }

    /**
     * 校验验证码：尝试次数在校验前递增，达到 3 次上限即销毁并拒绝；
     * 验证码不存在或已过期返回 false（过期时销毁），比较忽略大小写，成功立即销毁防重放，失败保留至尝试上限。
     *
     * @param key 生成验证码时返回的 key
     * @param code 用户输入的验证码
     * @return 校验通过为 true；入参为空、超尝试上限、不存在、过期或不匹配为 false
     */
    @Override
    public boolean validateCaptcha(String key, String code) {
        if (key == null || code == null) {
            return false;
        }
        ensureTable();
        // 原子认领一次尝试：上限与过期条件都写进同一条 UPDATE 的 WHERE，
        // 并发校验由数据库行锁串行化，attempts 不可能越过上限。
        // 先查后改（check-then-act）会让 N 个并发请求都读到 attempts<上限 再各自递增。
        long now = System.currentTimeMillis();
        int claimed =
                jdbc.update(
                        "UPDATE auth_captcha SET attempts = attempts + 1"
                                + " WHERE captcha_key = ? AND attempts < ? AND expire_time >= ?",
                        key,
                        MAX_ATTEMPTS,
                        now);
        if (claimed == 0) {
            // 不存在、已过期或尝试已耗尽：只条件删除过期/耗尽行，
            // 不无条件删，以免误删并发下刚被认领的行。
            int removed =
                    jdbc.update(
                            "DELETE FROM auth_captcha WHERE captcha_key = ?"
                                    + " AND (attempts >= ? OR expire_time < ?)",
                            key,
                            MAX_ATTEMPTS,
                            now);
            log.warn(
                    "验证码不可校验（不存在/过期/尝试超限）：key={}, removed={}", key, removed);
            return false;
        }
        CaptchaData captchaData = find(key);
        if (captchaData == null) {
            // 认领后行被并发的成功校验消费删除：一次性语义下本次失败。
            log.warn("验证码已被并发消费：key={}", key);
            return false;
        }
        // 验证验证码（忽略大小写）
        if (!captchaData.getCode().equalsIgnoreCase(code)) {
            log.warn("验证码错误：key={}", key);
            return false;
        }
        // 成功消费必须是 CAS 删除：并发正确校验只有一个能删到行并返回 true，
        // 其余删到 0 行返回 false，杜绝同一验证码重放/双双成功。
        int consumed =
                jdbc.update("DELETE FROM auth_captcha WHERE captcha_key = ?", key);
        if (consumed == 1) {
            log.info("验证码验证成功：key={}", key);
            return true;
        }
        log.warn("验证码已被并发消费：key={}", key);
        return false;
    }

    /** 按 key 查验证码行，不存在返回 null。 */
    private CaptchaData find(String key) {
        List<CaptchaData> rows =
                jdbc.query(
                        "SELECT code, expire_time, attempts FROM auth_captcha"
                                + " WHERE captcha_key = ?",
                        (rs, rowNum) ->
                                new CaptchaData(
                                        rs.getString(1), rs.getLong(2), rs.getInt(3)),
                        key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 删除指定 key 的验证码行使其不可再校验（尝试计数随行一并删除）。
     *
     * @param key 待销毁的验证码 key
     */
    @Override
    public void destroyCaptcha(String key) {
        ensureTable();
        jdbc.update("DELETE FROM auth_captcha WHERE captcha_key = ?", key);
        log.debug("销毁验证码：key={}", key);
    }

    /** 生成随机验证码 */
    private String generateRandomCode() {
        StringBuilder sb = new StringBuilder(CAPTCHA_LENGTH);
        for (int i = 0; i < CAPTCHA_LENGTH; i++) {
            sb.append(CAPTCHA_CHARS.charAt(random.nextInt(CAPTCHA_CHARS.length())));
        }
        return sb.toString();
    }

    /** 生成唯一 key（使用 UUID，不可预测） */
    private String generateCaptchaKey() {
        return "captcha_" + UUID.randomUUID();
    }

    /** 生成 SVG 验证码 */
    private String generateSvgCaptcha(String code) {
        StringBuilder svg = new StringBuilder();
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"")
                .append(WIDTH)
                .append("\" height=\"")
                .append(HEIGHT)
                .append("\" viewBox=\"0,0,")
                .append(WIDTH)
                .append(",")
                .append(HEIGHT)
                .append("\">");

        // 背景
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#f0f0f0\"/>");

        // 绘制干扰线
        drawNoiseLines(svg);

        // 绘制干扰点
        drawNoisePoints(svg);

        // 绘制验证码文字
        drawCaptchaText(svg, code);

        // 绘制贝塞尔曲线干扰
        drawBezierCurves(svg);

        svg.append("</svg>");
        return svg.toString();
    }

    /** 绘制干扰线 */
    private void drawNoiseLines(StringBuilder svg) {
        int lineCount = 5;
        for (int i = 0; i < lineCount; i++) {
            int x1 = random.nextInt(WIDTH);
            int y1 = random.nextInt(HEIGHT);
            int x2 = random.nextInt(WIDTH);
            int y2 = random.nextInt(HEIGHT);
            String color = getRandomColor();
            svg.append("<line x1=\"")
                    .append(x1)
                    .append("\" y1=\"")
                    .append(y1)
                    .append("\" x2=\"")
                    .append(x2)
                    .append("\" y2=\"")
                    .append(y2)
                    .append("\" stroke=\"")
                    .append(color)
                    .append("\" stroke-width=\"")
                    .append(random.nextInt(2) + 1)
                    .append("\" opacity=\"0.5\"/>");
        }
    }

    /** 绘制干扰点 */
    private void drawNoisePoints(StringBuilder svg) {
        int pointCount = 50;
        for (int i = 0; i < pointCount; i++) {
            int x = random.nextInt(WIDTH);
            int y = random.nextInt(HEIGHT);
            String color = getRandomColor();
            svg.append("<circle cx=\"")
                    .append(x)
                    .append("\" cy=\"")
                    .append(y)
                    .append("\" r=\"")
                    .append(random.nextInt(2) + 1)
                    .append("\" fill=\"")
                    .append(color)
                    .append("\" opacity=\"0.5\"/>");
        }
    }

    /** 绘制验证码文字 */
    private void drawCaptchaText(StringBuilder svg, String code) {
        int fontSize = 28;
        int charWidth = WIDTH / (code.length() + 1);

        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            int x = charWidth * (i + 1);
            int y = HEIGHT / 2 + fontSize / 2 - 5;

            // 随机旋转角度（-15 到 15 度）
            double rotation = (random.nextInt(30) - 15) * Math.PI / 180.0;

            // 随机颜色
            String color = getRandomDarkColor();

            // 添加文字变换效果
            svg.append("<text text-anchor=\"middle\" x=\"")
                    .append(x)
                    .append("\" y=\"")
                    .append(y)
                    .append("\" font-family=\"Arial, sans-serif\" font-size=\"")
                    .append(fontSize)
                    .append("\" font-weight=\"bold\" fill=\"")
                    .append(color)
                    .append("\"")
                    .append(" transform=\"rotate(")
                    .append(rotation * 180 / Math.PI)
                    .append(",")
                    .append(x)
                    .append(",")
                    .append(y)
                    .append(")\"");
            svg.append(">").append(c).append("</text>");
        }
    }

    /** 绘制贝塞尔曲线干扰 */
    private void drawBezierCurves(StringBuilder svg) {
        int curveCount = 3;
        for (int i = 0; i < curveCount; i++) {
            int x1 = random.nextInt(WIDTH / 2);
            int y1 = random.nextInt(HEIGHT);
            int ctrlX = random.nextInt(WIDTH);
            int ctrlY = random.nextInt(HEIGHT);
            int x2 = random.nextInt(WIDTH / 2, WIDTH);
            int y2 = random.nextInt(HEIGHT);

            String color = getRandomLightColor();

            // 使用二次贝塞尔曲线
            svg.append("<path d=\"M")
                    .append(x1)
                    .append(",")
                    .append(y1)
                    .append(" Q")
                    .append(ctrlX)
                    .append(",")
                    .append(ctrlY)
                    .append(" ")
                    .append(x2)
                    .append(",")
                    .append(y2)
                    .append("\"")
                    .append(" stroke=\"")
                    .append(color)
                    .append("\"")
                    .append(" fill=\"none\" stroke-width=\"")
                    .append(random.nextInt(2) + 1)
                    .append("\" opacity=\"0.3\"/>");
        }
    }

    /** 获取随机颜色（浅色） */
    private String getRandomColor() {
        int r = random.nextInt(256);
        int g = random.nextInt(256);
        int b = random.nextInt(256);
        return String.format("#%02x%02x%02x", r, g, b);
    }

    /** 获取随机深色颜色（用于文字） */
    private String getRandomDarkColor() {
        int r = random.nextInt(128);
        int g = random.nextInt(128);
        int b = random.nextInt(128);
        return String.format("#%02x%02x%02x", r, g, b);
    }

    /** 获取随机浅色颜色（用于干扰线） */
    private String getRandomLightColor() {
        int r = 128 + random.nextInt(128);
        int g = 128 + random.nextInt(128);
        int b = 128 + random.nextInt(128);
        return String.format("#%02x%02x%02x", r, g, b);
    }
}
