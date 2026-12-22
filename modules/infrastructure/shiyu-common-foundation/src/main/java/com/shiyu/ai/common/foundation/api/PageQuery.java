package com.shiyu.ai.common.foundation.api;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 分页查询入参：页码、页大小、单/多字段排序与动态过滤条件。
 *
 * <p>pageNum/pageSize 为空或非正时按默认值（第 1 页、每页 10 条），pageSize 超过
 * {@link #MAX_PAGE_SIZE} 时截断为上限；归一化在 getter 与静态方法中统一收口，
 * 外部入参不得绕过上限拉取全量。仓储层「传 null 不分页」的内部语义不经本类，
 * 由 {@link #normalizePageNumOrNull(Number)} 等保留 null 的变体区分。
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

    /** 每页显示记录数上限，外部入参超过时截断为该值 */
    public static final int MAX_PAGE_SIZE = 100;

    /**
     * 归一化页码：小于 1（含 0 与负数）按第 1 页处理。
     *
     * @param pageNum 原始页码
     * @return 不小于 1 的页码
     */
    public static int normalizePageNum(int pageNum) {
        return Math.max(pageNum, DEFAULT_PAGE_NUM);
    }

    /**
     * 归一化每页条数：非正按默认值，上限截断为 {@link #MAX_PAGE_SIZE}。
     *
     * @param pageSize 原始每页条数
     * @return 1..{@link #MAX_PAGE_SIZE} 内的每页条数
     */
    public static int normalizePageSize(int pageSize) {
        return pageSize < 1 ? DEFAULT_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);
    }

    /**
     * 归一化外部可空页码：null（缺省或空参）与非正取默认值 1。
     * 与 {@link #normalizePageNumOrNull(Number)} 的区别是本方法不保留 null，
     * 供控制器层使用，避免空参绕过分页或拆箱空指针。
     *
     * @param pageNum 原始页码，可为 null
     * @return 不小于 1 的页码
     */
    public static int normalizePageNum(Number pageNum) {
        Integer normalized = normalizePageNumOrNull(pageNum);
        return normalized == null ? DEFAULT_PAGE_NUM : normalized;
    }

    /**
     * 归一化外部可空每页条数：null（缺省或空参）与非正取默认值 10，上限截断。
     *
     * @param pageSize 原始每页条数，可为 null
     * @return 1..{@link #MAX_PAGE_SIZE} 内的每页条数
     */
    public static int normalizePageSize(Number pageSize) {
        Integer normalized = normalizePageSizeOrNull(pageSize);
        return normalized == null ? DEFAULT_PAGE_SIZE : normalized;
    }

    /**
     * 归一化可空页码，保留 null 以维持仓储层「不分页」的内部语义；
     * 非空时同 {@link #normalizePageNum(int)}，超 int 范围截断为 {@link Integer#MAX_VALUE}。
     *
     * @param pageNum 原始页码，可为 null
     * @return null 或不小于 1 的页码
     */
    public static Integer normalizePageNumOrNull(Number pageNum) {
        if (pageNum == null) return null;
        long value = pageNum.longValue();
        return value < 1 ? DEFAULT_PAGE_NUM : (int) Math.min(value, Integer.MAX_VALUE);
    }

    /**
     * 归一化可空每页条数，保留 null 以维持仓储层「不分页」的内部语义；
     * 非空时同 {@link #normalizePageSize(int)}。
     *
     * @param pageSize 原始每页条数，可为 null
     * @return null 或 1..{@link #MAX_PAGE_SIZE} 内的每页条数
     */
    public static Integer normalizePageSizeOrNull(Number pageSize) {
        if (pageSize == null) return null;
        long value = pageSize.longValue();
        return value < 1 ? DEFAULT_PAGE_SIZE : (int) Math.min(value, MAX_PAGE_SIZE);
    }

    /**
     * 钳制条数上限类入参（如 limit/topK）到 1..max，非正按 1 处理。
     *
     * @param limit 原始条数
     * @param max 允许上限，小于 1 时按 1 处理
     * @return 钳制后的条数
     */
    public static int clampLimit(int limit, int max) {
        return Math.max(1, Math.min(limit, Math.max(max, 1)));
    }

    /**
     * 归一化后的页码：空或非正取默认值 1。
     *
     * @return 不小于 1 的页码
     */
    public Integer getPageNum() {
        return pageNum == null ? DEFAULT_PAGE_NUM : normalizePageNum(pageNum);
    }

    /**
     * 归一化后的每页条数：空或非正取默认值 10，超过上限截断为 {@link #MAX_PAGE_SIZE}。
     *
     * @return 1..{@link #MAX_PAGE_SIZE} 内的每页条数
     */
    public Integer getPageSize() {
        return pageSize == null ? DEFAULT_PAGE_SIZE : normalizePageSize(pageSize);
    }

    /**
     * 当前页第一条记录的零基起始索引，即 {@code (pageNum-1)*pageSize}，空值取默认值。
     *
     * @return 起始索引，供 OFFSET 使用；不参与 JSON 序列化
     */
    @JsonIgnore
    public Integer getFirstNum() {
        long offset = ((long) getPageNum() - 1) * getPageSize();
        return (int) Math.min(offset, Integer.MAX_VALUE);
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
