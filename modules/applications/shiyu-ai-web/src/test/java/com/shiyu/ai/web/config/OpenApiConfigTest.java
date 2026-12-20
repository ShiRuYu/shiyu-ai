package com.shiyu.ai.web.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.junit.jupiter.api.Test;

/**
 * 验证 OpenAPI 文档声明了与 Sa-Token 鉴权一致的安全方案：请求头名为 Authorization
 * （{@code sa-token.token-name}），且作为全局安全要求被引用，Swagger UI 才能带令牌调试。
 */
class OpenApiConfigTest {

    @Test
    void declaresAuthorizationHeaderSecuritySchemeAndRequiresItGlobally() {
        OpenAPI openApi = new OpenApiConfig().openApi();

        assertNotNull(openApi.getComponents());
        SecurityScheme scheme = openApi.getComponents().getSecuritySchemes().get("Authorization");
        assertNotNull(scheme);
        assertEquals(SecurityScheme.Type.APIKEY, scheme.getType());
        assertEquals(SecurityScheme.In.HEADER, scheme.getIn());
        assertEquals("Authorization", scheme.getName());
        // 后端 token-prefix 为 Bearer，说明须提示填入「Bearer <令牌>」
        assertTrue(scheme.getDescription().contains("Bearer"), scheme.getDescription());

        assertNotNull(openApi.getSecurity());
        assertEquals(1, openApi.getSecurity().size());
        assertTrue(openApi.getSecurity().get(0).containsKey("Authorization"));
    }
}
