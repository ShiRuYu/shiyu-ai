-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/iam/shiyu-iam-implementation/src/main/resources/db/updates/iam/20261221_orphan_user_default_role.sql

-- 修复无角色孤儿用户：此前建号可不选角色，不写 AUTH_USER_SCOPE_ROLE，
-- 用户列表按角色关系过滤导致其不可见、无法编辑/删除。给无任何角色分配的
-- 未删除用户补默认租户的普通用户角色（幂等：已有分配的用户不受影响）。
INSERT INTO AUTH_USER_SCOPE_ROLE
    (USER_ID, ROLE_ID, TENANT_ID, STATUS, DEL_FLAG, CREATE_BY, CREATE_TIME, UPDATE_BY, UPDATE_TIME)
SELECT u.ID, r.ID, 1, 1, 0, 'system', CURRENT_TIMESTAMP, 'system', CURRENT_TIMESTAMP
FROM AUTH_USER u
JOIN AUTH_ROLE r ON r.CODE = 'user' AND r.TENANT_ID = 1 AND r.STATUS = 1 AND r.DEL_FLAG = 0
WHERE u.DEL_FLAG = 0
  AND NOT EXISTS (SELECT 1 FROM AUTH_USER_SCOPE_ROLE a WHERE a.USER_ID = u.ID);
