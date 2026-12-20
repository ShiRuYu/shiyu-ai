package com.shiyu.ai.agent.implementation.node.output;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.NodeConfig;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/**
 * 定义 Output Format 基础设施或应用能力的配置项及装配规则。
 *
 * @author shiyu-ai
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class OutputFormatConfig extends NodeConfig {

    /** 输出格式（默认 TEXT；PLAIN_TEXT 为等价别名，另支持 JSON/XML/MARKDOWN/HTML） */
    @Builder.Default private String outputFormat = "TEXT";

    /** 模板内容 */
    private String template;

    /** 是否美化输出（默认 false） */
    @Builder.Default private Boolean prettyPrint = false;

    /** 包含的元数据字段 */
    private String[] includeMetadata;
}
