package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanItemBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.StudyPlanItemDO;
import com.shiyu.ai.education.implementation.persistence.mapper.StudyPlanItemMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * 学习计划明细的仓储实现，读写 edu_study_plan_item 并在 StudyPlanItemBO/StudyPlanItemDO 间转换。
 * 按计划取明细、或按多个计划取今日明细（plan_date=当天），均限定 tenant_id 并按 order_no 升序；
 * insertBatch 逐条插入并累计影响行数；deleteByPlanId 供删除计划时级联清理明细。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class StudyPlanItemRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .StudyPlanItemRepository {

    /**
     * edu_study_plan_item 表的数据访问 Mapper。
     */
    @Resource private StudyPlanItemMapper studyPlanItemMapper;

    public List<StudyPlanItemBO> selectByPlanId(TenantId tenantId, Long planId) {
        return MapstructUtils.convert(
                studyPlanItemMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("plan_id", planId)
                                .orderBy("order_no", true)),
                StudyPlanItemBO.class);
    }

    public List<StudyPlanItemBO> selectTodayItems(TenantId tenantId, List<Long> planIds) {
        return MapstructUtils.convert(
                studyPlanItemMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .in("plan_id", planIds)
                                .eq("plan_date", LocalDate.now())
                                .orderBy("order_no", true)),
                StudyPlanItemBO.class);
    }

    public int insertBatch(TenantId tenantId, List<StudyPlanItemBO> items) {
        int count = 0;
        for (StudyPlanItemBO item : items) {
            StudyPlanItemDO dataObj = MapstructUtils.convert(item, StudyPlanItemDO.class);
            dataObj.setTenantId(tenantId.value());
            count +=
                    EducationWriteGuard.require(
                            studyPlanItemMapper.insert(dataObj), "insert study plan item");
        }
        return count;
    }

    public void deleteByPlanId(TenantId tenantId, Long planId) {
        studyPlanItemMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("plan_id", planId));
    }
}
