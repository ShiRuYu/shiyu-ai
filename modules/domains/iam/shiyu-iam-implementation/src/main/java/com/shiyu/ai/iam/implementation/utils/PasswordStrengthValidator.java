package com.shiyu.ai.iam.implementation.utils;

/**
 * 统一的密码强度校验：注册、找回密码、改密、管理端重置 / 新建 / 编辑用户
 * 时设密码都走同一规则，避免各处口径不一。
 *
 * <p>规则：长度至少 8 位，且同时包含字母和数字。不限制字符集上限
 * （允许特殊字符等）；不满足时抛 IllegalArgumentException，错误信息
 * 直接说明缺了哪一项，不只说“密码不符合要求”。
 */
public final class PasswordStrengthValidator {

    /** 密码最小长度。 */
    public static final int MIN_LENGTH = 8;

    /** 强度不足时的错误信息：直接说明规则。 */
    public static final String REQUIREMENT_MESSAGE = "密码长度至少 8 位，且必须同时包含字母和数字";

    private PasswordStrengthValidator() {}

    /**
     * 校验或判断密码强度是否达标。
     *
     * @param password 待校验的明文密码。
     * @return 长度至少 8 位且同时包含字母和数字时返回 true，否则返回 false。
     */
    public static boolean isStrong(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            return false;
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            }
            if (hasLetter && hasDigit) {
                return true;
            }
        }
        return false;
    }

    /**
     * 校验密码强度，不达标时直接抛错。
     *
     * @param password 待校验的明文密码。
     * @throws IllegalArgumentException 密码强度不足时抛出，错误信息说明具体规则。
     */
    public static void validate(String password) {
        if (!isStrong(password)) {
            throw new IllegalArgumentException(REQUIREMENT_MESSAGE);
        }
    }
}
