package com.shiyu.ai.runtimeconsole.auth;

import com.shiyu.ai.common.foundation.utils.HashUtils;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理内存中的浏览器授权凭据（grant）和非持久化控制台会话。
 *
 * <p>这是本地控制台：grant 只出现在打印到本机标准输出的 127.0.0.1 启动
 * 链接片段中，服务端仅保存其摘要。grant 在有效期内可重复兑换，每次换发
 * 一个新会话，方便同一启动链接多次打开；进程重启后全部失效。
 */
public final class ConsoleSessionStore {

    /** 浏览器会话的默认绝对有效期：签发后 8 小时过期，过期后必须重新换发授权。 */
    public static final Duration DEFAULT_SESSION_LIFETIME = Duration.ofHours(8);

    private static final int SECRET_BYTES = 32;

    private final Clock clock;
    private final SecureRandom secureRandom;
    private final Duration sessionLifetime;
    private final Map<String, Instant> grantDigests = new ConcurrentHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public ConsoleSessionStore(Clock clock) {
        this(clock, new SecureRandom(), DEFAULT_SESSION_LIFETIME);
    }

    public ConsoleSessionStore(Clock clock, Duration sessionLifetime) {
        this(clock, new SecureRandom(), sessionLifetime);
    }

    ConsoleSessionStore(Clock clock, SecureRandom secureRandom) {
        this(clock, secureRandom, DEFAULT_SESSION_LIFETIME);
    }

    ConsoleSessionStore(Clock clock, SecureRandom secureRandom, Duration sessionLifetime) {
        this.clock = clock;
        this.secureRandom = secureRandom;
        this.sessionLifetime = sessionLifetime == null || sessionLifetime.isNegative() || sessionLifetime.isZero()
                ? DEFAULT_SESSION_LIFETIME
                : sessionLifetime;
    }

    /**
     * 创建 URL 片段凭据，服务端只保留其摘要。有效期与浏览器会话一致
     * （默认 8 小时），有效期内可重复兑换。
     */
    public String issueGrant() {
        String grant = randomSecret();
        grantDigests.put(digest(grant), clock.instant().plus(sessionLifetime));
        return grant;
    }

    /** 用有效授权凭据创建内存中的浏览器会话；凭据本身不被消费，可重复使用。 */
    public Session exchange(String grant) {
        if (grant == null || grant.isBlank()) {
            return null;
        }
        String grantDigest = digest(grant);
        Instant expiresAt = grantDigests.get(grantDigest);
        if (expiresAt == null) {
            return null;
        }
        if (!expiresAt.isAfter(clock.instant())) {
            grantDigests.remove(grantDigest, expiresAt);
            return null;
        }

        Session session = new Session(randomSecret(), randomSecret(), clock.instant());
        sessions.put(session.sessionId(), session);
        return session;
    }

    /**
     * 按会话标识查找未过期的浏览器会话。已超过签发后有效期的会话返回 null，
     * 并从内存中清除，调用方必须让浏览器重新换发授权。
     */
    public Session findSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return null;
        }
        Session session = sessions.get(sessionId);
        if (session == null) {
            return null;
        }
        if (!session.issuedAt().plus(sessionLifetime).isAfter(clock.instant())) {
            sessions.remove(sessionId, session);
            return null;
        }
        return session;
    }

    public boolean revoke(String sessionId) {
        return sessionId != null && sessions.remove(sessionId) != null;
    }

    private String randomSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        secureRandom.nextBytes(secret);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    }

    private static String digest(String value) {
        return HashUtils.sha256Base64Url(value);
    }

    /** 保存控制台浏览器会话的标识、CSRF 令牌和签发时间。 */
    public record Session(String sessionId, String csrfToken, Instant issuedAt) {}
}
