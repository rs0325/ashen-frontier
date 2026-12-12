package io.github.rs0325.ashenfrontier.agriculture;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** #113: 1人・4人の24ゲーム日生活循環（6日無雨・2日弱日照・後半12日在庫推移・初期配布接続）の統合単体試験。 */
class Tier0LifeCycleTest {
    @Test
    void onePerson24DayLifeCycleClosesWithSixDayDrySpellAndWeakSun() {
        var plan = FarmBudget.onePersonBaseline();
        assertEquals(16, plan.totalFoodPlots());
        var result = Tier0LifeCycleModel.simulate24Days(plan, Tier0LifeCycleModel.standard24DayWeather());

        assertTrue(result.allDaysNutritionMet(), "全24日で標準栄養・水分を充足する");
        assertTrue(result.allStocksNonNegative(), "6日無雨・2日弱日照を含めて全在庫が非負を維持する: minWater=" + result.minCleanWaterKg());
        assertEquals(0, result.totalSpoiledServings(), "FIFO消費で腐敗廃棄を出さない");
        assertTrue(result.secondHalfNonDeclining(), "後半12日（Day 12->24）で水/燃料/食料/種/菌種/繊維が減少しない: "
                + result.day12() + " -> " + result.day24());
        assertTrue(result.sixDayDrySpellWaterBufferKg() >= 36.0, "6日無雨備蓄は基礎36 kg/人以上");
    }

    @Test
    void fourPerson24DayLifeCycleClosesWith64FoodPlotsAndAuxPlots() {
        var plan = FarmBudget.fourPersonExpanded();
        assertEquals(64, plan.totalFoodPlots());
        assertTrue(plan.totalFoodPlots() + plan.totalAuxPlots() <= 128, "負荷計測条件128栽培面以内に収まる");
        var result = Tier0LifeCycleModel.simulate24Days(plan, Tier0LifeCycleModel.standard24DayWeather());

        assertTrue(result.allDaysNutritionMet(), "4人全24日で標準栄養・水分を充足する");
        assertTrue(result.allStocksNonNegative(), "4人でも6日無雨・2日弱日照を含め全在庫が非負を維持する: minWater=" + result.minCleanWaterKg());
        assertEquals(0, result.totalSpoiledServings(), "4人でも腐敗廃棄を出さない");
        assertTrue(result.secondHalfNonDeclining(), "4人の後半12日で全在庫が減少しない: "
                + result.day12() + " -> " + result.day24());
    }

    @Test
    void starterPackageAndSharedShelterWaterBridgeToFirstHarvestForOneAndFourPlayers() {
        // #60個人配布: 水15 kg/人 + 缶詰4(5.8 MJ) + 保存食10(45.0 MJ) = 50.8 MJ/人、共有水336 kg
        assertTrue(Tier0LifeCycleModel.verifyStarterBridge(
                1, 15.0, 50_800_000.0, 336.0, FarmBudget.onePersonBaseline()));
        assertTrue(Tier0LifeCycleModel.verifyStarterBridge(
                4, 15.0, 50_800_000.0, 336.0, FarmBudget.fourPersonExpanded()));
    }

    @Test
    void selfSupportResearchJsonAndTranslationsExistAndReferenceValidPrerequisites() throws Exception {
        try (var in = getClass().getResourceAsStream("/data/ashen_frontier/ashen_frontier/research/t0/self_support.json")) {
            assertNotNull(in, "t0/self_support.json が存在する");
            String json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(json.contains("\"ashen_frontier:t0/drinking_water\""));
            assertTrue(json.contains("\"ashen_frontier:t0/water_supply\""));
            assertTrue(json.contains("\"ashen_frontier:t0/cooking_storage\""));
            assertTrue(json.contains("\"boiled_water\""));
            assertTrue(json.contains("\"cooked_staple\""));
            assertTrue(json.contains("\"cooked_soy\""));
            assertTrue(json.contains("\"vegetable_soup\""));
            assertTrue(json.contains("\"reseeded_crop\""));
            assertTrue(json.contains("\"mushroom_spawn\""));
        }
        try (var en = getClass().getResourceAsStream("/assets/ashen_frontier_agriculture/lang/en_us.json");
             var ja = getClass().getResourceAsStream("/assets/ashen_frontier_agriculture/lang/ja_jp.json")) {
            assertNotNull(en);
            assertNotNull(ja);
            String enText = new String(en.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            String jaText = new String(ja.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            for (String key : java.util.List.of(
                    "research.ashen_frontier.t0.self_support",
                    "research.ashen_frontier.t0.self_support.description",
                    "research_condition.ashen_frontier.agriculture_event.cooked_soy",
                    "research_condition.ashen_frontier.agriculture_event.vegetable_soup",
                    "research_condition.ashen_frontier.agriculture_event.reseeded_crop",
                    "research_condition.ashen_frontier.agriculture_event.mushroom_spawn",
                    "guide.ashen_frontier.self_support.title"
            )) {
                assertTrue(enText.contains("\"" + key + "\""), "en_us missing " + key);
                assertTrue(jaText.contains("\"" + key + "\""), "ja_jp missing " + key);
            }
        }
    }
}
