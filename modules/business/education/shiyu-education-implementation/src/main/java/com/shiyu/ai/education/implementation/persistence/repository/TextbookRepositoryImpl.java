package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.TextbookBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.TextbookDO;
import com.shiyu.ai.education.implementation.persistence.mapper.ChapterMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.CourseMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.TextbookMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 教材的仓储实现，读写 edu_textbook 并在 TextbookBO/TextbookDO 间转换。
 * 查询均限定 tenant_id：按 id 取单条、按学科+年级取列表、按 id 倒序分页或取全量；
 * 更新与删除以 tenant_id + id 为条件。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class TextbookRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.TextbookRepository {

    /**
     * edu_textbook 表的数据访问 Mapper。
     */
    @Resource private TextbookMapper textbookMapper;

    /** 引用教材的章节表 Mapper，仅供删除前引用校验。 */
    @Resource private ChapterMapper chapterMapper;
    /** 引用教材的课程表 Mapper，仅供删除前引用校验。 */
    @Resource private CourseMapper courseMapper;

    public TextbookBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                textbookMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(TextbookDO::getTenantId, tenantId.value())
                                .eq(TextbookDO::getId, id)),
                TextbookBO.class);
    }

    public PageData<TextbookBO> selectPage(TenantId tenantId, int pageNum, int pageSize) {
        com.mybatisflex.core.paginate.Page<TextbookDO> page =
                textbookMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq(TextbookDO::getTenantId, tenantId.value())
                                .orderBy("id", false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), TextbookBO.class), page.getTotalRow());
    }

    public List<TextbookBO> selectBySubjectAndGrade(
            TenantId tenantId, String subjectCode, Integer grade) {
        return MapstructUtils.convert(
                textbookMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(TextbookDO::getTenantId, tenantId.value())
                                .eq("subject_code", subjectCode)
                                .eq("grade", grade)),
                TextbookBO.class);
    }

    public List<TextbookBO> selectAll(TenantId tenantId) {
        return MapstructUtils.convert(
                textbookMapper.selectListByQuery(
                        QueryWrapper.create().eq(TextbookDO::getTenantId, tenantId.value())),
                TextbookBO.class);
    }

    public int insert(TenantId tenantId, TextbookBO entity) {
        TextbookDO dataObj = MapstructUtils.convert(entity, TextbookDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows = EducationWriteGuard.require(textbookMapper.insert(dataObj), "insert textbook");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, TextbookBO entity) {
        TextbookDO dataObj = MapstructUtils.convert(entity, TextbookDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                textbookMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq(TextbookDO::getTenantId, tenantId.value())
                                .eq(TextbookDO::getId, entity.getId())),
                "update textbook");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                textbookMapper.deleteByQuery(
                        QueryWrapper.create()
                                .eq(TextbookDO::getTenantId, tenantId.value())
                                .eq(TextbookDO::getId, id)),
                "delete textbook");
    }

    public boolean existsReferences(TenantId tenantId, Long id) {
        return chapterMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("textbook_id", id))
                        > 0
                || courseMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("textbook_id", id))
                        > 0;
    }
}
