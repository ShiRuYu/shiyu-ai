package com.shiyu.ai.kernel.page;

/**
 * 分页请求值对象：pageNumber 从 1 起，pageSize 在 1..200 内，构造时校验，
 * 非法直接抛 IllegalArgumentException。
 */
public record PageRequest(int pageNumber, int pageSize) {

    /**
     * 单页最大条数上限。
     */
    public static final int MAX_PAGE_SIZE = 200;

    public PageRequest {
        if (pageNumber < 1) {
            throw new IllegalArgumentException("pageNumber must be at least 1");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    /**
     * 换算 SQL 偏移量 (pageNumber - 1) * pageSize，用 long 乘法防溢出。
     *
     * @return 起始行偏移，第一页为 0
     */
    public long offset() {
        return Math.multiplyExact((long) pageNumber - 1, pageSize);
    }
}
