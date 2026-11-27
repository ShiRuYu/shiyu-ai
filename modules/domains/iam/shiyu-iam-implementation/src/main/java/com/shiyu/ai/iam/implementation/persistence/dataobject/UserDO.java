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
 * 表示 用户 对应的持久化数据对象及其数据库字段。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "auth_user")
@AutoMapper(target = UserBO.class, reverseConvertGenerate = true)
public class UserDO extends BaseEntity {

    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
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
