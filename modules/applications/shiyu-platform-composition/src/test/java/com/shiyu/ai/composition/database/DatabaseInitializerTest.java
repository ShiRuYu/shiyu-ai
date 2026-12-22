package com.shiyu.ai.composition.database;

import com.shiyu.ai.education.implementation.database.EducationDatabaseBaselineContributor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

/**
 * 验证数据初始化：不做版本检测，每次启动幂等执行建表/种子/增补；空库完整建好、重启复用已有数据
 * 且不覆盖用户改动、缺失表与种子行补回、未知遗留表保留、种子与旧数据不兼容时失败并提示手动删库。
 */
class DatabaseInitializerTest {

    @Test
    void seedAgentsUseDefaultPlatformAndLegacyDeepSeekGraphsAreRewritten() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        String deepSeek = "\"platform\":\"DEEPSEEK\",\"modelName\":\"deepseek-flash\"";
        String defaultPlatform = "\"platform\":\"default\"";
        // 种子 Agent 不写死平台/模型，走租户默认平台与平台默认模型。
        assertEquals(0, scalar(dataSource,
                "SELECT COUNT(*) FROM AGENT_VERSION WHERE GRAPH_CONFIG LIKE '%" + deepSeek + "%'"));
        assertEquals(11, scalar(dataSource,
                "SELECT COUNT(*) FROM AGENT_DEF WHERE ID BETWEEN 1 AND 11 "
                        + "AND DESCRIPTION LIKE '%使用默认平台模型%'"));
        // 模拟存量库：系统种子图仍写死 DeepSeek，用户改过创建者的图不应被改写。
        execute(dataSource, "UPDATE AGENT_VERSION SET GRAPH_CONFIG=REPLACE(GRAPH_CONFIG, '"
                + defaultPlatform + "', '" + deepSeek + "') WHERE ID IN (3, 4, 5)");
        execute(dataSource, "UPDATE AGENT_VERSION SET CREATE_BY='team' WHERE ID=5");

        initializer.initialize();
        initializer.initialize();

        assertEquals(2, scalar(dataSource,
                "SELECT COUNT(*) FROM AGENT_VERSION WHERE ID IN (3, 4) "
                        + "AND GRAPH_CONFIG LIKE '%" + defaultPlatform + "%' "
                        + "AND GRAPH_CONFIG NOT LIKE '%deepseek-flash%'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AGENT_VERSION WHERE ID=5 AND CREATE_BY='team' "
                        + "AND GRAPH_CONFIG LIKE '%" + deepSeek + "%'"));
    }

    @Test
    void backfillsMissingPublishedSampleAppsWithoutReplacingExistingVersions() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        execute(dataSource, "DELETE FROM AI_APP_VERSION WHERE ID='edu-tutor-v1'");
        execute(dataSource, "DELETE FROM AI_APP WHERE ID='edu-tutor-app'");
        execute(dataSource, "UPDATE AI_APP_VERSION "
                + "SET CONFIG_JSON='{\"agentId\":\"custom-agent\"}' "
                + "WHERE ID='knowledge-qa-v1'");
        execute(dataSource, "UPDATE AI_APP SET OWNER_USER_ID=1 "
                + "WHERE ID='knowledge-qa-app'");

        initializer.initialize();
        initializer.initialize();

        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AI_APP WHERE ID='edu-tutor-app' "
                        + "AND PUBLISHED_VERSION_ID='edu-tutor-v1' AND OWNER_USER_ID=2"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AI_APP WHERE ID='knowledge-qa-app' "
                        + "AND PUBLISHED_VERSION_ID='knowledge-qa-v1' AND OWNER_USER_ID=2"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AI_APP_VERSION WHERE ID='edu-tutor-v1' "
                        + "AND CONFIG_JSON LIKE '%\"platform\":\"default\"%'" 
                        + " AND CONFIG_JSON NOT LIKE '%deepseek-flash%'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AI_APP_VERSION WHERE ID='knowledge-qa-v1' "
                        + "AND CONFIG_JSON='{\"agentId\":\"custom-agent\"}'"));
    }

    @Test
    void upgradesOnlyUnmodifiedSeededDeepSeekModels() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        try (Connection connection = dataSource.getConnection();
                Statement sql = connection.createStatement()) {
            sql.executeUpdate("UPDATE MODEL_AI_MODEL SET MODEL_NAME='deepseek-v4-flash', "
                    + "DISPLAY_NAME='DeepSeek V4 Flash' WHERE ID=4");
            sql.executeUpdate("UPDATE MODEL_AI_MODEL SET MODEL_NAME='deepseek-reasoner', "
                    + "DISPLAY_NAME='DeepSeek Reasoner' WHERE ID=5");
            sql.executeUpdate("UPDATE MODEL_AI_PLATFORM SET AVAILABLE_MODELS="
                    + "'[\"deepseek-v4-flash\",\"deepseek-reasoner\"]' WHERE ID=2");
            sql.executeUpdate("UPDATE MODEL_AI_MODEL SET MODEL_NAME='team-custom' WHERE ID=6");
        }

        initializer.initialize();
        initializer.initialize();

        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM MODEL_AI_MODEL WHERE ID=4 AND MODEL_NAME='deepseek-flash'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM MODEL_AI_MODEL WHERE ID=5 AND MODEL_NAME='deepseek-v4-pro'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM MODEL_AI_PLATFORM WHERE ID=2 AND "
                        + "AVAILABLE_MODELS='[\"deepseek-flash\",\"deepseek-v4-pro\"]'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM MODEL_AI_MODEL WHERE ID=6 AND MODEL_NAME='team-custom'"));
    }

    @Test
    void freshBaselineCanServeModuleProtectedRequestsWithoutRestart() throws Exception {
        DataSource dataSource = newDataSource();
        newInitializer(dataSource).initialize();

        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME='AUTH_TENANT_MODULE'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_TENANT_MODULE "
                        + "WHERE TENANT_ID=1 AND MODULE_ID='education' AND STATUS=1"));
    }

    @Test
    void upgradesExistingBaselineWithExamAttemptTables() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        try (Connection connection = dataSource.getConnection();
                Statement sql = connection.createStatement()) {
            sql.executeUpdate("DROP TABLE EDU_EXAM_ATTEMPT_QUESTION");
            sql.executeUpdate("DROP TABLE EDU_EXAM_ATTEMPT");
        }
        initializer.initialize();
        initializer.initialize();
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME='EDU_EXAM_ATTEMPT'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME='EDU_EXAM_ATTEMPT_QUESTION'"));
        assertEquals(3, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_AUTH_CODE G "
                        + "JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "WHERE C.CODE='edu:exam:take' AND G.TENANT_ID=1"));
    }

    @Test
    void upgradesExistingAgentExecutionTableWithCheckpointPointer() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        try (Connection connection = dataSource.getConnection();
                Statement sql = connection.createStatement()) {
            sql.executeUpdate("ALTER TABLE AGENT_EXECUTION DROP COLUMN LAST_CHECKPOINT_ID");
        }

        initializer.initialize();
        initializer.initialize();

        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                        + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME='AGENT_EXECUTION' "
                        + "AND COLUMN_NAME='LAST_CHECKPOINT_ID'"));
    }

    @Test
    void upgradesExistingBaselineWithPlatformPermissionWithoutOverwritingDisabledGrants() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        try (Connection connection = dataSource.getConnection(); Statement sql = connection.createStatement()) {
            sql.executeUpdate("DELETE FROM AUTH_ROLE_SCOPE_AUTH_CODE WHERE AUTH_CODE_ID=119");
            sql.executeUpdate("DELETE FROM AUTH_TENANT_AUTH_CODE WHERE AUTH_CODE_ID=119");
            sql.executeUpdate("DELETE FROM AUTH_AUTH_CODE WHERE CODE='platform:usage:read'");
        }
        initializer.initialize();
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_AUTH_CODE WHERE CODE='platform:usage:read'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_AUTH_CODE G JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "JOIN AUTH_ROLE R ON R.ID=G.ROLE_ID WHERE C.CODE='platform:usage:read' "
                        + "AND G.TENANT_ID=1 AND R.TENANT_ID=1 AND R.CODE='super'"));
        assertEquals(0, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_AUTH_CODE G JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "JOIN AUTH_ROLE R ON R.ID=G.ROLE_ID WHERE C.CODE='platform:usage:read' "
                        + "AND (G.TENANT_ID<>1 OR R.CODE<>'super')"));
        try (Connection connection = dataSource.getConnection(); Statement sql = connection.createStatement()) {
            sql.executeUpdate("UPDATE AUTH_ROLE_SCOPE_AUTH_CODE SET STATUS=0 WHERE AUTH_CODE_ID IN "
                    + "(SELECT ID FROM AUTH_AUTH_CODE WHERE CODE='platform:usage:read')");
        }
        initializer.initialize();
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_AUTH_CODE WHERE CODE='platform:usage:read'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_AUTH_CODE G JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "WHERE C.CODE='platform:usage:read' AND G.STATUS=0"));
    }

    @Test
    void upgradesExistingBaselineWithPermissionAlignment() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        try (Connection connection = dataSource.getConnection(); Statement sql = connection.createStatement()) {
            sql.executeUpdate("DELETE FROM AUTH_ROLE_SCOPE_AUTH_CODE WHERE AUTH_CODE_ID IN "
                    + "(SELECT ID FROM AUTH_AUTH_CODE WHERE CODE IN "
                    + "('model:admin','agent:intent:edit','plugin:market'))");
            sql.executeUpdate("DELETE FROM AUTH_TENANT_AUTH_CODE WHERE AUTH_CODE_ID IN "
                    + "(SELECT ID FROM AUTH_AUTH_CODE WHERE CODE IN "
                    + "('model:admin','agent:intent:edit','plugin:market'))");
            sql.executeUpdate("DELETE FROM AUTH_AUTH_CODE WHERE CODE IN "
                    + "('model:admin','agent:intent:edit','plugin:market')");
        }

        initializer.initialize();

        assertEquals(3, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_AUTH_CODE WHERE CODE IN "
                        + "('model:admin','agent:intent:edit','plugin:market')"));
        assertEquals(6, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_AUTH_CODE G JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "JOIN AUTH_ROLE R ON R.ID=G.ROLE_ID WHERE C.CODE IN "
                        + "('model:admin','agent:intent:edit','plugin:market') "
                        + "AND G.TENANT_ID=1 AND R.TENANT_ID=1 AND R.CODE IN ('super','admin')"));
        assertEquals(3, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_TENANT_AUTH_CODE G JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "WHERE C.CODE IN ('model:admin','agent:intent:edit','plugin:market') AND G.TENANT_ID=1"));

        initializer.initialize();
        assertEquals(3, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_AUTH_CODE WHERE CODE IN "
                        + "('model:admin','agent:intent:edit','plugin:market')"));
        long maximumPermissionId = scalar(dataSource, "SELECT MAX(ID) FROM AUTH_AUTH_CODE");
        execute(dataSource,
                "INSERT INTO AUTH_AUTH_CODE (CODE, NAME, STATUS, DEL_FLAG, CREATE_BY, UPDATE_BY) "
                        + "VALUES ('test:identity-after-update', 'test', 1, 0, 'test', 'test')");
        assertTrue(scalar(dataSource,
                "SELECT ID FROM AUTH_AUTH_CODE WHERE CODE='test:identity-after-update'")
                > maximumPermissionId);
    }

    @Test
    void installsEducationIntoExistingPlatformDatabaseOnRestart() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer platformInitializer =
                new DatabaseInitializer(Map.of("agent", dataSource), new StaticApplicationContext());
        platformInitializer.initialize();
        assertEquals(0, scalar(dataSource,
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME LIKE 'EDU_%'"));

        // 不做版本检测：启用 education 后重启即补建教育表与种子，已有平台数据复用。
        newInitializer(dataSource).initialize();

        assertTrue(scalar(dataSource,
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME LIKE 'EDU_%'") > 0);
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM EDU_STUDENT WHERE NAME='示例学生'"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_USER WHERE USERNAME='admin'"));
    }

    @Test
    void platformCompositionDoesNotContainEducationBaseline() {
        DatabaseInitializer platformInitializer =
                new DatabaseInitializer(Map.of(), new StaticApplicationContext());

        assertTrue(
                platformInitializer.schemaResources().stream()
                        .noneMatch(resource -> resource.contains("education")));
        assertTrue(
                platformInitializer.seedResources().stream()
                        .noneMatch(resource -> resource.contains("education")));
    }

    private static final Set<String> SEEDED_TABLES =
            Set.of(
                    "COMMON_DICT",
                    "AUTH_AUTH_CODE",
                    "AUTH_MENU",
                    "AUTH_ROLE",
                    "AUTH_ROLE_SCOPE_AUTH_CODE",
                    "AUTH_ROLE_SCOPE_MENU",
                    "AUTH_TENANT",
                    "AUTH_TENANT_MODULE",
                    "AUTH_TENANT_AUTH_CODE",
                    "AUTH_TENANT_MENU",
                    "AUTH_USER",
                    "AUTH_USER_SCOPE_ROLE",
                    "KNOWLEDGE_SPACE_MEMBER",
                    "MODEL_AI_MODEL",
                    "MODEL_AI_PLATFORM",
                    "AGENT_DEF",
                    "AGENT_INTENT_DEF",
                    "AI_APP",
                    "AI_APP_VERSION",
                    "AGENT_VERSION",
                    "KNOWLEDGE_DIFFICULTY_SCALE",
                    "KNOWLEDGE_DIFFICULTY_SCALE_LEVEL",
                    "KNOWLEDGE_SPACE",
                    "KNOWLEDGE_BASE",
                    "KNOWLEDGE_DOCUMENT",
                    "KNOWLEDGE_DOCUMENT_VERSION",
                    "KNOWLEDGE_DOC_RELATION",
                    "VECTOR_KNOWLEDGE_CHUNK",
                    "EDU_SUBJECT",
                    "EDU_STUDENT",
                    "EDU_QUESTION",
                    "EDU_EXAM",
                    "EDU_EXAM_SECTION",
                    "EDU_EXAM_QUESTION",
                    "EDU_STUDY_RECORD",
                    "EDU_ABILITY",
                    "EDU_REVIEW_TASK",
                    "EDU_STUDY_PLAN",
                    "EDU_STUDY_PLAN_ITEM",
                    "EDU_WRONG_QUESTION",
                    "EDU_ACHIEVEMENT",
                    "EDU_TEXTBOOK",
                    "EDU_CHAPTER",
                    "EDU_KNOWLEDGE_TEXTBOOK",
                    "EDU_TEACHER",
                    "EDU_COURSE",
                    "EDU_COURSE_CHAPTER",
                    "EDU_COURSE_SECTION",
                    "EDU_COURSE_KNOWLEDGE",
                    "EDU_RESOURCE",
                    "EDU_RESOURCE_KNOWLEDGE",
                    "EDU_QUESTION_KNOWLEDGE",
                    "KNOWLEDGE_INGESTION_JOB",
                    "KNOWLEDGE_AUDIT_LOG",
                    "KNOWLEDGE_EVALUATION_CASE",
                    "CHAT_CONVERSATION",
                    "CHAT_MESSAGE",
                    "CHAT_GENERATION_RUN",
                    "GOVERNANCE_USAGE_RECORD",
                    "MEMORY_ENTITY",
                    "MEMORY_EVENT",
                    "MEMORY_EDGE",
                    "MEMORY_CONSOLIDATION_JOB",
                    "PLUGIN_MARKET_ENTRY");

    @Test
    void installsCompleteBaselineAndReusesDataOnSecondRun() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);

        initializer.initialize();

        // 无版本标记表；含 2026-12-20 新增的 AGENT_PROMPT_TEMPLATE 表。
        assertEquals(
                95,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                                + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_TYPE='BASE TABLE'"));
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                                + "WHERE TABLE_SCHEMA='PUBLIC'"
                                + " AND TABLE_NAME='COMMON_SCHEMA_BASELINE'"));

        assertEquals(18, scalar(dataSource, "SELECT COUNT(*) FROM COMMON_DICT"));
        assertEquals(
                1, scalar(dataSource, "SELECT COUNT(*) FROM COMMON_DICT WHERE REMARK='美国纽约时区'"));
        assertEquals(1, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_TENANT"));
        assertEquals(1, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_TENANT WHERE NAME='默认租户'"));
        assertEquals(
                1, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_USER WHERE USERNAME='admin'"));
        assertEquals(3, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_ROLE"));
        assertEquals(39, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_MENU")); // 39 = 38 + 教育考试菜单 2055
        // 117 = 116 个原有权限码 + P0-6 新增的 file:download（ID 123）；角色授权 234 = 232 + 该码的 2 条授权。
        assertEquals(117, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_AUTH_CODE"));
        assertEquals(39, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_TENANT_MENU"));
        assertEquals(117, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_TENANT_AUTH_CODE"));
        assertTrue(scalar(dataSource, "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_MENU") >= 99);
        assertEquals(234, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_AUTH_CODE"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_AUTH_CODE WHERE CODE='plugin:market'"));
        assertEquals(2, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_ROLE_SCOPE_AUTH_CODE G JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "WHERE C.CODE='plugin:market' AND G.TENANT_ID=1 AND G.STATUS=1 AND G.DEL_FLAG=0"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_TENANT_AUTH_CODE G JOIN AUTH_AUTH_CODE C ON C.ID=G.AUTH_CODE_ID "
                        + "WHERE C.CODE='plugin:market' AND G.TENANT_ID=1 AND G.STATUS=1"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_USER_SCOPE_ROLE usr "
                                + "JOIN AUTH_USER u ON u.ID=usr.USER_ID "
                                + "JOIN AUTH_ROLE r ON r.ID=usr.ROLE_ID "
                                + "WHERE u.USERNAME='admin' AND r.CODE='super'"));

        assertEquals(4, scalar(dataSource, "SELECT COUNT(*) FROM MODEL_AI_PLATFORM"));
        assertEquals(
                4,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM MODEL_AI_PLATFORM WHERE"
                                + " ADAPTER_TYPE='OPENAI_COMPATIBLE'"));
        assertEquals(9, scalar(dataSource, "SELECT COUNT(*) FROM MODEL_AI_MODEL"));
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                                + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME IN ('AGENT_AI_"
                                + "PLATFORM','AGENT_AI_"
                                + "MODEL')"));
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                                + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME LIKE 'RECORD_%'"));
        assertEquals(11, scalar(dataSource, "SELECT COUNT(*) FROM AGENT_DEF"));
        assertEquals(11, scalar(dataSource, "SELECT COUNT(*) FROM AGENT_VERSION"));
        assertEquals(1, scalar(dataSource, "SELECT COUNT(*) FROM KNOWLEDGE_DIFFICULTY_SCALE"));
        assertEquals(
                5, scalar(dataSource, "SELECT COUNT(*) FROM KNOWLEDGE_DIFFICULTY_SCALE_LEVEL"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM KNOWLEDGE_SPACE WHERE CODE='DEMO_EDU_MATH'"));
        // 种子教育空间须有管理员成员行，否则编辑保存的成员替换会被拒绝。
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM KNOWLEDGE_SPACE_MEMBER WHERE SPACE_ID=1"
                                + " AND PRINCIPAL_TYPE='USER' AND PRINCIPAL_ID=2"
                                + " AND SPACE_ROLE='ADMIN'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM KNOWLEDGE_BASE WHERE CODE='MATH_LINEAR_EQUATION'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM VECTOR_KNOWLEDGE_CHUNK WHERE DOCUMENT_ID=1001 AND"
                                + " EMBEDDING_DIMENSION=1536"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_STUDENT WHERE NAME='示例学生' AND GRADE=7"));
        assertEquals(
                1,
                scalar(dataSource, "SELECT COUNT(*) FROM EDU_QUESTION WHERE TAGS LIKE '%一元一次方程%'"));
        assertEquals(
                2, scalar(dataSource, "SELECT COUNT(*) FROM EDU_STUDY_RECORD WHERE STUDENT_ID=1"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_STUDY_PLAN WHERE STUDENT_ID=1 AND STATUS=0"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_REVIEW_TASK WHERE STUDENT_ID=1 AND STATUS=0"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_WRONG_QUESTION WHERE QUESTION_ID=1 AND"
                                + " STUDENT_ANSWER='C'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_ACHIEVEMENT WHERE CODE='ALGEBRA_FOUNDATION'"));
        assertEquals(
                1,
                scalar(dataSource, "SELECT COUNT(*) FROM EDU_TEXTBOOK WHERE ISBN='9787107335661'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_TEACHER WHERE TEACHER_NO='T-2026-001'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_EXAM WHERE ID=1 AND TEACHER_ID=1 AND"
                                + " SUBJECT_CODE='MATH'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_COURSE WHERE ID=1 AND TEACHER_ID=1 AND"
                                + " TEXTBOOK_ID=1"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_COURSE_KNOWLEDGE WHERE COURSE_ID=1 AND"
                                + " KNOWLEDGE_ID=1001"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_RESOURCE WHERE TYPE='VIDEO' AND"
                                + " SUBJECT_CODE='MATH'"));
        assertEquals(
                1,
                scalar(dataSource, "SELECT COUNT(*) FROM EDU_RESOURCE WHERE ID=2 AND TYPE='PDF'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_RESOURCE_KNOWLEDGE WHERE RESOURCE_ID=1 AND"
                                + " KNOWLEDGE_ID=1001"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AI_APP WHERE ID='edu-tutor-app' AND"
                                + " STATUS='PUBLISHED'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AI_APP_VERSION WHERE ID='edu-tutor-v1' AND"
                                + " APP_ID='edu-tutor-app' AND CONFIG_JSON LIKE"
                                + " '%\"platform\":\"default\"%'" 
                                + " AND CONFIG_JSON NOT LIKE '%deepseek-flash%'"));
        assertEquals(2, scalar(dataSource, "SELECT COUNT(*) FROM AI_APP WHERE STATUS='PUBLISHED'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AI_APP_VERSION WHERE ID='knowledge-qa-v1' AND"
                                + " CONFIG_JSON LIKE '%rag-knowledge-agent%' AND CONFIG_JSON LIKE"
                                + " '%HYBRID%'"));
        assertEquals(
                2,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AI_APP_VERSION WHERE STATUS='PUBLISHED' AND"
                            + " CONFIG_JSON LIKE '%module%' AND CONFIG_JSON LIKE '%platform%' AND"
                            + " CONFIG_JSON LIKE '%agentId%'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM EDU_QUESTION_KNOWLEDGE WHERE QUESTION_ID=1 AND"
                                + " KNOWLEDGE_ID=1001"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM CHAT_MESSAGE WHERE ROLE='ASSISTANT' AND CONTENT LIKE"
                                + " '%购物%'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM CHAT_CONVERSATION WHERE"
                                + " ID='demo-conversation-knowledge-20260908' AND"
                                + " SCENE_TYPE='KNOWLEDGE_QA'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM KNOWLEDGE_INGESTION_JOB WHERE"
                                + " JOB_KEY='demo-document-1001-v1' AND JOB_STATUS='SUCCEEDED' AND"
                                + " STAGE='INDEXED'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM KNOWLEDGE_AUDIT_LOG WHERE RESOURCE_ID=1001 AND"
                                + " ACTION='INGESTION_COMPLETED'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM KNOWLEDGE_EVALUATION_CASE WHERE SPACE_ID=1 AND"
                                + " EXPECTED_DOC_IDS='[1001]'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM GOVERNANCE_USAGE_RECORD WHERE"
                                + " ID='demo-usage-20260908-002' AND"
                                + " SOURCE_ID='demo-generation-knowledge-20260908-001'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM GOVERNANCE_USAGE_RECORD WHERE INPUT_TOKENS=842 AND"
                                + " EXT_INFO LIKE '%deepseek-flash%'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM PLUGIN_MARKET_ENTRY WHERE ID='edu-calculator' AND"
                                + " ENABLED=FALSE"));
        assertEquals(8, scalar(dataSource, "SELECT COUNT(*) FROM AGENT_INTENT_DEF"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AGENT_INTENT_DEF "
                                + "WHERE NAME='闲聊' AND DESCRIPTION='日常闲聊对话'"));
        assertTrue(
                scalar(
                                dataSource,
                                "SELECT COUNT(*) FROM AGENT_VERSION WHERE GRAPH_CONFIG LIKE"
                                        + " '%scoreThreshold%'")
                        > 0);
        assertTrue(
                scalar(
                                dataSource,
                                "SELECT COUNT(*) FROM AGENT_VERSION WHERE GRAPH_CONFIG LIKE"
                                        + " '%spaceIds%[1]%'")
                        >= 3);
        assertTrue(
                scalar(
                                dataSource,
                                "SELECT COUNT(*) FROM AGENT_VERSION WHERE GRAPH_CONFIG LIKE"
                                        + " '%sourceTypes%DOCUMENT%'")
                        >= 2);
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AGENT_VERSION WHERE GRAPH_CONFIG LIKE"
                                + " '%similarityThreshold%'"));

        assertInformationArchitecture(dataSource);

        assertAllNonSeedTablesEmpty(dataSource);

        execute(
                dataSource,
                "INSERT INTO GOVERNANCE_USAGE_RECORD"
                    + " (ID,TENANT_ID,USER_ID,CORRELATION_ID,SOURCE_TYPE,SOURCE_ID,INPUT_TOKENS,OUTPUT_TOKENS,COST,OCCURRED_AT)"
                    + " VALUES"
                    + " ('usage-1',1,1,'trace-1','MODEL_INVOCATION','call-42',10,2,0.01,CURRENT_TIMESTAMP)");
        assertThrows(
                Exception.class,
                () ->
                        execute(
                                dataSource,
                                "INSERT INTO GOVERNANCE_USAGE_RECORD"
                                    + " (ID,TENANT_ID,USER_ID,CORRELATION_ID,SOURCE_TYPE,SOURCE_ID,INPUT_TOKENS,OUTPUT_TOKENS,COST,OCCURRED_AT)"
                                    + " VALUES"
                                    + " ('usage-2',1,1,'trace-2','MODEL_INVOCATION','call-42',10,2,0.01,CURRENT_TIMESTAMP)"));
        assertThrows(
                Exception.class,
                () ->
                        execute(
                                dataSource,
                                "INSERT INTO GOVERNANCE_USAGE_RECORD"
                                    + " (ID,TENANT_ID,USER_ID,CORRELATION_ID,SOURCE_TYPE,SOURCE_ID,INPUT_TOKENS,OUTPUT_TOKENS,COST,OCCURRED_AT)"
                                    + " VALUES"
                                    + " ('usage-3',NULL,1,'trace-3','MODEL_INVOCATION','call-43',10,2,0.01,CURRENT_TIMESTAMP)"));

        execute(
                dataSource,
                "INSERT INTO EDU_STUDENT (ID,TENANT_ID,USER_ID,NAME,GRADE) "
                        + "VALUES (101,1,88,'tenant-one-student',7)");
        execute(
                dataSource,
                "INSERT INTO EDU_STUDENT (ID,TENANT_ID,USER_ID,NAME,GRADE) "
                        + "VALUES (102,2,88,'tenant-two-student',7)");
        assertThrows(
                Exception.class,
                () ->
                        execute(
                                dataSource,
                                "INSERT INTO EDU_STUDENT (ID,TENANT_ID,USER_ID,NAME,GRADE) "
                                        + "VALUES (103,1,88,'duplicate-in-tenant',7)"));
        assertThrows(
                Exception.class,
                () ->
                        execute(
                                dataSource,
                                "INSERT INTO EDU_STUDENT (ID,TENANT_ID,USER_ID,NAME,GRADE) "
                                        + "VALUES (104,NULL,99,'missing-tenant',7)"));

        // 重启重跑种子：用户改过的种子行不被覆盖，计数不重复增长。
        execute(dataSource, "UPDATE AUTH_TENANT SET NAME='用户改过的租户' WHERE ID=1");
        initializer.initialize();
        assertEquals(18, scalar(dataSource, "SELECT COUNT(*) FROM COMMON_DICT"));
        assertEquals(1, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_USER"));
        assertEquals(11, scalar(dataSource, "SELECT COUNT(*) FROM AGENT_VERSION"));
        assertEquals(1, scalar(dataSource,
                "SELECT COUNT(*) FROM AUTH_TENANT WHERE ID=1 AND NAME='用户改过的租户'"));
    }

    @Test
    void reusesExistingDataAndUnknownLegacyTablesOnRestart() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();

        execute(
                dataSource,
                "INSERT INTO COMMON_DICT"
                    + " (ID,DICT_TYPE,DICT_LABEL,DICT_VALUE,TENANT_ID,REMARK,CREATE_BY,UPDATE_BY)"
                    + " VALUES (9999,'reuse-check','保留业务数据','kept',1,'must survive restart',"
                    + "'test','test')");
        execute(dataSource, "CREATE TABLE RECORD_LEGACY_SENTINEL (ID BIGINT PRIMARY KEY)");
        execute(dataSource, "INSERT INTO RECORD_LEGACY_SENTINEL VALUES (1)");
        execute(
                dataSource,
                "CREATE TABLE SHIYU_EVENT_OUTBOX (EVENT_ID VARCHAR(64) PRIMARY KEY, PAYLOAD TEXT"
                        + " NOT NULL)");

        // 不做版本/schema 校验：未知遗留表与基础设施表原样保留，业务数据复用。
        assertDoesNotThrow(initializer::initialize);
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM COMMON_DICT WHERE ID=9999 AND DICT_VALUE='kept'"));
        assertEquals(1, scalar(dataSource, "SELECT COUNT(*) FROM RECORD_LEGACY_SENTINEL"));
        assertEquals(117, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_AUTH_CODE"));
    }

    @Test
    void recreatesMissingTablesAndSeedRowsOnRestart() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        execute(dataSource, "DROP TABLE GOVERNANCE_QUOTA_RESERVATION");
        execute(dataSource, "DELETE FROM AUTH_ROLE WHERE ID=3");

        initializer.initialize();

        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                                + "WHERE TABLE_SCHEMA='PUBLIC' "
                                + "AND TABLE_NAME='GOVERNANCE_QUOTA_RESERVATION'"));
        assertEquals(1, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_ROLE WHERE ID=3"));
    }

    @Test
    void doesNotValidateExistingSchemaColumns() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();
        execute(dataSource, "ALTER TABLE GOVERNANCE_QUOTA_TENANT DROP COLUMN TOKENS_RESERVED");
        execute(
                dataSource,
                "ALTER TABLE GOVERNANCE_QUOTA_RESERVATION DROP COLUMN RESERVED_ON_DATE");
        execute(
                dataSource,
                "ALTER TABLE CHAT_GENERATION_POSTPROCESSING DROP COLUMN CLAIM_TOKEN");

        // 不做版本/schema 检测：缺列不拒绝启动，出问题由用户手动删除旧数据。
        assertDoesNotThrow(initializer::initialize);
    }

    @Test
    void failsWithManualDeleteHintWhenSeedIsIncompatibleWithOldData() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer = newInitializer(dataSource);
        initializer.initialize();

        // 种子 INSERT 是位置式 VALUES，旧表缺列时无法执行：启动失败并提示手动删库，不自动修复。
        execute(dataSource, "ALTER TABLE MODEL_AI_PLATFORM DROP COLUMN ADAPTER_TYPE");

        IllegalStateException error =
                assertThrows(IllegalStateException.class, initializer::initialize);

        assertTrue(error.getMessage().contains("delete the old database manually"));
    }

    @Test
    void initializesNonEmptyDatabaseWithoutAnyMarker() throws Exception {
        DataSource dataSource = newDataSource();
        execute(dataSource, "CREATE TABLE LEGACY_TABLE(ID INTEGER PRIMARY KEY)");
        execute(dataSource, "INSERT INTO LEGACY_TABLE VALUES (1)");

        newInitializer(dataSource).initialize();

        assertEquals(1, scalar(dataSource, "SELECT COUNT(*) FROM LEGACY_TABLE"));
        assertEquals(
                1, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_USER WHERE USERNAME='admin'"));
    }

    @Test
    void doesNotDeleteObjectsAfterFailedInstall() throws Exception {
        DataSource dataSource = newDataSource();
        DatabaseInitializer initializer =
                new DatabaseInitializer(
                        Map.of("agent", dataSource), new StaticApplicationContext()) {
                    @Override
                    List<String> schemaResources() {
                        return java.util.stream.Stream.concat(
                                        super.schemaResources().stream(),
                                        java.util.stream.Stream.of(
                                                "classpath:db/baseline/h2/test/invalid.sql"))
                                .toList();
                    }
                };

        assertThrows(RuntimeException.class, initializer::initialize);
        assertTrue(
                scalar(
                                dataSource,
                                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                                        + "WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_TYPE='BASE TABLE'")
                        > 0);
    }

    private DatabaseInitializer newInitializer(DataSource dataSource) {
        return new DatabaseInitializer(
                Map.of("agent", dataSource),
                new StaticApplicationContext(),
                new com.shiyu.ai.common.mybatis.config.DatabaseInfrastructureProperties(),
                List.of(new EducationDatabaseBaselineContributor()));
    }

    private DataSource newDataSource() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(
                "jdbc:h2:mem:baseline_"
                        + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        return dataSource;
    }

    private void assertAllNonSeedTablesEmpty(DataSource dataSource) throws Exception {
        Set<String> tables = new HashSet<>();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE"
                                        + " TABLE_SCHEMA='PUBLIC' AND TABLE_TYPE='BASE TABLE'")) {
            while (resultSet.next()) {
                tables.add(resultSet.getString(1));
            }
        }
        tables.removeAll(SEEDED_TABLES);
        assertFalse(tables.isEmpty());
        for (String table : tables) {
            assertEquals(
                    0,
                    scalar(dataSource, "SELECT COUNT(*) FROM \"PUBLIC\".\"" + table + "\""),
                    () -> table + " should not contain demo seed data");
        }
    }

    private void assertInformationArchitecture(DataSource dataSource) throws Exception {
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM (SELECT CODE FROM AUTH_MENU WHERE CODE IS NOT NULL"
                                + " AND CODE <> '' GROUP BY CODE HAVING COUNT(*) > 1)"));
        assertEquals(
                8, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_MENU WHERE PARENT_ID IS NULL"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE ID=2010 AND PATH='/workspace' AND"
                                + " REDIRECT='/workspace/chat'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE ID=2020 AND PATH='/app-studio' AND"
                                + " REDIRECT='/app-studio/apps'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE ID=2030 AND PATH='/knowledge-center'"
                                + " AND REDIRECT='/knowledge-center/spaces'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE ID=2050 AND CODE='EducationCenter'"));
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE COMPONENT LIKE '%Workspace%'"));
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE NAME LIKE '%工作区%' OR DESCRIPTION LIKE"
                                + " '%工作区%'"));
        assertEquals(
                1, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_MENU WHERE ID=1 AND NAME='系统管理'"));
        assertEquals(
                1,
                scalar(dataSource, "SELECT COUNT(*) FROM AUTH_MENU WHERE ID=90 AND PARENT_ID=1"));
        assertEquals(5, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_MENU WHERE PARENT_ID=2050")); // 学习/练习/AI辅学/学习分析/考试
        assertEquals(5, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_MENU WHERE PARENT_ID=2030"));
        assertEquals(5, scalar(dataSource, "SELECT COUNT(*) FROM AUTH_MENU WHERE PARENT_ID=2020"));
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE ID IN"
                                + " (10,40,70,80,1500,1600,1610,1620,1630,1640)"));
        assertEquals(
                0,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE PATH LIKE '/agent/%' OR PATH LIKE"
                                + " '/knowledge/%' OR PATH LIKE '/dashboard/%'"));
        assertEquals(
                1,
                scalar(
                        dataSource,
                        "SELECT COUNT(*) FROM AUTH_MENU WHERE ID=2023 AND"
                                + " COMPONENT='feature:conversation.prompts'"));
    }

    private long scalar(DataSource dataSource, String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private void execute(DataSource dataSource, String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
