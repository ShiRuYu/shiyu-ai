package com.shiyu.ai.knowledge.implementation.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import com.mybatisflex.core.datasource.FlexDataSource;
import com.mybatisflex.core.mybatis.FlexConfiguration;
import com.mybatisflex.core.mybatis.FlexSqlSessionFactoryBuilder;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeMapper;

import org.apache.ibatis.mapping.Environment;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

/**
 * 用真实 H2 验证知识点关键词检索在数据库层过滤：仅返回名称或描述命中关键词、
 * 且属于当前租户与空间、状态正常的行；不命中、跨租户、跨空间、停用的行不返回。
 */
@SuppressWarnings({"rawtypes", "unchecked"})
class KnowledgeRepositorySearchH2Test {
    private static final TenantId TENANT = new TenantId(31);

    private JdbcTemplate jdbc;
    private KnowledgeRepositoryImpl repository;
    private MockedStatic<MapstructUtils> conversions;

    @BeforeEach
    void prepareDatabase() throws Exception {
        JdbcDataSource raw = new JdbcDataSource();
        raw.setURL("jdbc:h2:mem:knowledge_search_" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        FlexDataSource dataSource = new FlexDataSource("agent", raw);
        new ResourceDatabasePopulator(
                        new ClassPathResource(
                                "db/baseline/h2/schema/knowledge/06_knowledge.sql"))
                .execute(dataSource);
        jdbc = new JdbcTemplate(dataSource);
        FlexConfiguration configuration =
                new FlexConfiguration(
                        new Environment(
                                "agent", new SpringManagedTransactionFactory(), dataSource));
        var factory = new FlexSqlSessionFactoryBuilder().build(configuration);
        configuration.addMapper(KnowledgeMapper.class);
        SqlSessionTemplate session = new SqlSessionTemplate(factory);
        KnowledgeRepositoryImpl impl = new KnowledgeRepositoryImpl();
        Field field = KnowledgeRepositoryImpl.class.getDeclaredField("knowledgeMapper");
        field.setAccessible(true);
        field.set(impl, session.getMapper(KnowledgeMapper.class));
        repository = impl;
        conversions = mockStatic(MapstructUtils.class);
        conversions
                .when(() -> MapstructUtils.convert(any(List.class), any(Class.class)))
                .thenAnswer(
                        call ->
                                ((List<?>) call.getArgument(0))
                                        .stream()
                                        .map(value -> copy((KnowledgeDO) value))
                                        .toList());
        TenantScope.set(TENANT);
        jdbc.update(
                "INSERT INTO knowledge_base(id,code,name,description,tenant_id,space_id,status)"
                        + " VALUES"
                        + "(1,'k1','Linear Algebra','math notes',31,5,1),"
                        + "(2,'k2','Geometry','linear algebra reference',31,5,1),"
                        + "(3,'k3','History','ancient times',31,5,1),"
                        + "(4,'k4','Linear Algebra','other tenant',32,5,1),"
                        + "(5,'k5','Linear Algebra','other space',31,6,1),"
                        + "(6,'k6','Linear Algebra','disabled',31,5,0)");
    }

    @AfterEach
    void releaseContext() {
        TenantScope.clear();
        if (conversions != null) conversions.close();
    }

    @Test
    void searchFiltersByKeywordSpaceAndTenantInDatabase() {
        List<KnowledgeBO> hits = repository.searchBySpaceAndKeyword(TENANT, 5L, "Linear", 10);
        assertEquals(
                List.of(1L, 2L), hits.stream().map(KnowledgeBO::getId).toList());
        // 名称命中与描述命中都被返回；不命中、跨租户、跨空间、停用的行均不在内。
        assertEquals("Linear Algebra", hits.get(0).getName());
        assertEquals("linear algebra reference", hits.get(1).getDescription());
    }

    @Test
    void searchRespectsLimitAndBlankKeyword() {
        assertEquals(1, repository.searchBySpaceAndKeyword(TENANT, 5L, "Linear", 1).size());
        assertTrue(repository.searchBySpaceAndKeyword(TENANT, 5L, "  ", 10).isEmpty());
        assertTrue(repository.searchBySpaceAndKeyword(TENANT, 5L, "Linear", 0).isEmpty());
        assertTrue(repository.searchBySpaceAndKeyword(TENANT, 5L, "NoSuchKeyword", 10).isEmpty());
    }

    private static KnowledgeBO copy(KnowledgeDO data) {
        KnowledgeBO bo = new KnowledgeBO();
        bo.setId(data.getId());
        bo.setName(data.getName());
        bo.setDescription(data.getDescription());
        bo.setSpaceId(data.getSpaceId());
        bo.setTenantId(data.getTenantId());
        return bo;
    }
}
