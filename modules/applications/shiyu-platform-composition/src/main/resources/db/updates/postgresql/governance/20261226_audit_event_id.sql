-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/governance/shiyu-governance-implementation/src/main/resources/db/updates/governance/20261226_audit_event_id.sql

-- 审计幂等键：outbox/Kafka 至少一次投递重投时以信封 eventId 唯一索引去重，
-- 仓储冲突跳过。存量行 EVENT_ID 为空，唯一索引允许多个 NULL，不影响历史数据。
ALTER TABLE OBSERVATION_AUDIT_LOG ADD COLUMN IF NOT EXISTS EVENT_ID VARCHAR(128);
CREATE UNIQUE INDEX IF NOT EXISTS UK_OBSERVATION_AUDIT_EVENT_ID ON OBSERVATION_AUDIT_LOG(EVENT_ID);
