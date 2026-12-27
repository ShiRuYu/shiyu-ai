package com.shiyu.ai.common.vector.factory;

/**
 * 向量命名空间的统一校验（所有后端一致）。
 *
 * <p>拒绝空段、纯点段（{@code .}/{@code ..}/{@code ...}）、反斜杠与控制字符，
 * 避免命名空间被拼进文件路径时逃出数据根目录，也避免 {@code tenant//1}、
 * {@code /tenant/1} 之类写法与 {@code tenant/1} 静默合并。
 * 合法命名空间形如 {@code tenant/1}、{@code knowledge/1/2/3}、{@code global/default}。
 */
public final class VectorNamespaces {

    private VectorNamespaces() {}

    /**
     * 校验命名空间合法。
     *
     * @param namespace 待校验命名空间。
     * @throws IllegalArgumentException 含穿越段/空段/反斜杠/控制字符。
     */
    public static void validate(String namespace) {
        for (int i = 0; i < namespace.length(); i++) {
            char c = namespace.charAt(i);
            if (c == '\\' || Character.isISOControl(c)) {
                throw new IllegalArgumentException(
                        "Illegal vector store namespace (backslash or control character): "
                                + namespace);
            }
        }
        for (String segment : namespace.split("/", -1)) {
            if (segment.isEmpty() || segment.chars().allMatch(c -> c == '.')) {
                throw new IllegalArgumentException(
                        "Illegal vector store namespace (empty or dot segment): " + namespace);
            }
        }
    }
}
