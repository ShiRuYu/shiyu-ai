package com.shiyu.ai.education.implementation.agent.graph;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.implementation.domain.AbilityValue;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import com.shiyu.ai.education.contract.agent.EduFieldKey;

/**
 * 教学讲解节点（LLM_CALL）：用上游能力查询给出的知识点、前置知识与学生掌握度
 * 拼提示词，让 LLM 生成个性化讲解；掌握度越低讲解越基础，含生活化例子与重点总结。
 */
@Slf4j
@Getter
@Setter
@SuppressWarnings("this-escape")
public class TeachNode extends BaseNode {

    /** 对话引擎，调用 LLM 生成教学讲解。 */
    private final ChatEngine chatEngine;

    /**
     * 注入对话引擎，节点名固定为 {@code teach}。
     *
     * @param chatEngine 生成讲解用的对话引擎
     */
    public TeachNode(ChatEngine chatEngine) {
        super();
        this.getConfig().setNodeType(NodeType.LLM_CALL);
        this.getConfig().setNodeName("teach");
        this.chatEngine = chatEngine;
    }

    /**
     * 依据知识点、前置列表与能力值生成讲解并写入 teachContent。
     *
     * <p>缺 knowledge 上下文返回失败输出（说明能力查询节点未先执行）；
     * tenantId/userId 缺失或非正数抛 {@link IllegalArgumentException}；
     * LLM 失败返回失败输出并附兜底文案，teachDone 两种情况都置 true。
     *
     * @param input 图输入，含 knowledge、prerequisites、ability 及租户/用户 ID
     * @return 含讲解内容与 teachDone 标记的输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("TeachNode: AI 讲解知识点");

        // 从 State 读取上下文
        @SuppressWarnings("unchecked")
        KnowledgeResponse knowledge = input.getParameter(EduFieldKey.KNOWLEDGE.key(), null);
        @SuppressWarnings("unchecked")
        List<KnowledgeResponse> prerequisites = input.getParameter(EduFieldKey.PREREQUISITES.key(), List.of());
        @SuppressWarnings("unchecked")
        AbilityValue ability = input.getParameter(EduFieldKey.ABILITY.key(), null);

        if (knowledge == null) {
            NodeOutput err = new NodeOutput();
            err.setSuccess(false);
            err.setMsg("缺少 knowledge 上下文，请确认 AbilityQueryNode 已先执行");
            return err;
        }

        double overallScore = ability != null ? ability.overallScore() : 0.0;

        // 构建 Prompt
        String prompt = buildTeachPrompt(knowledge, prerequisites, overallScore, ability);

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
                    "LLM 教学调用失败: tenantId={}, userId={}, errorMessage={}",
                    tenantId,
                    userId,
                    resp.getErrorMessage());
            output.setSuccess(false);
            output.setMsg(failureMessage("LLM 教学调用失败，请稍后重试", resp.getErrorMessage()));
            output.addData(EduFieldKey.TEACH_CONTENT.key(), "AI 教学服务暂时不可用，请稍后重试。");
        } else {
            output.setSuccess(true);
            output.setMsg("教学讲解成功");
            output.addData(EduFieldKey.TEACH_CONTENT.key(), resp.getContent());
        }
        output.addData(EduFieldKey.TEACH_DONE.key(), true);

        log.info(
                "TeachNode: 讲解完成, 内容长度={}",
                resp.getContent() != null ? resp.getContent().length() : 0);
        return output;
    }

    private String buildTeachPrompt(
            KnowledgeResponse knowledge,
            List<KnowledgeResponse> prerequisites,
            double overallScore,
            AbilityValue ability) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位经验丰富的 K12 教师，请根据以下信息为学生讲解知识点。\n\n");
        sb.append("## 当前知识点\n");
        sb.append("- 名称：").append(knowledge.name()).append("\n");
        if (knowledge.description() != null && !knowledge.description().isBlank()) {
            sb.append("- 描述：").append(knowledge.description()).append("\n");
        }
        sb.append("- 难度等级：")
                .append(knowledge.difficulty() != null ? knowledge.difficulty() : "未标注")
                .append("\n\n");

        if (prerequisites != null && !prerequisites.isEmpty()) {
            sb.append("## 前置知识（学生已掌握）\n");
            for (KnowledgeResponse pre : prerequisites) {
                sb.append("- ").append(pre.name()).append("\n");
            }
            sb.append("\n");
        }

        sb.append("## 学生当前水平\n");
        sb.append("- 总体掌握度：").append(String.format("%.1f%%", overallScore)).append("\n");
        if (ability != null) {
            sb.append("- 记忆：").append(String.format("%.1f", ability.remember())).append("\n");
            sb.append("- 理解：").append(String.format("%.1f", ability.understand())).append("\n");
            sb.append("- 应用：").append(String.format("%.1f", ability.apply())).append("\n");
        }
        sb.append("\n");

        sb.append("## 教学要求\n");
        sb.append("1. 用通俗易懂的语言讲解该知识点，注重概念和原理的阐述\n");
        sb.append("2. 结合前置知识，帮助学生建立知识关联\n");
        sb.append("3. 根据学生的掌握度调整讲解深度（薄弱环节重点讲解）\n");
        sb.append("4. 给出 1-2 个生活化的例子帮助学生理解\n");
        sb.append("5. 最后总结重点内容\n");
        sb.append("6. 请用中文回答\n");

        return sb.toString();
    }

    private long requirePositiveLong(NodeInput input, String key) {
        Object value = input.getParameter(key);
        if (!(value instanceof Number number) || number.longValue() <= 0) {
            throw new IllegalArgumentException(key + " is required");
        }
        return number.longValue();
    }

    /**
     * 声明入参：knowledge、prerequisites、ability、overallScore 全部由上游节点传入。
     *
     * @return 四个上游参数的声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("knowledge", "object", "知识点详情（由 AbilityQueryNode 传入）"),
                NodeInputParam.previous("prerequisites", "array", "前置知识点列表"),
                NodeInputParam.previous("ability", "object", "学生能力值"),
                NodeInputParam.previous("overallScore", "number", "总体掌握度"));
    }
}
