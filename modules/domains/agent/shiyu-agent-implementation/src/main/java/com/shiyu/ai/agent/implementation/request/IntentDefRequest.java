package com.shiyu.ai.agent.implementation.request;

import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;

import io.github.linpeilie.annotations.AutoMapper;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

/**
 * 新增或修改意图定义的请求体。意图归属某个 Agent，识别命中后按 targetNode 路由到图中节点。
 */
@Data
@AutoMapper(target = IntentDefBO.class, reverseConvertGenerate = false)
public class IntentDefRequest {
    /**
     * 所属 Agent 的业务标识。
     */
    @NotBlank(message = "Agent标识不能为空")
    private String agentId;

    /**
     * 意图编码，识别结果以此编码匹配路由，同一 Agent 内应唯一。
     */
    @NotBlank(message = "意图代码不能为空")
    private String code;

    /**
     * 意图展示名称。
     */
    @NotBlank(message = "意图名称不能为空")
    private String name;

    /**
     * 意图含义说明，供识别提示词与管理界面参考。
     */
    private String description;
    /**
     * 意图分类，用于分组筛选。
     */
    private String category;
    /**
     * 匹配优先级，数值越小越靠前参与排序。
     */
    private Integer priority;
    /**
     * 识别置信度阈值，低于该值的识别结果不视为命中。
     */
    private Double confidenceThreshold;
    /**
     * 命中该意图后路由到的图节点 ID；为空表示不做节点路由。
     */
    private String targetNode;
    /**
     * 启停状态码；为空时由服务层按默认状态保存。
     */
    private Integer status;
}
