package com.shiyu.ai.agent;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.shiyu.ai.agent.implementation.graph.Graph;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Agent 的一个已加载版本：版本号、说明与图定义；图为运行时构建，不参与 JSON 序列化。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentVersion {
    /**
     * 版本号，在所属 Agent 内唯一。
     */
    private String versionNumber;
    /**
     * 本版本说明。
     */
    private String description;
    /**
     * 本版本的图定义，加载时构建。
     */
    @JsonIgnore private Graph graph;

    /**
     * 版本创建时间，毫秒时间戳。
     */
    private long createdAt;
}
