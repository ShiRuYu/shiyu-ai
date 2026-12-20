package com.shiyu.ai.agent;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.Map;

/**
 * 内存中的 Agent 定义：基本信息、当前版本与已加载的版本表，图结构挂在各版本上。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentDefinition {
    /**
     * Agent 业务标识。
     */
    private String agentId;
    /**
     * 展示名称。
     */
    private String name;
    /**
     * 用途说明。
     */
    private String description;
    /**
     * 扩展属性键值，由定义记录的 extInfo JSON 解析而来。
     */
    private Map<String, Object> extInfo;
    /**
     * 当前生效版本号；getVersion 未指定版本时取此版本。
     */
    private String currentVersion;
    /**
     * 创建时间，毫秒时间戳。
     */
    private long createdAt;
    /**
     * 最近更新时间，毫秒时间戳。
     */
    private long updatedAt;
    /**
     * 图起始节点标识。
     */
    private String startNodeId;

    /** 已加载的版本表，键为版本号。 */
    @Builder.Default private Map<String, AgentVersion> versions = new HashMap<>();


    /**
     * 将版本加入版本表，同版本号覆盖旧版本；版本表为空时先初始化。
     *
     * @param version 待加入的版本，以其版本号为键
     */
    /**
     * 将版本加入版本表，同版本号覆盖旧版本；版本表为空时先初始化。
     *
     * @param version 待加入的版本，以其版本号为键
     */
    public void addVersion(AgentVersion version) {
        if (versions == null) {
            versions = new HashMap<>();
        }
        versions.put(version.getVersionNumber(), version);
    }

    /**
     * 按版本号取已加载版本；版本号为空时取当前版本。
     *
     * @param versionNumber 版本号，为 null 或空白时表示当前版本
     * @return 版本；未加载或无当前版本时为 null
     */
    public AgentVersion getVersion(String versionNumber) {
        if (versions == null) return null;
        if (versionNumber == null || versionNumber.isBlank()) {
            versionNumber = currentVersion;
        }
        return versionNumber != null ? versions.get(versionNumber) : null;
    }
}
