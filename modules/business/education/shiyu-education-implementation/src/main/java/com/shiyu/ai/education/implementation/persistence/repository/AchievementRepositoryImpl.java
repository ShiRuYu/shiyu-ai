package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.AchievementBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.AchievementDO;
import com.shiyu.ai.education.implementation.persistence.mapper.AchievementMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学生成就的仓储实现，读写 edu_achievement 并在 AchievementBO/AchievementDO 间转换。
 * 仅提供按学生查询（限定 tenant_id、按 earned_at 倒序，最新获得在前）与插入，
 * 插入后把自增 id 回填到 AchievementBO。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class AchievementRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .AchievementRepository {

    /**
     * edu_achievement 表的数据访问 Mapper。
     */
    @Resource private AchievementMapper achievementMapper;

    public List<AchievementBO> selectByStudent(TenantId tenantId, Long studentId) {
        return MapstructUtils.convert(
                achievementMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .orderBy("earned_at", false)),
                AchievementBO.class);
    }

    public int insert(TenantId tenantId, AchievementBO a) {
        AchievementDO dataObj = MapstructUtils.convert(a, AchievementDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows =
                EducationWriteGuard.require(
                        achievementMapper.insert(dataObj), "insert achievement");
        a.setId(dataObj.getId());
        return rows;
    }
}
