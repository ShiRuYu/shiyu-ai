package com.shiyu.ai.agent.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 图配置校验结果：valid 为 false 时 errors 列出阻断保存/发布的问题，warnings 为不阻断的提示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GraphValidationVO {

    /**
     * 图结构是否通过校验。
     */
    private boolean valid;

    /**
     * 校验错误列表，非空表示图不可用。
     */
    private List<String> errors;

    /**
     * 校验警告列表，不影响 valid 判定。
     */
    private List<String> warnings;

    /**
     * 构造无警告的校验通过结果（errors、warnings 均为空）。
     *
     * @return valid 为 true 的校验结果。
     */
    public static GraphValidationVO success() {
        return GraphValidationVO.builder().valid(true).build();
    }

    /**
     * 构造带警告的校验通过结果，warnings 为空时归一化为空列表。
     *
     * @param warnings 不阻断使用的提示，如孤立节点。
     * @return valid 为 true、errors 为空的校验结果。
     */
    public static GraphValidationVO success(List<String> warnings) {
        return GraphValidationVO.builder()
                .valid(true)
                .errors(List.of())
                .warnings(warnings == null ? List.of() : warnings)
                .build();
    }

    /**
     * 构造校验失败结果。
     *
     * @param errors 阻断保存/发布的错误列表。
     * @param warnings 附带的不阻断提示列表。
     * @return valid 为 false 的校验结果。
     */
    public static GraphValidationVO fail(List<String> errors, List<String> warnings) {
        return GraphValidationVO.builder().valid(false).errors(errors).warnings(warnings).build();
    }
}
