package com.shiyu.ai.education.implementation.persistence.repository;

/**
 * 教育域写入的行数守卫：影响行数小于 1 时抛 IllegalStateException（消息含操作名），
 * 否则原样返回行数。各仓储以此把“更新/删除未命中”从静默零行变成显式失败。
 */
final class EducationWriteGuard {
    private EducationWriteGuard() {}

    static int require(int rows, String operation) {
        if (rows < 1) {
            throw new IllegalStateException(operation + " affected no rows");
        }
        return rows;
    }
}
