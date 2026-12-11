package io.github.rs0325.ashenfrontier.core.research;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 前提参照を検証し、前提順に並べた研究定義を返す。 */
public final class ResearchTree {
    public static final String DEFAULT_ICON = "ashen_frontier:archive_document";

    private ResearchTree() {}
    public static Resolution resolve(Map<String, Definition> definitions) {
        Map<String, Definition> valid = new LinkedHashMap<>(definitions);
        Set<String> invalid = new HashSet<>();
        for (var entry : definitions.entrySet()) {
            boolean missing = entry.getValue().prerequisites().stream()
                    .anyMatch(id -> !definitions.containsKey(id));
            if (missing) invalid.add(entry.getKey());
        }
        Map<String, Integer> marks = new HashMap<>();
        List<String> order = new ArrayList<>();
        for (String id : definitions.keySet()) visit(id, definitions, marks, invalid, order);
        invalid.forEach(valid::remove);
        order.removeIf(invalid::contains);
        return new Resolution(Map.copyOf(valid), List.copyOf(order), Set.copyOf(invalid));
    }
    private static void visit(String id, Map<String, Definition> defs,
                              Map<String, Integer> marks, Set<String> invalid, List<String> order) {
        int mark = marks.getOrDefault(id, 0);
        if (mark == 2 || invalid.contains(id)) return;
        if (mark == 1) { invalid.add(id); return; }
        marks.put(id, 1);
        for (String dependency : defs.get(id).prerequisites()) {
            if (defs.containsKey(dependency)) visit(dependency, defs, marks, invalid, order);
            if (invalid.contains(dependency)) invalid.add(id);
        }
        marks.put(id, 2);
        order.add(id);
    }

    /** 研究ノードの表示枠種別。バニラ進捗の枠スプライトと対応する。 */
    public enum Frame {
        TASK("task"),
        GOAL("goal"),
        CHALLENGE("challenge");

        private final String wireName;

        Frame(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }

        /** JSON・通信文字列から枠種別を解釈する。未指定（null・空文字）は {@link #TASK} を返す。 */
        public static Frame parse(String raw) {
            if (raw == null || raw.isBlank()) return TASK;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "task" -> TASK;
                case "goal" -> GOAL;
                case "challenge" -> CHALLENGE;
                default -> throw new IllegalArgumentException("不明な研究枠種別: " + raw);
            };
        }
    }

    public record Definition(String id, String name, String description,
                             List<String> prerequisites, List<Condition> conditions, List<String> unlocks,
                             String icon, Frame frame, List<String> unlockItems) {
        public Definition {
            prerequisites = List.copyOf(prerequisites);
            conditions = List.copyOf(conditions);
            unlocks = List.copyOf(unlocks);
            icon = icon == null ? "" : icon;
            frame = frame == null ? Frame.TASK : frame;
            unlockItems = unlockItems == null ? List.of() : List.copyOf(unlockItems);
        }

        public Definition(String id, String name, String description,
                          List<String> prerequisites, List<Condition> conditions, List<String> unlocks) {
            this(id, name, description, prerequisites, conditions, unlocks, "", Frame.TASK, List.of());
        }
    }
    public record Condition(String type, String id) {}
    public record Resolution(Map<String, Definition> definitions, List<String> order, Set<String> invalid) {}
}
