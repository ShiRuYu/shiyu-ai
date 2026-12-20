package com.shiyu.ai.common.vector.model;

import java.util.Map;

/**
 * 向量库中的一条记录：标识、向量与业务元数据。
 * metadata 携带租户/空间/分块等过滤与回溯字段，键名由写入方约定；
 * 检索命中时分数也经 metadata 的 {@code _score} 键回传。
 *
 * @param id 记录标识，在命名空间内唯一
 * @param vector 嵌入向量，维度须与索引一致
 * @param metadata 业务元数据
 */
public record VectorRecord(String id, float[] vector, Map<String, Object> metadata) {}
