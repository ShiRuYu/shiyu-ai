package com.shiyu.ai.web.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;

import com.shiyu.ai.common.web.config.WebPublicPathContributor;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** 验证认证过滤器与用户上下文拦截器共享同一份公开路径集合。 */
@Tag("dev")
class WebPublicPathPatternsTest {

    @Test
    void returnsBuiltInPublicPathsInStableOrder() {
        assertIterableEquals(
                List.of(
                        "/api/iam/auth/login",
                        "/api/iam/auth/register",
                        "/api/iam/auth/register-options",
                        "/api/iam/auth/code-login",
                        "/api/iam/auth/forget-password",
                        "/api/iam/auth/refresh",
                        "/api/iam/auth/captcha/**",
                        "/webjars/**",
                        "/v3/api-docs",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/h2",
                        "/h2/**"),
                WebPublicPathPatterns.all(List.of()));
    }

    @Test
    void mergesContributorsAndRemovesDuplicatePatterns() {
        WebPublicPathContributor first =
                () -> List.of("/education/resources/**", "/api/iam/auth/login");
        WebPublicPathContributor second =
                () -> List.of("/education/resources/**", "/education/public/**");

        List<String> paths = WebPublicPathPatterns.all(Arrays.asList(first, null, second));

        assertEquals(16, paths.size());
        assertEquals(1, paths.stream().filter("/education/resources/**"::equals).count());
        assertEquals("/education/resources/**", paths.get(14));
        assertEquals("/education/public/**", paths.get(15));
    }

    @Test
    void ignoresNullContributorCollectionsAndAcceptsNullContributorList() {
        WebPublicPathContributor nullCollection = () -> null;

        assertEquals(14, WebPublicPathPatterns.all(List.of(nullCollection)).size());
        assertEquals(14, WebPublicPathPatterns.all(null).size());
    }
}
