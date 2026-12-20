package com.shiyu.ai.agent.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 节点类型元数据响应：描述一种节点类型在图编辑器中的展示信息与可配置字段，前端据此动态渲染配置表单。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NodeTypeMetaVO {

    /**
     * 节点类型编码，保存节点配置时写入 nodeType。
     */
    private String code;

    /**
     * 节点类型展示名称。
     */
    private String name;

    /**
     * 节点类型用途说明。
     */
    private String description;

    /**
     * 编辑器中该节点类型的图标标识。
     */
    private String icon;

    /**
     * 编辑器中该节点类型的主题色。
     */
    private String color;

    /**
     * 该类型可配置字段的元数据列表，决定配置表单的控件与校验。
     */
    private List<FieldMeta> fields;

    /**
     * 单个可配置字段的表单元数据：key 为写入节点 properties 的键名，type 决定控件形态，source 非空时选项改为远程拉取。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FieldMeta {
        /**
         * 字段键名，保存时作为节点 properties 的键。
         */
        private String key;
        /**
         * 表单中的字段标签。
         */
        private String label;
        /**
         * 控件类型，如文本、数字、下拉选择等。
         */
        private String type;
        /**
         * 新建节点时该字段的默认值。
         */
        private Object defaultValue;
        /**
         * 该字段是否必填，必填项同时参与版本入参定义提取。
         */
        private Boolean required;
        /**
         * 下拉等控件的静态选项（值到标签或附加配置的映射）。
         */
        private Map<String, Object> options;
        /**
         * 字段填写说明，展示在表单项旁。
         */
        private String description;
        /**
         * 远程选项来源配置；为空时使用静态 options。
         */
        private DataSourceConfig source;
    }

    /**
     * 字段选项的远程来源：按 type 区分接口拉取或字典查询，labelKey/valueKey 指定响应中取标签与值的字段名。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DataSourceConfig {
        /**
         * 选项来源类型，如接口拉取或字典。
         */
        private String type;
        /**
         * 拉取选项的接口地址，type 为接口拉取时使用。
         */
        private String url;
        /**
         * 字典类型编码，type 为字典时使用。
         */
        private String dictType;
        /**
         * 选项响应中作为展示标签的字段名。
         */
        private String labelKey;
        /**
         * 选项响应中作为实际值的字段名。
         */
        private String valueKey;
        /**
         * 依赖的另一字段键名，该字段取值变化时重新拉取选项（如按平台刷新模型列表）。
         */
        private String dependsOn;
    }
}
