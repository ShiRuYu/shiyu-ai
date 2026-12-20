package com.shiyu.ai.education.implementation.agent;

import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyRecordRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学习概览报告生成器：汇总学生学习记录的次数、平均得分与总时长，交给 LLM 写成鼓励式报告；
 * LLM 调用失败时降级返回纯统计文本，不抛错。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReportAgent {

    /** 对话引擎，调用 LLM 把统计数据写成报告正文。 */
    private final ChatEngine chatEngine;
    /** 学习记录仓储，按学生读取全部学习记录做统计。 */
    private final StudyRecordRepository studyRecordRepository;

    /**
     * 生成学习概览报告
     *
     * @param studentId 学生 ID
     * @return 报告内容
     */
    public String generateOverviewReport(ActorContext actor, Long studentId) {
        log.info("ReportAgent.generateOverviewReport: studentIdPresent={}", studentId != null);

        // 1. 获取学习记录
        List<StudyRecordBO> records =
                studyRecordRepository.selectByStudent(actor.tenantId(), studentId);

        // 2. 统计学习数据
        int totalStudySessions = records.size();
        double totalScore =
                records.stream()
                        .filter(r -> r.getScore() != null)
                        .mapToDouble(StudyRecordBO::getScore)
                        .average()
                        .orElse(0.0);
        long totalDuration =
                records.stream()
                        .filter(r -> r.getDurationSec() != null)
                        .mapToLong(StudyRecordBO::getDurationSec)
                        .sum();

        // 3. 构建 Prompt
        String prompt = buildReportPrompt(studentId, totalStudySessions, totalScore, totalDuration);

        // 4. 调用 LLM 生成报告
        ChatResponse resp =
                chatEngine.chat(
                        ChatRequest.builder()
                                .messages(java.util.List.of(ChatMessage.text("user", prompt)))
                                .build());

        if (!resp.isSuccess()) {
            log.error(
                    "ReportAgent: LLM 报告生成失败: errorCode={}, errorMessage={}",
                    resp.getErrorCode(),
                    resp.getErrorMessage());
            return "报告生成失败，请稍后重试。\n统计数据：\n"
                    + "- 学习次数："
                    + totalStudySessions
                    + "\n"
                    + "- 平均得分："
                    + String.format("%.1f", totalScore)
                    + "\n"
                    + "- 总学习时长："
                    + (totalDuration / 60)
                    + " 分钟";
        }

        log.info("ReportAgent.generateOverviewReport: 报告生成完成");
        return resp.getContent();
    }

    private String buildReportPrompt(
            Long studentId, int totalSessions, double avgScore, long totalDurationSec) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位学习分析顾问，请根据以下学习数据生成个性化学习报告。\n\n");
        sb.append("## 学习数据\n");
        sb.append("- 学习次数：").append(totalSessions).append(" 次\n");
        sb.append("- 平均得分：").append(String.format("%.1f", avgScore)).append(" 分\n");
        sb.append("- 总学习时长：").append(totalDurationSec / 60).append(" 分钟\n\n");
        sb.append("## 报告要求\n");
        sb.append("1. 总结学生的学习概况和进步情况\n");
        sb.append("2. 指出优势科目和薄弱环节\n");
        sb.append("3. 给出有针对性的学习建议\n");
        sb.append("4. 鼓励学生继续努力\n");
        sb.append("5. 请用中文回答，语气亲切鼓励\n");
        return sb.toString();
    }
}
