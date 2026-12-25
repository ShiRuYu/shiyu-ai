-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/knowledge/shiyu-knowledge-implementation/src/main/resources/db/updates/knowledge/20261222_demo_space_admin_member.sql

-- 存量库补齐种子教育空间的管理员成员（种子 admin 用户 ID 2）。
-- 无成员行时，编辑空间保存的全量成员替换会被“至少需要一个管理员”拒绝。
INSERT INTO "knowledge_space_member"
    ("space_id", "principal_type", "principal_id", "space_role", "tenant_id", "status", "del_flag", "create_by", "update_by")
SELECT 1, 'USER', 2, 'ADMIN', 1, 1, 0, 'system', 'system'
WHERE EXISTS (SELECT 1 FROM "knowledge_space" WHERE "id" = 1 AND "code" = 'DEMO_EDU_MATH')
  AND NOT EXISTS (
      SELECT 1 FROM "knowledge_space_member"
      WHERE "tenant_id" = 1 AND "space_id" = 1
        AND "principal_type" = 'USER' AND "principal_id" = 2);
