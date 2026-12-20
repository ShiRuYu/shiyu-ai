package com.shiyu.ai.web.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.dev33.satoken.fun.strategy.SaCreateTokenFunction;
import cn.dev33.satoken.strategy.SaStrategy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证 Sa-Token 配置签发不含用户 ID 的不透明随机 token，且可被服务端按形态解析。
 */
@Tag("dev")
class SaTokenConfigTest {

    private SaCreateTokenFunction originalCreateToken;

    @BeforeEach
    void saveStrategy() {
        originalCreateToken = SaStrategy.instance.createToken;
    }

    @AfterEach
    void restoreStrategy() {
        SaStrategy.instance.createToken = originalCreateToken;
    }

    @Test
    void issuesOpaqueRandomTokensWithoutUserId() {
        new SaTokenConfig(List.of()).rewriteSaStrategy();

        String first = SaStrategy.instance.createToken.apply(42L, "login");
        String second = SaStrategy.instance.createToken.apply(42L, "login");
        String forOtherUser = SaStrategy.instance.createToken.apply(7L, "login");

        // 不透明：64 位随机字母数字，无分隔符、无可解码的用户 id 部分。
        assertEquals(64, first.length());
        assertTrue(first.matches("[A-Za-z0-9]{64}"));
        assertFalse(first.contains("_"));
        // 旧格式前缀是 Base64("42")="NDI"，新格式里不应再出现它。
        assertFalse(first.contains("NDI"));
        // 随机：同一用户两次登录签发的 token 不同。
        assertNotEquals(first, second);
        assertNotEquals(first, forOtherUser);
    }

    @Test
    void issuedTokensAreResolvableByServerSideLookupShape() {
        new SaTokenConfig(List.of()).rewriteSaStrategy();

        String token = SaStrategy.instance.createToken.apply(42L, "login");

        // 服务端反查只接受 16-128 位且不含 %、_、\ 的 token 值；新格式必须满足该形状，
        // 否则 SaTokenDaoImpl 的 ext_info 映射兜底查不到它。
        assertTrue(token.length() >= 16 && token.length() <= 128);
        assertFalse(token.contains("%"));
        assertFalse(token.contains("_"));
        assertFalse(token.contains("\\"));
    }
}
