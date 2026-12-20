package com.shiyu.ai.agent.implementation.node.condition;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import org.springframework.expression.EvaluationContext;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.DataBindingPropertyAccessor;
import org.springframework.expression.spel.support.MapAccessor;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

/**
 * 条件分支节点：按配置或输入给定的条件类型评估真假，把判定结果与下一
 * 分支节点 ID 写入输出，供图引擎路由。支持 EXPRESSION（变量/相等比较）、
 * SCRIPT（只读 SpEL）与 INTENT（意图代码相等）三种判定。
 *
 * @author shiyu-ai
 */
@Setter
@Getter
@Slf4j
public class ConditionNode extends BaseNode {

    /**
     * 节点配置：条件类型、表达式与真/默认分支节点 ID。
     */
    private ConditionConfig config;

    /**
     * 私有构造函数，强制使用 Builder 模式
     *
     * @param config 节点配置
     */
    private ConditionNode(ConditionConfig config) {
        super(config != null ? config : new ConditionConfig());
        this.config = config != null ? config : new ConditionConfig();
        // 设置节点类型为 CONDITION
        this.config.setNodeType(NodeType.CONDITION);
    }

    /**
     * 获取 Builder 实例
     *
     * @return Builder 实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * {@link ConditionNode} 的构建器，仅持有节点配置。
     */
    public static class Builder {
        /**
         * 待传入节点的配置，可为 null（构建时以空配置代替）。
         */
        private ConditionConfig config;

        /**
         * 设置节点配置
         *
         * @param config 节点配置
         * @return Builder 实例
         */
        public Builder config(ConditionConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 构建并返回 ConditionNode 实例
         *
         * @return ConditionNode 实例
         */
        public ConditionNode build() {
            return new ConditionNode(config);
        }
    }

    /**
     * 评估条件并选定下一分支：表达式、类型与分支 ID 均优先取输入参数、
     * 缺省回退配置（类型再缺省为 EXPRESSION）。输出写入判定结果、下一节点
     * （真取 trueBranch、假取 defaultBranch）与 branch 标记（true/false）；
     * 评估抛异常时返回失败结果并把下一节点设为默认分支。
     *
     * @param input 上游输入，含待判定变量及可选的条件/分支覆盖参数
     * @return 含 conditionResult、nextNode 与 branch 的输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行条件判断节点：{}", config.getNodeName());
        log.debug(
                "条件配置：conditionType={}, conditionExpression={}, defaultBranch={}",
                config.getConditionType(),
                config.getConditionExpression(),
                config.getDefaultBranch());

        try {
            // 1. 获取条件表达式
            String conditionExpression =
                    input.getParameter(
                            FieldKey.CONDITION_EXPRESSION, config.getConditionExpression());
            String conditionType =
                    input.getParameter(
                            FieldKey.CONDITION_TYPE,
                            config.getConditionType() != null
                                    ? config.getConditionType()
                                    : "EXPRESSION");

            // 2. 执行条件判断
            boolean result = evaluateCondition(input, conditionType, conditionExpression);

            // 3. 构建输出结果
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("条件判断执行成功");
            output.addData(FieldKey.CONDITION_RESULT, result);

            // 4. 根据结果设置下一个分支
            String nextBranch =
                    result
                            ? input.getParameter(FieldKey.TRUE_BRANCH, config.getTrueBranch())
                            : input.getParameter(
                                    FieldKey.DEFAULT_BRANCH, config.getDefaultBranch());
            output.addData(FieldKey.NEXT_NODE, nextBranch);
            output.addData(FieldKey.BRANCH, result ? "true" : "false");

            log.info("条件判断完成：result={}, nextNode={}", result, nextBranch);
            return output;

        } catch (Exception e) {
            log.error("条件判断节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("条件判断节点执行失败，请稍后重试");
            // 返回默认分支
            output.addData(FieldKey.NEXT_NODE, config.getDefaultBranch());
            return output;
        }
    }

    /** 评估条件 */
    private boolean evaluateCondition(NodeInput input, String conditionType, String expression) {
        if (expression == null || expression.trim().isEmpty()) {
            log.warn("条件表达式为空，返回 false");
            return false;
        }

        switch (conditionType) {
            case "EXPRESSION":
                return evaluateExpression(expression, input);
            case "SCRIPT":
                return evaluateScript(expression, input);
            case "INTENT":
                return evaluateIntent(expression, input);
            default:
                log.warn("未知的条件类型：{}，使用表达式评估", conditionType);
                return evaluateExpression(expression, input);
        }
    }

    /** 评估表达式（简化实现） */
    private boolean evaluateExpression(String expression, NodeInput input) {
        // 简单的变量检查：如果表达式是变量名，检查其值是否为 true
        Object value = input.getParameter(expression, null);
        if (value instanceof Boolean boolValue) {
            return boolValue;
        }

        // 支持简单的比较表达式（如 "var == value"）
        if (expression.contains("==")) {
            String[] parts = expression.split("==");
            if (parts.length == 2) {
                String varName = parts[0].trim();
                String expectedValue = parts[1].trim();
                Object actualValue = input.getParameter(varName, null);
                return expectedValue.equals(actualValue != null ? actualValue.toString() : null);
            }
        }

        // 默认返回 false
        return false;
    }

    private static final ExpressionParser SPEL_PARSER = new SpelExpressionParser();

    /**
     * 评估脚本（使用 Spring Expression Language）。
     *
     * <p>只读数据绑定：只允许读变量/属性与字面量运算，禁止方法调用、类型引用
     * （{@code T(...)}）、构造器与赋值；图配置可写时也不能借此执行任意表达式。
     * 表达式被拒时返回 false，走默认分支，与表达式解析失败的行为一致。
     *
     * <p>支持 #variableName 引用 state 中的任意字段，支持布尔表达式如 {@code #score > 0.5}
     */
    private boolean evaluateScript(String script, NodeInput input) {
        try {
            // 受限上下文：只读属性/字面量运算；方法调用、T(...)、构造器、赋值均被拒绝。
            // 另加只读 Map 访问器，恢复对 Map 型输入的嵌套属性读（如 #user.age）。
            SimpleEvaluationContext ctx = SimpleEvaluationContext.forPropertyAccessors(
                            DataBindingPropertyAccessor.forReadOnlyAccess(),
                            new ReadOnlyMapAccessor())
                    .build();
            input.toMap().forEach((k, v) -> ctx.setVariable(k, v));
            Boolean result = SPEL_PARSER.parseExpression(script).getValue(ctx, Boolean.class);
            return Boolean.TRUE.equals(result);
        } catch (Exception e) {
            log.warn(
                    "脚本条件评估失败: scriptPresent={}, errorType={}, errorMessageLength={}",
                    script != null,
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return false;
        }
    }

    /** 评估意图条件 */
    private boolean evaluateIntent(String expectedIntent, NodeInput input) {
        // 检查当前意图是否匹配期望的意图
        Object currentIntent = input.getParameter(FieldKey.INTENT_CODE, null);
        return expectedIntent.equals(currentIntent);
    }

    /**
     * 声明配置项（条件类型、表达式、真/默认分支）与上游输入（意图代码）。
     *
     * @return 必需输入声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.config("conditionType", "string", "条件类型（EXPRESSION/SCRIPT/INTENT）"),
                NodeInputParam.config("conditionExpression", "string", "条件表达式或脚本"),
                NodeInputParam.config("defaultBranch", "string", "默认分支节点 ID"),
                NodeInputParam.config("trueBranch", "string", "真值分支节点 ID"),
                NodeInputParam.previous("intentCode", "string", "意图代码（INTENT 模式使用）"));
    }

    /**
     * 只读 Map 访问器：允许把 Map 的键读作属性（如 #user.age、#user['age']），
     * 但禁止赋值，避免表达式改写图输入。
     */
    private static final class ReadOnlyMapAccessor extends MapAccessor {
        @Override
        public boolean canWrite(EvaluationContext context, Object target, String name) {
            return false;
        }
    }
}
