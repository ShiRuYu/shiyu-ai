package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceMemberBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_space_member 表映射：空间成员授权，principal_type/principal_id 标识主体，space_role 为其空间角色。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_space_member")
@AutoMapper(target = KnowledgeSpaceMemberBO.class, reverseConvertGenerate = true)
public class KnowledgeSpaceMemberDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属知识空间标识。
     */
    private Long spaceId;
    /**
     * 成员主体类型编码。
     */
    private String principalType;
    /**
     * 成员主体标识。
     */
    private Long principalId;
    /**
     * 成员空间角色编码。
     */
    private String spaceRole;
}
