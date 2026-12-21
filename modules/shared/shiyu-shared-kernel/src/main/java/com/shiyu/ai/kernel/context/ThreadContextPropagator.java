package com.shiyu.ai.kernel.context;

/**
 * 线程上下文传播 SPI：把提交线程的某类 ThreadLocal 上下文（如登录用户）显式
 * 传播到池化工作线程，任务结束时还原工作线程原有上下文。
 *
 * <p>存在的原因：用户上下文等身份信息不能靠 {@code InheritableThreadLocal}
 * 隐式继承——池线程在某个请求线程上创建后会把该请求的用户长期滞留，后续其他
 * 租户的任务落到同一线程时审计操作人会记成首个用户、token 也滞留在池线程
 * 内存。正确做法是存储用普通 {@code ThreadLocal}，跨线程时在提交点捕获快照、
 * 在工作线程安装、结束后还原/清除。
 *
 * <p>实现方通过 {@code META-INF/services} 注册（ServiceLoader），由
 * {@link ThreadContextPropagation} 统一捕获与安装；这样 framework-free 的
 * 执行池（如 agent 节点池）无需依赖持有具体上下文类型的模块。
 */
public interface ThreadContextPropagator {

    /**
     * 在当前（提交）线程捕获上下文快照。快照应为防御性拷贝，提交线程事后
     * 修改原上下文不影响已捕获的快照；当前线程无上下文时快照为空，安装时
     * 清除工作线程上的残留，而不是保留它。
     *
     * @return 可在工作线程安装的快照
     */
    Snapshot capture();

    /** 一份已捕获的上下文快照，可在工作线程反复安装（周期任务）。 */
    interface Snapshot {

        /**
         * 把快照安装到当前（工作）线程。
         *
         * @return 作用域，关闭时还原安装前该线程的上下文（原无上下文则清除）
         */
        Scope install();
    }

    /** 已安装快照的作用域，关闭即还原，关闭本身不抛受检异常。 */
    interface Scope extends AutoCloseable {

        /** 还原安装前的上下文。 */
        @Override
        void close();
    }
}
