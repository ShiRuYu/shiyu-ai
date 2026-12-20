package com.shiyu.ai.conversation.implementation.web.support.imports;

import com.shiyu.ai.conversation.implementation.domain.chat.codec.ConversationExchangeCodec;
import com.shiyu.ai.kernel.context.TenantId;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会话导入的两阶段确认存储：预览时暂存解析出的消息并签发一次性令牌，确认导入时
 * 凭令牌取回，确保落库消息与用户预览时看到的一致。
 *
 * <p>条目绑定租户、所有者、归一化格式与内容 SHA-256 摘要，10 分钟过期，签发时
 * 顺带清理过期条目；令牌一经消费即失效，校验失败同样作废。
 */
@Component
public class ConversationImportPreviewStore {
    private static final Duration TTL = Duration.ofMinutes(10);
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    /**
     * 暂存预览解析出的消息并签发一次性令牌，绑定租户、所有者、格式与内容摘要；
     * 签发前先清理已过期条目。格式归一化：空按 jsonl、md 归一为 markdown。
     *
     * @param tenantId 预览所属租户
     * @param ownerUserId 发起预览的会话所有者
     * @param format 导入格式（jsonl/markdown/md），可为空
     * @param content 导入原文，用于计算内容摘要
     * @param messages 已解析的待导入消息
     * @return 含令牌、过期时间与解析消息的预览结果
     */
    public Preview issue(
            TenantId tenantId,
            long ownerUserId,
            String format,
            String content,
            List<ConversationExchangeCodec.ImportedMessage> messages) {
        java.util.Objects.requireNonNull(tenantId, "tenantId");
        cleanup();
        String token = UUID.randomUUID().toString();
        Instant expiresAt = Instant.now().plus(TTL);
        pending.put(
                token,
                new Pending(
                        tenantId,
                        ownerUserId,
                        normalize(format),
                        digest(content),
                        expiresAt,
                        messages));
        return new Preview(token, expiresAt, messages);
    }

    /**
     * 消费预览令牌并取回暂存消息：令牌先移除再校验，故无论成败都只能用一次；
     * 过期、租户/所有者不符、格式或内容摘要与预览时不一致均拒绝。
     *
     * @param tenantId 确认导入的租户，须与预览一致
     * @param ownerUserId 确认导入的会话所有者，须与预览一致
     * @param token 预览时签发的一次性令牌，不可为空
     * @param format 再次提交的导入格式，归一化后须与预览一致
     * @param content 再次提交的导入原文，摘要须与预览一致
     * @return 预览时暂存的待导入消息
     * @throws IllegalArgumentException 令牌为空，或预览缺失/过期/与提交内容不符时抛出
     */
    public List<ConversationExchangeCodec.ImportedMessage> consume(
            TenantId tenantId, long ownerUserId, String token, String format, String content) {
        java.util.Objects.requireNonNull(tenantId, "tenantId");
        if (token == null || token.isBlank())
            throw new IllegalArgumentException("previewToken is required");
        Pending value = pending.remove(token);
        if (value == null
                || value.expiresAt().isBefore(Instant.now())
                || !value.tenantId().equals(tenantId)
                || value.ownerUserId() != ownerUserId
                || !value.format().equals(normalize(format))
                || !value.digest().equals(digest(content))) {
            throw new IllegalArgumentException(
                    "import preview is missing, expired, or does not match the payload");
        }
        return value.messages();
    }

    private void cleanup() {
        Instant now = Instant.now();
        pending.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
    }

    private static String normalize(String format) {
        String value = format == null ? "jsonl" : format.trim().toLowerCase(java.util.Locale.ROOT);
        return "md".equals(value) ? "markdown" : value;
    }

    private static String digest(String content) {
        try {
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(
                                    (content == null ? "" : content)
                                            .getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    /** 暂存的预览条目：归属、归一化格式、内容摘要、过期时间与待导入消息。 */
    private record Pending(
            TenantId tenantId,
            long ownerUserId,
            String format,
            String digest,
            Instant expiresAt,
            List<ConversationExchangeCodec.ImportedMessage> messages) {}

    /** 签发给调用方的预览结果：一次性令牌、过期时间与解析出的待导入消息。 */
    public record Preview(
            String token,
            Instant expiresAt,
            List<ConversationExchangeCodec.ImportedMessage> messages) {}
}
