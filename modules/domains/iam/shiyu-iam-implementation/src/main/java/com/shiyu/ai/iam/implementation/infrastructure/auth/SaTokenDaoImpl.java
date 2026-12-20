package com.shiyu.ai.iam.implementation.infrastructure.auth;

import cn.dev33.satoken.dao.SaTokenDao;
import cn.dev33.satoken.session.SaSession;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.port.repository.SaTokenUserRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * SaToken 的 Dao 实现：不使用 Redis，把登录 token、账号 session 与 token-session
 * 序列化后存入对应用户 extInfo 的 JSON（tokens/sessions/tokenSessions 三个分区，各条目带 expireTime），
 * 经 SaTokenUserRepository 读写并以乐观更新防并发覆盖；对象类数据仅放本地 Caffeine 缓存（30 秒过期），
 * 过期条目在读取与每次写入时顺带清理。key 须带 Authorization:login: 前缀体系，非 token/session 前缀的读写直接忽略。
 */
@Component
public class SaTokenDaoImpl implements SaTokenDao, AtomicTokenConsumer {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(SaTokenDaoImpl.class);

    /**
     * Sa-Token 数据在仓储中的键前缀，隔离其他业务键。
     */
    private static final String KEY_PREFIX = "Authorization:login:";
    /**
     * token 到登录标识映射的键前缀。
     */
    private static final String TOKEN_PREFIX = KEY_PREFIX + "token:";
    /**
     * 账号 session 数据的键前缀。
     */
    private static final String SESSION_PREFIX = KEY_PREFIX + "session:";
    /**
     * token session 数据的键前缀。
     */
    private static final String TOKEN_SESSION_PREFIX = KEY_PREFIX + "token-session:";

    /**
     * Sa-Token 持久化仓储，存 token/session 键值。
     */
    private final SaTokenUserRepository saTokenUserRepository;

    /** 主缓存用于对象存储；持久化 token 与 session 每次从数据库读取。 */
    private final Cache<String, Object> localCache =
            Caffeine.newBuilder().expireAfterWrite(30, TimeUnit.SECONDS).maximumSize(50000).build();


    /** 定时清理过期 token 数据 */
    private final ScheduledExecutorService cleanupScheduler =
            Executors.newSingleThreadScheduledExecutor();

    /**
     * 注入用户仓储：token/session 的持久化读写都经它落到用户 extInfo。
     *
     * @param saTokenUserRepository 按 ID 读用户、乐观更新 extInfo、按 token 反查用户的仓储。
     */
    public SaTokenDaoImpl(SaTokenUserRepository saTokenUserRepository) {
        this.saTokenUserRepository = saTokenUserRepository;
    }

    @Override
    public Long consumeToken(String tokenValue) {
        Long userId = saTokenUserRepository.consumeToken(tokenValue);
        if (userId != null) {
            localCache.invalidate(TOKEN_PREFIX + tokenValue);
            localCache.invalidate(TOKEN_SESSION_PREFIX + tokenValue);
        }
        return userId;
    }

    /**
     * 启动定时任务：每 30 分钟清理一次本地 Caffeine 缓存的过期条目，清理失败不影响登录主流程。
     */
    @PostConstruct
    public void init() {
        // 每 30 分钟清理一次过期 token，防止 extInfo 无限膨胀
        cleanupScheduler.scheduleAtFixedRate(
                () -> {
                    try {
                        localCache.cleanUp();
                    } catch (Exception e) {
                        // 清理失败不影响主流程，但要留堆栈，否则缓存膨胀无从排查。
                        log.warn("Sa-Token 本地缓存清理失败", e);
                    }
                },
                30,
                30,
                TimeUnit.MINUTES);
    }

    // ==================== String 存储 (Token→loginId) ====================

    /**
     * 按 token key 查登录 ID：仅处理 token 前缀的 key，经 token 反查归属用户后读其 extInfo 的 tokens 分区，
     * 条目已过期则删除该条目并返回 null。
     *
     * @param key 形如 Authorization:login:token:<token值> 的 key。
     * @return 该 token 对应的 loginId（用户 ID 字符串）；key 非 token 前缀、token 不存在或已过期时为 null。
     */
    @Override
    public String get(String key) {
        if (!key.startsWith(TOKEN_PREFIX)) return null;

        Long userId = extractUserIdFromTokenKey(key);
        if (userId == null) return null;

        Map<String, Object> ext = getExtInfo(userId);
        String tokenValue = key.substring(TOKEN_PREFIX.length());

        Map<String, Object> tokens = castMap(ext.get("tokens"));
        if (tokens == null) return null;

        Map<String, Object> entry = castMap(tokens.get(tokenValue));
        if (entry == null) return null;

        if (isExpired(entry)) {
            updateExtInfo(userId, latest -> {
                Map<String, Object> latestTokens = castMap(latest.get("tokens"));
                return latestTokens != null && latestTokens.remove(tokenValue) != null;
            });
            localCache.invalidate(key);
            return null;
        }

        return (String) entry.get("loginId");
    }

    /**
     * 写入 token→loginId 映射到归属用户 extInfo 的 tokens 分区；非 token 前缀的 key 直接忽略。
     *
     * @param key 形如 Authorization:login:token:<token值> 的 key。
     * @param value loginId（用户 ID 字符串），同时用于定位归属用户。
     * @param timeout 有效期（秒）；小于等于 0 表示永不过期。
     */
    @Override
    public void set(String key, String value, long timeout) {
        if (!key.startsWith(TOKEN_PREFIX)) return;

        // value 就是 loginId（userId 的字符串形式），直接使用
        Long userId = Long.parseLong(value);

        long expireTime =
                timeout > 0 ? System.currentTimeMillis() + timeout * 1000 : Long.MAX_VALUE;
        String tokenValue = key.substring(TOKEN_PREFIX.length());
        updateExtInfo(userId, ext -> {
            Map<String, Object> tokens = getOrCreateMap(ext, "tokens");
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("loginId", value);
            entry.put("expireTime", expireTime);
            tokens.put(tokenValue, entry);
            return true;
        });
    }

    /**
     * 更新已有 token 条目的 loginId，保留原过期时间；token 条目不存在时不新建。
     *
     * @param key 形如 Authorization:login:token:<token值> 的 key。
     * @param value 新的 loginId（用户 ID 字符串）；token 反查不到用户时以此定位归属用户。
     */
    @Override
    public void update(String key, String value) {
        if (!key.startsWith(TOKEN_PREFIX)) return;

        Long userId = extractUserIdFromTokenKey(key);
        if (userId == null) {
            // 纯随机 token 缓存未命中时，尝试从 value 参数获取
            try {
                userId = Long.parseLong(value);
            } catch (NumberFormatException e) {
                return;
            }
        }

        Long resolvedUserId = userId;
        String tokenValue = key.substring(TOKEN_PREFIX.length());
        updateExtInfo(resolvedUserId, ext -> {
            Map<String, Object> tokens = castMap(ext.get("tokens"));
            Map<String, Object> entry = tokens == null ? null : castMap(tokens.get(tokenValue));
            if (entry == null) return false;
            entry.put("loginId", value);
            return true;
        });
    }

    /**
     * 删除 token 及其 token-session：同时移除归属用户 extInfo 中 tokens 与 tokenSessions 分区的对应条目，
     * 并失效本地缓存；非 token 前缀的 key 直接忽略。
     *
     * @param key 形如 Authorization:login:token:<token值> 的 key。
     */
    @Override
    public void delete(String key) {
        if (!key.startsWith(TOKEN_PREFIX)) return;

        Long userId = extractUserIdFromTokenKey(key);
        if (userId == null) return;

        String tokenValue = key.substring(TOKEN_PREFIX.length());
        updateExtInfo(userId, ext -> {
            Map<String, Object> tokens = castMap(ext.get("tokens"));
            Map<String, Object> tokenSessions = castMap(ext.get("tokenSessions"));
            boolean removed = tokens != null && tokens.remove(tokenValue) != null;
            removed |= tokenSessions != null && tokenSessions.remove(tokenValue) != null;
            return removed;
        });
        localCache.invalidate(TOKEN_SESSION_PREFIX + tokenValue);
    }

    /**
     * 查 token 的剩余有效期。
     *
     * @param key 形如 Authorization:login:token:<token值> 的 key。
     * @return 剩余秒数；永不过期返回 NEVER_EXPIRE，token 不存在或已过期返回 NOT_VALUE_EXPIRE。
     */
    @Override
    public long getTimeout(String key) {
        if (!key.startsWith(TOKEN_PREFIX)) return NOT_VALUE_EXPIRE;

        Long userId = findUserIdByToken(key.substring(TOKEN_PREFIX.length()));
        if (userId == null) return NOT_VALUE_EXPIRE;

        Map<String, Object> ext = getExtInfo(userId);
        String tokenValue = key.substring(TOKEN_PREFIX.length());

        Map<String, Object> tokens = castMap(ext.get("tokens"));
        if (tokens == null) return NOT_VALUE_EXPIRE;

        Map<String, Object> entry = castMap(tokens.get(tokenValue));
        if (entry == null) return NOT_VALUE_EXPIRE;

        return getRemainingTimeout(entry);
    }

    /**
     * 重置 token 条目的过期时间，loginId 不变；token 条目不存在时不新建。
     *
     * @param key 形如 Authorization:login:token:<token值> 的 key。
     * @param timeout 新的有效期（秒）；小于等于 0 表示永不过期。
     */
    @Override
    public void updateTimeout(String key, long timeout) {
        if (!key.startsWith(TOKEN_PREFIX)) return;

        Long userId = extractUserIdFromTokenKey(key);
        if (userId == null) return;

        String tokenValue = key.substring(TOKEN_PREFIX.length());
        long expireTime = timeout > 0
                ? System.currentTimeMillis() + timeout * 1000 : Long.MAX_VALUE;
        updateExtInfo(userId, ext -> {
            Map<String, Object> tokens = castMap(ext.get("tokens"));
            Map<String, Object> entry = tokens == null ? null : castMap(tokens.get(tokenValue));
            if (entry == null) return false;
            entry.put("expireTime", expireTime);
            return true;
        });
        localCache.invalidate(key);
    }

    // ==================== Object 存储（仅内存 Caffeine） ====================

    /**
     * 从本地 Caffeine 缓存读对象类数据（不落库，进程重启即失）。
     *
     * @param key 对象缓存 key。
     * @return 缓存的对象；未命中或已过期（写入 30 秒后）为 null。
     */
    @Override
    public Object getObject(String key) {
        return localCache.getIfPresent(key);
    }

    /**
     * 从本地 Caffeine 缓存读对象并按类型校验。
     *
     * @param key 对象缓存 key。
     * @param classType 期望的对象类型。
     * @return 类型匹配的缓存对象；未命中、已过期或类型不符时为 null。
     */
    @Override
    public <T> T getObject(String key, Class<T> classType) {
        Object val = localCache.getIfPresent(key);
        if (val != null && classType.isInstance(val)) {
            return classType.cast(val);
        }
        return null;
    }

    /**
     * 把对象写入本地 Caffeine 缓存；timeout 不单独生效，统一按缓存的 30 秒写入过期。
     *
     * @param key 对象缓存 key。
     * @param object 待缓存对象。
     * @param timeout SaToken 传入的有效期（秒），本实现忽略。
     */
    @Override
    public void setObject(String key, Object object, long timeout) {
        localCache.put(key, object);
    }

    /**
     * 覆盖本地 Caffeine 缓存中的对象（与 setObject 相同，均为直接 put）。
     *
     * @param key 对象缓存 key。
     * @param object 新的对象值。
     */
    @Override
    public void updateObject(String key, Object object) {
        localCache.put(key, object);
    }

    /**
     * 失效本地 Caffeine 缓存中该 key 的对象。
     *
     * @param key 对象缓存 key。
     */
    @Override
    public void deleteObject(String key) {
        localCache.invalidate(key);
    }

    /**
     * 对象类数据只在本地缓存中、不记录独立过期时间，恒返回 NOT_VALUE_EXPIRE。
     *
     * @param key 对象缓存 key。
     * @return 恒为 NOT_VALUE_EXPIRE。
     */
    @Override
    public long getObjectTimeout(String key) {
        return NOT_VALUE_EXPIRE;
    }

    /**
     * 对象类数据无独立过期时间可调，本方法为空实现。
     *
     * @param key 对象缓存 key。
     * @param timeout SaToken 传入的有效期（秒），本实现忽略。
     */
    @Override
    public void updateObjectTimeout(String key, long timeout) {}

    // ==================== Session 存储 ====================

    /**
     * 读 session：账号 session 按 loginId、token-session 按 token 反查归属用户，
     * 再从其 extInfo 的 sessions/tokenSessions 分区取 JSON 反序列化；条目已过期则删除并返回 null。
     *
     * @param sessionId 形如 Authorization:login:session:<loginId> 或 Authorization:login:token-session:<token值>。
     * @return 反序列化出的 SaSession；归属用户或条目不存在、已过期时为 null。
     */
    @Override
    public SaSession getSession(String sessionId) {
        Long userId = extractUserIdFromSessionKey(sessionId);
        if (userId == null) return null;

        Map<String, Object> ext = getExtInfo(userId);
        String valueKey = extractSessionValueKey(sessionId);
        if (valueKey == null) return null;

        String section = sessionId.startsWith(TOKEN_SESSION_PREFIX) ? "tokenSessions" : "sessions";

        Map<String, Object> sectionMap = castMap(ext.get(section));
        if (sectionMap == null) return null;

        Map<String, Object> entry = castMap(sectionMap.get(valueKey));
        if (entry == null) return null;

        if (isExpired(entry)) {
            updateExtInfo(userId, latest -> {
                Map<String, Object> latestSection = castMap(latest.get(section));
                return latestSection != null && latestSection.remove(valueKey) != null;
            });
            localCache.invalidate(sessionId);
            return null;
        }

        String data = (String) entry.get("data");
        if (data == null) return null;

        SaSession session = deserializeSession(data);
        return session;
    }

    /**
     * 把 session 序列化为 JSON 存入归属用户 extInfo 的 sessions/tokenSessions 分区，并放入本地缓存。
     *
     * @param session 待持久化的 SaSession，其 ID 决定归属用户与分区。
     * @param timeout 有效期（秒）；小于等于 0 表示永不过期。
     */
    @Override
    public void setSession(SaSession session, long timeout) {
        String sessionId = session.getId();
        Long userId = extractUserIdFromSessionKey(sessionId);
        if (userId == null) return;

        long expireTime =
                timeout > 0 ? System.currentTimeMillis() + timeout * 1000 : Long.MAX_VALUE;
        String valueKey = extractSessionValueKey(sessionId);
        if (valueKey == null) return;
        String section = sessionId.startsWith(TOKEN_SESSION_PREFIX) ? "tokenSessions" : "sessions";
        updateExtInfo(userId, ext -> {
            Map<String, Object> sectionMap = getOrCreateMap(ext, section);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("data", serializeSession(session));
            entry.put("expireTime", expireTime);
            sectionMap.put(valueKey, entry);
            return true;
        });
        localCache.put(sessionId, session);
    }

    /**
     * 更新已有 session 条目的 JSON 内容，保留原过期时间；条目不存在时不新建并失效本地缓存。
     *
     * @param session 内容已变更的 SaSession，其 ID 决定归属用户与分区。
     */
    @Override
    public void updateSession(SaSession session) {
        String sessionId = session.getId();
        Long userId = extractUserIdFromSessionKey(sessionId);
        if (userId == null) return;

        String valueKey = extractSessionValueKey(sessionId);
        if (valueKey == null) return;
        String section = sessionId.startsWith(TOKEN_SESSION_PREFIX) ? "tokenSessions" : "sessions";
        long[] expiry = {Long.MIN_VALUE};
        boolean updated = updateExtInfo(userId, ext -> {
            Map<String, Object> sectionMap = castMap(ext.get(section));
            Map<String, Object> entry = sectionMap == null ? null : castMap(sectionMap.get(valueKey));
            if (entry == null) return false;
            entry.put("data", serializeSession(session));
            if (entry.get("expireTime") instanceof Number timeout) expiry[0] = timeout.longValue();
            return true;
        });
        if (updated && expiry[0] != Long.MIN_VALUE) {
            localCache.put(sessionId, session);
        } else {
            localCache.invalidate(sessionId);
        }
    }

    /**
     * 删除 session：移除归属用户 extInfo 对应分区的条目并失效本地缓存。
     *
     * @param sessionId 形如 Authorization:login:session:<loginId> 或 Authorization:login:token-session:<token值>。
     */
    @Override
    public void deleteSession(String sessionId) {
        Long userId = extractUserIdFromSessionKey(sessionId);
        if (userId == null) return;

        String valueKey = extractSessionValueKey(sessionId);
        if (valueKey == null) return;
        String section = sessionId.startsWith(TOKEN_SESSION_PREFIX) ? "tokenSessions" : "sessions";
        updateExtInfo(userId, ext -> {
            Map<String, Object> sectionMap = castMap(ext.get(section));
            return sectionMap != null && sectionMap.remove(valueKey) != null;
        });
        localCache.invalidate(sessionId);
    }

    /**
     * 查 session 的剩余有效期。
     *
     * @param sessionId 形如 Authorization:login:session:<loginId> 或 Authorization:login:token-session:<token值>。
     * @return 剩余秒数；永不过期返回 NEVER_EXPIRE，session 不存在或已过期返回 NOT_VALUE_EXPIRE。
     */
    @Override
    public long getSessionTimeout(String sessionId) {
        Long userId = extractUserIdFromSessionKey(sessionId);
        if (userId == null) return NOT_VALUE_EXPIRE;

        Map<String, Object> ext = getExtInfo(userId);
        String valueKey = extractSessionValueKey(sessionId);
        if (valueKey == null) return NOT_VALUE_EXPIRE;

        String section = sessionId.startsWith(TOKEN_SESSION_PREFIX) ? "tokenSessions" : "sessions";

        Map<String, Object> sectionMap = castMap(ext.get(section));
        if (sectionMap == null) return NOT_VALUE_EXPIRE;

        Map<String, Object> entry = castMap(sectionMap.get(valueKey));
        if (entry == null) return NOT_VALUE_EXPIRE;

        return getRemainingTimeout(entry);
    }

    /**
     * 重置 session 条目的过期时间，JSON 内容不变；条目不存在时不新建。
     *
     * @param sessionId 形如 Authorization:login:session:<loginId> 或 Authorization:login:token-session:<token值>。
     * @param timeout 新的有效期（秒）；小于等于 0 表示永不过期。
     */
    @Override
    public void updateSessionTimeout(String sessionId, long timeout) {
        Long userId = extractUserIdFromSessionKey(sessionId);
        if (userId == null) return;

        String valueKey = extractSessionValueKey(sessionId);
        if (valueKey == null) return;
        String section = sessionId.startsWith(TOKEN_SESSION_PREFIX) ? "tokenSessions" : "sessions";
        long expireTime = timeout > 0
                ? System.currentTimeMillis() + timeout * 1000 : Long.MAX_VALUE;
        updateExtInfo(userId, ext -> {
            Map<String, Object> sectionMap = castMap(ext.get(section));
            Map<String, Object> entry = sectionMap == null ? null : castMap(sectionMap.get(valueKey));
            if (entry == null) return false;
            entry.put("expireTime", expireTime);
            return true;
        });
        localCache.invalidate(sessionId);
    }

    // ==================== 搜索 ====================

    /**
     * 按前缀/关键字搜索 key：token 与 session 分散存于各用户 extInfo、无全局索引，本实现不支持搜索，恒返回空列表。
     *
     * @param prefix key 前缀，本实现忽略。
     * @param keyword 搜索关键字，本实现忽略。
     * @param start 起始下标，本实现忽略。
     * @param size 返回条数上限，本实现忽略。
     * @param sortType 排序方式，本实现忽略。
     * @return 恒为空列表。
     */
    @Override
    public List<String> searchData(
            String prefix, String keyword, int start, int size, boolean sortType) {
        return new ArrayList<>();
    }

    // ==================== 内部辅助方法 ====================

    private Long extractUserIdFromTokenKey(String key) {
        String tokenValue = key.substring(TOKEN_PREFIX.length());
        return findUserIdByToken(tokenValue);
    }

    /**
     * 从 token 字符串中解析 userId（缓存未命中时调用）。token 只走服务端
     * 存储反查；查不到返回 null，存储故障原样上抛，不伪装成 token 无效。
     */
    private Long findUserIdByToken(String tokenValue) {
        return saTokenUserRepository.findUserIdByToken(tokenValue);
    }

    private Long extractUserIdFromSessionKey(String sessionId) {
        if (sessionId == null) return null;
        try {
            String valueKey = extractSessionValueKey(sessionId);
            if (valueKey == null) return null;

            // session: 前缀时 valueKey 就是 loginId（纯数字），直接解析
            if (sessionId.startsWith(SESSION_PREFIX)) {
                return Long.parseLong(valueKey);
            }

            // token-session: 前缀时 valueKey 是 token 值，所有权必须来自当前持久化令牌
            if (sessionId.startsWith(TOKEN_SESSION_PREFIX)) {
                return findUserIdByToken(valueKey);
            }

            return Long.parseLong(valueKey);
        } catch (NumberFormatException e) {
            // session key 形状畸形属无效 key；token 反查的存储故障不在此吞掉。
            return null;
        }
    }

    private String extractSessionValueKey(String sessionId) {
        if (sessionId.startsWith(TOKEN_SESSION_PREFIX)) {
            return sessionId.substring(TOKEN_SESSION_PREFIX.length());
        }
        if (sessionId.startsWith(SESSION_PREFIX)) {
            return sessionId.substring(SESSION_PREFIX.length());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object obj) {
        if (obj instanceof Map) return (Map<String, Object>) obj;
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getOrCreateMap(Map<String, Object> parent, String key) {
        return (Map<String, Object>) parent.computeIfAbsent(key, k -> new LinkedHashMap<>());
    }

    private Map<String, Object> getExtInfo(Long userId) {
        UserBO user = saTokenUserRepository.selectById(userId);
        return parseExtInfo(userId, user == null ? null : user.getExtInfo());
    }

    private Map<String, Object> parseExtInfo(Long userId, String extInfo) {
        if (extInfo == null || extInfo.isBlank()) return new LinkedHashMap<>();
        Map<String, Object> map;
        try {
            map = JSONUtils.parseMap(extInfo);
        } catch (RuntimeException e) {
            // 损坏的 extInfo 不能当空映射继续（会误判无 token/session 或写回抹除），留痕后抛出。
            log.warn(
                    "用户 extInfo 解析失败: userId={}, extInfoLength={}, errorType={},"
                            + " errorMessage={}",
                    userId,
                    extInfo.length(),
                    e.getClass().getSimpleName(),
                    e.getMessage());
            throw e;
        }
        return map != null ? map : new LinkedHashMap<>();
    }

    private boolean updateExtInfo(Long userId, Function<Map<String, Object>, Boolean> mutation) {
        if (userId == null) return false;
        for (int attempt = 0; attempt < 8; attempt++) {
            UserBO user = saTokenUserRepository.selectById(userId);
            if (user == null) return false;
            String expectedExtInfo = user.getExtInfo();
            Map<String, Object> ext = parseExtInfo(userId, expectedExtInfo);
            Map<String, Object> before = JSONUtils.parseMap(JSONUtils.toJsonString(ext));
            if (!Boolean.TRUE.equals(mutation.apply(ext))) return false;
            cleanupExpiredEntries(ext);
            if (Objects.equals(before, ext)) return true;
            user.setExtInfo(JSONUtils.toJsonString(ext));
            user.setUpdateTime(java.util.Date.from(java.time.Instant.now()));
            if (saTokenUserRepository.updateExtInfo(user, expectedExtInfo)) return true;
        }
        throw new IllegalStateException("Sa Token extInfo update conflicted repeatedly");
    }

    /** 清理 extInfo 中所有过期的 tokens / sessions / tokenSessions 条目 */
    private void cleanupExpiredEntries(Map<String, Object> ext) {
        for (String section : new String[] {"tokens", "sessions", "tokenSessions"}) {
            Map<String, Object> sectionMap = castMap(ext.get(section));
            if (sectionMap != null) {
                sectionMap
                        .entrySet()
                        .removeIf(
                                entry -> {
                                    Map<String, Object> entryMap = castMap(entry.getValue());
                                    return entryMap != null && isExpired(entryMap);
                                });
            }
        }
    }

    private boolean isExpired(Map<String, Object> entry) {
        Object expObj = entry.get("expireTime");
        if (expObj instanceof Number) {
            long expireTime = ((Number) expObj).longValue();
            return expireTime < System.currentTimeMillis() && expireTime != Long.MAX_VALUE;
        }
        return false;
    }

    private long getRemainingTimeout(Map<String, Object> entry) {
        Object expObj = entry.get("expireTime");
        if (expObj instanceof Number) {
            long expireTime = ((Number) expObj).longValue();
            if (expireTime == Long.MAX_VALUE) return NEVER_EXPIRE;
            long remain = expireTime - System.currentTimeMillis();
            return remain > 0 ? remain / 1000 : NOT_VALUE_EXPIRE;
        }
        return NOT_VALUE_EXPIRE;
    }

    /** 将 SaSession 序列化为 JSON 字符串 */
    private String serializeSession(SaSession session) {
        return JSONUtils.toJsonString(session);
    }

    /** 从 JSON 字符串反序列化为 SaSession */
    private SaSession deserializeSession(String data) {
        return JSONUtils.parseObject(data, SaSession.class);
    }

    /**
     * 容器销毁时关闭定时清理线程池：先 shutdownNow 并等待至多 5 秒，未能正常关闭则再次强制关闭并恢复中断标记。
     */
    @PreDestroy
    public void destroy() {
        cleanupScheduler.shutdownNow();
        try {
            if (!cleanupScheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("SaTokenDaoImpl 定时清理线程池未能正常关闭");
            }
        } catch (InterruptedException e) {
            cleanupScheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log.info("SaTokenDaoImpl 定时清理线程池已关闭");
    }
}
