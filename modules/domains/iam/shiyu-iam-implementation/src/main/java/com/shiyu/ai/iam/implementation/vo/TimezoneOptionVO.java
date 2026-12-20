package com.shiyu.ai.iam.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 时区下拉选项：{@code label} 为带 UTC 偏移的展示文本，{@code value} 为 IANA 时区标识。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TimezoneOptionVO {

    /** 显示标签，例如：Asia/Shanghai (GMT+8) */
    private String label;

    /** 时区标识符，例如：Asia/Shanghai */
    private String value;
}
