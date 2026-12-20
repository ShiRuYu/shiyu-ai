package com.shiyu.ai.agent.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * agent_intent_def 表行：一条意图定义，归属某个 agentId，agentId='default' 的行是所有智能体共享的全局意图。
 * code 为意图编码，category 为分类，priority 决定匹配顺序（升序），confidenceThreshold 为命中置信度门槛，targetNode 为命中后跳转的节点；examples、slots、parameterMapping、slotDefaults 均以 JSON 文本存储，requireSlotFilling 与 enabled 以字符串 '1'/'0' 表示开关。
 * 租户、审计与状态字段继承自 TenantEntity/BaseEntity；运行时查询只取 enabled='1'、status=1、delFlag=0 的行，删除为物理删除。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "agent_intent_def")
public class IntentDefDO extends TenantEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 自增主键。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 归属智能体的业务标识，'default' 表示全局共享意图。
     */
    private String agentId;
    /**
     * 意图编码，管理端分页按此模糊搜索。
     */
    private String code;
    /**
     * 意图名称。
     */
    private String name;

    /**
     * 意图用途说明。
     */
    private String description;
    /**
     * 意图分类，按分类查询时作精确过滤条件。
     */
    private String category;
    /**
     * 匹配优先级，数值越小越先匹配，查询按此升序。
     */
    private Integer priority;
    /**
     * 命中该意图所需的最低置信度。
     */
    private Double confidenceThreshold;
    /**
     * 示例语料的 JSON 数组文本。
     */
    private String examples; // JSON array
    /**
     * 命中后跳转的目标节点标识。
     */
    private String targetNode;
    /**
     * 是否需要槽位填充，'1' 是、'0' 否。
     */
    private String requireSlotFilling; // '1' or '0'
    /**
     * 槽位定义的 JSON 对象文本。
     */
    private String slots; // JSON object
    /**
     * 槽位到节点参数映射的 JSON 对象文本。
     */
    private String parameterMapping; // JSON object
    /**
     * 槽位默认值的 JSON 对象文本。
     */
    private String slotDefaults; // JSON object
    /**
     * 是否启用，'1' 启用、'0' 停用；运行时查询只取 '1'。
     */
    private String enabled; // '1' or '0'
}
