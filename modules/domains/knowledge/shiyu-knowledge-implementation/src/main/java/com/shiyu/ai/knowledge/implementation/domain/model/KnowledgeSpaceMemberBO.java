package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识空间成员授权：把某个主体（用户或角色）以指定空间角色加入空间，
 * 空间内的读写权限按此判定。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeSpaceMemberBO extends TenantModel {
    /**
     * 成员授权主键。
     */
    private Long id;
    /**
     * 所属知识空间标识。
     */
    private Long spaceId;
    /**
     * 主体类型：USER 表示用户，ROLE 表示角色。
     */
    private String principalType;
    /**
     * 主体标识，与 principalType 配合定位用户或角色。
     */
    private Long principalId;
    /**
     * 空间角色编码，如 ADMIN 为空间管理员。
     */
    private String spaceRole;
}
