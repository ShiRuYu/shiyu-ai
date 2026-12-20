package com.shiyu.ai.agent.contract.node;

/**
 * 节点输入参数声明：节点类型向编排层声明自己需要哪些输入、从哪取、是否必填，
 * 供图校验与运行时按来源（API 请求、节点配置、上游节点输出、默认值）组装节点输入。
 *
 * @param name 参数名，与节点输入映射的键一致
 * @param type 参数类型标识（如 text、number），供校验与前端表单渲染
 * @param source 取值来源，决定运行时从请求、配置还是上游输出中取
 * @param required 是否必填，必填缺失时图校验/执行拒绝
 * @param description 参数说明，展示在节点配置界面
 * @param defaultValue 默认值，可为 null；仅可选参数有意义
 */
public record NodeInputParam(
        String name,
        String type,
        InputSource source,
        boolean required,
        String description,
        Object defaultValue) {
    public static NodeInputParam apiRequired(String name, String type, String description) {
        return new NodeInputParam(name, type, InputSource.API_REQUEST, true, description, null);
    }

    public static NodeInputParam apiOptional(
            String name, String type, String description, Object defaultValue) {
        return new NodeInputParam(
                name, type, InputSource.API_REQUEST, false, description, defaultValue);
    }

    public static NodeInputParam config(String name, String type, String description) {
        return new NodeInputParam(name, type, InputSource.CONFIG_VALUE, false, description, null);
    }

    public static NodeInputParam previous(String name, String type, String description) {
        return new NodeInputParam(name, type, InputSource.PREVIOUS_NODE, false, description, null);
    }

    public static NodeInputParam defaultVal(
            String name, String type, String description, Object value) {
        return new NodeInputParam(name, type, InputSource.DEFAULT_VALUE, false, description, value);
    }
}
