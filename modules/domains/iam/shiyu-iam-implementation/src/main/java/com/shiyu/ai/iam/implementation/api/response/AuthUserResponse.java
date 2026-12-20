package com.shiyu.ai.iam.implementation.api.response;

import com.shiyu.ai.iam.implementation.domain.model.UserBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

/**
 * 认证上下文中用户的精简返回视图：账号、昵称、头像、扩展信息与账号状态，不含密码等敏感字段。
 */
@Data
@AutoMapper(target = UserBO.class)
public class AuthUserResponse {
    /**
     * 用户 ID。
     */
    private Long id;
    /**
     * 登录用户名。
     */
    private String username;
    /**
     * 昵称。
     */
    private String nickName;
    /**
     * 头像地址。
     */
    private String avatar;
    /**
     * 扩展信息 JSON，含登录上下文（归属/当前租户、切换模式、当前角色）等。
     */
    private String extInfo;
    /**
     * 账号状态：1 正常，0 停用。
     */
    private Integer status;
    /**
     * 逻辑删除标志：0 未删除，1 已删除。
     */
    private Integer delFlag;
}
