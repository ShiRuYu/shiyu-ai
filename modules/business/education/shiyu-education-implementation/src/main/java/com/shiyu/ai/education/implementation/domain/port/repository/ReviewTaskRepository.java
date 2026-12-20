package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 复习任务的存取端口：查今日到期任务、按状态或知识点查任务，及任务的增删改。
 */
public interface ReviewTaskRepository {
    /**
     * 按主键取单个复习任务。
     *
     * @param tenantId 复习任务所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 复习任务主键。
     * @return 命中的复习任务；该租户下不存在时返回 null。
     */
    ReviewTaskBO selectById(TenantId tenantId, Long id);

    /**
     * 取该学生今日到期（reviewDate 为服务器当天日期）的复习任务，按轮次升序，不限 status。
     *
     * @param tenantId 复习任务所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @return 今日任务列表；今日无到期任务时返回空列表。
     */
    List<ReviewTaskBO> selectTodayTasks(TenantId tenantId, Long studentId);

    /**
     * 按状态列出该学生的复习任务，按到期日期升序。
     *
     * @param tenantId 复习任务所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @param status 状态编码，取值见 ReviewTaskStatus。
     * @return 任务列表；该状态下无任务时返回空列表。
     */
    List<ReviewTaskBO> selectByStudentAndStatus(TenantId tenantId, Long studentId, Integer status);

    /**
     * 列出该学生对某知识点的全部轮次复习任务，按轮次升序。
     *
     * @param tenantId 复习任务所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @param knowledgeId 知识点。
     * @return 任务列表；该知识点未安排复习时返回空列表。
     */
    List<ReviewTaskBO> selectByStudentAndKnowledge(
            TenantId tenantId, Long studentId, Long knowledgeId);

    /**
     * 新增一条复习任务记录，租户以 tenantId 为准写入，幂等去重：同租户同学生同知识点
     * 同复习日期已有任务时不新增，把已存任务（主键、轮次、状态、得分、完成时间）回填到
     * entity 并返回 0，重复生成/重复执行因此不产生重复任务；真正新增时把数据库生成的
     * 主键回填到 entity.id 并返回 1。键字段（studentId/knowledgeId/reviewDate）为空时
     * 不判重。新增影响 0 行（非去重命中）时抛 IllegalStateException。
     *
     * @param tenantId 复习任务所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的复习任务，主键无需预填；去重命中时被回填为已存任务。
     * @return 影响行数：新增为 1，去重命中未新增为 0。
     */
    int insert(TenantId tenantId, ReviewTaskBO entity);

    /**
     * 按租户与 entity.id 定位并更新复习任务字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 复习任务所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的复习任务，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, ReviewTaskBO entity);

    /**
     * 删除该租户下 id 对应的复习任务。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 复习任务所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的复习任务主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);
}
