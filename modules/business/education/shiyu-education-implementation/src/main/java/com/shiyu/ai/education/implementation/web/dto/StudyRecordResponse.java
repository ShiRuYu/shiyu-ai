package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;

import io.github.linpeilie.annotations.AutoMapper;

import java.time.LocalDateTime;

/**
 * 学习记录响应：学习历史列表返回前端，由 StudyRecordBO 经 AutoMapper 映射。
 *
 * @param id 记录标识
 * @param studentId 学生标识
 * @param knowledgeId 知识点标识，非知识点学习可为 null
 * @param recordType 记录类型编码（RecordType：LEARN/PRACTICE/REVIEW/EXAM）
 * @param questionId 关联题目标识，非答题记录为 null
 * @param score 得分，可为 null
 * @param accuracy 正确率，可为 null
 * @param durationSec 学习时长，秒
 * @param createTime 记录创建时间
 */
@AutoMapper(target = StudyRecordBO.class)
public record StudyRecordResponse(
        Long id,
        Long studentId,
        Long knowledgeId,
        String recordType,
        Long questionId,
        Double score,
        Double accuracy,
        Integer durationSec,
        LocalDateTime createTime) {}
