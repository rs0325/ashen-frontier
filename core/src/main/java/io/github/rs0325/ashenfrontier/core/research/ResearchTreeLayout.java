package io.github.rs0325.ashenfrontier.core.research;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/** 複数前提DAGの研究定義を列（前提深さ）と行（親ノード重心順）へ決定的に自動配置する。 */
public final class ResearchTreeLayout {
    public static final int UNCLASSIFIED_TIER = -1;

    private ResearchTreeLayout() {}

    public record NodeSpec(String id, List<String> prerequisites) {
        public NodeSpec {
            prerequisites = List.copyOf(prerequisites);
        }
    }

    public record PlacedNode(String id, int column, int row) {}

    public record Edge(String fromId, String toId) {}

    public record Result(Map<String, PlacedNode> nodes, List<Edge> edges, int maxColumn, int maxRow) {}

    /**
     * 入力順によらず決定的なDAG配置を計算する。
     * 列は前提なしを 0、前提ありを {@code 1 + max(親の列)} とし、
     * 各列の行は親ノード群の平均行（重心）昇順・ID辞書順で重複なく割り当てる。
     */
    public static Result compute(List<NodeSpec> specs) {
        if (specs.isEmpty()) {
            return new Result(Map.of(), List.of(), 0, 0);
        }
        Map<String, NodeSpec> byId = new HashMap<>();
        for (NodeSpec spec : specs) {
            byId.put(spec.id(), spec);
        }
        List<String> sortedIds = byId.keySet().stream().sorted().toList();

        Map<String, Integer> columns = new HashMap<>();
        Set<String> visiting = new HashSet<>();
        int minColumn = Integer.MAX_VALUE;
        int maxColumn = 0;
        for (String id : sortedIds) {
            int col = computeColumn(id, byId, columns, visiting);
            if (col < minColumn) minColumn = col;
            if (col > maxColumn) maxColumn = col;
        }
        if (minColumn > 0 && minColumn != Integer.MAX_VALUE) {
            for (String id : sortedIds) {
                columns.put(id, columns.get(id) - minColumn);
            }
            maxColumn -= minColumn;
        }

        List<List<String>> byColumn = new ArrayList<>(maxColumn + 1);
        for (int c = 0; c <= maxColumn; c++) byColumn.add(new ArrayList<>());
        for (String id : sortedIds) {
            byColumn.get(columns.get(id)).add(id);
        }

        Map<String, Integer> rows = new HashMap<>();
        int maxRow = 0;
        for (int c = 0; c <= maxColumn; c++) {
            List<String> columnIds = byColumn.get(c);
            if (c == 0) {
                columnIds.sort(Comparator.naturalOrder());
                for (int i = 0; i < columnIds.size(); i++) {
                    rows.put(columnIds.get(i), i);
                    if (i > maxRow) maxRow = i;
                }
            } else {
                Map<String, Double> barycenters = new HashMap<>();
                for (String id : columnIds) {
                    barycenters.put(id, barycenter(byId.get(id), rows));
                }
                columnIds.sort(Comparator
                        .comparingDouble((String id) -> barycenters.get(id))
                        .thenComparing(Comparator.naturalOrder()));
                int nextAvailable = 0;
                for (String id : columnIds) {
                    double bc = barycenters.get(id);
                    int desired = Double.isFinite(bc) ? (int) Math.round(bc) : nextAvailable;
                    int row = Math.max(nextAvailable, Math.max(0, desired));
                    rows.put(id, row);
                    nextAvailable = row + 1;
                    if (row > maxRow) maxRow = row;
                }
            }
        }

        Map<String, PlacedNode> placed = new LinkedHashMap<>();
        for (int c = 0; c <= maxColumn; c++) {
            for (String id : byColumn.get(c)) {
                placed.put(id, new PlacedNode(id, c, rows.get(id)));
            }
        }

        List<Edge> edges = new ArrayList<>();
        for (String id : placed.keySet()) {
            List<String> prereqs = byId.get(id).prerequisites().stream()
                    .distinct()
                    .sorted(Comparator.naturalOrder())
                    .toList();
            for (String prereq : prereqs) {
                if (placed.containsKey(prereq)) {
                    edges.add(new Edge(prereq, id));
                }
            }
        }
        return new Result(Map.copyOf(placed), List.copyOf(edges), maxColumn, maxRow);
    }

    private static int computeColumn(String id, Map<String, NodeSpec> byId,
                                     Map<String, Integer> memo, Set<String> visiting) {
        Integer cached = memo.get(id);
        if (cached != null) return cached;
        if (!visiting.add(id)) return 0;
        int maxParent = -1;
        for (String prereq : byId.get(id).prerequisites()) {
            if (!byId.containsKey(prereq)) continue;
            int parentCol = computeColumn(prereq, byId, memo, visiting);
            if (parentCol > maxParent) maxParent = parentCol;
        }
        visiting.remove(id);
        int col = maxParent + 1;
        memo.put(id, col);
        return col;
    }

    private static double barycenter(NodeSpec spec, Map<String, Integer> rows) {
        int sum = 0;
        int count = 0;
        for (String prereq : spec.prerequisites()) {
            Integer parentRow = rows.get(prereq);
            if (parentRow != null) {
                sum += parentRow;
                count++;
            }
        }
        return count == 0 ? Double.POSITIVE_INFINITY : (double) sum / count;
    }

    /** 研究IDのパス接頭辞（例 {@code ashen_frontier:t0/stoneworking}）から時代Tier番号を抽出する。 */
    public static int tierOf(String researchId) {
        if (researchId == null || researchId.isEmpty()) return UNCLASSIFIED_TIER;
        int colon = researchId.indexOf(':');
        String path = colon >= 0 ? researchId.substring(colon + 1) : researchId;
        int slash = path.indexOf('/');
        if (slash <= 1 || path.charAt(0) != 't') return UNCLASSIFIED_TIER;
        String digits = path.substring(1, slash);
        for (int i = 0; i < digits.length(); i++) {
            if (!Character.isDigit(digits.charAt(i))) return UNCLASSIFIED_TIER;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException ignored) {
            return UNCLASSIFIED_TIER;
        }
    }

    /**
     * 研究ノードの代表アイコンアイテムIDを解決する。
     * 優先順: 明示 {@code icon} → {@code unlocks} 先頭レシピの出力品 → {@code unlockItems} 先頭 → {@link ResearchTree#DEFAULT_ICON}。
     */
    public static String resolveIconId(String icon, List<String> unlocks, List<String> unlockItems,
                                       Function<String, String> recipeOutputResolver,
                                       Predicate<String> itemExists) {
        if (icon != null && !icon.isBlank() && itemExists.test(icon)) {
            return icon;
        }
        if (unlocks != null) {
            for (String recipeId : unlocks) {
                String output = recipeOutputResolver.apply(recipeId);
                if (output != null && !output.isBlank() && itemExists.test(output)) {
                    return output;
                }
            }
        }
        if (unlockItems != null) {
            for (String itemId : unlockItems) {
                if (itemId != null && !itemId.isBlank() && itemExists.test(itemId)) {
                    return itemId;
                }
            }
        }
        return ResearchTree.DEFAULT_ICON;
    }
}
