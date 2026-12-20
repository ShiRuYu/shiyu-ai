package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.WrongQuestionBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * {@code edu_wrong_question} 行：学生错题本中的一条记录。
 * studentId + questionId 定位错题，knowledgeId 为题目所属知识点，
 * studentAnswer 保存最近一次错误作答，correctTimes 为之后连续答对的次数（上限 2，
 * 非累计）：连续答对 2 次 status 置 0 已攻克，再答错清零且 status 恢复 1。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_wrong_question")
@AutoMapper(target = WrongQuestionBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class WrongQuestionDO extends TenantEntity {

    /**
     * 主键（自增），错题记录标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 错题所属学生标识，关联 edu_student，与 questionId 共同定位一条错题。
     */
    private Long studentId;
    /**
     * 答错的题目标识，关联 edu_question。
     */
    private Long questionId;
    /**
     * 错题所属知识点标识。
     */
    private Long knowledgeId;
    /**
     * 学生最近一次错误作答。
     */
    private String studentAnswer;
    /**
     * 入册后连续答对的次数，上限 2；答错清零，达到 2 时 status 置 0 已攻克。
     */
    private Integer correctTimes;
    /**
     * 错题首次入册时间。
     */
    private LocalDateTime createdAt;
    /**
     * 错题记录的最近更新时间。
     */
    private LocalDateTime updatedAt;
}
