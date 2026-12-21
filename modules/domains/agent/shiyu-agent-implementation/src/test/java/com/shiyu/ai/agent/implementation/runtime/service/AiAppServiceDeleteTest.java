package com.shiyu.ai.agent.implementation.runtime.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.agent.implementation.runtime.model.AiApp;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;

/**
 * 验证 AI 应用删除：仅属主可删，删除后应用及其版本一并消失。
 */
class AiAppServiceDeleteTest {

    @Test
    void deleteRemovesAppAndVersionsForOwnerOnly() {
        AiAppService service = new AiAppService();
        AiApp app = service.createApp(new TenantId(1L), 2L, "验证APP", null);
        service.createVersion(app.id(), new TenantId(1L), 2L, "v1", "{}");

        assertThrows(
                IllegalArgumentException.class,
                () -> service.deleteApp(app.id(), new TenantId(1L), 3L));
        service.deleteApp(app.id(), new TenantId(1L), 2L);
        assertEquals(0, service.listApps(new TenantId(1L), 2L, 50).size());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.versions(app.id(), new TenantId(1L), 2L));
    }
}
