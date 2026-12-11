package io.github.rs0325.ashenfrontier.core.guide;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 手引きエントリの不変索引（純粋Java）。
 * Minecraftランタイムなしでソート順・分野一覧・O(1)逆引きを単体テストできるよう分離している。
 */
public record GuideIndex(
        List<GuideEntry> entries,
        Map<String, GuideEntry> byId,
        Map<String, GuideEntry> byItemId,
        List<String> categories
) {
    public static final GuideIndex EMPTY = new GuideIndex(List.of(), Map.of(), Map.of(), List.of());

    public GuideEntry findById(String id) {
        return id != null ? byId.get(id) : null;
    }

    public GuideEntry findByItemId(String itemId) {
        return itemId != null ? byItemId.get(itemId) : null;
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
        Set<String> categories = new LinkedHashSet<>();

        for (GuideEntry entry : sorted) {
            byId.put(entry.id(), entry);
            categories.add(entry.category());
            for (String itemId : entry.items()) {
                byItem.putIfAbsent(itemId, entry);
            }
        }
        return new GuideIndex(
                List.copyOf(sorted),
                Map.copyOf(byId),
                Map.copyOf(byItem),
                List.copyOf(categories)
        );
    }
}
