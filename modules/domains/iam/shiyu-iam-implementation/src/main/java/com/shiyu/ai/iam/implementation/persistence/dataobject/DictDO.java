package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.iam.implementation.domain.model.DictBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 字典表 {@code common_dict} 的持久化对象，与 {@link DictBO} 双向映射：租户归属与审计字段
 * 继承自 TenantEntity，{@code dictType} 分组、{@code dictLabel}/{@code dictValue} 为展示文本与存储值，
 * {@code dictSort} 排序，{@code cssClass}/{@code listClass}/{@code isDefault} 控制前端样式与默认项。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "common_dict")
@AutoMapper(target = DictBO.class, reverseConvertGenerate = true)
public class DictDO extends TenantEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 字典ID */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /** 字典类型 */
    private String dictType;

    /** 字典标签 */
    private String dictLabel;

    /** 字典值 */
    private String dictValue;

    /** 排序 */
    private Integer dictSort;

    /** 样式属性 */
    private String cssClass;

    /** 表格回显样式 */
    private String listClass;

    /** 是否默认（Y是 N否） */
    private String isDefault;

    /** 备注 */
    private String remark;
}
