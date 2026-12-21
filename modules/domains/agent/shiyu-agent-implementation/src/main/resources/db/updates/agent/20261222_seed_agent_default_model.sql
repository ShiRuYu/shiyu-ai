-- 种子 Agent 不再写死 DeepSeek 平台/模型：部署环境未配置 DeepSeek 凭据时调试执行必然失败。
-- 改为 platform=default 且不指定模型，由 ChatEngine 解析租户默认平台与平台默认模型
-- （与教育节点一致）。仅改写系统种子行，用户自建/已改创建者的图不动；条件 UPDATE 幂等。

UPDATE "PUBLIC"."AGENT_VERSION"
SET "GRAPH_CONFIG" = REPLACE("GRAPH_CONFIG", '"platform":"DEEPSEEK","modelName":"deepseek-flash"', '"platform":"default"')
WHERE "TENANT_ID" = 1 AND "CREATE_BY" = 'system'
  AND "GRAPH_CONFIG" LIKE '%"platform":"DEEPSEEK","modelName":"deepseek-flash"%';

UPDATE "PUBLIC"."AI_APP_VERSION"
SET "CONFIG_JSON" = REPLACE("CONFIG_JSON", '"platform":"DEEPSEEK","model":"deepseek-flash"', '"platform":"default"')
WHERE "TENANT_ID" = 1
  AND "ID" IN ('edu-tutor-v1', 'knowledge-qa-v1')
  AND "CONFIG_JSON" LIKE '%"platform":"DEEPSEEK","model":"deepseek-flash"%';

UPDATE "PUBLIC"."AGENT_DEF"
SET "DESCRIPTION" = REPLACE("DESCRIPTION", '（使用 DeepSeek deepseek-flash 模型）', '（使用默认平台模型）')
WHERE "TENANT_ID" = 1 AND "CREATE_BY" = 'system'
  AND "DESCRIPTION" LIKE '%（使用 DeepSeek deepseek-flash 模型）%';
