package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.StudentService;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.education.implementation.web.dto.StudentResponse;
import com.shiyu.ai.education.implementation.web.request.StudentRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 学生档案的查询、分页、新增、更新与删除，学生以用户主键关联登录账号。
 * <p>新增时把 actor 的租户标识写入学生记录；更新或删除不存在的学生时抛异常，已有学习数据的学生拒绝删除。所有读写以 actor 的租户标识限定范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudentServiceImpl implements StudentService {

    /**
     * 学生仓储，按租户与主键、用户主键读写学生并分页。
     */
    private final StudentRepository studentRepository;

    /**
     * 按学生主键取单个学生档案。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param id 学生主键
     * @return 学生响应；不存在时为 null
     */
    @Override
    public StudentResponse getById(ActorContext actor, Long id) {
        StudentBO bo = studentRepository.selectById(actor.tenantId(), id);
        return MapstructUtils.convert(bo, StudentResponse.class);
    }

    /**
     * 按登录用户主键取其学生档案。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param userId 登录用户主键，不是学生主键
     * @return 该用户的学生响应；未建档时为 null
     */
    @Override
    public StudentResponse getByUserId(ActorContext actor, Long userId) {
        StudentBO bo = studentRepository.selectByUserId(actor.tenantId(), userId);
        return MapstructUtils.convert(bo, StudentResponse.class);
    }

    /**
     * 分页列出本租户学生。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param pageNum 页码，原样传给仓储
     * @param pageSize 每页条数，原样传给仓储
     * @return 本页学生响应与总条数
     */
    @Override
    public PageData<StudentResponse> page(ActorContext actor, int pageNum, int pageSize) {
        PageData<StudentBO> boPage =
                studentRepository.selectPage(actor.tenantId(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize));
        List<StudentResponse> items =
                MapstructUtils.convert(boPage.getItems(), StudentResponse.class);
        return new PageData<>(items, boPage.getTotal());
    }

    /**
     * 新建学生档案并落库，事务内完成。
     * <p>租户标识取自 actor 并写入记录；状态为空时按 1 写入。不校验用户主键与学号是否重复。
     *
     * @param actor 操作主体上下文，取其租户标识作为学生归属租户
     * @param request 姓名、用户主键、学号、年级、学段、学校、班级与状态
     * @return 落库后的学生响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudentResponse create(ActorContext actor, StudentRequest request) {
        StudentBO bo = new StudentBO();
        bo.setTenantId(actor.tenantId().value());
        bo.setName(request.getName());
        bo.setUserId(request.getUserId());
        bo.setStudentNo(request.getStudentNo());
        bo.setGrade(request.getGrade());
        bo.setGradeLevel(request.getGradeLevel());
        bo.setSchool(request.getSchool());
        bo.setClassName(request.getClassName());
        bo.setStatus(request.getStatus() == null ? 1 : request.getStatus());
        studentRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, StudentResponse.class);
    }

    /**
     * 覆盖更新学生档案，事务内完成。
     * <p>以入参主键定位，学生不存在时抛 {@code ServiceException}（学生不存在）；状态为空时保留原值，其余字段为空会覆盖清空原值。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param request 学生主键及更新后的姓名、用户主键、学号、年级、学段、学校、班级与状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, StudentRequest request) {
        StudentBO bo = studentRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("学生不存在: " + request.getId());
        }
        bo.setName(request.getName());
        bo.setUserId(request.getUserId());
        bo.setStudentNo(request.getStudentNo());
        bo.setGrade(request.getGrade());
        bo.setGradeLevel(request.getGradeLevel());
        bo.setSchool(request.getSchool());
        bo.setClassName(request.getClassName());
        if (request.getStatus() != null) bo.setStatus(request.getStatus());
        studentRepository.update(actor.tenantId(), bo);
    }

    /**
     * 按主键删除学生档案，事务内完成。
     * <p>学生不存在时抛 {@code ServiceException}（学生不存在）；已有能力分、学习记录、复习任务、学习计划、错题、成就或考试作答等
     * 学习数据时拒绝删除，学习历史不随档案一并清除，应改用停用状态。
     *
     * @param actor 操作主体上下文，取其租户标识限定删除范围
     * @param id 待删除学生主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        if (studentRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("学生不存在: " + id);
        }
        if (studentRepository.existsReferences(actor.tenantId(), id)) {
            throw new ServiceException("学生已有学习数据，不能删除");
        }
        studentRepository.deleteById(actor.tenantId(), id);
    }
}
