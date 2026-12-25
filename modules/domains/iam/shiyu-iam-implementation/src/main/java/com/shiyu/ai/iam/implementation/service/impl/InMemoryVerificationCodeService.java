package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.common.foundation.utils.HashUtils;
import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.service.VerificationCodeSender;
import com.shiyu.ai.iam.implementation.service.VerificationCodeService;

import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
    private final SecureRandom secureRandom = new SecureRandom();
    private final ObjectProvider<VerificationCodeSender> senderProvider;

    public InMemoryVerificationCodeService(ObjectProvider<VerificationCodeSender> senderProvider) {
        this.senderProvider = senderProvider;
    }

    /**
     * 每 5 分钟清理过期验证码（首次延迟 5 分钟，与原自建调度器一致；
     * @Scheduled 依赖 foundation AsyncConfig 的 @EnableScheduling）。
     */
    @Scheduled(initialDelayString = "PT5M", fixedRateString = "PT5M")
    public void cleanupExpiredCodes() {
        try {
            long now = System.currentTimeMillis();
            codeStore.entrySet().removeIf(e -> e.getValue().isExpired(now));
        } catch (Exception e) {
            log.error("过期验证码清理失败", e);
        }
    }

    /** 容器销毁时清空全部验证码，停机后已签发码一律失效。 */
    @PreDestroy
    public void destroy() {
        codeStore.clear();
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
        // 尝试计数随码一起存放在同一条目里：重发即整体替换，计数随之清零，
        // 不再有码与计数两个 map 之间的一致性窗口。
        CodeData issued =
                new CodeData(sha256Hex(key, code), System.currentTimeMillis() + CODE_EXPIRE_MILLIS);
        codeStore.put(key, issued);
        try {
            sender.send(channel, normalizedRecipient, code);
        } catch (RuntimeException e) {
            // 投递失败：已签发的码作废，避免调用方拿着一个对方永远收不到的码去校验。
            // 条件删除只删自己签发的那一条：并发重发已替换条目时，
            // 先失败者不能把后发者的码一并删掉。
            codeStore.remove(key, issued);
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
        String submittedHash = sha256Hex(key, code);
        long now = System.currentTimeMillis();
        boolean[] valid = {false};
        // 整个校验在 ConcurrentHashMap.compute 的单 key 原子段内完成：
        // 读计数、递增、比对、消费/作废不可被并发校验插入，
        // 因此尝试上限不可绕过，正确码也只有一个并发校验能消费成功。
        codeStore.compute(
                key,
                (ignored, data) -> {
                    if (data == null || data.isExpired(now)) {
                        return null;
                    }
                    if (data.attempts >= MAX_ATTEMPTS) {
                        log.warn("验证码尝试超限: channel={}", channel);
                        return null;
                    }
                    data.attempts++;
                    boolean matches =
                            HashUtils.constantTimeEquals(data.codeHash, submittedHash);
                    if (matches) {
                        // 一次有效：校验成功立即消费，同一个码不能用两次。
                        valid[0] = true;
                        return null;
                    }
                    // 试错达到上限即作废，后续即使提交正确码也不再通过。
                    return data.attempts >= MAX_ATTEMPTS ? null : data;
                });
        return valid[0];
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
        return HashUtils.sha256Hex(
                key.getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 一条已签发验证码：摘要、过期时刻与已尝试次数。attempts 只在
     * {@link #verifyCode} 的 compute 原子段内读写，无需额外同步；
     * 本类不覆写 equals，条件删除按引用区分先后签发的两条码。
     */
    private static final class CodeData {
        private final String codeHash;
        private final long expireTime;
        private int attempts;

        private CodeData(String codeHash, long expireTime) {
            this.codeHash = codeHash;
            this.expireTime = expireTime;
        }

        boolean isExpired(long now) {
            return now > expireTime;
        }
    }
}
