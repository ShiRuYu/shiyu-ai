package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.StudyPlanItemBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学习计划明细的存取端口：按计划取全部明细、跨计划取今日明细，以及批量新增。
 */
public interface StudyPlanItemRepository {
    /**
     * 取某计划的全部明细，按 orderNo 升序。
     *
     * @param tenantId 计划明细所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param planId 学习计划。
     * @return 明细列表；计划尚无明细时返回空列表。
     */
    List<StudyPlanItemBO> selectByPlanId(TenantId tenantId, Long planId);

    /**
     * 取这些计划中计划日期为今天（服务器当天日期）的明细，按 orderNo 升序；planIds 通常是学生进行中的计划集合。
     *
     * @param tenantId 计划明细所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param planIds 学习计划主键集合。
     * @return 今日明细列表；今日无安排时返回空列表。
     */
    List<StudyPlanItemBO> selectTodayItems(TenantId tenantId, List<Long> planIds);

    /**
     * 逐条插入计划明细并累加影响行数（不是单条批量 SQL），租户以 tenantId 为准写入；
     * 任一条影响 0 行时抛 IllegalStateException。不回填各明细生成的主键。
     *
     * @param tenantId 计划明细所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param items 待新增明细，须已填 planId、knowledgeId 与 planDate。
     * @return 成功插入的总行数。
     */
    int insertBatch(TenantId tenantId, List<StudyPlanItemBO> items);

    /**
     * 删除该租户内某学习计划的全部明细，供删除计划时级联清理；计划本无明细时静默无操作。
     *
     * @param tenantId 计划明细所属租户，只删除该租户内的明细。
     * @param planId 学习计划主键。
     */
    void deleteByPlanId(TenantId tenantId, Long planId);
}
