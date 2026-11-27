-- 从 H2 源资源生成的 PostgreSQL 资源。
-- 不要直接编辑此生成文件；请修改源资源后重新生成。
-- 转换来源：modules/domains/iam/shiyu-iam-implementation/src/main/resources/db/updates/iam/20261127_email_verified.sql

-- 邮箱验证标记：可空三态。NULL=老账号 grandfather（登录放行），TRUE=已验证，FALSE=未验证（登录拒绝）。
-- 注册与找回密码凭邮箱验证码成功后由服务端置 TRUE；管理员建号默认 NULL；增补脚本只加列，不改现有数据。
ALTER TABLE "auth_user" ADD COLUMN IF NOT EXISTS "email_verified" BOOLEAN;
