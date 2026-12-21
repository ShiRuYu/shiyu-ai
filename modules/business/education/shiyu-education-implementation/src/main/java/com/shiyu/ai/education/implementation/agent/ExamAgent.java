package com.shiyu.ai.education.implementation.agent;

import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.education.implementation.domain.ExamType;
import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamTakingRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * LLM 智能组卷入口：按学科、年级与知识点范围让模型生成整卷选择题，校验后落库为草稿考试。
 *
 * <p>落库内容包括考试、大题、题目及题目与大题的关联和分值；模型失败或返回不可解析时
 * 直接抛错且不落空考试。组卷细节见 {@link #generateExam}。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExamAgent {

    /** 对话引擎，组卷时调用 LLM 生成试卷 JSON。 */
    private final ChatEngine chatEngine;
    /** 知识点查询端口，按 ID 取知识点名称拼进组卷提示词；查不到的知识点跳过。 */
    private final KnowledgePointPort knowledgePointService;
    /** 考试仓储，用于落库生成的草稿考试。 */
    private final ExamRepository examRepository;
    /** 试卷组成仓储，用于落库试卷大题与题目关联。 */
    private final ExamTakingRepository composition;
    /** 题目仓储，用于落库 LLM 生成的试卷题目。 */
    private final QuestionRepository questionRepository;
    /** 编程式事务执行器：仅落库阶段进事务，LLM 调用在事务外。 */
    private final TransactionTemplateExecutor transactions;

    /**
     * 智能组卷：调用 LLM 生成试卷，解析后完整落库（考试、大题、题目及分值）。
     *
     * <p>生成的试卷为草稿，起止时间为生成时刻起的 {@code durationMin} 分钟窗口，
     * 题目均为同科、同年级的保密选择题，满足发布校验，可直接发布或再编辑。
     * LLM 返回不可用时直接失败，不落空考试。
     *
     * <p>本方法本身不在事务内：知识点查询与同步 LLM 调用（秒级到分钟级）都在事务外完成，
     * 只有最后的落库进一个短事务，避免长占数据库连接（H2 单连接部署下会阻塞全站）。
     * 调用方不得把本方法包进外层事务，否则连接仍被 LLM 调用全程占用。
     *
     * @param subjectCode 学科编码
     * @param grade 年级
     * @param knowledgeIds 知识点范围，可为 null（视为不限定知识点）
     * @param durationMin 考试时长（分钟）
     * @param teacherId 出卷教师 ID
     * @return 生成的试卷
     */
    public ExamBO generateExam(
            ActorContext actor,
            String subjectCode,
            Integer grade,
            List<Long> knowledgeIds,
            Integer durationMin,
            Long teacherId) {
        Objects.requireNonNull(actor, "actor");
        log.info(
                "ExamAgent.generateExam: subject={}, grade={}, knowledgeIds={}",
                subjectCode,
                grade,
                knowledgeIds);

        // 1. 收集知识点详情（事务外；null 列表/元素、查不到的知识点都跳过）
        List<String> knowledgeNames = new ArrayList<>();
        if (knowledgeIds != null) {
            for (Long kid : knowledgeIds) {
                if (kid == null) continue;
                try {
                    KnowledgeResponse k = knowledgePointService.getResponse(actor, kid);
                    if (k != null && k.name() != null && !k.name().isBlank()) {
                        knowledgeNames.add(k.name());
                    }
                } catch (Exception e) {
                    log.warn("ExamAgent: 知识点 {} 不存在", kid);
                }
            }
        }

        // 2. 构建组卷 Prompt
        String prompt = buildExamPrompt(subjectCode, grade, knowledgeNames, durationMin);

        // 3. 调用 LLM 生成试卷
        ChatResponse resp =
                chatEngine.chat(
                        ChatRequest.builder()
                                .tenantId(actor.tenantId().value())
                                .userId(actor.userId().value())
                                .messages(java.util.List.of(ChatMessage.text("user", prompt)))
                                .build());

        if (resp == null || !resp.isSuccess()) {
            log.error(
                    "ExamAgent: LLM 组卷失败: {}",
                    resp == null ? "响应为空" : resp.getErrorMessage());
            throw new RuntimeException("AI 组卷服务暂时不可用，请稍后重试");
        }

        // 4. 解析 LLM 返回的试卷内容；不可用时明确失败，不落空考试。
        GeneratedPaper paper = parsePaper(resp.getContent());
        int totalScore = validatePaper(paper);

        // 5. 落库考试、大题与题目：唯一的事务段，任一步失败整卷回滚。
        return transactions.executeNew(
                () ->
                        persistExam(
                                actor,
                                subjectCode,
                                grade,
                                durationMin,
                                teacherId,
                                paper,
                                totalScore,
                                knowledgeNames));
    }

    /** 事务内落库：考试、大题、题目及关联分值一次写入。 */
    private ExamBO persistExam(
            ActorContext actor,
            String subjectCode,
            Integer grade,
            Integer durationMin,
            Long teacherId,
            GeneratedPaper paper,
            int totalScore,
            List<String> knowledgeNames) {
        int duration = durationMin == null || durationMin <= 0 ? 60 : durationMin;
        LocalDateTime startTime = LocalDateTime.now();
        ExamBO exam = new ExamBO();
        exam.setSubjectCode(subjectCode);
        exam.setGrade(grade);
        exam.setTeacherId(teacherId);
        exam.setDurationMin(duration);
        exam.setType(ExamType.AI_GENERATED.getCode());
        exam.setTotalScore(totalScore);
        exam.setStatus(0);
        exam.setName(
                paper.name() != null && !paper.name().isBlank()
                        ? paper.name()
                        : subjectCode + " Grade " + grade + " 智能组卷");
        exam.setStartTime(startTime);
        exam.setEndTime(startTime.plusMinutes(duration));
        examRepository.insert(actor.tenantId(), exam);

        int sectionOrder = 0;
        for (GeneratedSection section : paper.sections()) {
            Long sectionId =
                    composition.insertSection(
                            actor.tenantId(),
                            exam.getId(),
                            section.name(),
                            ++sectionOrder,
                            BigDecimal.valueOf(section.questions().get(0).score()));
            int questionOrder = 0;
            for (GeneratedQuestion generated : section.questions()) {
                QuestionBO question = toQuestion(generated, subjectCode, grade, section, knowledgeNames);
                questionRepository.insert(actor.tenantId(), question);
                composition.insertQuestionLink(
                        actor.tenantId(),
                        exam.getId(),
                        sectionId,
                        question.getId(),
                        ++questionOrder,
                        BigDecimal.valueOf(generated.score()));
            }
        }

        log.info(
                "ExamAgent.generateExam: 组卷完成, examId={}, totalScore={}",
                exam.getId(),
                totalScore);
        return exam;
    }

    /** 解析 LLM 返回的试卷 JSON；提取引导语/代码块包裹后的第一个 JSON 对象。 */
    private GeneratedPaper parsePaper(String content) {
        if (content == null || content.isBlank()) {
            throw new RuntimeException("AI 组卷结果为空，请稍后重试");
        }
        try {
            String json = JSONUtils.extractJsonFragment(content);
            GeneratedPaper paper = JSONUtils.parseObject(json, GeneratedPaper.class);
            if (paper == null) {
                throw new RuntimeException("AI 组卷结果为空，请稍后重试");
            }
            return paper;
        } catch (RuntimeException e) {
            log.error("ExamAgent: 无法解析 AI 组卷结果", e);
            throw new RuntimeException("AI 组卷结果无法解析，请稍后重试", e);
        }
    }

    /**
     * 校验解析出的试卷：至少一个大题、每题题干/选项/答案/分值齐全。
     *
     * @return 试卷总分（各题分值之和）
     */
    private int validatePaper(GeneratedPaper paper) {
        if (paper.sections() == null || paper.sections().isEmpty()) {
            throw new RuntimeException("AI 组卷结果不可用：试卷没有任何大题");
        }
        int total = 0;
        for (GeneratedSection section : paper.sections()) {
            if (section == null
                    || section.name() == null
                    || section.name().isBlank()
                    || section.questions() == null
                    || section.questions().isEmpty()) {
                throw new RuntimeException("AI 组卷结果不可用：存在空的大题");
            }
            for (GeneratedQuestion question : section.questions()) {
                total += validateQuestion(question);
            }
        }
        if (total <= 0) {
            throw new RuntimeException("AI 组卷结果不可用：试卷总分为 0");
        }
        return total;
    }

    /**
     * 校验一道组卷题目：仅支持选择题，答案须为选项范围内的单个字母。
     *
     * @return 该题分值
     */
    private int validateQuestion(GeneratedQuestion question) {
        if (question == null || question.title() == null || question.title().isBlank()) {
            throw new RuntimeException("AI 组卷结果不可用：存在无题干的题目");
        }
        if (question.options() == null || question.options().size() < 2 || question.options().size() > 26) {
            throw new RuntimeException("AI 组卷结果不可用：选择题选项数量无效");
        }
        if (question.options().stream().anyMatch(o -> o == null || o.isBlank())) {
            throw new RuntimeException("AI 组卷结果不可用：选择题存在空选项");
        }
        if (question.answer() == null
                || !question.answer().matches("[A-Z]")
                || question.answer().charAt(0) - 'A' >= question.options().size()) {
            throw new RuntimeException("AI 组卷结果不可用：选择题答案不在选项范围内");
        }
        if (question.score() == null || question.score() <= 0) {
            throw new RuntimeException("AI 组卷结果不可用：存在无分值的题目");
        }
        return question.score();
    }

    /** LLM 生成的选择题落库为保密选择题：与考试同科、同年级，发布校验可直接通过。 */
    private QuestionBO toQuestion(
            GeneratedQuestion generated,
            String subjectCode,
            Integer grade,
            GeneratedSection section,
            List<String> knowledgeNames) {
        QuestionBO question = new QuestionBO();
        question.setType(QuestionType.CHOICE);
        question.setPurpose(QuestionPurpose.EXAM_PRIVATE);
        question.setSubjectCode(subjectCode);
        question.setGrade(grade);
        question.setDifficulty(
                section.difficulty() == null || section.difficulty() < 1 || section.difficulty() > 4
                        ? 2
                        : section.difficulty());
        question.setTitle(generated.title());
        question.setOptions(JSONUtils.toJsonString(generated.options()));
        question.setAnswer(generated.answer());
        question.setAnalysis(generated.analysis());
        question.setSource("AI_GENERATED");
        question.setTags(JSONUtils.toJsonString(knowledgeNames));
        question.setStatus(1);
        return question;
    }

    private String buildExamPrompt(
            String subjectCode, Integer grade, List<String> knowledgeNames, Integer durationMin) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位经验丰富的 K12 出卷教师，请根据以下要求生成一份试卷。\n\n");
        sb.append("## 基本信息\n");
        sb.append("- 学科：").append(subjectCode).append("\n");
        sb.append("- 年级：").append(grade).append(" 年级\n");
        sb.append("- 考试时长：").append(durationMin).append(" 分钟\n\n");

        if (!knowledgeNames.isEmpty()) {
            sb.append("## 考察知识点\n");
            for (String name : knowledgeNames) {
                sb.append("- ").append(name).append("\n");
            }
            sb.append("\n");
        }

        sb.append("## 试卷结构（全部为选择题，共 20 题，总分 100 分）\n");
        sb.append("1. 选择题（基础）：10 题，每题 3 分\n");
        sb.append("2. 选择题（中等）：5 题，每题 4 分\n");
        sb.append("3. 选择题（较难）：5 题，每题 10 分\n\n");

        sb.append("## 注意事项\n");
        sb.append("1. 难度分布：基础题 40%，中等题 40%，难题 20%\n");
        sb.append("2. 每题给出参考答案和解析\n");
        sb.append("3. 请用中文出题\n\n");

        sb.append("## 输出格式\n");
        sb.append("只输出一个 JSON 对象，不要输出其他文字，不要用 Markdown 代码块包裹：\n");
        sb.append(
                "{\"name\":\"试卷名称\",\"sections\":[{\"name\":\"选择题（基础）\",\"difficulty\":1,"
                        + "\"questions\":[{\"title\":\"题干\",\"options\":[\"选项1\",\"选项2\",\"选项3\",\"选项4\"],"
                        + "\"answer\":\"A\",\"score\":3,\"analysis\":\"解析\"}]}]}\n");
        sb.append("要求：options 为 4 个不带字母前缀的选项文本；answer 为正确选项的字母（A/B/C/D）；");
        sb.append("score 为整数分值；各题分值之和即为试卷总分。\n");

        return sb.toString();
    }

    /** LLM 返回的试卷 JSON 结构。 */
    record GeneratedPaper(String name, List<GeneratedSection> sections) {}

    /** LLM 返回的试卷大题 JSON 结构。 */
    record GeneratedSection(String name, Integer difficulty, List<GeneratedQuestion> questions) {}

    /** LLM 返回的试卷题目 JSON 结构：仅选择题。 */
    record GeneratedQuestion(
            String title, List<String> options, String answer, Integer score, String analysis) {}
}
