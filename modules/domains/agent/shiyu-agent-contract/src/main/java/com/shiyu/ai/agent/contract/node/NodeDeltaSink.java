package com.shiyu.ai.agent.contract.node;

import java.util.function.Consumer;

/**
 * 节点流式增量的执行级通道：流式执行入口在工作线程上绑定接收器，
 * 节点（如 LLM 流式调用）每收到一段增量就即时发布，入口转发给客户端；
 * 同步执行不绑定，节点只聚合完整结果。接收器随节点超时执行池传播，
 * 见 {@link DefaultNodeExecutionPolicy}。
 */
public final class NodeDeltaSink {

    /** 一段流式增量：来源节点、事件类型（DELTA / REASONING_DELTA）与文本。 */
    public record Delta(String nodeId, String eventType, String content) {}

    private static final ThreadLocal<Consumer<Delta>> CURRENT = new ThreadLocal<>();

    private NodeDeltaSink() {}

    /**
     * 在当前线程绑定增量接收器，返回先前绑定的接收器供恢复。
     *
     * @param sink 增量接收器，为 null 时清除绑定
     * @return 先前绑定的接收器，无则为 null
     */
    public static Consumer<Delta> bind(Consumer<Delta> sink) {
        Consumer<Delta> previous = CURRENT.get();
        if (sink == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(sink);
        }
        return previous;
    }

    /** 返回当前线程绑定的增量接收器，未绑定时为 null。 */
    public static Consumer<Delta> current() {
        return CURRENT.get();
    }

    /** 清除当前线程的增量接收器绑定。 */
    public static void clear() {
        CURRENT.remove();
    }

    /**
     * 发布一段增量：未绑定接收器或内容为空时静默丢弃，
     * 接收器异常不影响节点执行（增量只是实时预览，完整结果仍走节点输出）。
     *
     * @param delta 待发布的增量
     */
    public static void publish(Delta delta) {
        Consumer<Delta> sink = CURRENT.get();
        if (sink == null || delta == null || delta.content() == null
                || delta.content().isEmpty()) {
            return;
        }
        try {
            sink.accept(delta);
        } catch (RuntimeException ignored) {
            // 客户端已断开等场景下接收器可能抛错；节点继续聚合完整结果。
        }
    }
}
