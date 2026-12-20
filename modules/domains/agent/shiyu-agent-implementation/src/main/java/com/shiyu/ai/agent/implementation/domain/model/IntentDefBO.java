package com.shiyu.ai.agent.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.util.List;
import java.util.Map;

/**
 * 意图定义记录：启动或刷新时加载进进程内注册表，按（Agent、分类）分组，
 * 意图节点据此识别意图、填充槽位并路由到目标节点；
 * 租户字段继承自 TenantModel。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class IntentDefBO extends TenantModel {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;
    /** 所属 Agent 业务标识，为空时归入 default 组。 */
    private String agentId;
    /** 意图编码，识别结果以此标识意图。 */
    private String code;
    /** 意图名称。 */
    private String name;
    /** 意图说明。 */
    private String description;
    /** 意图分类，注册表按此分组，为空时归入 CONVERSATION。 */
    private String category;
    /** 匹配优先级，数值越大越优先。 */
    private Integer priority;
    /** 置信度阈值，低于此值的识别结果不采纳。 */
    private Double confidenceThreshold;
    /** 示例语句列表，供意图匹配参考。 */
    private List<String> examples;
    /** 识别命中后路由到的目标节点标识。 */
    private String targetNode;
    /** 是否要求补齐槽位后才继续。 */
    private Boolean requireSlotFilling;
    /** 槽位定义，键为槽位名、值为槽位描述。 */
    private Map<String, String> slots;
    /** 槽位名到工具参数名的映射，名称不一致时重命名。 */
    private Map<String, String> parameterMapping;
    /** 槽位默认值，未提取到时兜底。 */
    private Map<String, String> slotDefaults;
    /** 是否启用，禁用后不参与识别。 */
    private Boolean enabled;

    /** 记录状态标记，新建时置 1。 */
    private Integer status;
}
