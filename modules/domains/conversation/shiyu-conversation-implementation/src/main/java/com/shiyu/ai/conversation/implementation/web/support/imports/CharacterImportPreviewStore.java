package com.shiyu.ai.conversation.implementation.web.support.imports;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.common.foundation.utils.HashUtils;
import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterCardV2;
import com.shiyu.ai.kernel.context.TenantId;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * 角色卡导入的两阶段确认存储：预览时暂存解析出的卡并签发一次性令牌，确认导入时
 * 凭令牌取回，确保落库的卡与用户预览时看到的一致。
 *
 * <p>条目绑定租户、用户、文件内容 SHA-256 摘要与文件名，10 分钟过期，缓存至多
 * 1000 条；令牌一经消费即失效，校验失败同样作废。
 */
@Component
public final class CharacterImportPreviewStore {
    private static final Duration TTL = Duration.ofMinutes(10);
    final com.github.benmanes.caffeine.cache.Cache<String, Entry> entries;

    /** 创建有界、自动过期的角色卡预览缓存。 */
    public CharacterImportPreviewStore() {
        this(com.github.benmanes.caffeine.cache.Ticker.systemTicker());
    }

    CharacterImportPreviewStore(com.github.benmanes.caffeine.cache.Ticker ticker) {
        entries =
                CacheFactory.newCache(
                        "conversation.character-import-preview",
                        builder ->
                                builder.maximumSize(1000)
                                        .expireAfterWrite(TTL)
                                        .ticker(ticker)
                                        .scheduler(
                                                com.github.benmanes.caffeine.cache.Scheduler
                                                        .systemScheduler()));
    }

    /**
     * 暂存预览解析出的角色卡并签发一次性令牌，绑定租户、用户、文件摘要与文件名。
     *
     * @param tenantId 预览所属租户
     * @param userId 发起预览的用户
     * @param payload 上传文件原始字节，用于计算内容摘要
     * @param filename 上传文件名
     * @param card 已解析的角色卡
     * @return 含令牌、过期时间、文件名与角色卡的预览结果
     */
    public Preview issue(
            TenantId tenantId, long userId, byte[] payload, String filename, CharacterCardV2 card) {
        java.util.Objects.requireNonNull(tenantId, "tenantId");
        String token = Ids.hyphenated();
        Instant expires = Instant.now().plus(TTL);
        entries.put(token, new Entry(tenantId, userId, digest(payload), filename, card, expires));
        return new Preview(token, expires, filename, card);
    }

    /**
     * 消费预览令牌并取回暂存的角色卡：令牌先移除再校验，故无论成败都只能用一次；
     * 过期、租户/用户不符、文件摘要或文件名与预览时不一致均拒绝。
     *
     * @param tenantId 确认导入的租户，须与预览一致
     * @param userId 确认导入的用户，须与预览一致
     * @param token 预览时签发的一次性令牌，不可为空
     * @param payload 再次提交的文件原始字节，摘要须与预览一致
     * @param filename 再次提交的文件名，须与预览一致
     * @return 预览时暂存的角色卡
     * @throws IllegalArgumentException 令牌为空，或预览无效/过期/与提交内容不符时抛出
     */
    public CharacterCardV2 consume(
            TenantId tenantId, long userId, String token, byte[] payload, String filename) {
        java.util.Objects.requireNonNull(tenantId, "tenantId");
        if (token == null || token.isBlank())
            throw new IllegalArgumentException("previewToken is required");
        Entry entry = entries.asMap().remove(token);
        if (entry == null
                || entry.expires().isBefore(Instant.now())
                || !entry.tenantId().equals(tenantId)
                || entry.userId() != userId
                || !entry.digest().equals(digest(payload))
                || !java.util.Objects.equals(entry.filename(), filename)) {
            throw new IllegalArgumentException("character import preview is invalid or expired");
        }
        return entry.card();
    }

    private String digest(byte[] payload) {
        return HashUtils.sha256Hex(payload == null ? new byte[0] : payload);
    }

    /** 暂存的预览条目：归属、文件摘要与文件名、角色卡及过期时间。 */
    private record Entry(
            TenantId tenantId,
            long userId,
            String digest,
            String filename,
            CharacterCardV2 card,
            Instant expires) {}

    /** 签发给调用方的预览结果：一次性令牌、过期时间、文件名与解析出的角色卡。 */
    public record Preview(String token, Instant expiresAt, String filename, CharacterCardV2 card) {}
}
