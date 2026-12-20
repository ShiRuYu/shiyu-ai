package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.QuestionBO;

import io.github.linpeilie.annotations.AutoMapper;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 题目响应：题库列表/详情返回前端，由 QuestionBO 经 AutoMapper 同名字段映射。
 * 含答案与解析，仅供教师/管理侧与练习结算后展示，考试作答走专用视图。
 *
 * @param id 题目标识
 * @param code 题目编码
 * @param type 题型编码（QuestionType）
 * @param purpose 用途：PRACTICE 练习题，EXAM_PRIVATE 考试专用
 * @param subjectCode 学科编码
 * @param grade 适用年级
 * @param difficulty 难度等级
 * @param abilityDimension 考查的布鲁姆能力维度
 * @param title 题干
 * @param options 选项 JSON 文本，非选择题可为空
 * @param answer 参考答案
 * @param analysis 解析文本，可为空
 * @param tags 标签文本，可为空
 * @param usedCount 被使用次数
 */
@AutoMapper(target = QuestionBO.class)
public record QuestionResponse(
        Long id,
        String code,
        String type,
        @Schema(allowableValues = {"PRACTICE", "EXAM_PRIVATE"}) String purpose,
        String subjectCode,
        Integer grade,
        Integer difficulty,
        String abilityDimension,
        String title,
        String options,
        String answer,
        String analysis,
        String tags,
        Long usedCount) {}
