package com.shiyu.ai.agent.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.request.AgentRequest;
import com.shiyu.ai.agent.implementation.service.AgentService;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证 AgentAdminServiceImpl 按租户分页/增删改智能体，拒绝重复与缺失并暴露节点元数据。
 */
class AgentAdminServiceImplTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(12), new UserId(6), false);
    private final AgentAdminRepository repository = mock(AgentAdminRepository.class);
    private final AgentService agentService = mock(AgentService.class);
    private final AgentAdminServiceImpl service =
            new AgentAdminServiceImpl(repository, agentService);

    @Test
    void pagesGetsCreatesUpdatesAndDeletesAgentsInTenantScope() {
        AgentDefBO def = new AgentDefBO();
        def.setId(1L);
        def.setAgentId("math");
        def.setName("Math");
        def.setStatus(1);
        AgentVersionBO version = new AgentVersionBO();
        version.setAgentId("math");
        version.setVersionNumber("v1");
        when(repository.selectPage(ACTOR.tenantId(), 1, 10, "", 1))
                .thenReturn(new PageData<>(List.of(def), 1L));
        when(repository.selectById(ACTOR.tenantId(), 1L))
                .thenReturn(def)
                .thenReturn(def)
                .thenReturn(null);
        when(repository.selectVersionsByAgentId(ACTOR.tenantId(), "math"))
                .thenReturn(List.of(version));
        when(repository.selectByAgentId(ACTOR.tenantId(), "new-agent")).thenReturn(null);
        when(repository.selectAllActive(ACTOR.tenantId())).thenReturn(List.of(def));
        when(repository.create(eq(ACTOR.tenantId()), any(AgentDefBO.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(repository.update(eq(ACTOR.tenantId()), any(AgentDefBO.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        assertEquals(1, service.getPage(ACTOR, 1, 10, "", 1).getItems().size());
        assertNotNull(service.getById(ACTOR, 1L));
        AgentRequest request = new AgentRequest();
        request.setAgentId("new-agent");
        request.setName("New");
        assertEquals("new-agent", service.create(ACTOR, request).getAgentId());
        verify(agentService).evictRuntimeCache(ACTOR, "new-agent");
        request.setName("Renamed");
        assertEquals("Renamed", service.update(ACTOR, 1L, request).getName());
        service.deleteById(ACTOR, 1L);
        assertEquals(1, service.listAllOptions(ACTOR).size());
        verify(agentService, atLeastOnce()).evictRuntimeCache(ACTOR, "math");
    }

    @Test
    void rejectsDuplicateAndMissingAgentsAndExposesNodeMetadata() {
        AgentDefBO existing = new AgentDefBO();
        existing.setAgentId("math");
        when(repository.selectByAgentId(ACTOR.tenantId(), "math")).thenReturn(existing);
        AgentRequest request = new AgentRequest();
        request.setAgentId("math");
        request.setName("Math");
        assertThrows(IllegalArgumentException.class, () -> service.create(ACTOR, request));
        when(repository.selectById(ACTOR.tenantId(), 99L)).thenReturn(null);
        assertThrows(IllegalArgumentException.class, () -> service.update(ACTOR, 99L, request));
        assertNull(service.getById(ACTOR, 99L));
        var nodeTypes = service.getNodeTypes();
        assertEquals(13, nodeTypes.size());
        var llm =
                nodeTypes.stream()
                        .filter(meta -> "LLM_CALL".equals(meta.getCode()))
                        .findFirst()
                        .orElseThrow();
        assertEquals("#4CAF50", llm.getColor());
        assertEquals(9, llm.getFields().size());
        var memoryLongTerm =
                nodeTypes.stream()
                        .filter(meta -> "MEMORY_LONG_TERM".equals(meta.getCode()))
                        .findFirst()
                        .orElseThrow();
        assertEquals("#795548", memoryLongTerm.getColor());
        assertTrue(memoryLongTerm.getFields().isEmpty());
    }
}
