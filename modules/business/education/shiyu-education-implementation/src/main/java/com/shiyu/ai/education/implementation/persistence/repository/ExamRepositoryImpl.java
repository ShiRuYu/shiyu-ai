package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.ExamDO;
import com.shiyu.ai.education.implementation.persistence.mapper.ExamMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;
import java.time.LocalDateTime;

/**
 * 考试定义的仓储实现，读写 edu_exam 并在 ExamBO/ExamDO 间转换。
 * 按 id/ids 查询额外要求 del_flag=0；selectAvailable 只返回指定年级、status=1、未删除
 * 且处于开放窗口（start_time <= now < end_time）的考试，subjectCode 非空时追加过滤，
 * 按 start_time 升序分页；其余分页与列表只限定 tenant_id。
 * 更新与删除以 tenant_id + id 为条件。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class ExamRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.ExamRepository {

    /**
     * edu_exam 表的数据访问 Mapper。
     */
    @Resource private ExamMapper examMapper;

    public ExamBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                examMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", id)
                                .eq("del_flag", 0)),
                ExamBO.class);
    }

    @Override
    public List<ExamBO> selectByIds(TenantId tenantId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return MapstructUtils.convert(
                examMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .in("id", ids)
                                .eq("del_flag", 0)),
                ExamBO.class);
    }

    public PageData<ExamBO> selectPage(TenantId tenantId, int pageNum, int pageSize) {
        com.mybatisflex.core.paginate.Page<ExamDO> page =
                examMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .orderBy("id", false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), ExamBO.class), page.getTotalRow());
    }

    @Override
    public PageData<ExamBO> selectAvailable(TenantId tenantId, int grade,
            String subjectCode, LocalDateTime now, int pageNum, int pageSize) {
        QueryWrapper query = QueryWrapper.create()
                .eq("tenant_id", tenantId.value())
                .eq("grade", grade)
                .eq("status", 1)
                .eq("del_flag", 0)
                .le("start_time", now)
                .gt("end_time", now)
                .orderBy("start_time", true);
        if (subjectCode != null && !subjectCode.isBlank()) {
            query.eq("subject_code", subjectCode);
        }
        var page = examMapper.paginate(pageNum, pageSize, query);
        return new PageData<>(MapstructUtils.convert(page.getRecords(), ExamBO.class),
                page.getTotalRow());
    }

    public List<ExamBO> selectBySubjectCode(TenantId tenantId, String subjectCode) {
        return MapstructUtils.convert(
                examMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("subject_code", subjectCode)),
                ExamBO.class);
    }

    public List<ExamBO> selectByTeacherId(TenantId tenantId, Long teacherId) {
        return MapstructUtils.convert(
                examMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("teacher_id", teacherId)),
                ExamBO.class);
    }

    public List<ExamBO> selectAll(TenantId tenantId) {
        return MapstructUtils.convert(
                examMapper.selectListByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value())),
                ExamBO.class);
    }

    public int insert(TenantId tenantId, ExamBO entity) {
        ExamDO dataObj = MapstructUtils.convert(entity, ExamDO.class);
        dataObj.setTenantId(tenantId.value());
        dataObj.setDelFlag(0);
        int rows = EducationWriteGuard.require(examMapper.insert(dataObj), "insert exam");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, ExamBO entity) {
        ExamDO dataObj = MapstructUtils.convert(entity, ExamDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                examMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", entity.getId())),
                "update exam");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                examMapper.deleteByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "delete exam");
    }
}
