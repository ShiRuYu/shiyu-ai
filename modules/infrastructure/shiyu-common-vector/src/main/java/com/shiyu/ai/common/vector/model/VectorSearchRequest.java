package com.shiyu.ai.common.vector.model;

import java.util.Map;
import java.util.Objects;

/**
 * 一次向量检索的不可变请求：查询向量、返回条数、最低分数、元数据等值过滤与搜索类型。
 *
 * <p>构造时校验查询向量与搜索类型非空、topK 大于 0，filter 复制为不可变 Map（null 视为空过滤）。
 */
public class VectorSearchRequest {

    /** 查询向量，长度须与存储维度一致（由各实现校验）。 */
    private final float[] queryVector;
    /** 最多返回条数，大于 0。 */
    private final int topK;
    /** 最低相似度分数，低于此值的结果被过滤；分数口径由实现决定。 */
    private final double minScore;
    /** 元数据等值过滤条件，全部满足才命中；空 Map 表示不过滤。 */
    private final Map<String, Object> filter;
    /** ANN 近似检索或 EXACT 精确扫描。 */
    private final VectorSearchType searchType;

    private VectorSearchRequest(Builder builder) {
        this.queryVector =
                Objects.requireNonNull(builder.queryVector, "Query vector must not be null");
        if (builder.topK <= 0) {
            throw new IllegalArgumentException("topK must be greater than zero");
        }
        this.topK = builder.topK;
        this.minScore = builder.minScore;
        this.filter = builder.filter == null ? Map.of() : Map.copyOf(builder.filter);
        this.searchType =
                Objects.requireNonNull(builder.searchType, "Search type must not be null");
    }

    /**
     * 创建请求构建器，默认 topK=10、minScore=0、不过滤、ANN 检索。
     *
     * @return 新的构建器。
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 返回查询向量（内部数组引用，调用方不应修改）。
     *
     * @return 查询向量。
     */
    public float[] getQueryVector() {
        return queryVector;
    }

    /**
     * 返回最多返回条数。
     *
     * @return topK，大于 0。
     */
    public int getTopK() {
        return topK;
    }

    /**
     * 返回最低相似度分数阈值。
     *
     * @return minScore，默认 0。
     */
    public double getMinScore() {
        return minScore;
    }

    /**
     * 返回元数据等值过滤条件。
     *
     * @return 不可变过滤 Map，无过滤时为空 Map。
     */
    public Map<String, Object> getFilter() {
        return filter;
    }

    /**
     * 返回搜索类型。
     *
     * @return ANN（近似）或 EXACT（精确）。
     */
    public VectorSearchType getSearchType() {
        return searchType;
    }

    /**
     * {@link VectorSearchRequest} 的构建器：默认值 topK=10、minScore=0、filter 为空、searchType=ANN；
     * 合法性（查询向量非空、topK 大于 0 等）在 {@link #build()} 时统一校验。
     */
    public static class Builder {
        /** 待设置的查询向量，build 时不可为 null。 */
        private float[] queryVector;
        /** 待设置的返回条数，默认 10。 */
        private int topK = 10;
        /** 待设置的最低分数，默认 0。 */
        private double minScore = 0.0;
        /** 待设置的元数据过滤，null 表示不过滤。 */
        private Map<String, Object> filter;
        /** 待设置的搜索类型，默认 ANN。 */
        private VectorSearchType searchType = VectorSearchType.ANN;

        /**
         * 设置查询向量。
         *
         * @param queryVector 查询向量，不可为 null，长度须与存储维度一致。
         * @return 本构建器。
         */
        public Builder queryVector(float[] queryVector) {
            this.queryVector = queryVector;
            return this;
        }

        /**
         * 设置最多返回条数。
         *
         * @param topK 返回条数，build 时须大于 0。
         * @return 本构建器。
         */
        public Builder topK(int topK) {
            this.topK = topK;
            return this;
        }

        /**
         * 设置最低相似度分数，低于此值的结果被过滤。
         *
         * @param minScore 分数阈值，默认 0。
         * @return 本构建器。
         */
        public Builder minScore(double minScore) {
            this.minScore = minScore;
            return this;
        }

        /**
         * 设置元数据等值过滤条件，全部满足才命中。
         *
         * @param filter 过滤条件，null 表示不过滤。
         * @return 本构建器。
         */
        public Builder filter(Map<String, Object> filter) {
            this.filter = filter;
            return this;
        }

        /**
         * 设置搜索类型。
         *
         * @param searchType ANN 近似检索或 EXACT 精确扫描，不可为 null。
         * @return 本构建器。
         */
        public Builder searchType(VectorSearchType searchType) {
            this.searchType = searchType;
            return this;
        }

        /**
         * 校验并构造不可变请求。
         *
         * @return 检索请求；查询向量或搜索类型为 null、topK 不大于 0 时抛异常。
         */
        public VectorSearchRequest build() {
            return new VectorSearchRequest(this);
        }
    }
}
