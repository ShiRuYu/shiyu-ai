package com.shiyu.ai.agent.implementation.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AuditLogDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.AuditLogMapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;

/**
 * 验证 AuditLogRepositoryImpl 拒绝无归属审计记录，并按租户持久化审计行。
 */
class AuditLogRepositoryImplTest {
    @BeforeEach
    void bindTenantScope() { TenantScope.set(new TenantId(7L)); }
    @AfterEach
    void clearTenantScope() { TenantScope.clear(); }
    @Test
    void rejectsUnattributedAuditRecordsAndPersistsTenantScopedRecords() throws Exception {
        AuditLogMapper mapper = mock(AuditLogMapper.class);
        AuditLogRepositoryImpl repository = new AuditLogRepositoryImpl();
        Field field = AuditLogRepositoryImpl.class.getDeclaredField("auditLogMapper");
        field.setAccessible(true);
        field.set(repository, mapper);

        AuditLogBO record = new AuditLogBO();
        assertThrows(IllegalArgumentException.class, () -> repository.insert(null, record));
        assertThrows(
                IllegalArgumentException.class, () -> repository.insert(new TenantId(0L), record));
        assertThrows(
                IllegalArgumentException.class, () -> repository.insert(new TenantId(7L), null));
        assertThrows(
                IllegalArgumentException.class, () -> repository.insert(new TenantId(7L), record));
        record.setUserId(0L);
        assertThrows(
                IllegalArgumentException.class, () -> repository.insert(new TenantId(7L), record));

        record.setUserId(11L);
        AuditLogDO data = new AuditLogDO();
        try (MockedStatic<MapstructUtils> conversions = mockStatic(MapstructUtils.class)) {
            conversions
                    .when(() -> MapstructUtils.convert(record, AuditLogDO.class))
                    .thenReturn(data);
            repository.insert(new TenantId(7L), record);
        }
        assertEquals(7L, record.getTenantId());
        verify(mapper).insertSelective(data);
    }

    @Test
    void duplicateEventIdIsSkippedButUnattributedDuplicateRethrows() throws Exception {
        AuditLogMapper mapper = mock(AuditLogMapper.class);
        AuditLogRepositoryImpl repository = new AuditLogRepositoryImpl();
        Field field = AuditLogRepositoryImpl.class.getDeclaredField("auditLogMapper");
        field.setAccessible(true);
        field.set(repository, mapper);
        doThrow(new DuplicateKeyException("uk_observation_audit_event_id"))
                .when(mapper)
                .insertSelective(any());

        AuditLogBO record = new AuditLogBO();
        record.setUserId(11L);
        record.setEventId("evt-1");
        try (MockedStatic<MapstructUtils> conversions = mockStatic(MapstructUtils.class)) {
            conversions
                    .when(() -> MapstructUtils.convert(record, AuditLogDO.class))
                    .thenReturn(new AuditLogDO());
            repository.insert(new TenantId(7L), record); // 重投冲突跳过，不抛错
            record.setEventId(null);
            assertThrows(
                    DuplicateKeyException.class, () -> repository.insert(new TenantId(7L), record));
        }
    }
}
