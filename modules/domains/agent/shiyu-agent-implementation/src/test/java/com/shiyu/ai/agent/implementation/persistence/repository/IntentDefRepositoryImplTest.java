package com.shiyu.ai.agent.implementation.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.IntentDefDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.IntentDefMapper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import java.util.List;
import java.util.Map;

/**
 * 验证 IntentDefRepositoryImpl 查询转换 JSON 字段并分页过滤、按租户增删改与列选项，拒绝缺失租户与非法命令。
 */
class IntentDefRepositoryImplTest {
    private static final TenantId TENANT = new TenantId(7L);
    @BeforeEach
    void bindTenantScope() { TenantScope.set(TENANT); }
    @AfterEach
    void clearTenantScope() { TenantScope.clear(); }

    @Test
    void queriesConvertJsonFieldsAndApplyPagingFilters() {
        IntentDefMapper mapper = mock(IntentDefMapper.class);
        IntentDefRepositoryImpl repository = repository(mapper);
        IntentDefDO row = row(11L);
        when(mapper.selectCountByQuery(any(QueryWrapper.class))).thenReturn(1L);
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(row));

        var page = repository.selectPage(TENANT, 2, 10, "agent", "name", "code", "category");
        assertEquals(1L, page.getTotal());
        assertEquals("WEATHER", page.getItems().getFirst().getCode());
        assertEquals(List.of("rain"), page.getItems().getFirst().getExamples());
        assertTrue(page.getItems().getFirst().getRequireSlotFilling());
        assertEquals("city name", page.getItems().getFirst().getSlots().get("city"));
        assertEquals("query", page.getItems().getFirst().getParameterMapping().get("city"));
        assertEquals("Beijing", page.getItems().getFirst().getSlotDefaults().get("city"));

        repository.selectPage(TENANT, null, null, null, null, null, null);
        verify(mapper, times(2)).selectCountByQuery(any(QueryWrapper.class));
        verify(mapper, times(2)).selectListByQuery(any(QueryWrapper.class));

        assertEquals(1, repository.selectByAgentId(TENANT, "agent").size());
        assertEquals(1, repository.selectByCategory(TENANT, "agent", "conversation").size());
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(row);
        assertEquals(11L, repository.selectById(TENANT, 11L).getId());
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(null);
        assertNull(repository.selectById(TENANT, 99L));
    }

    @Test
    void createsUpdatesDeletesAndListsOptionsWithTenantScope() {
        IntentDefMapper mapper = mock(IntentDefMapper.class);
        IntentDefRepositoryImpl repository = repository(mapper);
        doAnswer(
                        invocation -> {
                            IntentDefDO inserted = invocation.getArgument(0);
                            inserted.setId(22L);
                            return 1;
                        })
                .when(mapper)
                .insertSelective(any(IntentDefDO.class));
        IntentDefBO bo = businessObject();
        IntentDefBO created = repository.create(TENANT, bo);
        assertEquals(22L, created.getId());
        assertEquals(7L, created.getTenantId());
        verify(mapper).insertSelective(any(IntentDefDO.class));

        org.mockito.ArgumentCaptor<IntentDefDO> inserted =
                org.mockito.ArgumentCaptor.forClass(IntentDefDO.class);
        verify(mapper).insertSelective(inserted.capture());
        assertEquals(1, inserted.getValue().getStatus());
        assertEquals(0, inserted.getValue().getDelFlag());

        created.setId(22L);
        created.setStatus(0);
        created.setDelFlag(1);
        assertSame(created, repository.update(TENANT, created));
        org.mockito.ArgumentCaptor<IntentDefDO> updated =
                org.mockito.ArgumentCaptor.forClass(IntentDefDO.class);
        org.mockito.ArgumentCaptor<QueryWrapper> updateQuery =
                org.mockito.ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).updateByQuery(updated.capture(), updateQuery.capture());
        // update 只改业务字段：status 以 BO 为准不强制启用，不写入 delFlag，条件带 del_flag 不复活已删。
        assertEquals(0, updated.getValue().getStatus());
        assertNull(updated.getValue().getDelFlag());
        assertTrue(updateQuery.getValue().toSQL().toLowerCase().contains("del_flag"));
        repository.deleteById(TENANT, 22L);
        repository.deleteByIds(TENANT, List.of(22L, 23L));
        verify(mapper, times(3)).deleteByQuery(any(QueryWrapper.class));

        IntentDefDO option = row(31L);
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(option));
        var options = repository.selectAllOptions(TENANT);
        assertEquals(1, options.size());
        assertEquals(31L, options.getFirst().getId());
        assertEquals("WEATHER", options.getFirst().getCode());
    }

    @Test
    void rejectsMissingTenantAndInvalidCommands() {
        IntentDefRepositoryImpl repository = repository(mock(IntentDefMapper.class));
        assertThrows(
                IllegalArgumentException.class,
                () -> repository.selectPage(null, 1, 10, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> repository.selectByAgentId(null, "a"));
        assertThrows(
                IllegalArgumentException.class, () -> repository.selectByCategory(null, "a", "c"));
        assertThrows(IllegalArgumentException.class, () -> repository.selectById(null, 1L));
        assertThrows(
                IllegalArgumentException.class, () -> repository.create(null, businessObject()));
        assertThrows(IllegalArgumentException.class, () -> repository.create(TENANT, null));
        assertThrows(IllegalArgumentException.class, () -> repository.update(TENANT, null));
        IntentDefBO missingId = businessObject();
        assertThrows(IllegalArgumentException.class, () -> repository.update(TENANT, missingId));
        assertThrows(IllegalArgumentException.class, () -> repository.deleteById(null, 1L));
        assertThrows(
                IllegalArgumentException.class, () -> repository.deleteByIds(null, List.of(1L)));
        assertThrows(IllegalArgumentException.class, () -> repository.selectAllOptions(null));
    }

    @Test
    void handlesSparseDefinitionsAndNullJsonColumns() {
        IntentDefMapper mapper = mock(IntentDefMapper.class);
        IntentDefRepositoryImpl repository = repository(mapper);
        doAnswer(
                        invocation -> {
                            IntentDefDO inserted = invocation.getArgument(0);
                            inserted.setId(44L);
                            return 1;
                        })
                .when(mapper)
                .insertSelective(any(IntentDefDO.class));
        IntentDefBO sparse = new IntentDefBO();
        IntentDefBO created = repository.create(TENANT, sparse);
        assertEquals(44L, created.getId());
        created.setId(44L);
        repository.update(TENANT, created);

        IntentDefDO nullJson = new IntentDefDO();
        nullJson.setId(45L);
        nullJson.setEnabled(null);
        nullJson.setRequireSlotFilling(null);
        nullJson.setExamples(null);
        nullJson.setSlots(null);
        nullJson.setParameterMapping(null);
        nullJson.setSlotDefaults(null);
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(nullJson);
        IntentDefBO loaded = repository.selectById(TENANT, 45L);
        assertNotNull(loaded);
        assertNull(loaded.getEnabled());
        assertNull(loaded.getSlots());
    }

    private static IntentDefRepositoryImpl repository(IntentDefMapper mapper) {
        IntentDefRepositoryImpl repository = new IntentDefRepositoryImpl();
        try {
            var field = IntentDefRepositoryImpl.class.getDeclaredField("intentDefMapper");
            field.setAccessible(true);
            field.set(repository, mapper);
            return repository;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static IntentDefDO row(long id) {
        IntentDefDO row = new IntentDefDO();
        row.setId(id);
        row.setTenantId(7L);
        row.setAgentId("agent");
        row.setCode("WEATHER");
        row.setName("Weather");
        row.setDescription("weather lookup");
        row.setCategory("conversation");
        row.setPriority(1);
        row.setConfidenceThreshold(0.8);
        row.setExamples("[\"rain\"]");
        row.setTargetNode("weather-node");
        row.setRequireSlotFilling("1");
        row.setSlots("{\"city\":\"city name\"}");
        row.setParameterMapping("{\"city\":\"query\"}");
        row.setSlotDefaults("{\"city\":\"Beijing\"}");
        row.setEnabled("1");
        row.setStatus(1);
        row.setDelFlag(0);
        return row;
    }

    private static IntentDefBO businessObject() {
        IntentDefBO bo = new IntentDefBO();
        bo.setAgentId("agent");
        bo.setCode("WEATHER");
        bo.setName("Weather");
        bo.setDescription("weather lookup");
        bo.setCategory("conversation");
        bo.setPriority(1);
        bo.setConfidenceThreshold(0.8);
        bo.setExamples(List.of("rain"));
        bo.setTargetNode("weather-node");
        bo.setRequireSlotFilling(true);
        bo.setSlots(Map.of("city", "city name"));
        bo.setParameterMapping(Map.of("city", "query"));
        bo.setSlotDefaults(Map.of("city", "Beijing"));
        bo.setEnabled(true);
        return bo;
    }
}
