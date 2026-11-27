package com.shiyu.ai.education.contract.agent;

import java.util.HashMap;
import java.util.Map;

/**
 * 教育图状态字段键的注册表。
 *
 * <p>与框架侧的 {@code FieldKey} 对应，归教育模块所有：教育是业务模块，不属于基础建设，
 * 其状态键不应进入 agent-contract。字符串保持历史扁平名字（如 {@code studentId}），不加前缀——
 * 键的归属由本枚举本身标明，不需要再靠字符串前缀重复表达；框架侧对未知键原样透传，检查点兼容零成本。
 *
 * @see com.shiyu.ai.education.contract.agent.EducationNodeTypes
 */
public enum EduFieldKey {
    STUDENT_ID("studentId"),
    KNOWLEDGE_ID("knowledgeId"),
    KNOWLEDGE("knowledge"),
    KNOWLEDGE_NAME("knowledgeName"),
    KNOWLEDGE_DESC("knowledgeDesc"),
    PREREQUISITES("prerequisites"),
    ABILITY("ability"),
    OVERALL_SCORE("overallScore"),
    PRACTICE_COUNT("practiceCount"),
    PRACTICE_QUESTIONS("practiceQuestions"),
    QUESTION_COUNT("questionCount"),
    PERSISTED_COUNT("persistedCount"),
    PRACTICE_DONE("practiceDone"),
    DIFFICULTY_LEVEL("difficultyLevel"),
    DIFFICULTY_NAME("difficultyName"),
    GRADE("grade"),
    PRACTICE_RECORD_ID("practiceRecordId"),
    SCORE_ANALYSIS_DONE("scoreAnalysisDone"),
    PRACTICE_SCORE("practiceScore"),
    ANALYSIS_APPLIED("analysisApplied"),
    REVIEW_NEEDED("reviewNeeded"),
    MISSING_PREREQUISITE_IDS("missingPrerequisiteIds"),
    HAS_MISSING_PREREQS("hasMissingPrereqs"),
    REVIEW_TASKS("reviewTasks"),
    REVIEW_DATES("reviewDates"),
    REVIEW_COUNT("reviewCount"),
    REVIEW_SCHEDULED("reviewScheduled"),
    TEACH_CONTENT("teachContent"),
    TEACH_DONE("teachDone");

    private final String key;

    EduFieldKey(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    private static final Map<String, EduFieldKey> BY_KEY = new HashMap<>();

    static {
        for (EduFieldKey fk : values()) {
            BY_KEY.put(fk.key, fk);
        }
    }

    public static EduFieldKey fromKey(String key) {
        return key == null ? null : BY_KEY.get(key);
    }
}
