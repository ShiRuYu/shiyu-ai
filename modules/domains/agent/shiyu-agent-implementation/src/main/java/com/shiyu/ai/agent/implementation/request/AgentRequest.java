package com.shiyu.ai.agent.implementation.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import lombok.Data;

/**
 * 新增或修改 Agent 定义的请求体。新增时 agentId 在当前租户内不得重复；修改时仅非空的 name、description、status 生效，agentId 不可改。
 */
@Data
public class AgentRequest {

    /**
     * Agent 业务标识，租户内唯一；小写字母开头，仅含小写字母、数字与连字符，执行与版本接口以此定位 Agent。
     */
    @NotBlank(message = "Agent标识不能为空")
    @Pattern(regexp = "^[a-z][a-z0-9-]*$", message = "Agent标识只能包含小写字母、数字和连字符，以字母开头")
    private String agentId;

    /**
     * Agent 展示名称。
     */
    @NotBlank(message = "Agent名称不能为空")
    private String name;

    /**
     * Agent 用途说明，可为空。
     */
    private String description;

    /**
     * 启停状态：1 表示启用（可被加载执行），其他值视为停用；新增时为空默认 1，修改时为空表示不变更。
     */
    private Integer status;
}
