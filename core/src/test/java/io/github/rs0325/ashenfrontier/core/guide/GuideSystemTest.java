package io.github.rs0325.ashenfrontier.core.guide;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import io.github.rs0325.ashenfrontier.core.research.ResearchUiMetrics;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** 手引き基盤のパース・索引・ツールチップ重複排除・JEI/EMI情報生成・全モジュールデータ整合性を検証する。 */
class GuideSystemTest {
    private static final Pattern UNMEASURED_UNIT = Pattern.compile("(?<![A-Za-z])\\d+(?:\\.\\d+)?\\s*(?:K|Sv)(?![A-Za-z])");

    @Test
    void snapshotOrdersByCategoryThenOrderAndSupportsO1ItemLookup() {
        GuideEntry system = GuideEntry.parse("ashen_frontier:sys", JsonParser.parseString("""
                {"category":"system","order":5,"icon":"ashen_frontier:archive_document","items":["ashen_frontier:archive_document"]}
                """).getAsJsonObject());
        GuideEntry water = GuideEntry.parse("ashen_frontier:still", JsonParser.parseString("""
                {"category":"water","order":20,"icon":"ashen_frontier:solar_still","items":["ashen_frontier:solar_still"]}
                """).getAsJsonObject());
        GuideEntry fire = GuideEntry.parse("ashen_frontier:hearth", JsonParser.parseString("""
                {"category":"basics_fire","order":10,"icon":"ashen_frontier:hearth","items":["ashen_frontier:hearth"]}
                """).getAsJsonObject());

        GuideIndex snap = GuideIndex.build(List.of(system, water, fire));
        assertEquals(List.of("ashen_frontier:hearth", "ashen_frontier:still", "ashen_frontier:sys"),
                snap.entries().stream().map(GuideEntry::id).toList());
        assertEquals(List.of("basics_fire", "water", "system"), snap.categories());
        assertSame(water, snap.findByItemId("ashen_frontier:solar_still"));
        assertNull(snap.findByItemId("ashen_frontier:unknown"));
    }

    @Test
    void tooltipPlanAppendsSingleHintNormallyAndDeduplicatesOnShift() {
        GuideEntry entry = GuideEntry.parse("ashen_frontier:compost_bin", JsonParser.parseString("""
                {
                  "category": "agriculture",
                  "icon": "ashen_frontier:compost_bin",
                  "items": ["ashen_frontier:compost_bin"],
                  "placement": "guide.test.placement",
                  "steps": [{"hold":"guide.test.h","target":"guide.test.t","action":"guide.test.a","result":"guide.test.r"}],
                  "troubleshooting": ["guide.test.trouble"]
                }
                """).getAsJsonObject());

        // 非Shift時: Shift誘導の1行のみ追加
        var normal = GuideTooltipPlan.planTooltip(entry, false);
        assertEquals(1, normal.size());
        assertEquals("tooltip.ashen_frontier.guide.hold_shift", normal.getFirst().key());

        // Shift押下時: 重複する既存手順1行は除去対象、状態識別・種別・質量表示は残る
        assertTrue(GuideTooltipPlan.shouldDropOnShift("agriculture.ashen_frontier.tooltip.compost_bin"));
        assertTrue(GuideTooltipPlan.shouldDropOnShift("agriculture.ashen_frontier.tooltip.mushroom_bed"));
        assertTrue(GuideTooltipPlan.shouldDropOnShift("agriculture.ashen_frontier.tooltip.compost"));
        assertTrue(GuideTooltipPlan.shouldDropOnShift("agriculture.ashen_frontier.tooltip.wet_fuelwood"));
        assertTrue(GuideTooltipPlan.shouldDropOnShift("tooltip.ashen_frontier.pottery_steps"));
        assertFalse(GuideTooltipPlan.shouldDropOnShift("agriculture.ashen_frontier.tooltip.heated_substrate"));
        assertFalse(GuideTooltipPlan.shouldDropOnShift("agriculture.ashen_frontier.tooltip.soaked_soybean"));
        assertFalse(GuideTooltipPlan.shouldDropOnShift("tooltip.ashen_frontier.crop_species"));
        assertFalse(GuideTooltipPlan.shouldDropOnShift("tooltip.ashen_frontier.primitive_mass"));

        var shifted = GuideTooltipPlan.planTooltip(entry, true);
        List<String> keys = shifted.stream().map(GuideTooltipPlan.FormattedLine::key).toList();
        assertEquals(List.of(
                "tooltip.ashen_frontier.guide.header",
                "tooltip.ashen_frontier.guide.placement",
                "tooltip.ashen_frontier.guide.step_action",
                "tooltip.ashen_frontier.guide.step_result",
                "tooltip.ashen_frontier.guide.trouble"
        ), keys);

        // JEI/EMI情報行も同一エントリから生成される
        var viewerInfo = GuideTooltipPlan.planRecipeViewerInfo(entry);
        assertEquals(4, viewerInfo.size());
    }

    @Test
    void fiveTabsFitWithoutOverflowAtMinAndStandardWidths() {
        for (int screenW : new int[]{360, 427, 520, 854}) {
            var panel = ResearchUiMetrics.computePanel(screenW, 240);
            var slots = ResearchUiMetrics.computeTabSlots(panel.innerX(), panel.innerWidth(), 5);
            assertEquals(5, slots.length);
            for (var slot : slots) {
                assertTrue(slot.width() >= 40, "5タブが潰れないこと: screenW=" + screenW + ", w=" + slot.width());
            }
            var last = slots[4];
            assertEquals(panel.innerX() + panel.innerWidth(), last.x() + last.width());
        }
    }

    @Test
    void coreLangKeysMatchAndSystemGuideDocumentsRescueWithoutAdminCommands() throws Exception {
        JsonObject en = readClasspathJson("/assets/ashen_frontier/lang/en_us.json");
        JsonObject ja = readClasspathJson("/assets/ashen_frontier/lang/ja_jp.json");
        assertEquals(en.keySet(), ja.keySet(), "core の en_us / ja_jp キー集合が一致すること");

        JsonObject sysJson = readClasspathJson("/assets/ashen_frontier/ashen_frontier/guide/system_basics.json");
        GuideEntry sys = GuideEntry.parse("ashen_frontier:system_basics", sysJson);
        assertEquals("system", sys.category());
        assertFalse(sys.steps().isEmpty());

        String allEn = collectGuideText(sys, en);
        String allJa = collectGuideText(sys, ja);
        assertTrue(allEn.contains("/rescue"), "en_us システム手引きに /rescue が含まれること");
        assertTrue(allJa.contains("/rescue"), "ja_jp システム手引きに /rescue が含まれること");
        assertFalse(allEn.contains("/ashenfrontier help"), "確定仕様どおり /ashenfrontier help は掲載しない");
        assertFalse(allJa.contains("/ashenfrontier help"), "確定仕様どおり /ashenfrontier help は掲載しない");
        assertFalse(allEn.contains("/ashenfrontier rescue"), "確定仕様どおり管理者 rescue 一覧は掲載しない");
        assertFalse(allJa.contains("/ashenfrontier rescue"), "確定仕様どおり管理者 rescue 一覧は掲載しない");
    }

    @Test
    void allWorkspaceGuideFilesCoverTier0AndHaveValidIdsTranslationsAndResearch() throws Exception {
        Path repoRoot = findRepoRoot();
        assertNotNull(repoRoot, "リポジトリルートを特定できること");

        List<Path> guideRoots = List.of(
                repoRoot.resolve("core/src/main/resources/assets/ashen_frontier/ashen_frontier/guide"),
                repoRoot.resolve("modules/primitive/src/main/resources/assets/ashen_frontier/ashen_frontier/guide"),
                repoRoot.resolve("modules/agriculture/src/main/resources/assets/ashen_frontier/ashen_frontier/guide")
        );

        Map<String, String> enMerged = new HashMap<>();
        Map<String, String> jaMerged = new HashMap<>();
        for (Path[] pair : List.of(
                new Path[]{repoRoot.resolve("core/src/main/resources/assets/ashen_frontier/lang/en_us.json"),
                        repoRoot.resolve("core/src/main/resources/assets/ashen_frontier/lang/ja_jp.json")},
                new Path[]{repoRoot.resolve("modules/primitive/src/main/resources/assets/ashen_frontier/lang/en_us.json"),
                        repoRoot.resolve("modules/primitive/src/main/resources/assets/ashen_frontier/lang/ja_jp.json")},
                new Path[]{repoRoot.resolve("modules/agriculture/src/main/resources/assets/ashen_frontier_agriculture/lang/en_us.json"),
                        repoRoot.resolve("modules/agriculture/src/main/resources/assets/ashen_frontier_agriculture/lang/ja_jp.json")}
        )) {
            JsonObject en = JsonParser.parseString(Files.readString(pair[0], StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject ja = JsonParser.parseString(Files.readString(pair[1], StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(en.keySet(), ja.keySet(), "日英翻訳キー一致: " + pair[0]);
            en.entrySet().forEach(e -> enMerged.put(e.getKey(), e.getValue().getAsString()));
            ja.entrySet().forEach(e -> jaMerged.put(e.getKey(), e.getValue().getAsString()));
        }

        Set<String> validItems = collectKnownItemIds();
        Set<String> validResearches = collectKnownResearchIds(repoRoot);

        List<GuideEntry> allEntries = new ArrayList<>();
        for (Path dir : guideRoots) {
            assertTrue(Files.isDirectory(dir), "手引きディレクトリが存在すること: " + dir);
            try (var stream = Files.list(dir)) {
                for (Path file : stream.filter(p -> p.toString().endsWith(".json")).toList()) {
                    String name = file.getFileName().toString();
                    String pathId = name.substring(0, name.length() - 5);
                    JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    GuideEntry entry = GuideEntry.parse("ashen_frontier:" + pathId, json);
                    allEntries.add(entry);

                    assertTrue(validItems.contains(entry.icon()), "実在しないicon: " + entry.icon() + " in " + entry.id());
                    for (String itemId : entry.items()) {
                        assertTrue(validItems.contains(itemId), "実在しないitem: " + itemId + " in " + entry.id());
                    }
                    if (entry.research() != null) {
                        assertTrue(validResearches.contains(entry.research()),
                                "実在しないresearch: " + entry.research() + " in " + entry.id());
                    }
                    assertTranslationPresent("guide_category.ashen_frontier." + entry.category(), enMerged, jaMerged);
                    assertGuideTranslations(entry, enMerged, jaMerged);
                }
            }
        }

        GuideIndex snap = GuideIndex.build(allEntries);

        List<String> requiredItems = List.of(
                "ashen_frontier:archive_document",
                "ashen_frontier:pebble",
                "ashen_frontier:plant_fiber",
                "ashen_frontier:knapping_surface",
                "ashen_frontier:chopper",
                "ashen_frontier:biface",
                "ashen_frontier:hafted_axe",
                "ashen_frontier:stone_adze",
                "ashen_frontier:digging_stick",
                "ashen_frontier:fire_drill",
                "ashen_frontier:tinder",
                "ashen_frontier:hearth",
                "ashen_frontier:drying_rack",
                "ashen_frontier:green_pot",
                "ashen_frontier:dried_pot",
                "ashen_frontier:ceramic_pot",
                "ashen_frontier:water_filter",
                "ashen_frontier:hand_pump",
                "ashen_frontier:damaged_hand_pump",
                "ashen_frontier:rain_collector",
                "ashen_frontier:solar_still",
                "ashen_frontier:fuel_still",
                "ashen_frontier:preserved_seed",
                "ashen_frontier:preserved_fungus",
                "ashen_frontier:barley_crop",
                "ashen_frontier:soybean_crop",
                "ashen_frontier:leafy_crop",
                "ashen_frontier:flax_crop",
                "ashen_frontier:coppice_willow",
                "ashen_frontier:compost_bin",
                "ashen_frontier:compost",
                "ashen_frontier:crop_residue",
                "ashen_frontier:mushroom_bed",
                "ashen_frontier:barley_grain",
                "ashen_frontier:soybean",
                "ashen_frontier:leafy_greens",
                "ashen_frontier:oyster_mushroom",
                "ashen_frontier:cooked_staple",
                "ashen_frontier:fuelwood"
        );
        for (String req : requiredItems) {
            assertNotNull(snap.findByItemId(req), "Tier 0 必須対象が手引きに網羅されていること: " + req);
        }

        // コンポーネント優先一致: 加熱済み作物残渣は菌床へ、通常残渣は堆肥槽へ解決されること
        GuideEntry heatedMatch = snap.findByItemAndComponents("ashen_frontier:crop_residue",
                comp -> "ashen_frontier:substrate_state".equals(comp) ? "heated" : null);
        assertNotNull(heatedMatch);
        assertEquals("ashen_frontier:mushroom_bed", heatedMatch.id());
        GuideEntry normalResidue = snap.findByItemAndComponents("ashen_frontier:crop_residue", comp -> null);
        assertNotNull(normalResidue);
        assertEquals("ashen_frontier:compost_bin", normalResidue.id());
    }

    private static void assertGuideTranslations(GuideEntry entry, Map<String, String> en, Map<String, String> ja) {
        assertTranslationPresent(entry.titleKey(), en, ja);
        if (entry.summaryKey() != null) assertTranslationPresent(entry.summaryKey(), en, ja);
        if (entry.placementKey() != null) assertTranslationPresent(entry.placementKey(), en, ja);
        assertFalse(entry.steps().isEmpty(), "操作手順が空でないこと: " + entry.id());
        for (GuideEntry.Step step : entry.steps()) {
            assertTranslationPresent(step.holdKey(), en, ja);
            assertTranslationPresent(step.targetKey(), en, ja);
            assertTranslationPresent(step.actionKey(), en, ja);
            assertTranslationPresent(step.resultKey(), en, ja);
        }
        for (String key : entry.troubleshootingKeys()) {
            assertTranslationPresent(key, en, ja);
        }
    }

    private static void assertTranslationPresent(String key, Map<String, String> en, Map<String, String> ja) {
        String enVal = en.get(key);
        String jaVal = ja.get(key);
        assertNotNull(enVal, "en_us 翻訳キー欠落: " + key);
        assertNotNull(jaVal, "ja_jp 翻訳キー欠落: " + key);
        assertFalse(enVal.isBlank(), "en_us 翻訳が空: " + key);
        assertFalse(jaVal.isBlank(), "ja_jp 翻訳が空: " + key);
        assertFalse(UNMEASURED_UNIT.matcher(enVal).find(), "未測定単位(K/Sv)がen_usに混入: " + key + " -> " + enVal);
        assertFalse(UNMEASURED_UNIT.matcher(jaVal).find(), "未測定単位(K/Sv)がja_jpに混入: " + key + " -> " + jaVal);
    }

    private static String collectGuideText(GuideEntry entry, JsonObject lang) {
        StringBuilder sb = new StringBuilder();
        appendKey(sb, lang, entry.titleKey());
        if (entry.summaryKey() != null) appendKey(sb, lang, entry.summaryKey());
        if (entry.placementKey() != null) appendKey(sb, lang, entry.placementKey());
        for (GuideEntry.Step s : entry.steps()) {
            appendKey(sb, lang, s.holdKey());
            appendKey(sb, lang, s.targetKey());
            appendKey(sb, lang, s.actionKey());
            appendKey(sb, lang, s.resultKey());
        }
        for (String t : entry.troubleshootingKeys()) appendKey(sb, lang, t);
        return sb.toString();
    }

    private static void appendKey(StringBuilder sb, JsonObject lang, String key) {
        assertTrue(lang.has(key), "翻訳キー存在: " + key);
        sb.append(lang.get(key).getAsString()).append('\n');
    }

    private static Set<String> collectKnownItemIds() {
        Set<String> ids = new HashSet<>();
        NatureCatalog.entries().forEach(e -> ids.add("ashen_frontier:" + e.id()));
        RelicCatalog.entries().forEach(e -> ids.add("ashen_frontier:" + e.id()));
        for (String id : List.of(
                "chopper", "biface", "stone_flake", "cordage", "fiber_cloth", "tool_handle",
                "hafted_axe", "stone_adze", "digging_stick", "knapping_surface",
                "fire_drill", "tinder", "green_pot", "dried_pot", "ceramic_pot", "ceramic_lid", "ceramic_tube",
                "hearth", "drying_rack", "water_filter", "hand_pump", "rain_collector", "solar_still", "fuel_still"
        )) {
            ids.add("ashen_frontier:" + id);
        }
        for (String id : List.of(
                "crop_residue", "fuelwood", "compost", "grain_meal", "cooked_staple", "cooked_soy",
                "vegetable_soup", "dried_vegetables", "dried_mushrooms", "compost_bin", "mushroom_bed"
        )) {
            ids.add("ashen_frontier:" + id);
        }
        return ids;
    }

    private static Set<String> collectKnownResearchIds(Path repoRoot) throws Exception {
        Set<String> ids = new HashSet<>();
        for (String mod : List.of("primitive", "agriculture", "armory")) {
            Path researchDir = repoRoot.resolve("modules/" + mod + "/src/main/resources/data/ashen_frontier/ashen_frontier/research");
            if (!Files.isDirectory(researchDir)) continue;
            try (var walk = Files.walk(researchDir)) {
                for (Path p : walk.filter(f -> Files.isRegularFile(f) && f.toString().endsWith(".json")).toList()) {
                    String rel = researchDir.relativize(p).toString().replace('\\', '/');
                    ids.add("ashen_frontier:" + rel.substring(0, rel.length() - 5));
                }
            }
        }
        return ids;
    }

    private static Path findRepoRoot() {
        Path cur = Path.of("").toAbsolutePath();
        while (cur != null) {
            if (Files.isRegularFile(cur.resolve("settings.gradle.kts"))
                    && Files.isDirectory(cur.resolve("core"))
                    && Files.isDirectory(cur.resolve("modules"))) {
                return cur;
            }
            cur = cur.getParent();
        }
        return null;
    }

    private static JsonObject readClasspathJson(String resource) {
        var stream = GuideSystemTest.class.getResourceAsStream(resource);
        assertNotNull(stream, resource);
        return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
