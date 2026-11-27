-- 邮箱验证标记：可空三态。NULL=老账号 grandfather（登录放行），TRUE=已验证，FALSE=未验证（登录拒绝）。
-- 注册与找回密码凭邮箱验证码成功后由服务端置 TRUE；管理员建号默认 NULL；增补脚本只加列，不改现有数据。
ALTER TABLE AUTH_USER ADD COLUMN IF NOT EXISTS EMAIL_VERIFIED BOOLEAN;
