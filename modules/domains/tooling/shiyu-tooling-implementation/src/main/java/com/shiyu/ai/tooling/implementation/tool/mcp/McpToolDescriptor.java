package com.shiyu.ai.tooling.implementation.tool.mcp;

import java.util.List;
import java.util.Map;

/**
 * MCP 工具的注册描述：工具名、所属服务器、参数定义及分类/标签，供工具市场展示、
 * 检索与执行前参数校验使用。字段不可变，注册时间在构造时取当前毫秒时间戳；
 * {@code parameters} 直接保存传入集合的引用；{@code tags} 防御性拷贝，null 按空列表、null 元素剔除。
 */
public class McpToolDescriptor {

    /** 工具唯一名称，注册表以此为键。 */
    private final String name;
    /** 面向调用方的功能说明，用于市场展示与关键词搜索。 */
    private final String description;
    /** 提供该工具的 MCP 服务器标识；内置工具为 {@code builtin}。 */
    private final String serverId;
    /** 参数名到参数定义的映射，执行前据此校验必填与类型。 */
    private final Map<String, ParameterInfo> parameters;
    /** 检索标签，支持按标签筛选与关键词匹配。 */
    private final List<String> tags;
    /** 工具分类；简易构造时默认为 {@code default}。 */
    private final String category;
    /** 是否为内置工具；非内置工具执行前需要审批。 */
    private final boolean builtin;
    /** 构造时刻的毫秒时间戳。 */
    private final long registeredAt;

    /**
     * 以默认分类 {@code default}、无标签、非内置构造工具描述。
     *
     * @param name 工具唯一名称
     * @param description 功能说明
     * @param serverId 提供该工具的 MCP 服务器标识
     * @param parameters 参数名到参数定义的映射
     */
    public McpToolDescriptor(
            String name,
            String description,
            String serverId,
            Map<String, ParameterInfo> parameters) {
        this(name, description, serverId, parameters, List.of(), "default", false);
    }

    /**
     * 构造完整的工具描述，并把注册时间记为当前毫秒时间戳。
     *
     * @param name 工具唯一名称
     * @param description 功能说明
     * @param serverId 提供该工具的 MCP 服务器标识，内置工具传 {@code builtin}
     * @param parameters 参数名到参数定义的映射
     * @param tags 检索标签
     * @param category 工具分类
     * @param builtin 是否为内置工具，非内置工具执行前需要审批
     */
    public McpToolDescriptor(
            String name,
            String description,
            String serverId,
            Map<String, ParameterInfo> parameters,
            List<String> tags,
            String category,
            boolean builtin) {
        this.name = name;
        this.description = description;
        this.serverId = serverId;
        this.parameters = parameters;
        this.tags =
                tags == null
                        ? List.of()
                        : tags.stream().filter(java.util.Objects::nonNull).toList();
        this.category = category;
        this.builtin = builtin;
        this.registeredAt = System.currentTimeMillis();
    }

    /** 返回工具唯一名称，注册表以此为键。
     *
     * @return 工具名称
     */
    public String getName() {
        return name;
    }

    /** 返回面向调用方的功能说明，用于市场展示与关键词搜索。
     *
     * @return 功能说明
     */
    public String getDescription() {
        return description;
    }

    /** 返回提供该工具的 MCP 服务器标识。
     *
     * @return 服务器标识，内置工具为 {@code builtin}
     */
    public String getServerId() {
        return serverId;
    }

    /** 返回参数定义，执行前据此校验必填与类型。
     *
     * @return 参数名到参数定义的映射
     */
    public Map<String, ParameterInfo> getParameters() {
        return parameters;
    }

    /** 返回检索标签，支持按标签筛选与关键词匹配。
     *
     * @return 标签列表
     */
    public List<String> getTags() {
        return tags;
    }

    /** 返回工具分类。
     *
     * @return 分类名，简易构造时为 {@code default}
     */
    public String getCategory() {
        return category;
    }

    /** 判断是否为内置工具。
     *
     * @return 内置为 true；非内置工具执行前需要审批
     */
    public boolean isBuiltin() {
        return builtin;
    }

    /** 返回注册时刻。
     *
     * @return 构造时记录的毫秒时间戳
     */
    public long getRegisteredAt() {
        return registeredAt;
    }

    /**
     * 单个工具参数的定义：类型名、说明、是否必填及默认值（可为 {@code null}）。
     */
    public record ParameterInfo(
            String type, String description, boolean required, Object defaultValue) {
        /**
         * 无默认值时构造参数定义，{@code defaultValue} 置 {@code null}。
         *
         * @param type 参数类型名，如 {@code string}、{@code integer}
         * @param description 参数说明
         * @param required 是否必填，必填参数缺失或为 null 时执行被拒绝
         */
        public ParameterInfo(String type, String description, boolean required) {
            this(type, description, required, null);
        }
    }
}
