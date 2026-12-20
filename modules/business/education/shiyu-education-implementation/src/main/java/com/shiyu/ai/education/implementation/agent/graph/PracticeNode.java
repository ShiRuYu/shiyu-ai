package com.shiyu.ai.education.implementation.agent.graph;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.education.implementation.domain.DifficultyLevel;
import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import com.shiyu.ai.education.contract.agent.EduFieldKey;

/**
 * 智能出题节点（LLM_CALL）：按学生总体掌握度映射难度（&lt;40 基础、40–69 中等、
 * 70–89 困难、≥90 竞赛），让 LLM 生成选择题与填空题，逐行解析 JSON 并校验后
 * 落库为公开练习题；非法题目行直接丢弃，LLM 失败时返回空题集的失败输出。
 */
@Slf4j
@Getter
@Setter
@SuppressWarnings("this-escape")
public class PracticeNode extends BaseNode {

    /** 对话引擎，调用 LLM 按知识点与难度出题。 */
    private final ChatEngine chatEngine;

    /** 题目仓储：为 null 时只返回解析结果，不落库（兼容直接构造）。 */
    private final QuestionRepository questionRepository;

    /** 默认出题数量 */
    private int defaultCount = 5;

    /** 调用方未提供年级时的回退值（初中起始年级）；上游应传入学生实际年级。 */
    static final int DEFAULT_GRADE = 7;

    /**
     * 无仓储构造：只返回解析出的题目不落库，默认出 5 题。
     *
     * @param chatEngine 出题用的对话引擎
     */
    public PracticeNode(ChatEngine chatEngine) {
        this(chatEngine, null);
    }

    /**
     * 带仓储构造：生成的题目落库，默认出 5 题，节点名固定为 {@code practice}。
     *
     * @param chatEngine 出题用的对话引擎
     * @param questionRepository 题目仓储，为 null 时只返回解析结果，不落库
     */
    public PracticeNode(ChatEngine chatEngine, QuestionRepository questionRepository) {
        super();
        this.getConfig().setNodeType(NodeType.LLM_CALL);
        this.getConfig().setNodeName("practice");
        this.chatEngine = chatEngine;
        this.questionRepository = questionRepository;
    }

    /**
     * 无仓储构造并指定默认题数：只返回解析出的题目不落库。
     *
     * @param chatEngine 出题用的对话引擎
     * @param defaultCount 输入未给 practiceCount 时的出题数量
     */
    public PracticeNode(ChatEngine chatEngine, int defaultCount) {
        this(chatEngine, null, defaultCount);
    }

    /**
     * 全参构造：题目落库（仓储为 null 时不落库），并指定默认题数。
     *
     * @param chatEngine 出题用的对话引擎
     * @param questionRepository 题目仓储，为 null 时只返回解析结果，不落库
     * @param defaultCount 输入未给 practiceCount 时的出题数量
     */
    public PracticeNode(
            ChatEngine chatEngine, QuestionRepository questionRepository, int defaultCount) {
        this(chatEngine, questionRepository);
        this.defaultCount = defaultCount;
    }

    /**
     * 依据上游传入的知识点与掌握度出题：定难度、定年级（缺失或非法时默认 7 年级），
     * 调 LLM 后逐行解析校验并落库，落库失败的题丢弃。
     *
     * <p>缺知识点上下文返回失败输出；tenantId/userId 缺失或非正数抛
     * {@link IllegalArgumentException}；LLM 失败返回题数为 0 的失败输出。
     *
     * @param input 图输入，含 knowledge、overallScore、practiceCount、grade 及租户/用户 ID
     * @return 含题目列表、题数、落库数、难度等级与年级的输出，practiceDone 恒为 true
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("PracticeNode: 智能出题");

        @SuppressWarnings("unchecked")
        KnowledgeResponse knowledge = input.getParameter(EduFieldKey.KNOWLEDGE.key(), null);
        Double overallScore = input.getParameter(EduFieldKey.OVERALL_SCORE.key(), 0.0);
        Integer count = input.getParameter(EduFieldKey.PRACTICE_COUNT.key(), defaultCount);
        Long studentId = input.getParameter(EduFieldKey.STUDENT_ID.key(), null);

        if (knowledge == null) {
            NodeOutput err = new NodeOutput();
            err.setSuccess(false);
            err.setMsg("缺少 knowledge 上下文");
            return err;
        }

        // 能力值 → 难度映射
        DifficultyLevel difficulty = mapDifficulty(overallScore);

        // 年级取自输入，未提供时用默认值（不再写死 8 年级）。
        int grade = resolveGrade(input);

        // 构建 Prompt
        String prompt = buildPracticePrompt(knowledge, difficulty, count);

        // 调用 LLM
        long tenantId = requirePositiveLong(input, "tenantId");
        long userId = requirePositiveLong(input, "userId");
        ChatResponse resp =
                chatEngine.chat(
                        ChatRequest.builder()
                                .platform("default")
                                .tenantId(tenantId)
                                .userId(userId)
                                .messages(java.util.List.of(ChatMessage.text("user", prompt)))
                                .build());

        NodeOutput output = new NodeOutput();
        if (!resp.isSuccess()) {
            log.error(
                    "AI 出题失败: tenantId={}, userId={}, errorMessage={}",
                    tenantId,
                    userId,
                    resp.getErrorMessage());
            output.setSuccess(false);
            output.setMsg(failureMessage("AI 出题失败，请稍后重试", resp.getErrorMessage()));
            output.addData(EduFieldKey.PRACTICE_QUESTIONS.key(), new ArrayList<QuestionBO>());
            output.addData(EduFieldKey.QUESTION_COUNT.key(), 0);
        } else {
            // 用 JSON 解析器解析 LLM 返回的题目，并落库。
            List<QuestionBO> questions =
                    parseQuestions(resp.getContent(), knowledge, difficulty, grade);
            List<QuestionBO> persisted = persistQuestions(tenantId, questions);
            output.setSuccess(true);
            output.setMsg("出题成功");
            output.addData(EduFieldKey.PRACTICE_QUESTIONS.key(), persisted);
            output.addData(EduFieldKey.QUESTION_COUNT.key(), persisted.size());
            output.addData(EduFieldKey.PERSISTED_COUNT.key(), persisted.size());
        }
        output.addData(EduFieldKey.PRACTICE_DONE.key(), true);
        output.addData(EduFieldKey.DIFFICULTY_LEVEL.key(), difficulty.getLevel());
        output.addData(EduFieldKey.DIFFICULTY_NAME.key(), difficulty.getName());
        output.addData(EduFieldKey.GRADE.key(), grade);

        log.info(
                "PracticeNode: 生成 {} 道 {} 难度的题目",
                output.getData(EduFieldKey.QUESTION_COUNT.key(), 0),
                difficulty.getName());
        return output;
    }

    private String buildPracticePrompt(
            KnowledgeResponse knowledge, DifficultyLevel difficulty, int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位经验丰富的 K12 出题教师，请根据以下要求生成练习题。\n\n");
        sb.append("## 知识点\n");
        sb.append("- 名称：").append(knowledge.name()).append("\n");
        if (knowledge.description() != null && !knowledge.description().isBlank()) {
            sb.append("- 描述：").append(knowledge.description()).append("\n");
        }
        sb.append("\n");
        sb.append("## 出题要求\n");
        sb.append("- 题目难度：").append(difficulty.getName()).append("\n");
        sb.append("- 题目数量：").append(count).append(" 道\n");
        sb.append("- 题目类型：选择题（60%）和填空题（40%）\n\n");
        sb.append("## 输出格式\n");
        sb.append("每行一个 JSON：\n");
        sb.append(
                "{\"type\":\"CHOICE\",\"title\":\"题干\",\"options\":[\"A.\",\"B.\",\"C.\",\"D.\"],\"answer\":\"A\",\"analysis\":\"解析\",\"ability_dimension\":\"apply\"}\n");
        sb.append(
                "{\"type\":\"FILL\",\"title\":\"题干___\",\"options\":null,\"answer\":\"答案\",\"analysis\":\"解析\",\"ability_dimension\":\"remember\"}\n");
        sb.append("仅输出 JSON 数据，用中文出题。\n");
        return sb.toString();
    }

    private DifficultyLevel mapDifficulty(double overallScore) {
        if (overallScore < 40) return DifficultyLevel.BASIC;
        if (overallScore < 70) return DifficultyLevel.MEDIUM;
        if (overallScore < 90) return DifficultyLevel.HARD;
        return DifficultyLevel.COMPETITION;
    }

    /** 年级取自输入的 grade 参数；缺失或非法时用默认值。 */
    private int resolveGrade(NodeInput input) {
        Object raw = input.getParameter(EduFieldKey.GRADE.key(), null);
        if (raw instanceof Number number) {
            int grade = number.intValue();
            if (grade >= 1 && grade <= 12) return grade;
            log.warn("PracticeNode: 输入年级 {} 非法，使用默认值 {}", grade, DEFAULT_GRADE);
        }
        return DEFAULT_GRADE;
    }

    /**
     * 把解析出的练习题落库为公开练习题；未配仓储时只返回解析结果。
     *
     * <p>落库失败的题目会被丢弃并记日志，只返回成功落库的题，避免下游拿到库里不存在的题目。
     */
    private List<QuestionBO> persistQuestions(long tenantId, List<QuestionBO> questions) {
        if (questionRepository == null) {
            log.debug("PracticeNode: 未配置题目仓储，跳过落库");
            return questions;
        }
        List<QuestionBO> persisted = new ArrayList<>();
        for (QuestionBO question : questions) {
            try {
                questionRepository.insert(new TenantId(tenantId), question);
                persisted.add(question);
            } catch (RuntimeException e) {
                log.warn("PracticeNode: 练习题落库失败，已丢弃: title={}", question.getTitle(), e);
            }
        }
        return persisted;
    }

    private List<QuestionBO> parseQuestions(
            String content, KnowledgeResponse knowledge, DifficultyLevel difficulty, int grade) {
        List<QuestionBO> questions = new ArrayList<>();
        if (content == null || content.isBlank()) return questions;
        String[] lines = content.split("\n");
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].trim();
            if (line.isEmpty() || line.startsWith("```")) continue;
            try {
                GeneratedPracticeQuestion parsed =
                        JSONUtils.parseObject(line, GeneratedPracticeQuestion.class);
                QuestionBO question = toQuestion(parsed, knowledge, difficulty, grade);
                if (question != null) questions.add(question);
            } catch (RuntimeException e) {
                log.warn("解析题目行失败: lineIndex={}", index, e);
            }
        }
        return questions;
    }

    /**
     * 校验并转换一道 LLM 生成的练习题；题干或答案缺失、选择题选项/答案非法时返回 null（丢弃该行）。
     */
    private QuestionBO toQuestion(
            GeneratedPracticeQuestion parsed,
            KnowledgeResponse knowledge,
            DifficultyLevel difficulty,
            int grade) {
        if (parsed == null || parsed.title() == null || parsed.title().isBlank()) return null;
        if (parsed.answer() == null || parsed.answer().isBlank()) return null;
        QuestionType type;
        try {
            type =
                    parsed.type() == null || parsed.type().isBlank()
                            ? (parsed.options() != null && !parsed.options().isEmpty()
                                    ? QuestionType.CHOICE
                                    : QuestionType.FILL)
                            : QuestionType.fromCode(parsed.type());
        } catch (IllegalArgumentException unknownType) {
            return null;
        }
        if (type == QuestionType.CHOICE) {
            if (parsed.options() == null || parsed.options().size() < 2 || parsed.options().size() > 26) {
                return null;
            }
            if (parsed.options().stream().anyMatch(o -> o == null || o.isBlank())) {
                return null;
            }
            String answer = parsed.answer().strip().toUpperCase();
            if (!answer.matches("[A-Z]") || answer.charAt(0) - 'A' >= parsed.options().size()) {
                return null;
            }
        }
        QuestionBO question = new QuestionBO();
        question.setType(type);
        question.setPurpose(QuestionPurpose.PRACTICE);
        question.setSubjectCode(parseSubjectCode(knowledge.code()));
        question.setGrade(grade);
        question.setDifficulty(difficulty.getLevel());
        question.setTitle(parsed.title());
        question.setOptions(
                parsed.options() == null ? null : JSONUtils.toJsonString(parsed.options()));
        question.setAnswer(parsed.answer().strip());
        question.setAnalysis(parsed.analysis());
        question.setAbilityDimension(parsed.ability_dimension());
        question.setSource("AI_GENERATED");
        question.setTags("[\"" + knowledge.name() + "\"]");
        question.setStatus(1);
        return question;
    }

    private String parseSubjectCode(String code) {
        if (code == null) return "MATH";
        String u = code.toUpperCase();
        if (u.startsWith("MATH") || u.startsWith("M")) return "MATH";
        if (u.startsWith("PHYS") || u.startsWith("P")) return "PHYSICS";
        if (u.startsWith("ENG") || u.startsWith("E")) return "ENGLISH";
        if (u.startsWith("CHN") || u.startsWith("CH")) return "CHINESE";
        return "MATH";
    }

    private long requirePositiveLong(NodeInput input, String key) {
        Object value = input.getParameter(key);
        if (!(value instanceof Number number) || number.longValue() <= 0) {
            throw new IllegalArgumentException(key + " is required");
        }
        return number.longValue();
    }

    /**
     * 声明入参：knowledge 与 overallScore 由上游节点传入，practiceCount（默认 5）
     * 与 grade（1–12，默认 7）为可选 API 参数。
     *
     * @return 四个参数的声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("knowledge", "object", "知识点详情"),
                NodeInputParam.previous("overallScore", "number", "总体掌握度（用于自动适配难度）"),
                NodeInputParam.apiOptional("practiceCount", "number", "题目数量（默认5）", 5),
                NodeInputParam.apiOptional(
                        "grade", "number", "年级（1-12，未提供时默认 " + DEFAULT_GRADE + "）", DEFAULT_GRADE));
    }

    /** LLM 返回的单行练习题 JSON 结构（每行一个 JSON）。 */
    record GeneratedPracticeQuestion(
            String type,
            String title,
            List<String> options,
            String answer,
            String analysis,
            String ability_dimension) {}
}
