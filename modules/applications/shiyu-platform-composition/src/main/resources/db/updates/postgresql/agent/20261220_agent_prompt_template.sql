-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/agent/shiyu-agent-implementation/src/main/resources/db/updates/agent/20261220_agent_prompt_template.sql

-- agent 域提示词模板落库：PromptService 由内存改为 AGENT_PROMPT_TEMPLATE 表，
-- 存量库靠本幂等增补建表（全新安装已含于 16_ai_runtime.sql 基线），不 bump 基线版本。
CREATE TABLE IF NOT EXISTS AGENT_PROMPT_TEMPLATE (
    ID VARCHAR(64) NOT NULL,
    TENANT_ID BIGINT NOT NULL,
    OWNER_USER_ID BIGINT NOT NULL,
    NAME VARCHAR(255),
    TEMPLATE TEXT,
    VARIABLES_JSON TEXT NOT NULL,
    STATUS VARCHAR(24) NOT NULL,
    CREATED_AT TIMESTAMP NOT NULL,
    UPDATED_AT TIMESTAMP NOT NULL,
    CONSTRAINT PK_AGENT_PROMPT_TEMPLATE PRIMARY KEY (ID)
);
CREATE INDEX IF NOT EXISTS IDX_AGENT_PROMPT_TEMPLATE_OWNER ON AGENT_PROMPT_TEMPLATE(TENANT_ID, OWNER_USER_ID, STATUS);
