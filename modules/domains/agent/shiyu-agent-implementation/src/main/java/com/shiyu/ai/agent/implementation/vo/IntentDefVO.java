package com.shiyu.ai.agent.implementation.vo;

import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 意图定义响应，用于分页列表与详情回显；由意图定义业务对象映射而来。
 */
@Data
@AutoMapper(target = IntentDefBO.class)
public class IntentDefVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 意图定义主键 ID。
     */
    private Long id;
    /**
     * 所属 Agent 的业务标识。
     */
    private String agentId;
    /**
     * 意图展示名称。
     */
    private String name;
    /**
     * 意图编码，识别结果以此编码匹配路由。
     */
    private String code;
    /**
     * 意图分类，用于分组筛选。
     */
    private String category;
    /**
     * 意图含义说明。
     */
    private String description;
    /**
     * 启停状态的文本表示。
     */
    private String status;
    /**
     * 创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 最近修改时间。
     */
    private LocalDateTime updateTime;
}
