-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/agent/shiyu-agent-implementation/src/main/resources/db/updates/agent/20261222_seed_agent_default_model.sql

-- 种子 Agent 不再写死 DeepSeek 平台/模型：部署环境未配置 DeepSeek 凭据时调试执行必然失败。
-- 改为 platform=default 且不指定模型，由 ChatEngine 解析租户默认平台与平台默认模型
-- （与教育节点一致）。仅改写系统种子行，用户自建/已改创建者的图不动；条件 UPDATE 幂等。

UPDATE agent_version
SET graph_config = REPLACE(graph_config, '"platform":"DEEPSEEK","modelName":"deepseek-flash"', '"platform":"default"')
WHERE tenant_id = 1 AND create_by = 'system'
  AND graph_config LIKE '%"platform":"DEEPSEEK","modelName":"deepseek-flash"%';

UPDATE ai_app_version
SET config_json = REPLACE(config_json, '"platform":"DEEPSEEK","model":"deepseek-flash"', '"platform":"default"')
WHERE tenant_id = 1
  AND id IN ('edu-tutor-v1', 'knowledge-qa-v1')
  AND config_json LIKE '%"platform":"DEEPSEEK","model":"deepseek-flash"%';

UPDATE agent_def
SET description = REPLACE(description, '（使用 DeepSeek deepseek-flash 模型）', '（使用默认平台模型）')
WHERE tenant_id = 1 AND create_by = 'system'
  AND description LIKE '%（使用 DeepSeek deepseek-flash 模型）%';
