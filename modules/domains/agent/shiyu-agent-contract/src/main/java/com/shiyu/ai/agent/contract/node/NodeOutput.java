package com.shiyu.ai.agent.contract.node;

import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.Map;

/**
 * 节点执行结果：{@code success} 为 false 时 {@code BaseNode} 按执行失败处理
 * （重试或按 errorStrategy 兜底），成功时 {@code data} 写回图共享状态供下游节点读取。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NodeOutput {

    /** 节点是否执行成功，false 时按失败重试或兜底。 */
    private boolean success;

    /** 面向调用方的结果说明，如成功提示或失败原因。 */
    private String msg;

    /** 输出结果 Map */
    @Builder.Default private Map<String, Object> data = new HashMap<>();

    /**
     * 从 Map 创建 NodeOutput
     *
     * @param data 数据 Map
     * @return NodeOutput
     */
    public static NodeOutput fromMap(Map<String, Object> data) {
        return NodeOutput.builder().data(data != null ? data : new HashMap<>()).build();
    }

    /**
     * 转换为 Map
     *
     * @return Map<String, Object>
     */
    public Map<String, Object> toMap() {
        return this.data;
    }


    /**
     * 获取数据
     *
     * @param key 键
     * @param defaultValue 默认值
     * @param <T> 值类型
     * @return 数据值
     */
    @SuppressWarnings("unchecked")
    public <T> T getData(String key, T defaultValue) {
        Object value = data.get(key);
        return value != null ? (T) value : defaultValue;
    }

    /**
     * 获取数据
     *
     * @param key 键
     * @param <T> 值类型
     * @return 数据值
     */
    public <T> T getData(String key) {
        return getData(key, null);
    }

    /**
     * 添加数据
     *
     * @param key 键
     * @param value 值
     */
    public void addData(String key, Object value) {
        this.data.put(key, value);
    }


    /**
     * 通过 {@link FieldKey} 获取数据
     *
     * @param field 字段键枚举
     * @param defaultValue 默认值
     * @param <T> 值类型
     * @return 数据值
     */
    public <T> T getData(FieldKey field, T defaultValue) {
        return getData(field.key(), defaultValue);
    }

    /**
     * 通过 {@link FieldKey} 获取数据
     *
     * @param field 字段键枚举
     * @param <T> 值类型
     * @return 数据值
     */
    public <T> T getData(FieldKey field) {
        return getData(field.key(), null);
    }

    /**
     * 通过 {@link FieldKey} 添加数据
     *
     * @param field 字段键枚举
     * @param value 值
     */
    public void addData(FieldKey field, Object value) {
        addData(field.key(), value);
    }
}
