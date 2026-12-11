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
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    void handlesEmptyFilteredDuplicateAndCyclicInputsSafely() {
        // 空入力
        var empty = ResearchTreeLayout.compute(List.of());
        assertTrue(empty.nodes().isEmpty());
        assertTrue(empty.edges().isEmpty());

        // フィルタ除外された前提・重複前提
        var filtered = ResearchTreeLayout.compute(List.of(
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t1/a", List.of("ashen_frontier:t0/filtered_out")),
                new ResearchTreeLayout.NodeSpec("ashen_frontier:t1/b",
                        List.of("ashen_frontier:t1/a", "ashen_frontier:t1/a"))
        ));
        assertEquals(0, filtered.nodes().get("ashen_frontier:t1/a").column());
        assertEquals(1, filtered.nodes().get("ashen_frontier:t1/b").column());
        assertEquals(1, filtered.edges().size(), "重複前提は1本のエッジへ正規化されるべき");

        // 循環入力でも停止し、列0が空かず全ノードが配置される
        var cyclic = ResearchTreeLayout.compute(List.of(
                new ResearchTreeLayout.NodeSpec("test:a", List.of("test:b")),
                new ResearchTreeLayout.NodeSpec("test:b", List.of("test:a"))
        ));
        assertEquals(2, cyclic.nodes().size());
        assertTrue(cyclic.nodes().values().stream().anyMatch(n -> n.column() == 0),
                "循環入力でも最小列が0へ正規化されるべき");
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

    @Test
    void uiMetricsKeepPanelTabsPanesLabelsAndMultiColumnEdgesNonOverlapping() {
        int[][] screens = {
                {960, 540},  // 1920x1080 GUI scale 2
                {640, 360},  // 1920x1080 GUI scale 3
                {480, 270},  // 1920x1080 GUI scale 4
                {427, 240},  // 1280x720 GUI scale 3
                {320, 180},  // 1280x720 GUI scale 4
                {256, 180}   // 極小ウィンドウ
        };
        for (int[] size : screens) {
            int sw = size[0];
            int sh = size[1];
            var panel = ResearchUiMetrics.computePanel(sw, sh);
            assertTrue(panel.left() >= 0 && panel.left() + panel.width() <= sw,
                    "パネルが画面横幅をはみ出しています: " + sw + " -> " + panel);
            assertTrue(panel.top() >= 0 && panel.top() + panel.height() <= sh,
                    "パネルが画面高さをはみ出しています: " + sh + " -> " + panel);

            // 3〜5タブで全タブが均等幅・非重複・枠内収まり
            for (int tabCount = 3; tabCount <= 5; tabCount++) {
                var slots = ResearchUiMetrics.computeTabSlots(panel.innerX(), panel.innerWidth(), tabCount);
                assertEquals(tabCount, slots.length);
                int minW = Integer.MAX_VALUE;
                int maxW = 0;
                for (int i = 0; i < slots.length; i++) {
                    assertTrue(slots[i].width() > 0);
                    minW = Math.min(minW, slots[i].width());
                    maxW = Math.max(maxW, slots[i].width());
                    if (i > 0) {
                        assertTrue(slots[i - 1].x() + slots[i - 1].width() < slots[i].x(),
                                "タブ同士が重なっています");
                    }
                }
                assertTrue(maxW - minW <= 1, "タブ幅の配分が不均等です: min=" + minW + ", max=" + maxW);
                var last = slots[slots.length - 1];
                assertEquals(panel.innerX() + panel.innerWidth(), last.x() + last.width(),
                        "タブバー右端が内幅と一致しません");
            }

            // 2ペインが端末枠内へ厳密に収まり重ならない
            var panes = ResearchUiMetrics.computePanes(
                    panel.innerX(), panel.contentY(), panel.innerWidth(), panel.contentHeight());
            assertTrue(panes.canvasX() >= panel.innerX());
            assertTrue(panes.canvasX() + panes.canvasW() + ResearchUiMetrics.PANE_GAP == panes.detailX());
            assertEquals(panel.innerX() + panel.innerWidth(), panes.detailX() + panes.detailW(),
                    "2ペインの合計幅が端末内幅と一致しません: " + sw);
            assertEquals(panel.contentY() + panel.contentHeight(), panes.canvasY() + panes.canvasH(),
                    "ペイン高さが端末内高と一致しません: " + sh);
        }

        // 縮小・拡大ズーム全体でノード下ラベル（ピル左右3px込み）が隣接列と重ならない
        float[] zooms = {0.55f, 0.7f, 0.85f, 1.0f, 1.3f, 1.6f};
        for (float zoom : zooms) {
            int maxLabelW = ResearchUiMetrics.maxNodeLabelWidth(zoom);
            int pillWidth = maxLabelW + 6;
            double colPitch = ResearchUiMetrics.COL_STEP * zoom;
            assertTrue(pillWidth < colPitch,
                    "ズーム " + zoom + " でノード下ラベルピル幅(" + pillWidth + ")が列間隔(" + colPitch + ")以上です");

            // 2列跨ぎエッジ（col 0 -> col 2）の垂直折り返しXが中間列（col 1）ノードを貫通しない
            int col0Right = Math.round(ResearchUiMetrics.NODE_SIZE * zoom);
            int col1Left = Math.round(ResearchUiMetrics.COL_STEP * zoom);
            int col1Right = Math.round((ResearchUiMetrics.COL_STEP + ResearchUiMetrics.NODE_SIZE) * zoom);
            int col2Left = Math.round(2 * ResearchUiMetrics.COL_STEP * zoom);
            int midX = ResearchUiMetrics.computeEdgeMidX(col0Right, col2Left, zoom);
            assertFalse(midX >= col1Left && midX <= col1Right,
                    "ズーム " + zoom + " で2列跨ぎエッジのmidX(" + midX + ")が中間列ノード[" + col1Left + "," + col1Right + "]を貫通しています");
        }
    }
}
