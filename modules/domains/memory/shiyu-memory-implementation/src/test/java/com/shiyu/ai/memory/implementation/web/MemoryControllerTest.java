package com.shiyu.ai.memory.implementation.web;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalResult;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemorySemanticIndex;
import com.shiyu.ai.memory.implementation.domain.magma.service.MagmaMemoryService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 验证记忆控制器：事件查询与生命周期端点 subject 隔离、跨 subject 请求在调用记忆前被拒、平台管理员可访问任意 subject 与无范围轨迹。
 */
class MemoryControllerTest {
    private static final TenantId TENANT = new TenantId(7L);
    private final MagmaMemoryService memory = mock(MagmaMemoryService.class);
    private final MemorySemanticIndex index = mock(MemorySemanticIndex.class);
    private final MemoryController controller = new MemoryController(memory, index);
    private final MemoryEvent event =
            new MemoryEvent(
                    "event-1",
                    TENANT,
                    "magma",
                    "USER",
                    "8",
                    "STUDY",
                    "progress",
                    Instant.parse("2026-08-25T00:00:00Z"),
                    "conversation",
                    "source",
                    Map.of(),
                    0.8,
                    0.5,
                    MemoryEventStatus.ACTIVE,
                    ConfirmationPolicy.AUTO,
                    Instant.now(),
                    Instant.now());

    @BeforeEach
    void actor() {
        UserContext context = new UserContext();
        context.setCurrentTenantId(7L);
        context.setHomeTenantId(7L);
        context.setUserId(8L);
        UserContextHolder.setContext(context);
    }

    @AfterEach
    void clear() {
        UserContextHolder.clearContext();
    }

    @Test
    void handlesEventQueryAndLifecycleEndpointsWithSubjectIsolation() {
        MemoryController.EventRequest request = new MemoryController.EventRequest();
        request.setNamespace("magma");
        request.setSubjectType("USER");
        request.setSubjectId("8");
        request.setEventType("STUDY");
        request.setContent("progress");
        request.setOccurredAt(event.occurredAt());
        request.setSourceType("conversation");
        request.setSourceId("source");
        when(memory.ingest(any(IngestMemoryCommand.class))).thenReturn(event);
        assertNotNull(controller.ingest(request));
        MemoryController.QueryRequest query = new MemoryController.QueryRequest();
        query.setNamespace("magma");
        query.setSubjectType("USER");
        query.setSubjectId("8");
        query.setText("progress");
        when(memory.retrieveWithTrace(any(MemoryQuery.class)))
                .thenReturn(mock(MemoryRetrievalResult.class));
        assertNotNull(controller.query(query));
        when(memory.requireAccessibleEvent(TENANT, "event-1", null, "8")).thenReturn(event);
        assertNotNull(controller.confirm("event-1"));
        assertNotNull(controller.revoke("event-1"));
        when(memory.relations(TENANT, "event-1", GraphType.TEMPORAL, 50, null, "8")).thenReturn(List.of());
        assertNotNull(controller.relations("event-1", GraphType.TEMPORAL, 50));
        when(memory.supersede(eq(TENANT), eq("event-1"), any(IngestMemoryCommand.class), isNull(), eq("8")))
                .thenReturn(event);
        assertNotNull(controller.supersede("event-1", request));
        assertNotNull(controller.trace("trace-1"));
        controller.rebuild("magma");
        verify(index).rebuild(TENANT, "magma");
    }

    @Test
    void requestBodiesCarryRealValidationConstraints() throws Exception {
        for (String field :
                new String[] {"namespace", "subjectType", "subjectId", "eventType", "content"}) {
            assertNotNull(
                    MemoryController.EventRequest.class
                            .getDeclaredField(field)
                            .getAnnotation(jakarta.validation.constraints.NotBlank.class),
                    field);
        }
        for (String field : new String[] {"confidence", "importance"}) {
            assertNotNull(
                    MemoryController.EventRequest.class
                            .getDeclaredField(field)
                            .getAnnotation(jakarta.validation.constraints.DecimalMin.class),
                    field);
            assertNotNull(
                    MemoryController.EventRequest.class
                            .getDeclaredField(field)
                            .getAnnotation(jakarta.validation.constraints.DecimalMax.class),
                    field);
        }
        for (String field : new String[] {"namespace", "subjectType", "subjectId", "text"}) {
            assertNotNull(
                    MemoryController.QueryRequest.class
                            .getDeclaredField(field)
                            .getAnnotation(jakarta.validation.constraints.NotBlank.class),
                    field);
        }
    }

    @Test
    void rejectsCrossSubjectRequestsBeforeCallingMemory() {
        MemoryController.EventRequest request = new MemoryController.EventRequest();
        request.setNamespace("magma");
        request.setSubjectType("USER");
        request.setSubjectId("other-user");
        request.setContent("blocked");
        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.ingest(request));
        verifyNoInteractions(memory);
    }

    @Test
    void platformAdminCanAccessAnySubjectAndUnscopedTrace() {
        UserContext context = UserContextHolder.getContext();
        context.setCurrentRoleCode("tenant_super");
        UserContextHolder.setContext(context);

        MemoryController.EventRequest request = new MemoryController.EventRequest();
        request.setNamespace("magma");
        request.setSubjectType("GROUP");
        request.setSubjectId("group-1");
        request.setEventType("NOTE");
        request.setContent("admin note");
        request.setOccurredAt(event.occurredAt());
        request.setSourceType("admin");
        request.setSourceId("trace-admin");
        when(memory.ingest(any(IngestMemoryCommand.class))).thenReturn(event);
        assertNotNull(controller.ingest(request));
        assertNotNull(controller.trace("trace-admin"));
        verify(memory).trace(TENANT, "trace-admin", null, null);
    }
}
