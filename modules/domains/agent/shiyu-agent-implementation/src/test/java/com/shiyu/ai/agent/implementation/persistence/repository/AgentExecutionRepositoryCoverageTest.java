package com.shiyu.ai.agent.implementation.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.domain.model.AgentCheckpointBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.domain.model.NodeExecutionBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentCheckpointDO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentExecutionDO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.NodeExecutionDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.AgentCheckpointMapper;
import com.shiyu.ai.agent.implementation.persistence.mapper.AgentExecutionMapper;
import com.shiyu.ai.agent.implementation.persistence.mapper.NodeExecutionMapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import java.lang.reflect.Field;
import java.util.List;

/**
 * 验证执行仓储按租户持久化执行与节点、条件更新检查点不改状态、原子抢占已暂停执行且校验期望检查点。
 */
class AgentExecutionRepositoryCoverageTest {
    private static final TenantId TENANT = new TenantId(7);
    @BeforeEach
    void bindTenantScope() { TenantScope.set(TENANT); }
    @AfterEach
    void clearTenantScope() { TenantScope.clear(); }

    @Test
    void persistsAndQueriesAgentExecutionsAndNodesWithTenantScope() throws Exception {
        AgentExecutionMapper executionMapper = mock(AgentExecutionMapper.class);
        NodeExecutionMapper nodeMapper = mock(NodeExecutionMapper.class);
        AgentExecutionRepositoryImpl executions = new AgentExecutionRepositoryImpl();
        NodeExecutionRepositoryImpl nodes = new NodeExecutionRepositoryImpl();
        inject(executions, "agentExecutionMapper", executionMapper);
        inject(nodes, "nodeExecutionMapper", nodeMapper);

        AgentExecutionBO execution = new AgentExecutionBO();
        AgentExecutionDO executionData = new AgentExecutionDO();
        executionData.setId(11L);
        AgentExecutionBO executionResult = new AgentExecutionBO();
        NodeExecutionBO node = new NodeExecutionBO();
        NodeExecutionDO nodeData = new NodeExecutionDO();
        nodeData.setId(12L);
        NodeExecutionBO nodeResult = new NodeExecutionBO();
        when(executionMapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(executionData);
        when(executionMapper.selectListByQuery(any(QueryWrapper.class)))
                .thenReturn(List.of(executionData));
        when(nodeMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(nodeData));
        doAnswer(
                        invocation -> {
                            ((AgentExecutionDO) invocation.getArgument(0)).setId(11L);
                            return 1;
                        })
                .when(executionMapper)
                .insertSelective(any(AgentExecutionDO.class));
        doAnswer(
                        invocation -> {
                            ((NodeExecutionDO) invocation.getArgument(0)).setId(12L);
                            return 1;
                        })
                .when(nodeMapper)
                .insertSelective(any(NodeExecutionDO.class));

        try (var conversion = mockStatic(MapstructUtils.class)) {
            conversion
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AgentExecutionBO.class),
                                            eq(AgentExecutionDO.class)))
                    .thenReturn(executionData);
            conversion
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AgentExecutionDO.class),
                                            eq(AgentExecutionBO.class)))
                    .thenReturn(executionResult);
            conversion
                    .when(() -> MapstructUtils.convert(anyList(), eq(AgentExecutionBO.class)))
                    .thenReturn(List.of(executionResult));
            conversion
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(NodeExecutionBO.class), eq(NodeExecutionDO.class)))
                    .thenReturn(nodeData);
            conversion
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(NodeExecutionDO.class), eq(NodeExecutionBO.class)))
                    .thenReturn(nodeResult);
            conversion
                    .when(() -> MapstructUtils.convert(anyList(), eq(NodeExecutionBO.class)))
                    .thenReturn(List.of(nodeResult));

            executions.insert(TENANT, execution);
            execution.setId(11L);
            executions.update(TENANT, execution);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> executions.update(TENANT, new AgentExecutionBO()));
            assertSame(executionResult, executions.selectByExecutionId(TENANT, "execution"));
            assertEquals(1, executions.selectBySessionId(TENANT, "session").size());
            assertEquals(1, executions.selectByUserId(TENANT, 7L, 10).size());
            assertEquals(1, executions.selectByAgentId(TENANT, "agent", 0).size());

            nodes.insert(TENANT, node);
            nodes.update(TENANT, node);
            assertEquals(1, nodes.selectByExecutionId(TENANT, "execution").size());
            org.mockito.ArgumentCaptor<QueryWrapper> updateQuery =
                    org.mockito.ArgumentCaptor.forClass(QueryWrapper.class);
            verify(executionMapper)
                    .updateByQuery(any(AgentExecutionDO.class), updateQuery.capture());
            assertTrue(updateQuery.getValue().toSQL().toLowerCase().contains("tenant_id"));
            verify(executionMapper, never()).update(any(AgentExecutionDO.class));
            verify(nodeMapper).updateByQuery(any(NodeExecutionDO.class), any(QueryWrapper.class));
        }
    }

    @Test
    void conditionallyUpdatesExecutionAndCheckpointWithoutChangingStatus() throws Exception {
        AgentExecutionMapper mapper = mock(AgentExecutionMapper.class);
        AgentExecutionRepositoryImpl repository = new AgentExecutionRepositoryImpl();
        inject(repository, "agentExecutionMapper", mapper);
        when(mapper.updateByQuery(any(AgentExecutionDO.class), any(QueryWrapper.class)))
                .thenReturn(1, 0, 1);
        AgentExecutionBO execution = new AgentExecutionBO();
        execution.setExecutionId("execution-1");
        execution.setStatus(4);

        try (var conversion = mockStatic(MapstructUtils.class)) {
            conversion.when(() -> MapstructUtils.convert(
                            any(AgentExecutionBO.class), eq(AgentExecutionDO.class)))
                    .thenAnswer(invocation -> {
                        AgentExecutionBO source = invocation.getArgument(0);
                        AgentExecutionDO update = new AgentExecutionDO();
                        update.setExecutionId(source.getExecutionId());
                        update.setStatus(4);
                        return update;
                    });

            assertEquals(1, repository.updateIfStatus(TENANT, execution, 0));
            assertEquals(0, repository.updateCheckpointIfStatus(
                    TENANT, "execution-1", "checkpoint-2", 0));
            assertEquals(1, repository.updateCheckpointIfStatus(
                    TENANT, "execution-1", "checkpoint-2", 3));

            org.mockito.ArgumentCaptor<AgentExecutionDO> updates =
                    org.mockito.ArgumentCaptor.forClass(AgentExecutionDO.class);
            org.mockito.ArgumentCaptor<QueryWrapper> queries =
                    org.mockito.ArgumentCaptor.forClass(QueryWrapper.class);
            verify(mapper, times(3)).updateByQuery(updates.capture(), queries.capture());
            assertEquals(4, updates.getAllValues().get(0).getStatus());
            assertNull(updates.getAllValues().get(1).getStatus());
            assertNull(updates.getAllValues().get(2).getStatus());
            assertEquals("checkpoint-2", updates.getAllValues().get(2).getLastCheckpointId());
            String conditionalUpdateSql = queries.getAllValues().get(0).toSQL().toLowerCase();
            String runningCheckpointSql = queries.getAllValues().get(1).toSQL().toLowerCase();
            String pausedCheckpointSql = queries.getAllValues().get(2).toSQL().toLowerCase();
            assertTrue(conditionalUpdateSql.contains("status"));
            assertTrue(conditionalUpdateSql.contains("in"));
            assertTrue(conditionalUpdateSql.contains("0"));
            assertTrue(conditionalUpdateSql.contains("3"));
            assertTrue(runningCheckpointSql.contains("status"));
            assertTrue(pausedCheckpointSql.contains("status"));
            assertTrue(runningCheckpointSql.contains("0"));
            assertTrue(pausedCheckpointSql.contains("3"));
            assertThrows(IllegalArgumentException.class,
                    () -> repository.updateIfStatus(TENANT, new AgentExecutionBO(), 0));
            assertThrows(IllegalArgumentException.class,
                    () -> repository.updateCheckpointIfStatus(TENANT, " ", "checkpoint-2", 3));
        }
    }

    @Test
    void atomicallyClaimsOnlyPausedExecutionsWithTheExpectedCheckpoint() throws Exception {
        AgentExecutionMapper mapper = mock(AgentExecutionMapper.class);
        AgentExecutionRepositoryImpl repository = new AgentExecutionRepositoryImpl();
        inject(repository, "agentExecutionMapper", mapper);
        when(mapper.updateByQuery(any(AgentExecutionDO.class), any(QueryWrapper.class)))
                .thenReturn(1, 0);

        assertTrue(repository.claimPausedForResume(TENANT, "execution", "checkpoint-1"));
        assertFalse(repository.claimPausedForResume(TENANT, "execution", "checkpoint-1"));
        org.mockito.ArgumentCaptor<AgentExecutionDO> updates =
                org.mockito.ArgumentCaptor.forClass(AgentExecutionDO.class);
        verify(mapper, times(2)).updateByQuery(updates.capture(), any(QueryWrapper.class));
        assertEquals(0, updates.getAllValues().get(0).getStatus());
        assertEquals(0, updates.getAllValues().get(1).getStatus());
        assertThrows(IllegalArgumentException.class,
                () -> repository.claimPausedForResume(TENANT, " ", null));
    }

    @Test
    void checkpointsEnforceTenantAndSupportLifecycleOperations() throws Exception {
        AgentCheckpointMapper mapper = mock(AgentCheckpointMapper.class);
        AgentCheckpointRepositoryImpl repository = new AgentCheckpointRepositoryImpl();
        inject(repository, "agentCheckpointMapper", mapper);
        AgentCheckpointBO checkpoint = new AgentCheckpointBO();
        AgentCheckpointDO data = new AgentCheckpointDO();
        data.setId(3L);
        AgentCheckpointBO mapped = new AgentCheckpointBO();
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(data);
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(data));
        doAnswer(
                        invocation -> {
                            ((AgentCheckpointDO) invocation.getArgument(0)).setId(3L);
                            return 1;
                        })
                .when(mapper)
                .insertSelective(any(AgentCheckpointDO.class));
        try (var conversion = mockStatic(MapstructUtils.class)) {
            conversion
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AgentCheckpointBO.class),
                                            eq(AgentCheckpointDO.class)))
                    .thenReturn(data);
            conversion
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AgentCheckpointDO.class),
                                            eq(AgentCheckpointBO.class)))
                    .thenReturn(mapped);
            conversion
                    .when(() -> MapstructUtils.convert(anyList(), eq(AgentCheckpointBO.class)))
                    .thenReturn(List.of(mapped));
            repository.insert(TENANT, checkpoint);
            assertEquals(3L, checkpoint.getId());
            assertSame(mapped, repository.selectByCheckpointId(TENANT, "checkpoint"));
            assertSame(mapped, repository.selectLatestByExecutionId(TENANT, "execution"));
            assertEquals(1, repository.listByExecutionId(TENANT, "execution").size());
            repository.deleteByCheckpointId(TENANT, "checkpoint");
            repository.deleteByExecutionId(TENANT, "execution");
            verify(mapper, times(2)).deleteByQuery(any(QueryWrapper.class));
            assertThrows(IllegalArgumentException.class, () -> repository.insert(null, checkpoint));
            assertThrows(IllegalArgumentException.class, () -> repository.insert(TENANT, null));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> repository.listByExecutionId(null, "execution"));
        }
    }

    private static void inject(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
