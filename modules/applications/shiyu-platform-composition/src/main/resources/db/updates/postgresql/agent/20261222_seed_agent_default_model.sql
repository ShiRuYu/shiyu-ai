-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/agent/shiyu-agent-implementation/src/main/resources/db/updates/agent/20261222_seed_agent_default_model.sql

-- 种子 Agent 不再写死 DeepSeek 平台/模型：部署环境未配置 DeepSeek 凭据时调试执行必然失败。
-- 改为 platform=default 且不指定模型，由 ChatEngine 解析租户默认平台与平台默认模型
-- （与教育节点一致）。仅改写系统种子行，用户自建/已改创建者的图不动；条件 UPDATE 幂等。

UPDATE "agent_version"
SET "graph_config" = REPLACE("graph_config", '"platform":"DEEPSEEK","modelName":"deepseek-flash"', '"platform":"default"')
WHERE "tenant_id" = 1 AND "create_by" = 'system'
  AND "graph_config" LIKE '%"platform":"DEEPSEEK","modelName":"deepseek-flash"%';

UPDATE "ai_app_version"
SET "config_json" = REPLACE("config_json", '"platform":"DEEPSEEK","model":"deepseek-flash"', '"platform":"default"')
WHERE "tenant_id" = 1
  AND "id" IN ('edu-tutor-v1', 'knowledge-qa-v1')
  AND "config_json" LIKE '%"platform":"DEEPSEEK","model":"deepseek-flash"%';

UPDATE "agent_def"
SET "description" = REPLACE("description", '（使用 DeepSeek deepseek-flash 模型）', '（使用默认平台模型）')
WHERE "tenant_id" = 1 AND "create_by" = 'system'
  AND "description" LIKE '%（使用 DeepSeek deepseek-flash 模型）%';

-- 存量快照可能被重新序列化（键序/空格变化）或单独保留 model 覆盖，精确相邻匹配会漏改：
-- 分步去掉 deepseek-flash 模型覆盖并把 DEEPSEEK 平台改回 default（仅系统种子行/示例 App）。
UPDATE "agent_version"
SET "graph_config" = REPLACE(REPLACE(REPLACE(REPLACE("graph_config",
  ',"modelName":"deepseek-flash"', ''),
  '"modelName":"deepseek-flash",', ''),
  ',"modelName": "deepseek-flash"', ''),
  '"platform":"DEEPSEEK"', '"platform":"default"')
WHERE "tenant_id" = 1 AND "create_by" = 'system'
  AND "graph_config" LIKE '%deepseek-flash%';

UPDATE "agent_version"
SET "graph_config" = REPLACE("graph_config", '"platform": "DEEPSEEK"', '"platform": "default"')
WHERE "tenant_id" = 1 AND "create_by" = 'system'
  AND "graph_config" LIKE '%"platform": "DEEPSEEK"%';

UPDATE "ai_app_version"
SET "config_json" = REPLACE(REPLACE(REPLACE(REPLACE("config_json",
  ',"model":"deepseek-flash"', ''),
  '"model":"deepseek-flash",', ''),
  ',"model": "deepseek-flash"', ''),
  '"platform":"DEEPSEEK"', '"platform":"default"')
WHERE "tenant_id" = 1
  AND "id" IN ('edu-tutor-v1', 'knowledge-qa-v1')
  AND "config_json" LIKE '%deepseek-flash%';

UPDATE "ai_app_version"
SET "config_json" = REPLACE("config_json", '"platform": "DEEPSEEK"', '"platform": "default"')
WHERE "tenant_id" = 1
  AND "id" IN ('edu-tutor-v1', 'knowledge-qa-v1')
  AND "config_json" LIKE '%"platform": "DEEPSEEK"%';

-- 旧 tutor-bot 种子图 intent->RAG->EDUCATION_TEACH/PRACTICE/REVIEW 与节点入参不兼容：
-- teach/practice 需要 AbilityQueryNode 产出的 knowledge，review 需要 studentId/knowledgeId，
-- App 试运行必然在 teach 失败。整图换成 intent->RAG->LLM->output（仅系统种子版本）。
UPDATE "agent_version"
SET "graph_config" = '{"name":"tutor-graph","description":"辅导助手工作流程","startNode":"intent","endNode":"output","nodes":{"intent":{"nodeName":"意图识别","nodeType":"INTENT","enabled":true,"config":{"category":"EDUCATION"}},"knowledge":{"nodeName":"知识检索","nodeType":"RAG_RETRIEVAL","enabled":true,"config":{"spaceIds":[1],"sourceTypes":["DOCUMENT","KNOWLEDGE_ENTRY"],"retrievalMode":"HYBRID","topK":5,"scoreThreshold":0}},"llm":{"nodeName":"LLM生成","nodeType":"LLM_CALL","enabled":true,"config":{"platform":"default","temperature":0.7,"promptTemplate":"你是一位耐心的学科辅导老师。结合以下检索到的资料（如有）回答学生的问题，讲解通俗易懂，必要时给出例题。\n\n{context}\n\n学生问题: {query}"}},"output":{"nodeName":"输出格式化","nodeType":"OUTPUT_FORMAT","enabled":true,"config":{"outputFormat":"MARKDOWN"}}},"edges":{"intent":["knowledge"],"knowledge":["llm"],"llm":["output"]},"conditionalEdges":{}}'
WHERE "tenant_id" = 1 AND "create_by" = 'system'
  AND "agent_id" = 'tutor-bot' AND "version_number" = 'v1.0.0'
  AND "graph_config" LIKE '%EDUCATION_TEACH%';
