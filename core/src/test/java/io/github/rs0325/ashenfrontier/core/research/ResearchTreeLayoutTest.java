package io.github.rs0325.ashenfrontier.core.research;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResearchTreeLayoutTest {
    @Test
    void multiPrerequisiteDagPreservesColumnOrderNonOverlapAndDeterminism() {
        List<ResearchTreeLayout.NodeSpec> base = List.of(
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/stoneworking", List.of()),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/fiberworking", List.of()),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/fire", List.of()),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/cultivation", List.of()),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/pottery", List.of("ashen_frontier:t0/fire")),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/drinking_water", List.of("ashen_frontier:t0/pottery")),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/water_supply",
                        List.of("ashen_frontier:t0/pottery", "ashen_frontier:t0/fiberworking")),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/cooking_storage",
                        List.of("ashen_frontier:t0/fire", "ashen_frontier:t0/cultivation")),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t0/self_support",
                        List.of("ashen_frontier:t0/drinking_water", "ashen_frontier:t0/water_supply",
                                "ashen_frontier:t0/cooking_storage"))
        );

        ResearchTreeLayout.Result expected = ResearchTreeLayout.compute(base);
        assertEquals(base.size(), expected.nodes().size());

        // 列順序不変条件: 全親列 < 子列
        for (ResearchTreeLayout.Edge edge : expected.edges()) {
            var from = expected.nodes().get(edge.fromId());
            var to = expected.nodes().get(edge.toId());
            assertTrue(from.column() < to.column(),
                    () -> "親の列が子より左にありません: " + edge.fromId() + " -> " + edge.toId());
        }
        assertEquals(0, expected.nodes().get("ashen_frontier:t0/fire").column());
        assertEquals(1, expected.nodes().get("ashen_frontier:t0/pottery").column());
        assertEquals(2, expected.nodes().get("ashen_frontier:t0/water_supply").column());
        assertEquals(3, expected.nodes().get("ashen_frontier:t0/self_support").column());

        // 同列内Y座標の非重複
        Map<Integer, Set<Integer>> rowsByColumn = new HashMap<>();
        for (var placed : expected.nodes().values()) {
            assertTrue(rowsByColumn.computeIfAbsent(placed.column(), k -> new HashSet<>()).add(placed.row()),
                    () -> "同列内でY座標が重複しました: " + placed);
        }

        // 入力順によらない決定性
        List<ResearchTreeLayout.NodeSpec> reversed = new ArrayList<>(base);
        Collections.reverse(reversed);
        assertEquals(expected, ResearchTreeLayout.compute(reversed));

        List<ResearchTreeLayout.NodeSpec> shuffled = new ArrayList<>(base);
        Collections.shuffle(shuffled, new Random(42L));
        assertEquals(expected, ResearchTreeLayout.compute(shuffled));
    }

    @Test
    void extractsTierFromResearchId() {
        assertEquals(0, ResearchTreeLayout.tierOf("ashen_frontier:t0/stoneworking"));
        assertEquals(1, ResearchTreeLayout.tierOf("ashen_frontier:t1/kinetics_basics"));
        assertEquals(12, ResearchTreeLayout.tierOf("ashen_frontier:t12/interstellar"));
        assertEquals(ResearchTreeLayout.UNCLASSIFIED_TIER, ResearchTreeLayout.tierOf("ashen_frontier:game_test_survey"));
        assertEquals(ResearchTreeLayout.UNCLASSIFIED_TIER, ResearchTreeLayout.tierOf("ashen_frontier:tx/invalid"));
    }

    @Test
    void resolvesIconFallbackChain() {
        Set<String> existing = Set.of(
                "ashen_frontier:hand_pump",
                "ashen_frontier:biface",
                "ashen_frontier:damaged_hand_pump",
                ResearchTree.DEFAULT_ICON
        );
        Map<String, String> recipeOutputs = Map.of(
                "ashen_frontier:primitive/biface", "ashen_frontier:biface"
        );

        // 1. 明示 icon 優先
        assertEquals("ashen_frontier:hand_pump", ResearchTreeLayout.resolveIconId(
                "ashen_frontier:hand_pump",
                List.of("ashen_frontier:primitive/biface"),
                List.of("ashen_frontier:damaged_hand_pump"),
                recipeOutputs::get, existing::contains));

        // 2. icon 省略時は unlocks 先頭レシピ出力へフォールバック
        assertEquals("ashen_frontier:biface", ResearchTreeLayout.resolveIconId(
                "",
                List.of("ashen_frontier:primitive/biface"),
                List.of("ashen_frontier:damaged_hand_pump"),
                recipeOutputs::get, existing::contains));

        // 3. unlocks 解決不可時は unlock_items 先頭へフォールバック
        assertEquals("ashen_frontier:damaged_hand_pump", ResearchTreeLayout.resolveIconId(
                "",
                List.of("ashen_frontier:primitive/missing_recipe"),
                List.of("ashen_frontier:damaged_hand_pump"),
                recipeOutputs::get, existing::contains));

        // 4. すべて未解決なら archive_document へフォールバック
        assertEquals(ResearchTree.DEFAULT_ICON, ResearchTreeLayout.resolveIconId(
                "",
                List.of(),
                List.of(),
                recipeOutputs::get, existing::contains));
    }

    @Test
    void parsesFrameWithDefaultAndValidation() {
        assertEquals(ResearchTree.Frame.TASK, ResearchTree.Frame.parse(null));
        assertEquals(ResearchTree.Frame.TASK, ResearchTree.Frame.parse(""));
        assertEquals(ResearchTree.Frame.TASK, ResearchTree.Frame.parse("task"));
        assertEquals(ResearchTree.Frame.GOAL, ResearchTree.Frame.parse("GOAL"));
        assertEquals(ResearchTree.Frame.CHALLENGE, ResearchTree.Frame.parse("challenge"));
        assertThrows(IllegalArgumentException.class, () -> ResearchTree.Frame.parse("unknown"));
    }
}
