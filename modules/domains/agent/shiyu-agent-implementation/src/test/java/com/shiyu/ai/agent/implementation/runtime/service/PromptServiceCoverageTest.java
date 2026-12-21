package com.shiyu.ai.agent.implementation.runtime.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.agent.implementation.persistence.runtime.JdbcPromptTemplateRepository;
import com.shiyu.ai.agent.implementation.runtime.model.PromptTemplate;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 验证 PromptService 落库持久化：模板写入 AGENT_PROMPT_TEMPLATE 后新服务实例可读
 * （重启不丢），按租户与所有者隔离，要求类型化租户身份，
 * 提取模板变量、预览缺失值（保留占位符外空白）并发布作用域模板。
 */
class PromptServiceCoverageTest {
    private JdbcTemplate jdbc;
    private PromptService service;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(
                "jdbc:h2:mem:prompt_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(
                    connection,
                    new ClassPathResource("db/baseline/h2/schema/agent/16_ai_runtime.sql"));
        }
        jdbc = new JdbcTemplate(dataSource);
        service = new PromptService(new JdbcPromptTemplateRepository(jdbc));
        TenantScope.set(new TenantId(1L));
    }

    @AfterEach
    void clearTenantScope() {
        TenantScope.clear();
    }

    @Test
    void promptCommandsRequireTypedTenantIdentity() {
        assertEquals(List.of(), service.list(new TenantId(1), 2L));
        assertThrows(NullPointerException.class, () -> service.list(null, 2L));
    }

    @Test
    void extractsVariablesPreviewsMissingValuesAndPublishesScopedTemplates() {
        PromptTemplate draft =
                service.create(
                        new TenantId(1L),
                        2L,
                        "Greeting",
                        "Hello {{ name }} / {{name}} {{user.id}}",
                        null);
        assertEquals(List.of("name", "user.id"), draft.variables());
        assertEquals(1, service.list(new TenantId(1L), 2L).size());
        assertEquals(0, service.list(new TenantId(1L), 3L).size());
        assertEquals(
                "Hello Ada / Ada ",
                service.preview(draft.template(), Map.of("name", "Ada")).content());
        assertEquals(List.of(), service.preview(null, null).variables());

        assertEquals("PUBLISHED", service.publish(draft.id(), new TenantId(1L), 2L).status());
        TenantScope.set(new TenantId(9L));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.publish(draft.id(), new TenantId(9L), 2L));
        assertEquals(0, service.list(new TenantId(9L), 2L).size());
        TenantScope.set(new TenantId(1L));
        PromptTemplate explicit =
                service.create(new TenantId(1L), 2L, "Explicit", "{{x}}", List.of("custom"));
        assertEquals(List.of("custom"), explicit.variables());
    }

    @Test
    void templatesSurviveNewServiceInstance() {
        PromptTemplate draft =
                service.create(new TenantId(1L), 2L, "Keep", "Hi {{name}}", null);
        service.publish(draft.id(), new TenantId(1L), 2L);

        PromptService restarted =
                new PromptService(new JdbcPromptTemplateRepository(jdbc));
        List<PromptTemplate> listed = restarted.list(new TenantId(1L), 2L);
        assertEquals(1, listed.size());
        assertEquals(draft.id(), listed.get(0).id());
        assertEquals("Keep", listed.get(0).name());
        assertEquals("Hi {{name}}", listed.get(0).template());
        assertEquals(List.of("name"), listed.get(0).variables());
        assertEquals("PUBLISHED", listed.get(0).status());
        // 落库时间戳精度截断到微秒，按秒级口径比对创建时间未漂移。
        assertEquals(
                draft.createdAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS),
                listed.get(0).createdAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
    }

    @Test
    void deleteRemovesOnlyOwnTemplate() {
        PromptTemplate draft =
                service.create(new TenantId(1L), 2L, "DeleteMe", "Hi", null);
        assertThrows(
                IllegalArgumentException.class,
                () -> service.delete(draft.id(), new TenantId(1L), 3L));
        service.delete(draft.id(), new TenantId(1L), 2L);
        assertEquals(0, service.list(new TenantId(1L), 2L).size());
    }

    @Test
    void previewPreservesWhitespaceAroundPlaceholders() {
        assertEquals(
                "a 1  b\n2\tc",
                service.preview("a {{x}}  b\n{{y}}\tc", Map.of("x", 1, "y", 2)).content());
        assertEquals(
                "1 2", service.preview("{{x}} {{y}}", Map.of("x", 1, "y", 2)).content());
    }
}
