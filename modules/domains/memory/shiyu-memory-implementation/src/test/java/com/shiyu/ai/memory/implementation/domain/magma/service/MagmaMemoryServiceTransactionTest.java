package com.shiyu.ai.memory.implementation.domain.magma.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.memory.contract.model.ConfirmationPolicy;
import com.shiyu.ai.memory.contract.model.IngestMemoryCommand;
import com.shiyu.ai.memory.contract.model.MemoryEdge;
import com.shiyu.ai.memory.contract.model.MemoryEvent;
import com.shiyu.ai.memory.contract.model.MemoryEventStatus;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessPolicy;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemorySemanticIndex;
import com.shiyu.ai.memory.implementation.persistence.repository.JdbcMagmaMemoryRepository;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 用真实 H2 验证 ingest 的事务边界：边写入失败时事件入库整体回滚，
 * 成功时事件与时序边一起提交。
 */
class MagmaMemoryServiceTransactionTest {
    private static final TenantId TENANT = new TenantId(7L);
    private static final Instant OCCURRED_AT = Instant.parse("2026-08-25T00:00:00Z");
    private static final MemoryAccessPolicy ALLOW_ALL =
            request -> true;

    private JdbcTemplate jdbc;
    private JdbcMagmaMemoryRepository repository;
    private DataSourceTransactionManager transactions;
    private MagmaMemoryService service;

    @BeforeEach
    void prepareDatabase() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:memory_tx_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(
                        new ClassPathResource("db/baseline/h2/schema/memory/12_memory_magma.sql"))
                .execute(dataSource);
        jdbc = new JdbcTemplate(dataSource);
        repository = new JdbcMagmaMemoryRepository(dataSource);
        transactions = new DataSourceTransactionManager(dataSource);
        service = serviceWith(repository);
        TenantScope.set(TENANT);
    }

    @AfterEach
    void clearTenantScope() {
        TenantScope.clear();
    }

    @Test
    void ingestRollsBackEventWhenEdgeInsertFails() {
        insertPreviousEvent();
        JdbcMagmaMemoryRepository failing = spy(repository);
        doThrow(new IllegalStateException("edge insert failed"))
                .when(failing)
                .insertEdge(any(MemoryEdge.class));

        assertThrows(
                IllegalStateException.class,
                () -> serviceWith(failing).ingest(command(ConfirmationPolicy.AUTO)));
        // 事件入库与时序边在同一个事务里：边失败，事件也不能留下。
        assertEquals(1, eventCount());
        assertEquals(0, edgeCount());
    }

    @Test
    void ingestCommitsEventAndTemporalEdgeTogether() {
        insertPreviousEvent();

        MemoryEvent created = service.ingest(command(ConfirmationPolicy.AUTO));

        assertEquals(2, eventCount());
        assertEquals(1, edgeCount());
        assertEquals(
                created.id(),
                jdbc.queryForObject(
                        "SELECT TARGET_NODE_ID FROM MEMORY_EDGE WHERE GRAPH_TYPE='TEMPORAL'",
                        String.class));
    }

    @Test
    void ingestWithoutTransactionBoundaryLeavesPartialState() {
        // 对照：不经过事务代理时，边失败后事件行已经提交——
        // 证明回滚测试本身能分辨有没有事务边界。
        insertPreviousEvent();
        JdbcMagmaMemoryRepository failing = spy(repository);
        doThrow(new IllegalStateException("edge insert failed"))
                .when(failing)
                .insertEdge(any(MemoryEdge.class));
        MagmaMemoryService raw =
                new MagmaMemoryService(failing, mock(MemorySemanticIndex.class), ALLOW_ALL);

        assertThrows(
                IllegalStateException.class, () -> raw.ingest(command(ConfirmationPolicy.AUTO)));
        assertEquals(2, eventCount());
        assertEquals(0, edgeCount());
    }


    @Test
    void confirmCannotReviveRevokedEvent() {
        insertEvent("revoked", MemoryEventStatus.REVOKED);

        assertThrows(
                IllegalStateException.class,
                () -> service.confirm(TENANT, "revoked", "USER", "7"));
        assertEquals("REVOKED", statusOf("revoked"));
    }

    @Test
    void confirmCandidateCommitsAndRefreshesIndexAfterCommit() {
        insertEvent("candidate", MemoryEventStatus.CANDIDATE);
        MemorySemanticIndex index = mock(MemorySemanticIndex.class);

        serviceWith(repository, index).confirm(TENANT, "candidate", "USER", "7");

        assertEquals("ACTIVE", statusOf("candidate"));
        verify(index).upsert(any(MemoryEvent.class));
    }

    @Test
    void revokeRollsBackStatusWhenEdgeDeactivationFails() {
        insertEvent("active", MemoryEventStatus.ACTIVE);
        JdbcMagmaMemoryRepository failing = spy(repository);
        doThrow(new IllegalStateException("edge update failed"))
                .when(failing)
                .deactivateEdgesForNode(TENANT, "active");
        MemorySemanticIndex index = mock(MemorySemanticIndex.class);

        assertThrows(
                IllegalStateException.class,
                () -> serviceWith(failing, index).revoke(TENANT, "active", "USER", "7"));
        // 状态 CAS 与边停用同一事务：边失败，状态回滚；索引删除在提交后，同样不执行。
        assertEquals("ACTIVE", statusOf("active"));
        verify(index, never()).delete(anyString());
    }

    @Test
    void supersedeCannotReplaceRevokedEventOrIngestReplacement() {
        insertEvent("revoked", MemoryEventStatus.REVOKED);

        assertThrows(
                IllegalStateException.class,
                () -> service.supersede(
                        TENANT, "revoked", command(ConfirmationPolicy.AUTO), "USER", "7"));
        assertEquals("REVOKED", statusOf("revoked"));
        assertEquals(1, eventCount());
    }

    private MagmaMemoryService serviceWith(JdbcMagmaMemoryRepository repo) {
        return serviceWith(repo, mock(MemorySemanticIndex.class));
    }

    private MagmaMemoryService serviceWith(
            JdbcMagmaMemoryRepository repo, MemorySemanticIndex index) {
        return transactional(new MagmaMemoryService(repo, index, ALLOW_ALL), transactions);
    }

    private void insertEvent(String id, MemoryEventStatus status) {
        Instant occurred = OCCURRED_AT.minusSeconds(60);
        repository.insertEvent(
                new MemoryEvent(
                        id,
                        TENANT,
                        "magma",
                        "USER",
                        "7",
                        "STUDY",
                        "progress",
                        occurred,
                        "conversation",
                        "source-1",
                        Map.of(),
                        1.0,
                        1.0,
                        status,
                        ConfirmationPolicy.AUTO,
                        occurred,
                        occurred));
    }

    private String statusOf(String id) {
        return jdbc.queryForObject(
                "SELECT STATUS FROM MEMORY_EVENT WHERE ID=?", String.class, id);
    }

    private void insertPreviousEvent() {
        Instant occurred = OCCURRED_AT.minusSeconds(60);
        repository.insertEvent(
                new MemoryEvent(
                        "previous",
                        TENANT,
                        "magma",
                        "USER",
                        "7",
                        "STUDY",
                        "progress",
                        occurred,
                        "conversation",
                        "source-1",
                        Map.of(),
                        1.0,
                        1.0,
                        MemoryEventStatus.ACTIVE,
                        ConfirmationPolicy.AUTO,
                        occurred,
                        occurred));
    }

    private int eventCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM MEMORY_EVENT", Integer.class);
    }

    private int edgeCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM MEMORY_EDGE", Integer.class);
    }

    private static IngestMemoryCommand command(ConfirmationPolicy policy) {
        return new IngestMemoryCommand(
                TENANT,
                "magma",
                "USER",
                "7",
                "STUDY",
                "progress",
                OCCURRED_AT,
                "conversation",
                "source-1",
                Map.of(),
                1.0,
                1.0,
                policy);
    }

    /**
     * 与 knowledge 模块测试相同的做法：用 TransactionInterceptor 手动给目标包一层代理，
     * 使方法上的 @Transactional 注解生效，等价于 Spring Boot 运行时的事务代理。
     */
    @SuppressWarnings("unchecked")
    private static <T> T transactional(T target, DataSourceTransactionManager manager) {
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxy.addAdvice(interceptor);
        return (T) proxy.getProxy();
    }
}
