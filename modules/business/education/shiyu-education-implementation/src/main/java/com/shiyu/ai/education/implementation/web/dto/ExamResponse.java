package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.ExamBO;

import io.github.linpeilie.annotations.AutoMapper;
import java.time.LocalDateTime;

/**
 * 考试响应：考试列表/详情返回前端，由 ExamBO 经 AutoMapper 同名字段映射。
 *
 * @param id 考试标识
 * @param name 考试名称
 * @param type 考试类型编码
 * @param subjectCode 学科编码
 * @param grade 适用年级
 * @param teacherId 出卷教师标识，可为 null
 * @param durationMin 考试时长，分钟
 * @param totalScore 试卷总分
 * @param status 状态编码
 * @param startTime 开考时间，可为 null 表示未定
 * @param endTime 结束时间，可为 null 表示未定
 */
@AutoMapper(target = ExamBO.class)
public record ExamResponse(
        Long id,
        String name,
        String type,
        String subjectCode,
        Integer grade,
        Long teacherId,
        Integer durationMin,
        Integer totalScore,
        Integer status,
        LocalDateTime startTime,
        LocalDateTime endTime) {}
