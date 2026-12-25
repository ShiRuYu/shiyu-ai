-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/tooling/shiyu-tooling-implementation/src/main/resources/db/updates/tooling/20261222_builtin_plugin_market.sql

UPDATE PLUGIN_MARKET_ENTRY SET SOURCE='builtin:edu-calculator', ENABLED=TRUE,
 MANIFEST='{"name":"教育计算器","description":"为数学练习提供安全的表达式计算工具","entrypoint":"com.shiyu.ai.tooling.implementation.plugin.builtin.EduCalculatorPlugin"}'
 WHERE ID='edu-calculator';
