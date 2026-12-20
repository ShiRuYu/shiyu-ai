package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.service.VerificationCodeSender;
import com.shiyu.ai.iam.implementation.service.VerificationCodeService;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 邮箱 / 短信验证码的内存实现。
 *
 * <p>验证码只存 SHA-256 摘要，不存明文；一次有效，10 分钟过期，同一收件人最多
 * 试 5 次。没有配置 {@link VerificationCodeSender} 时发送直接拒绝
 * （fail-closed），找回密码与验证码登录在接通邮件 / 短信投递器之前不可用。
 */
@Slf4j
@Service
public class InMemoryVerificationCodeService implements VerificationCodeService {

    /** 验证码有效期（10 分钟）。 */
    private static final long CODE_EXPIRE_MILLIS = 10 * 60 * 1000L;

    /** 同一收件人允许的最大验证尝试次数。 */
    private static final int MAX_ATTEMPTS = 5;

    /** 验证码长度（6 位数字）。 */
    private static final int CODE_LENGTH = 6;

    private final Map<String, CodeData> codeStore = new ConcurrentHashMap<>();
    private final Map<String, Integer> attemptCount = new ConcurrentHashMap<>();
    private final SecureRandom secureRandom = new SecureRandom();
    private final ObjectProvider<VerificationCodeSender> senderProvider;

    private final ScheduledExecutorService cleanupScheduler =
            Executors.newSingleThreadScheduledExecutor(
                    r -> {
                        Thread thread = new Thread(r, "verification-code-cleanup");
                        thread.setDaemon(true);
                        return thread;
                    });

    public InMemoryVerificationCodeService(ObjectProvider<VerificationCodeSender> senderProvider) {
        this.senderProvider = senderProvider;
    }

    @PostConstruct
    public void init() {
        cleanupScheduler.scheduleAtFixedRate(
                () -> {
                    try {
                        long now = System.currentTimeMillis();
                        codeStore.entrySet().removeIf(e -> e.getValue().isExpired(now));
                        attemptCount
                                .keySet()
                                .removeIf(
                                        key -> {
                                            CodeData data = codeStore.get(key);
                                            return data == null || data.isExpired(now);
                                        });
                    } catch (Exception e) {
                        // 周期任务抛错会让后续执行全部取消，必须在这里兜住并留堆栈。
                        log.error("过期验证码清理失败", e);
                    }
                },
                5,
                5,
                TimeUnit.MINUTES);
    }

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
        codeStore.clear();
        attemptCount.clear();
    }

    @Override
    public boolean isChannelConfigured(VerificationCodeChannel channel) {
        return senderProvider.getIfAvailable() != null;
    }

    @Override
    public void sendCode(VerificationCodeChannel channel, String recipient) {
        if (channel == null || recipient == null || recipient.isBlank()) {
            throw new IllegalArgumentException("验证码渠道与收件人不能为空");
        }
        VerificationCodeSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            // 没有接通任何邮件 / 短信投递器：直接拒绝，绝不签发一个无人能收到的码，
            // 更不能让调用方误以为验证码已发出。
            throw new IllegalStateException(
                    "verification channel not configured: no VerificationCodeSender bean, "
                            + "wire an email/SMS sender to enable verification-code flows");
        }
        String normalizedRecipient = normalizeRecipient(channel, recipient);
        String code = generateCode();
        String key = storeKey(channel, normalizedRecipient);
        codeStore.put(key, new CodeData(sha256Hex(key, code), System.currentTimeMillis() + CODE_EXPIRE_MILLIS));
        attemptCount.remove(key);
        try {
            sender.send(channel, normalizedRecipient, code);
        } catch (RuntimeException e) {
            // 投递失败：已签发的码作废，避免调用方拿着一个对方永远收不到的码去校验。
            codeStore.remove(key);
            throw e;
        }
        log.info("验证码已发送: channel={}", channel);
    }

    @Override
    public boolean verifyCode(VerificationCodeChannel channel, String recipient, String code) {
        if (channel == null || recipient == null || code == null) {
            return false;
        }
        String key = storeKey(channel, normalizeRecipient(channel, recipient));
        int attempts = attemptCount.getOrDefault(key, 0);
        if (attempts >= MAX_ATTEMPTS) {
            codeStore.remove(key);
            attemptCount.remove(key);
            log.warn("验证码尝试超限: channel={}", channel);
            return false;
        }
        attemptCount.put(key, attempts + 1);
        CodeData data = codeStore.get(key);
        if (data == null) {
            return false;
        }
        if (data.isExpired(System.currentTimeMillis())) {
            codeStore.remove(key);
            attemptCount.remove(key);
            return false;
        }
        boolean valid = MessageDigest.isEqual(data.codeHash().getBytes(StandardCharsets.UTF_8),
                sha256Hex(key, code).getBytes(StandardCharsets.UTF_8));
        if (valid) {
            // 一次有效：校验成功立即消费，同一个码不能用两次。
            codeStore.remove(key);
            attemptCount.remove(key);
        }
        return valid;
    }

    private String normalizeRecipient(VerificationCodeChannel channel, String recipient) {
        String value = recipient.trim();
        return channel == VerificationCodeChannel.EMAIL ? value.toLowerCase() : value;
    }

    private String storeKey(VerificationCodeChannel channel, String normalizedRecipient) {
        return channel.name() + ":" + normalizedRecipient;
    }

    private String generateCode() {
        int bound = (int) Math.pow(10, CODE_LENGTH);
        int number = secureRandom.nextInt(bound - (int) Math.pow(10, CODE_LENGTH - 1))
                + (int) Math.pow(10, CODE_LENGTH - 1);
        return String.valueOf(number);
    }

    private String sha256Hex(String key, String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest(code.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private record CodeData(String codeHash, long expireTime) {
        boolean isExpired(long now) {
            return now > expireTime;
        }
    }
}
