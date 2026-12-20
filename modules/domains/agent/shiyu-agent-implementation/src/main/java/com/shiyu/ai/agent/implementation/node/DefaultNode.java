package com.shiyu.ai.agent.implementation.node;

import com.shiyu.ai.agent.contract.node.*;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

/**
 * 默认（占位）节点：不做数据处理，执行即返回成功，供未指定具体类型的
 * 图节点或联调占位使用。
 *
 * @author shiyu-ai
 */
@Setter
@Getter
@Slf4j
public class DefaultNode extends BaseNode {

    /**
     * 私有构造函数，强制使用 Builder 模式
     *
     * @param config 节点配置
     */
    private DefaultNode(NodeConfig config) {
        super(config != null ? config : new NodeConfig());
        this.config = config != null ? config : new NodeConfig();
        // 设置节点类型为 DEFAULT
        this.config.setNodeType(NodeType.DEFAULT);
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
     * {@link DefaultNode} 的构建器，仅持有节点配置。
     */
    public static class Builder {
        /**
         * 待传入节点的配置，可为 null（构建时以空配置代替）。
         */
        private NodeConfig config;

        /**
         * 设置节点配置
         *
         * @param config 节点配置
         * @return Builder 实例
         */
        public Builder config(NodeConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 构建并返回 DefaultNode 实例
         *
         * @return DefaultNode 实例
         */
        public DefaultNode build() {
            return new DefaultNode(config);
        }
    }

    /**
     * 直接返回成功，不读取也不透传输入数据；仅记录节点名与输入参数个数。
     * 异常时返回失败结果而非向上抛出。
     *
     * @param input 上游节点传入的参数，仅用于日志计数，可为 null
     * @return 成功结果（msg 为「默认节点执行成功」），异常时为失败结果
     */
    @Override
    public NodeOutput doExecute(NodeInput input) {
        log.info("执行默认节点：{}", config.getNodeName());

        try {
            // 默认节点执行通用逻辑
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("默认节点执行成功");

            // 可以在这里添加通用的数据处理逻辑
            // 例如：简单的数据转换、日志记录等

            log.info(
                    "默认节点执行完成，输入参数数量：{}",
                    input == null || input.toMap() == null ? 0 : input.toMap().size());
            return output;

        } catch (Exception e) {
            log.error("默认节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("默认节点执行失败，请稍后重试");
            return output;
        }
    }

    /**
     * 声明本节点不要求任何配置项或上游输入。
     *
     * @return 空列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of();
    }
}
