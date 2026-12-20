package com.shiyu.ai.agent.contract.node;

/**
 * 节点入参的来源分类：标注每个参数由接口调用方、节点静态配置、上游节点
 * 还是节点默认值提供，供入参定义聚合后做接口文档推导与运行时校验。
 */
public enum InputSource {
    API_REQUEST("api", "接口入参", "由 HTTP 请求调用者提供"),
    CONFIG_VALUE("config", "配置值", "在 graph_config 节点 config 中静态配置"),
    PREVIOUS_NODE("previous", "前节点传入", "由上游节点输出自动传递到 State"),
    DEFAULT_VALUE("default", "默认值", "节点内部有默认值，调用方可不传");
    /** 来源编码（api/config/previous/default）。 */
    private final String code;
    /** 来源中文展示名。 */
    private final String label;
    /** 来源说明，解释参数由谁提供。 */
    private final String description;

    InputSource(String code, String label, String description) {
        this.code = code;
        this.label = label;
        this.description = description;
    }

    /** 返回来源的稳定编码。
     *
     * @return 来源编码（api/config/previous/default）
     */
    public String getCode() {
        return code;
    }

    /** 返回来源的中文展示名。
     *
     * @return 展示名，如「接口入参」
     */
    public String getLabel() {
        return label;
    }

    /** 返回来源说明。
     *
     * @return 说明文字，解释该参数由谁提供
     */
    public String getDescription() {
        return description;
    }
}
