package io.github.rs0325.ashenfrontier.core.guide;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 手引きエントリの不変索引（純粋Java）。
 * Minecraftランタイムなしでソート順・分野一覧・O(1)逆引き・コンポーネント優先一致を単体テストできるよう分離している。
 */
public record GuideIndex(
        List<GuideEntry> entries,
        Map<String, GuideEntry> byId,
        Map<String, GuideEntry> byItemId,
        Map<String, List<StackRule>> stackRulesByItem,
        List<String> categories
) {
    /** アイテムIDとコンポーネント値による優先逆引きルール。 */
    public record StackRule(String component, String value, GuideEntry entry) {}

    public static final GuideIndex EMPTY = new GuideIndex(List.of(), Map.of(), Map.of(), Map.of(), List.of());

    public GuideEntry findById(String id) {
        return id != null ? byId.get(id) : null;
    }

    public GuideEntry findByItemId(String itemId) {
        return itemId != null ? byItemId.get(itemId) : null;
    }

    /**
     * アイテムIDとコンポーネント値解決関数から手引きエントリを逆引きする。
     * コンポーネント一致ルール（例: 加熱済み作物残渣→菌床）があれば通常のアイテムID一致より優先する。
     */
    public GuideEntry findByItemAndComponents(String itemId, Function<String, String> componentValueReader) {
        if (itemId == null) return null;
        if (componentValueReader != null) {
            List<StackRule> rules = stackRulesByItem.get(itemId);
            if (rules != null) {
                for (StackRule rule : rules) {
                    String actual = componentValueReader.apply(rule.component());
                    if (rule.value().equals(actual)) {
                        return rule.entry();
                    }
                }
            }
        }
        return byItemId.get(itemId);
    }

    /** エントリ一覧から分野順・order順・ID順で整列した不変索引を構築する。 */
    public static GuideIndex build(List<GuideEntry> rawEntries) {
        List<GuideEntry> sorted = new ArrayList<>(rawEntries);
        sorted.sort(Comparator
                .comparingInt((GuideEntry e) -> GuideEntry.categoryRank(e.category()))
                .thenComparing(GuideEntry::category)
                .thenComparingInt(GuideEntry::order)
                .thenComparing(GuideEntry::id));

        Map<String, GuideEntry> byId = new LinkedHashMap<>();
        Map<String, GuideEntry> byItem = new LinkedHashMap<>();
        Map<String, List<StackRule>> stackRules = new LinkedHashMap<>();
        Set<String> categories = new LinkedHashSet<>();

        for (GuideEntry entry : sorted) {
            byId.put(entry.id(), entry);
            categories.add(entry.category());
            for (String itemId : entry.items()) {
                byItem.putIfAbsent(itemId, entry);
            }
            for (GuideEntry.StackMatch match : entry.stackMatches()) {
                stackRules.computeIfAbsent(match.item(), k -> new ArrayList<>())
                        .add(new StackRule(match.component(), match.value(), entry));
            }
        }
        Map<String, List<StackRule>> frozenRules = new LinkedHashMap<>();
        stackRules.forEach((k, v) -> frozenRules.put(k, List.copyOf(v)));

        return new GuideIndex(
                List.copyOf(sorted),
                Map.copyOf(byId),
                Map.copyOf(byItem),
                Map.copyOf(frozenRules),
                List.copyOf(categories)
        );
    }
}
