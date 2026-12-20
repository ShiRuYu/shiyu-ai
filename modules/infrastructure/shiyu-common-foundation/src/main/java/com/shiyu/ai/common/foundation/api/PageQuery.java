package com.shiyu.ai.common.foundation.api;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;
import java.util.Objects;

/**
 * 分页查询入参：页码、页大小、单/多字段排序与动态过滤条件。
 *
 * <p>pageNum/pageSize 为空时按默认值（第 1 页、每页 10 条）计算起始索引。
 */
@Data
@SuppressWarnings("serial")
public class PageQuery implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 分页大小 */
    private Integer pageSize;

    /** 当前页数 */
    private Integer pageNum;

    /** 排序列（单个） */
    private String orderByColumn;

    /** 排序的方向desc或者asc（单个） */
    private String isAsc;

    /** 多个排序字段列表 */
    private List<OrderField> orderFields;

    /** 过滤条件列表 */
    private List<FilterCondition> filterConditions;

    /** 当前记录起始索引 默认值 */
    public static final int DEFAULT_PAGE_NUM = 1;

    /** 每页显示记录数 默认值 */
    public static final int DEFAULT_PAGE_SIZE = 10;

    /**
     * 当前页第一条记录的零基起始索引，即 {@code (pageNum-1)*pageSize}，空值取默认值。
     *
     * @return 起始索引，供 OFFSET 使用；不参与 JSON 序列化
     */
    @JsonIgnore
    public Integer getFirstNum() {
        int num = Objects.requireNonNullElse(pageNum, DEFAULT_PAGE_NUM);
        int size = Objects.requireNonNullElse(pageSize, DEFAULT_PAGE_SIZE);
        return (num - 1) * size;
    }

    /**
     * 无参构造，页码/页大小留空时计算取默认值。
     */
    public PageQuery() {
        // 默认构造函数
    }

    /**
     * 以页大小与页码构造分页入参，排序与过滤条件另行设置。
     *
     * @param pageSize 每页条数，可为 null（计算时取默认值 10）
     * @param pageNum 页码，从 1 开始，可为 null（计算时取默认值 1）
     */
    public PageQuery(Integer pageSize, Integer pageNum) {
        this.pageSize = pageSize;
        this.pageNum = pageNum;
    }
}
