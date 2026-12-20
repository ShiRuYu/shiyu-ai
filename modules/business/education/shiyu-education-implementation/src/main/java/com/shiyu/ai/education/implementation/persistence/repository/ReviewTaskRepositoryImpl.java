package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.ReviewTaskDO;
import com.shiyu.ai.education.implementation.persistence.mapper.ReviewTaskMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * 复习任务的仓储实现，读写 edu_review_task 并在 ReviewTaskBO/ReviewTaskDO 间转换。
 * 查询均限定 tenant_id：今日任务以 review_date=当天 过滤并按 review_round 升序，
 * 按状态查询按 review_date 升序，按学生+知识点查询按 review_round 升序；
 * 更新与删除以 tenant_id + id 为条件。
 * 新增幂等去重：insert 先按 (tenant_id, student_id, knowledge_id, review_date) 四元组判重
 * （逻辑删除过滤，软删行不参与），命中已有任务时不新增、把已存任务回填到入参
 * 并返回 0，使生成逻辑（服务层新建与 Agent 排期直调仓储）重复执行不产生重复任务；
 * 并发下判重与插入非原子，由数据库唯一索引 uk_rt_tenant_student_knowledge_date 兜底
 * （PostgreSQL 为 del_flag=0 部分索引，H2 以 del_flag 入键近似），并发撞索引时插入抛错。
 * 除去重命中返回 0 外，写入经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class ReviewTaskRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .ReviewTaskRepository {

    /**
     * edu_review_task 表的数据访问 Mapper。
     */
    @Resource private ReviewTaskMapper reviewTaskMapper;

    public ReviewTaskBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                reviewTaskMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                ReviewTaskBO.class);
    }

    public List<ReviewTaskBO> selectTodayTasks(TenantId tenantId, Long studentId) {
        return MapstructUtils.convert(
                reviewTaskMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .eq("review_date", LocalDate.now())
                                .orderBy("review_round")),
                ReviewTaskBO.class);
    }

    public List<ReviewTaskBO> selectByStudentAndStatus(
            TenantId tenantId, Long studentId, Integer status) {
        return MapstructUtils.convert(
                reviewTaskMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .eq("status", status)
                                .orderBy("review_date")),
                ReviewTaskBO.class);
    }

    public List<ReviewTaskBO> selectByStudentAndKnowledge(
            TenantId tenantId, Long studentId, Long knowledgeId) {
        return MapstructUtils.convert(
                reviewTaskMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .eq("knowledge_id", knowledgeId)
                                .orderBy("review_round")),
                ReviewTaskBO.class);
    }

    public int insert(TenantId tenantId, ReviewTaskBO entity) {
        ReviewTaskDO existing = selectExistingSameDayTask(tenantId, entity);
        if (existing != null) {
            // 幂等命中：不新增行，把已存任务回填到入参，调用方拿到的是真实已存任务。
            entity.setId(existing.getId());
            entity.setReviewRound(existing.getReviewRound());
            entity.setStatus(existing.getStatus());
            entity.setResultScore(existing.getResultScore());
            entity.setCompletedAt(existing.getCompletedAt());
            return 0;
        }
        ReviewTaskDO dataObj = MapstructUtils.convert(entity, ReviewTaskDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows =
                EducationWriteGuard.require(reviewTaskMapper.insert(dataObj), "insert review task");
        entity.setId(dataObj.getId());
        return rows;
    }

    /**
     * 按去重键 (tenant_id, student_id, knowledge_id, review_date) 查已存任务。
     * 任一键字段为空时不判重（返回 null），交由原插入路径与表非空约束处理；
     * 存量若已有重复行，取 id 最小的一条，避免单行查询因多行报错。
     */
    private ReviewTaskDO selectExistingSameDayTask(TenantId tenantId, ReviewTaskBO entity) {
        if (entity.getStudentId() == null
                || entity.getKnowledgeId() == null
                || entity.getReviewDate() == null) {
            return null;
        }
        List<ReviewTaskDO> existing =
                reviewTaskMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", entity.getStudentId())
                                .eq("knowledge_id", entity.getKnowledgeId())
                                .eq("review_date", entity.getReviewDate())
                                .orderBy("id"));
        return existing == null || existing.isEmpty() ? null : existing.getFirst();
    }

    public int update(TenantId tenantId, ReviewTaskBO entity) {
        ReviewTaskDO dataObj = MapstructUtils.convert(entity, ReviewTaskDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                reviewTaskMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", entity.getId())),
                "update review task");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                reviewTaskMapper.deleteByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "delete review task");
    }
}
