package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.foundation.domain.BaseEntity;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 用户表 {@code auth_user} 的持久化对象，与 {@link UserBO} 双向映射：{@code username} 为登录名、
 * {@code password} 存 BCrypt 散列，昵称/性别/头像/地址/邮箱（{@code emailVerified} 标记是否已验证）/手机为账号档案；
 * 本表无租户列，用户在各租户下的角色落在用户-角色关系表；{@code extInfo} 为 JSON 扩展字段，
 * SaToken 的 token 与 session 数据持久化于此。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "auth_user")
@AutoMapper(target = UserBO.class, reverseConvertGenerate = true)
public class UserDO extends BaseEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 用户ID */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /** 用户名 */
    private String username;

    /** 密码 */
    private String password;

    /** 昵称 */
    private String nickName;

    /** 性别 */
    private String gender;

    /** 头像 */
    private String avatar;

    /** 地址 */
    private String address;

    /** 邮箱 */
    private String email;

    /**
     * 邮箱是否已验证（NULL=老账号 grandfather，TRUE=已验证，FALSE=未验证），映射 auth_user.email_verified。
     */
    private Boolean emailVerified;

    /** 手机号 */
    private String phone;

    /** 备注 */
    private String remark;

    /** 扩展信息（JSON格式） */
    private String extInfo;
}
