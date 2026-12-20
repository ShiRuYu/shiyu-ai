package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学生档案的存取端口：按主键或登录账号定位、学习记录写入前的行锁、分页，及增删改。
 */
public interface StudentRepository {
    /**
     * 按主键取学生档案。
     *
     * @param tenantId 学生档案所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 学生档案主键。
     * @return 命中的学生档案；该租户下不存在时返回 null。
     */
    StudentBO selectById(TenantId tenantId, Long id);

    /**
     * 按登录用户找学生档案，账号与学生为一对一。账号尚未建档时返回 null。
     *
     * @param tenantId 学生档案所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param userId 登录用户。
     * @return 学生档案；未建档时返回 null。
     */
    StudentBO selectByUserId(TenantId tenantId, Long userId);

    /** 在事务性学习记录写入期间锁定学生记录。 */
    boolean lockForStudentWrite(TenantId tenantId, Long studentId);

    /**
     * 管理端分页列出学生，按主键倒序。
     *
     * @param tenantId 学生档案所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页条数。
     * @return 当页学生档案列表与符合条件的总条数。
     */
    PageData<StudentBO> selectPage(TenantId tenantId, int pageNum, int pageSize);

    /**
     * 列出该租户的全部学生档案，无排序约定。
     *
     * @param tenantId 学生档案所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 学生列表；无学生时返回空列表。
     */
    List<StudentBO> selectAll(TenantId tenantId);

    /**
     * 新增一条学生档案记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 学生档案所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的学生档案，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, StudentBO entity);

    /**
     * 按 entity.id 主键更新学生档案字段，租户字段以 tenantId 为准覆写。记录不存在时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学生档案所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的学生档案，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, StudentBO entity);

    /**
     * 删除该租户下 id 对应的学生档案。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学生档案所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的学生档案主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 判断该租户内该学生是否已有学习数据：能力分、成就、学习记录、复习任务、学习计划、错题或考试作答，供删除学生前校验。
     *
     * @param tenantId 学生所属租户，只统计该租户内的数据。
     * @param id 学生主键。
     * @return 任一学习数据表存在该学生记录时为 true。
     */
    boolean existsReferences(TenantId tenantId, Long id);
}
