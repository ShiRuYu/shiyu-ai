package com.shiyu.ai.agent.implementation.evaluation.port;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalResult;

/**
 * 单条评测用例的打分端口：给定用例（期望输出与元数据）与实际输出，给出分数、是否通过与说明。
 * 实现可以是确定性规则，也可以是模型裁判。
 */
public interface Evaluator {
    /**
     * 对一条用例的实际输出打分。
     *
     * @param testCase 评测用例，含期望输出与打分所需的元数据（如预算、必填字段）
     * @param actual 被测对象对该用例输入的实际输出
     * @return 打分结果，含分数、是否通过与说明
     */
    EvalResult evaluate(EvalCase testCase, String actual);
}
