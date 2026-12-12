package io.github.rs0325.ashenfrontier.agriculture;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** #113: 1人・4人の24ゲーム日生活循環（6日無雨・2日弱日照・品目別後半12日在庫・乾燥棚・繊維消費・初期配布接続）の統合単体試験。 */
class Tier0LifeCycleTest {
    @Test
    void onePerson24DayLifeCycleClosesWithSixDayDrySpellAndWeakSun() {
        var plan = FarmBudget.onePersonBaseline();
        assertEquals(16, plan.totalFoodPlots());
        var result = Tier0LifeCycleModel.simulate24Days(plan, Tier0LifeCycleModel.standard24DayWeather());

        assertTrue(result.allDaysNutritionMet(), "全24日で毎日の標準食（粥2・煮大豆2・野菜汁1）を充足する");
        assertTrue(result.allStocksNonNegative(), "6日無雨・2日弱日照を含めて全在庫が非負を維持する: minWater=" + result.minCleanWaterKg());
        assertEquals(0, result.totalSpoiledLots(), "FIFO消費で腐敗廃棄を出さない");
        assertTrue(result.avgDailyFuelPerPersonKg() > 1.5 && result.avgDailyFuelPerPersonKg() < 2.0,
                "実HearthHeat/BoilingHeat（太陽熱補助なし全量煮沸）の1人1日平均薪消費はヤナギ6面供給2.0 kg/日未満: " + result.avgDailyFuelPerPersonKg());
        assertTrue(result.minCleanWaterKg() <= result.sixDayDrySpellWaterBufferKg() - 40.0,
                "無雨6日間で清浄水備蓄が実際に40 kg/人以上減少している: min=" + result.minCleanWaterKg() + " buf=" + result.sixDayDrySpellWaterBufferKg());
        assertTrue(result.totalFiberConsumedKg() > 4.0, "ろ過布交換・火口による繊維消費が計上されている: " + result.totalFiberConsumedKg());
        assertTrue(result.totalDriedMushroomBatchesCompleted() >= 8, "炉脇乾燥棚工程（6 GAME時間）で乾燥きのこが製造されている: " + result.totalDriedMushroomBatchesCompleted());
        assertTrue(result.secondHalfNonDeclining(), "後半12日（Day 12->24）で全品目が個別に減少しない: "
                + result.day12() + " -> " + result.day24());
        assertTrue(result.sixDayDrySpellWaterBufferKg() >= 36.0, "6日無雨備蓄は基礎36 kg/人以上");

        // 全量清浄水運用（非食用区画も清浄水灌水）でも24日非負かつ1人1日平均薪消費 < 2.0 kg/日（黒字）であること
        var allClean = Tier0LifeCycleModel.simulate24Days(plan, Tier0LifeCycleModel.standard24DayWeather(), false);
        assertTrue(allClean.allStocksNonNegative(), "全量清浄水運用でも全在庫非負");
        assertTrue(allClean.avgDailyFuelPerPersonKg() < 2.0, "全量清浄水運用でも薪消費 < 2.0 kg/人日: " + allClean.avgDailyFuelPerPersonKg());
    }

    @Test
    void startupDays1To7FuelBudgetIsCoveredByWildDeadwoodBranches() {
        var one = Tier0LifeCycleModel.evaluateStartupFuelBudget(1, 293.15);
        var four = Tier0LifeCycleModel.evaluateStartupFuelBudget(4, 293.15);
        assertTrue(one.firingFuelKg() > 2.0 && one.firingFuelKg() < 3.0, "土器焼成2バッチの実燃料: " + one.firingFuelKg());
        assertTrue(one.wildBranchesNeededPerPerson() <= 6, "Day 1〜7の立ち上げは野生枯れ枝6本/人以内で賄える: " + one);
        assertEquals(one.totalFuelKg() * 4.0, four.totalFuelKg(), 1e-6);
    }

    @Test
    void fourPerson24DayLifeCycleClosesWith64FoodPlotsAndAuxPlots() {
        var plan = FarmBudget.fourPersonExpanded();
        assertEquals(64, plan.totalFoodPlots());
        assertTrue(plan.totalFoodPlots() + plan.totalAuxPlots() <= 128, "負荷計測条件128栽培面以内に収まる");
        var result = Tier0LifeCycleModel.simulate24Days(plan, Tier0LifeCycleModel.standard24DayWeather());

        assertTrue(result.allDaysNutritionMet(), "4人全24日で標準栄養・水分を充足する");
        assertTrue(result.allStocksNonNegative(), "4人でも6日無雨・2日弱日照を含め全在庫が非負を維持する: minWater=" + result.minCleanWaterKg());
        assertEquals(0, result.totalSpoiledLots(), "4人でも腐敗廃棄を出さない");
        assertTrue(result.totalFiberConsumedKg() > 16.0, "4人分の繊維消費が計上されている");
        assertTrue(result.secondHalfNonDeclining(), "4人の後半12日で全品目が個別に減少しない: "
                + result.day12() + " -> " + result.day24());
    }

    @Test
    void weakSolarFactorActuallyReducesGrowth() {
        var plan = FarmBudget.onePersonBaseline();
        var normal = Tier0LifeCycleModel.simulate24Days(plan, Tier0LifeCycleModel.standard24DayWeather());
        var darkWeather = new Tier0LifeCycleModel.DayWeather[24];
        for (int i = 0; i < 24; i++) {
            darkWeather[i] = new Tier0LifeCycleModel.DayWeather(293.15, i % 2 == 0 ? 12.0 : 4.0, 0.0);
        }
        var dark = Tier0LifeCycleModel.simulate24Days(plan, darkWeather);
        assertTrue(dark.day24().barleyGrainKg() < normal.day24().barleyGrainKg(),
                "solarFactor=0 で日射補正が効いて生育・収量が実際に低下する");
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
    void selfSupportResearchJsonGuideAndTranslationsAreConsistent() throws Exception {
        try (var in = getClass().getResourceAsStream("/data/ashen_frontier/ashen_frontier/research/t0/self_support.json")) {
            assertNotNull(in, "t0/self_support.json が存在する");
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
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
        try (var guide = getClass().getResourceAsStream("/assets/ashen_frontier/ashen_frontier/guide/self_support.json")) {
            assertNotNull(guide, "guide/self_support.json が存在する");
            String gJson = new String(guide.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(gJson.contains("\"items\": []"), "cooking_and_drying.json とアイテム逆引きが重複しない");
        }
        try (var en = getClass().getResourceAsStream("/assets/ashen_frontier_agriculture/lang/en_us.json");
             var ja = getClass().getResourceAsStream("/assets/ashen_frontier_agriculture/lang/ja_jp.json")) {
            assertNotNull(en);
            assertNotNull(ja);
            String enText = new String(en.readAllBytes(), StandardCharsets.UTF_8);
            String jaText = new String(ja.readAllBytes(), StandardCharsets.UTF_8);
            for (String key : List.of(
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
