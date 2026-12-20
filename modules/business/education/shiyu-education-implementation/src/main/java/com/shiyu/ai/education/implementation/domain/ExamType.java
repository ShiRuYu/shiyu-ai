package com.shiyu.ai.education.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 定义 考试 Type 可用的枚举值及其业务语义。
 */
@Getter
@AllArgsConstructor
public enum ExamType {
    DAILY_QUIZ("DAILY_QUIZ", "随堂测验"),
    UNIT_TEST("UNIT_TEST", "单元测试"),
    MIDTERM("MIDTERM", "期中考试"),
    FINAL("FINAL", "期末考试"),
    MOCK("MOCK", "模拟考试"),
    AI_GENERATED("AI_GENERATED", "AI 组卷");

    /**
     * 考试类型编码，与 edu_exam.type 的落库取值一致（如 DAILY_QUIZ、AI_GENERATED）。
     */
    private final String code;
    /**
     * 考试类型中文名称（随堂测验/单元测试/期中考试/期末考试/模拟考试/AI 组卷），展示用。
     */
    private final String name;
}
