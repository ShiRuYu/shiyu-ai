package com.shiyu.ai.agent.implementation.node.memory;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.NodeConfig;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/**
 * 定义 Short Term 记忆 基础设施或应用能力的配置项及装配规则。
 *
 * @author shiyu-ai
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class ShortTermMemoryConfig extends NodeConfig {

    /** 滑动窗口回读的最近消息条数上限，用户提问与助手回复各计一条（默认 10） */
    @Builder.Default private Integer maxMessages = 10;

    /** 是否启用滑动窗口（默认 true）：启用时只回读最近 maxMessages 条，关闭时回读全部保留消息 */
    @Builder.Default private Boolean enableSlidingWindow = true;

    /** 消息最大存活时长（毫秒，默认 3600000）：回读时超过此时长的消息被过滤并清理；小于等于 0 不启用过期过滤 */
    @Builder.Default private Long messageExpiryTime = 3600000L;
}
