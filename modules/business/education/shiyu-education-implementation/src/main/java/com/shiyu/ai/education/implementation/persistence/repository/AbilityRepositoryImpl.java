package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.AbilityDO;
import com.shiyu.ai.education.implementation.persistence.mapper.AbilityMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学生能力画像的仓储实现，读写 edu_ability 并在 AbilityBO/AbilityDO 间转换。
 * 查询均限定 tenant_id：按学生+知识点取单条，或取某学生全部知识点画像；
 * 更新以 tenant_id + id 为条件，插入后把自增 id 回填到 AbilityBO。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class AbilityRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository {

    /**
     * edu_ability 表的数据访问 Mapper。
     */
    @Resource private AbilityMapper abilityMapper;

    public AbilityBO selectByStudentAndKnowledge(
            TenantId tenantId, Long studentId, Long knowledgeId) {
        return MapstructUtils.convert(
                abilityMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .eq("knowledge_id", knowledgeId)),
                AbilityBO.class);
    }

    public List<AbilityBO> selectByStudent(TenantId tenantId, Long studentId) {
        return MapstructUtils.convert(
                abilityMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)),
                AbilityBO.class);
    }

    public int insert(TenantId tenantId, AbilityBO ability) {
        AbilityDO dataObj = MapstructUtils.convert(ability, AbilityDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows = EducationWriteGuard.require(abilityMapper.insert(dataObj), "insert ability");
        ability.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, AbilityBO ability) {
        AbilityDO dataObj = MapstructUtils.convert(ability, AbilityDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                abilityMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", ability.getId())),
                "update ability");
    }
}
