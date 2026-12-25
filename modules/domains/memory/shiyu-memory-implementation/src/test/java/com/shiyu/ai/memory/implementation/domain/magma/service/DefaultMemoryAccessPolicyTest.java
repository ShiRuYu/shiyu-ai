package com.shiyu.ai.memory.implementation.domain.magma.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.ConfirmationPolicy;
import com.shiyu.ai.memory.contract.model.GraphType;
import com.shiyu.ai.memory.contract.model.MemoryEvent;
import com.shiyu.ai.memory.contract.model.MemoryEventStatus;
import com.shiyu.ai.memory.contract.model.MemoryPath;
import com.shiyu.ai.memory.contract.model.MemoryQuery;
import com.shiyu.ai.memory.contract.model.MemoryQueryIntent;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalTrace;
import com.shiyu.ai.memory.implementation.domain.magma.port.MagmaMemoryRepository;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessRequest;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemorySemanticIndex;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 验证默认记忆访问策略：同租户同所有者放行，跨租户、跨所有者、主体未知一律拒绝；
 * 以及该策略接入 MagmaMemoryService 后的端到端行为。
 */
class DefaultMemoryAccessPolicyTest {

    private static final TenantId TENANT = new TenantId(7L);
    private static final TenantId OTHER_TENANT = new TenantId(8L);
    private static final Instant OCCURRED_AT = Instant.parse("2026-08-25T00:00:00Z");
    private static final DefaultMemoryAccessPolicy POLICY = new DefaultMemoryAccessPolicy();

    @Test
    void allowsSameTenantSameOwner() {
        assertTrue(POLICY.canRead(request(TENANT, "USER", "7", TENANT, "USER", "7")));
    }

    @Test
    void allowsSameOwnerWhenRequesterTypeIsAbsent() {
        // Web 层只用用户标识认请求方：主体类型为空时只比对标识。
        assertTrue(POLICY.canRead(request(TENANT, null, "7", TENANT, "USER", "7")));
        assertTrue(POLICY.canRead(request(TENANT, null, "7", TENANT, "STUDENT", "7")));
    }

    @Test
    void matchesSubjectTypeCaseInsensitively() {
        assertTrue(POLICY.canRead(request(TENANT, "user", "7", TENANT, "USER", "7")));
    }

    @Test
    void deniesCrossTenant() {
        assertFalse(POLICY.canRead(request(TENANT, "USER", "7", OTHER_TENANT, "USER", "7")));
    }

    @Test
    void deniesCrossOwner() {
        assertFalse(POLICY.canRead(request(TENANT, "USER", "8", TENANT, "USER", "7")));
        assertFalse(POLICY.canRead(request(TENANT, "GROUP", "7", TENANT, "USER", "7")));
    }

    @Test
    void deniesUnknownRequesterSubject() {
        assertFalse(POLICY.canRead(request(TENANT, null, null, TENANT, "USER", "7")));
        assertFalse(POLICY.canRead(request(TENANT, "USER", "  ", TENANT, "USER", "7")));
    }

    @Test
    void deniesNullRequestAndNullEventTenant() {
        assertFalse(POLICY.canRead(null));
        assertFalse(POLICY.canRead(request(TENANT, "USER", "7", null, "USER", "7")));
    }

    @Test
    void serviceAllowsSameOwnerAndDeniesCrossOwnerAndCrossTenant() {
        MagmaMemoryRepository repository = mock(MagmaMemoryRepository.class);
        MemorySemanticIndex index = mock(MemorySemanticIndex.class);
        MagmaMemoryService service = new MagmaMemoryService(repository, index, POLICY);
        MemoryEvent own = event("own", TENANT, "USER", "7", MemoryEventStatus.ACTIVE);
        MemoryEvent foreignTenant = event("foreign", OTHER_TENANT, "USER", "7", MemoryEventStatus.ACTIVE);
        when(repository.findEvent(TENANT, "own")).thenReturn(Optional.of(own));
        when(repository.findEvent(TENANT, "foreign")).thenReturn(Optional.of(foreignTenant));

        assertEquals(own, service.requireAccessibleEvent(TENANT, "own", "USER", "7"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.requireAccessibleEvent(TENANT, "own", "USER", "8"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.requireAccessibleEvent(TENANT, "own", null, null));
        // 仓储层即使漏出跨租户行，策略也是第二道防线。
        assertThrows(
                IllegalArgumentException.class,
                () -> service.requireAccessibleEvent(TENANT, "foreign", "USER", "7"));

        when(repository.transitionEventStatus(any(), any(), any(), any())).thenReturn(true);
        service.confirm(TENANT, "own", null, "7");
        verify(repository).transitionEventStatus(
                TENANT, "own",
                Set.of(MemoryEventStatus.CANDIDATE, MemoryEventStatus.ACTIVE),
                MemoryEventStatus.ACTIVE);
        assertThrows(
                IllegalArgumentException.class, () -> service.confirm(TENANT, "own", "USER", "8"));
    }

    @Test
    void serviceFiltersRetrievalByDefaultPolicy() {
        MagmaMemoryRepository repository = mock(MagmaMemoryRepository.class);
        MemorySemanticIndex index = mock(MemorySemanticIndex.class);
        MagmaMemoryService service = new MagmaMemoryService(repository, index, POLICY);
        MemoryEvent own = event("own", TENANT, "USER", "7", MemoryEventStatus.ACTIVE);
        MemoryEvent foreignTenant = event("foreign", OTHER_TENANT, "USER", "7", MemoryEventStatus.ACTIVE);
        MemoryQuery query = query("USER", "7");
        when(index.search(query, 10))
                .thenReturn(List.of(new MemoryPath(own, 1.0, List.of()),
                        new MemoryPath(foreignTenant, 1.0, List.of())));
        when(repository.findByNamespace(TENANT, "magma", 1000)).thenReturn(List.of(own));

        assertEquals(List.of("own"), service.retrieve(query).stream().map(p -> p.event().id()).toList());

        // 未指定主体的查询：主体未知，策略拒绝，什么也查不到。
        MemoryQuery unscoped = query(null, null);
        when(index.search(unscoped, 10)).thenReturn(List.of(new MemoryPath(own, 1.0, List.of())));
        assertTrue(service.retrieve(unscoped).isEmpty());
    }

    @Test
    void serviceDeniesCrossOwnerTrace() {
        MagmaMemoryRepository repository = mock(MagmaMemoryRepository.class);
        MemorySemanticIndex index = mock(MemorySemanticIndex.class);
        MagmaMemoryService service = new MagmaMemoryService(repository, index, POLICY);
        MemoryEvent own = event("own", TENANT, "USER", "7", MemoryEventStatus.ACTIVE);
        MemoryRetrievalTrace trace =
                new MemoryRetrievalTrace(
                        "trace-1", TENANT, "magma", "progress", List.of("own"), Map.of(),
                        List.of(), List.of(), List.of("own"), Instant.now());
        when(repository.findRetrievalTrace(TENANT, "trace-1")).thenReturn(Optional.of(trace));
        when(repository.findEvent(TENANT, "own")).thenReturn(Optional.of(own));

        assertEquals(trace, service.trace(TENANT, "trace-1", "USER", "7"));
        assertThrows(
                ServiceException.class, () -> service.trace(TENANT, "trace-1", "GROUP", "9"));
    }

    @Test
    void serviceWithoutPolicyStillDeniesEverything() {
        // fail-closed 回归：没有配置任何策略时默认拒绝，而不是放行。
        MagmaMemoryRepository repository = mock(MagmaMemoryRepository.class);
        MemorySemanticIndex index = mock(MemorySemanticIndex.class);
        MagmaMemoryService denied = new MagmaMemoryService(repository, index, null);
        MemoryEvent own = event("own", TENANT, "USER", "7", MemoryEventStatus.ACTIVE);
        when(repository.findEvent(TENANT, "own")).thenReturn(Optional.of(own));
        assertThrows(
                IllegalArgumentException.class,
                () -> denied.requireAccessibleEvent(TENANT, "own", "USER", "7"));
    }

    private static MemoryAccessRequest request(
            TenantId requesterTenant,
            String requesterSubjectType,
            String requesterSubjectId,
            TenantId eventTenant,
            String eventSubjectType,
            String eventSubjectId) {
        return new MemoryAccessRequest(
                requesterTenant,
                requesterSubjectType,
                requesterSubjectId,
                eventTenant,
                "magma",
                eventSubjectType,
                eventSubjectId,
                "conversation",
                "source-1");
    }

    private static MemoryQuery query(String subjectType, String subjectId) {
        return new MemoryQuery(
                TENANT,
                "magma",
                subjectType,
                subjectId,
                "progress",
                Set.of(GraphType.SEMANTIC),
                null,
                null,
                2,
                10,
                100,
                MemoryQueryIntent.SEMANTIC);
    }

    private static MemoryEvent event(
            String id, TenantId tenant, String subjectType, String subjectId, MemoryEventStatus status) {
        return new MemoryEvent(
                id,
                tenant,
                "magma",
                subjectType,
                subjectId,
                "STUDY",
                "progress",
                OCCURRED_AT,
                "conversation",
                "source-1",
                Map.of(),
                1.0,
                1.0,
                status,
                ConfirmationPolicy.AUTO,
                OCCURRED_AT,
                OCCURRED_AT);
    }
}
