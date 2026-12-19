package com.shiyu.ai.agent.implementation.node.intent;

import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 意图定义的进程内注册表：数据由 DB 驱动，启动时由 IntentDefApplicationRunner 加载，
 * 运行时可经 {@link #reloadFromDb} 整体刷新或 {@link #register} 追加单条。
 *
 * <p>并发模型为不可变快照整体替换：写路径在锁内构建新的深不可变结构后一次性发布到
 * {@code volatile} 引用，读路径无锁取当前快照，永远看到完整一致的视图——刷新进行中
 * 不会读到清空一半或填充一半的表，返回的列表也不会被后续写入改动。
 */
public class IntentDefinitionFactory {

    /** 当前快照：row（agentId）→ column（分类）→ 意图定义列表，深不可变。 */
    private static volatile Map<String, Map<String, List<IntentDefinition>>> snapshot = Map.of();

    /** 写路径互斥锁；读路径不加锁。 */
    private static final Object WRITE_LOCK = new Object();

    private IntentDefinitionFactory() {}

    /**
     * 从 DB 意图定义数据重新加载注册表：先在本地构建完整新表，再整体替换快照，
     * 刷新期间读路径继续看到旧表，不存在清空窗口。
     *
     * @param boList DB 中查询到的意图定义列表，为空或 null 时注册表清空
     */
    public static void reloadFromDb(List<IntentDefBO> boList) {
        Map<String, Map<String, List<IntentDefinition>>> table = new LinkedHashMap<>();
        if (boList != null) {
            for (IntentDefBO bo : boList) {
                IntentDefinition def =
                        IntentDefinition.builder()
                                .code(bo.getCode())
                                .name(bo.getName())
                                .description(bo.getDescription())
                                .category(bo.getCategory())
                                .priority(bo.getPriority())
                                .confidenceThreshold(bo.getConfidenceThreshold())
                                .examples(
                                        bo.getExamples() != null
                                                ? bo.getExamples().toArray(new String[0])
                                                : new String[0])
                                .targetNode(bo.getTargetNode())
                                .requireSlotFilling(
                                        bo.getRequireSlotFilling() != null
                                                && bo.getRequireSlotFilling())
                                .slots(
                                        bo.getSlots() != null
                                                ? new HashMap<>(bo.getSlots())
                                                : new HashMap<>())
                                .parameterMapping(
                                        bo.getParameterMapping() != null
                                                ? new HashMap<>(bo.getParameterMapping())
                                                : new HashMap<>())
                                .slotDefaults(
                                        bo.getSlotDefaults() != null
                                                ? new HashMap<>(bo.getSlotDefaults())
                                                : new HashMap<>())
                                .enabled(bo.getEnabled() != null && bo.getEnabled())
                                .build();
                String row = bo.getAgentId() != null ? bo.getAgentId() : "default";
                String column = bo.getCategory() != null ? bo.getCategory() : "CONVERSATION";
                table.computeIfAbsent(row, key -> new LinkedHashMap<>())
                        .computeIfAbsent(column, key -> new ArrayList<>())
                        .add(def);
            }
        }
        synchronized (WRITE_LOCK) {
            snapshot = freeze(table);
        }
    }

    /**
     * 注册自定义意图定义（追加到已有列表或新建列表）：复制当前快照结构、
     * 追加后整体替换，已返回给读方的旧列表不受影响。
     *
     * @param row row key（agentId）
     * @param column column key（意图分类）
     * @param def 意图定义
     */
    public static void register(String row, String column, IntentDefinition def) {
        synchronized (WRITE_LOCK) {
            Map<String, Map<String, List<IntentDefinition>>> table = new LinkedHashMap<>();
            snapshot.forEach(
                    (rowKey, columns) -> {
                        Map<String, List<IntentDefinition>> copy = new LinkedHashMap<>();
                        columns.forEach((columnKey, defs) -> copy.put(columnKey, new ArrayList<>(defs)));
                        table.put(rowKey, copy);
                    });
            table.computeIfAbsent(row, key -> new LinkedHashMap<>())
                    .computeIfAbsent(column, key -> new ArrayList<>())
                    .add(def);
            snapshot = freeze(table);
        }
    }

    /** 把可变构建结构冻结为深不可变快照：列表与两层 Map 均不可改。 */
    private static Map<String, Map<String, List<IntentDefinition>>> freeze(
            Map<String, Map<String, List<IntentDefinition>>> table) {
        Map<String, Map<String, List<IntentDefinition>>> frozen = new LinkedHashMap<>();
        table.forEach(
                (row, columns) -> {
                    Map<String, List<IntentDefinition>> frozenColumns = new LinkedHashMap<>();
                    columns.forEach(
                            (column, defs) -> frozenColumns.put(column, List.copyOf(defs)));
                    frozen.put(row, Collections.unmodifiableMap(frozenColumns));
                });
        return Collections.unmodifiableMap(frozen);
    }

    // ==================== 查询方法 ====================

    /**
     * 根据 row 和 column 获取该分类下的所有意图定义，指定 row 无数据时回退 default row。
     *
     * @param row row key（agentId）
     * @param column column key（意图分类）
     * @return 意图定义列表（不可变快照），不存在时返回空列表
     */
    public static List<IntentDefinition> getByCategory(String row, String column) {
        Map<String, Map<String, List<IntentDefinition>>> current = snapshot;
        List<IntentDefinition> list = cell(current, row, column);
        if (!list.isEmpty()) {
            return list;
        }
        return cell(current, "default", column);
    }

    private static List<IntentDefinition> cell(
            Map<String, Map<String, List<IntentDefinition>>> table, String row, String column) {
        Map<String, List<IntentDefinition>> columns = table.get(row);
        if (columns == null) {
            return List.of();
        }
        return columns.getOrDefault(column, List.of());
    }

    /**
     * 根据 row 获取该 row 下所有 column 的意图定义，指定 row 无数据时回退 default row。
     *
     * @param row row key（agentId）
     * @return 所有意图定义（合并列表，不可变）
     */
    public static List<IntentDefinition> getAll(String row) {
        Map<String, Map<String, List<IntentDefinition>>> current = snapshot;
        Map<String, List<IntentDefinition>> rowMap = current.get(row);
        if (rowMap == null || rowMap.isEmpty()) {
            if ("default".equals(row)) {
                return List.of();
            }
            rowMap = current.get("default");
            if (rowMap == null || rowMap.isEmpty()) {
                return List.of();
            }
        }
        List<IntentDefinition> result = new ArrayList<>();
        for (List<IntentDefinition> list : rowMap.values()) {
            result.addAll(list);
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * 根据 column 获取所有 row 的意图定义（跨 agent）。
     *
     * @param column 意图分类
     * @return 该分类下的所有意图定义（合并列表，不可变）
     */
    public static List<IntentDefinition> getByCategory(String column) {
        List<IntentDefinition> result = new ArrayList<>();
        for (Map<String, List<IntentDefinition>> columns : snapshot.values()) {
            List<IntentDefinition> list = columns.get(column);
            if (list != null) {
                result.addAll(list);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * 根据 row + column 获取第一个匹配的意图定义。
     *
     * @param row row key（agentId）
     * @param column column key（意图分类）
     * @return 第一个意图定义，不存在时返回 {@code null}
     */
    public static IntentDefinition getFirst(String row, String column) {
        List<IntentDefinition> list = getByCategory(row, column);
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 获取所有已知的 row key（agentId）。
     *
     * @return row key 集合（快照副本，不可变）
     */
    public static Set<String> getAgentIds() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(snapshot.keySet()));
    }

    /**
     * 获取所有已知的 column key（category）。
     *
     * @return column key 集合（快照副本，不可变）
     */
    public static Set<String> getCategories() {
        Set<String> categories = new LinkedHashSet<>();
        for (Map<String, List<IntentDefinition>> columns : snapshot.values()) {
            categories.addAll(columns.keySet());
        }
        return Collections.unmodifiableSet(categories);
    }

    /**
     * 根据指定 agent 和 category 下的所有意图定义，动态构建条件边路由谓词映射。
     *
     * <p>每个意图定义的 {@link IntentDefinition#getCode()} 作为判断条件，
     * {@link IntentDefinition#getTargetNode()} 作为路由目标。由此替代硬编码的
     * {@code addConditionalEdge} 谓词列表，新增意图时只需
     * {@link #register(String, String, IntentDefinition)}，路由自动适配。
     *
     * @param agentId agent ID
     * @param category 意图分类
     * @return 条件边谓词映射（{@link Predicate} → 目标节点 ID）
     */
    public static Map<Predicate<Map<String, Object>>, String> buildRoutingPredicates(
            String agentId, String category) {
        Map<Predicate<Map<String, Object>>, String> routing = new LinkedHashMap<>();
        List<IntentDefinition> defs = getByCategory(agentId, category);
        for (IntentDefinition def : defs) {
            String code = def.getCode();
            String targetNode = def.getTargetNode();
            if (targetNode != null && !targetNode.trim().isEmpty()) {
                routing.put(state -> code.equals(state.get(FieldKey.INTENT_CODE.key())), targetNode);
            }
        }
        return routing;
    }
}
