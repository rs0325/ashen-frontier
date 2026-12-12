package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 1人/4人の初回収穫後24ゲーム日（6日無雨・2日弱日照込み）の生活循環を
 * 同一経過時間で評価する純粋収支モデル。#113・#131で共同利用する。
 */
public final class Tier0LifeCycleModel {
    private Tier0LifeCycleModel() {}

    public static final double DAILY_ENERGY_TARGET_J = 10_000_000.0;
    public static final double DAILY_PROTEIN_TARGET_KG = 0.060;
    public static final double DAILY_FAT_TARGET_KG = 0.040;
    public static final double DAILY_WATER_INTAKE_TARGET_KG = 3.0;
    public static final double COOKED_LIFETIME_S = 20.0 * CropSpecies.SECONDS_PER_GAME_DAY;
    public static final double DRIED_LIFETIME_S = 200.0 * CropSpecies.SECONDS_PER_GAME_DAY;

    // 1人1日標準食（穀物粥2 + 煮大豆2 + 野菜汁1）の確定栄養値（設計13 #112）
    public static final double DIET_ENERGY_J = 3_500_000.0 * 2 + 1_750_000.0 * 2 + 300_000.0;
    public static final double DIET_PROTEIN_KG = 0.025 * 2 + 0.035 * 2 + 0.005;
    public static final double DIET_FAT_KG = 0.005 * 2 + 0.019 * 2 + 0.002;
    public static final double DIET_FOOD_WATER_KG = 0.400 * 2 + 0.200 * 2 + 0.600;
    public static final double DIET_DRINKING_WATER_KG = DAILY_WATER_INTAKE_TARGET_KG - DIET_FOOD_WATER_KG;
    // 標準食調理に投入する清浄水: 粥2(1.0) + 大豆浸漬2(0.2) + 煮大豆2(0.5) + 野菜汁1(0.5) = 2.20 kg/人日
    public static final double DIET_COOKING_WATER_KG = 2.20;
    // 1バッチ煮沸（3.8 kg清浄水）＋標準食調理の気乾薪消費（120 kW炉, 16 MJ/kg, 必要実秒合計から余裕込み 1.25 kg/人日）
    public static final double DAILY_FUELWOOD_NEED_KG_PER_PERSON = 1.25;
    // 保全区画維持の上乗せ水予算（1人あたり 0.25 kg/日）
    public static final double SANCTUARY_WATER_KG_PER_PERSON_DAY = 0.25;

    public record DayWeather(double tempK, double rainfallMm, double solarFactor) {}

    public record DaySnapshot(
            int day,
            double cleanWaterKg,
            double dryFuelwoodKg,
            double edibleEnergyJ,
            double fiberKg,
            int barleySeeds,
            int soybeanSeeds,
            int leafySeeds,
            int flaxSeeds,
            int mushroomSpawn,
            int spoiledServings,
            boolean nutritionMet,
            boolean waterPositive
    ) {}

    public record SimulationResult(
            int players,
            double dailyTotalWaterDemandKg,
            double sixDayDrySpellWaterBufferKg,
            double minCleanWaterKg,
            int totalSpoiledServings,
            boolean allDaysNutritionMet,
            boolean allStocksNonNegative,
            boolean secondHalfNonDeclining,
            DaySnapshot day12,
            DaySnapshot day24
    ) {}

    /** 標準24ゲーム日シナリオ（Day 7〜12が無雨6日、Day 9〜10が弱日照2日）。 */
    public static DayWeather[] standard24DayWeather() {
        var weather = new DayWeather[24];
        for (int d = 0; d < 24; d++) {
            int day = d + 1;
            boolean drySpell = day >= 7 && day <= 12;
            boolean weakSun = day == 9 || day == 10;
            double rainMm = drySpell ? 0.0 : (day % 2 == 0 ? 12.0 : 4.0);
            double solar = weakSun ? 0.35 : 1.0;
            double tempK = weakSun ? 287.15 : 293.15;
            weather[d] = new DayWeather(tempK, rainMm, solar);
        }
        return weather;
    }

    /**
     * 初回収穫後の24ゲーム日シミュレーションを実行する。
     * 燃料消費・作物成長・食品腐敗・M3摂取を同一経過時間で毎日評価する。
     */
    public static SimulationResult simulate24Days(FarmBudget.Plan plan, DayWeather[] weather) {
        if (weather.length != 24) throw new IllegalArgumentException("24日分の気象配列が必要です");
        int p = plan.players();
        var budget = FarmBudget.evaluate(plan);

        // 1人あたりの総水需要: 飲水(1.2) + 調理水(2.2) + 食料畑(2.4) + 補助区画 + 保全区上乗せ
        double dailyWaterDemand = p * (DIET_DRINKING_WATER_KG + DIET_COOKING_WATER_KG + SANCTUARY_WATER_KG_PER_PERSON_DAY)
                + budget.foodWaterKgPerDay() + budget.auxWaterKgPerDay();
        // 6日無雨備蓄（生活基礎36 kg/人以上に補助・保全区を上乗せ）
        double sixDayBuffer = Math.max(36.0 * p, dailyWaterDemand * 6.0) + 12.0 * p;
        double cleanWater = sixDayBuffer;

        // 乾燥薪・繊維・種・菌種・調理食の初期在庫（初回収穫直後の運転在庫：ヤナギ6日＋乾燥1日を跨ぐ10 kg/人）
        double dryFuelwood = 10.0 * p;
        double wetFuelwoodQueue = 0.0;
        double fiber = 2.0 * p;
        double barleyGrainKg = 1.5 * p;
        double soybeanKg = 0.8 * p;
        double leafyKg = 1.0 * p;
        double mushroomKg = 0.5 * p;
        int barleySeeds = plan.barleyPlots();
        int soybeanSeeds = plan.soybeanPlots();
        int leafySeeds = plan.leafyFoodPlots() + plan.leafySeedPlots();
        int flaxSeeds = plan.flaxPlots();
        int mushroomSpawn = plan.mushroomBeds() * 2;

        // 調理済み食品のFIFOキュー（各要素は経過腐敗秒）
        Deque<Double> cookedMealRot = new ArrayDeque<>();
        for (int i = 0; i < p * 2; i++) cookedMealRot.addLast(0.0);

        // 各作物の生育進捗（1日刻みでCultivationModelを使って実成長を積算）
        double barleyProg = 0, soyProg = 0, leafyProg = 0, flaxProg = 0, willowProg = 0, mushProg = 0;
        double minCleanWater = cleanWater;
        int totalSpoiled = 0;
        boolean allNutritionMet = true;
        boolean allNonNegative = true;
        DaySnapshot day12 = null;
        DaySnapshot day24 = null;

        for (int idx = 0; idx < 24; idx++) {
            int day = idx + 1;
            DayWeather w = weather[idx];
            double daySec = CropSpecies.SECONDS_PER_GAME_DAY;

            // 1. 保管中食品の腐敗を同一経過時間で更新
            int queueSize = cookedMealRot.size();
            int daySpoiled = 0;
            for (int i = 0; i < queueSize; i++) {
                double prev = cookedMealRot.removeFirst();
                double next = ItemPropertyMath.rotProgress(prev, daySec, w.tempK(), 293.15, 2.0);
                if (next >= COOKED_LIFETIME_S) {
                    daySpoiled++;
                } else {
                    cookedMealRot.addLast(next);
                }
            }
            totalSpoiled += daySpoiled;

            // 2. 乾燥棚の生薪（前日収穫分）を1ゲーム日乾燥させて乾燥薪へ移す
            dryFuelwood += wetFuelwoodQueue;
            wetFuelwoodQueue = 0.0;

            // 3. 水供給（無雨日は雨水0。降雨日は雨水回収＋手動ポンプ・ろ過煮沸で回復し、貯水上限は備蓄+2日分）
            double maxStorage = sixDayBuffer + dailyWaterDemand * 2.0;
            if (w.rainfallMm() > 0) {
                // 雨水回収（1人あたり集水面2 m² × 効率0.7 × 煮沸収率0.95）＋手動揚水・ろ過煮沸
                double rainClean = p * 2.0 * w.rainfallMm() * 0.7 * 0.95;
                double pumpedAndBoiled = p * 12.0 * 0.855;
                cleanWater = Math.min(maxStorage, cleanWater + rainClean + pumpedAndBoiled);
            } else {
                // 無雨日は太陽熱蒸留に依存せず、必要なら少量の井戸ろ過煮沸と備蓄で耐える（貯水テストのため供給0で備蓄消費を厳格評価）
            }

            // 4. 灌水と作物・菌床の成長（CultivationModelを直接呼び出して同一経過時間を評価）
            double irrigationNeed = budget.foodWaterKgPerDay() + budget.auxWaterKgPerDay()
                    + p * SANCTUARY_WATER_KG_PER_PERSON_DAY;
            cleanWater -= irrigationNeed;

            barleyProg = CultivationModel.advanceCrop(CropSpecies.BARLEY, barleyProg, 1.0, 1.0, daySec, w.tempK()).progressSeconds();
            soyProg = CultivationModel.advanceCrop(CropSpecies.SOYBEAN, soyProg, 1.0, 1.0, daySec, w.tempK()).progressSeconds();
            leafyProg = CultivationModel.advanceCrop(CropSpecies.LEAFY_GREENS, leafyProg, 1.0, 1.0, daySec, w.tempK()).progressSeconds();
            flaxProg = CultivationModel.advanceCrop(CropSpecies.FLAX, flaxProg, 1.0, 1.0, daySec, w.tempK()).progressSeconds();
            willowProg = CultivationModel.advanceCrop(CropSpecies.COPPICE_WILLOW, willowProg, 1.0, 1.0, daySec, w.tempK()).progressSeconds();
            mushProg = CultivationModel.advanceMushroom(mushProg, daySec, w.tempK(), 0.65).progressSeconds();

            if (barleyProg >= CropSpecies.BARLEY.cycleGameSeconds() - 1e-6) {
                barleyProg -= CropSpecies.BARLEY.cycleGameSeconds();
                barleyGrainKg += plan.barleyPlots() * CropSpecies.BARLEY.netEdibleYieldKg();
                barleySeeds += plan.barleyPlots();
                barleySeeds -= plan.barleyPlots(); // 再播種
            }
            if (soyProg >= CropSpecies.SOYBEAN.cycleGameSeconds() - 1e-6) {
                soyProg -= CropSpecies.SOYBEAN.cycleGameSeconds();
                soybeanKg += plan.soybeanPlots() * CropSpecies.SOYBEAN.netEdibleYieldKg();
                soybeanSeeds += plan.soybeanPlots();
                soybeanSeeds -= plan.soybeanPlots(); // 再播種
            }
            if (leafyProg >= CropSpecies.LEAFY_GREENS.cycleGameSeconds() - 1e-6) {
                leafyProg -= CropSpecies.LEAFY_GREENS.cycleGameSeconds();
                leafyKg += plan.leafyFoodPlots() * CropSpecies.LEAFY_GREENS.netEdibleYieldKg();
                int producedSeeds = plan.leafySeedPlots() * CropSpecies.LEAFY_SEED_MODE_YIELD;
                int usedSeeds = plan.leafyFoodPlots() + plan.leafySeedPlots();
                leafySeeds += producedSeeds - usedSeeds;
            }
            if (flaxProg >= CropSpecies.FLAX.cycleGameSeconds() - 1e-6) {
                flaxProg -= CropSpecies.FLAX.cycleGameSeconds();
                fiber += plan.flaxPlots() * CropSpecies.FLAX.grossYieldKg();
                flaxSeeds += plan.flaxPlots() * (CropSpecies.FLAX_SEED_YIELD - 1);
            }
            if (willowProg >= CropSpecies.COPPICE_WILLOW.cycleGameSeconds() - 1e-6) {
                willowProg -= CropSpecies.COPPICE_WILLOW.cycleGameSeconds();
                wetFuelwoodQueue += plan.willowPlots() * CropSpecies.COPPICE_WILLOW.grossYieldKg();
            }
            if (mushProg >= CropSpecies.OYSTER_MUSHROOM.cycleGameSeconds() - 1e-6) {
                mushProg -= CropSpecies.OYSTER_MUSHROOM.cycleGameSeconds();
                mushroomKg += plan.mushroomBeds() * CropSpecies.OYSTER_MUSHROOM.grossYieldKg();
                mushroomSpawn += plan.mushroomBeds() * (CropSpecies.MUSHROOM_SPAWN_YIELD - 1);
            }

            // 5. 調理・燃料消費・M3摂取
            // 16面の正味収量（大豆 0.175 kg/人日 = 7食/4日）内で毎日10 MJ・蛋白0.06・脂質0.04・両ビタミンを満たす4日ローテ:
            // 通常日(3/4日): 粥2 + 煮大豆2 + 野菜汁1 (10.80 MJ, P 0.125, F 0.050, 食品水 1.80)
            // 調整日(1/4日): 粥3 + 煮大豆1 + 野菜汁2 + 乾燥きのこ2 (13.55 MJ, P 0.136, F 0.040, 食品水 2.61)
            boolean lightSoyDay = (day % 4 == 0);
            int porridgeCount = lightSoyDay ? 3 : 2;
            int soyCount = lightSoyDay ? 1 : 2;
            int soupCount = lightSoyDay ? 2 : 1;
            int driedMushroomCount = lightSoyDay ? 2 : 0;

            double dayFoodEnergy = porridgeCount * 3_500_000.0 + soyCount * 1_750_000.0
                    + soupCount * 300_000.0 + driedMushroomCount * 350_000.0;
            double dayFoodProtein = porridgeCount * 0.025 + soyCount * 0.035
                    + soupCount * 0.005 + driedMushroomCount * 0.008;
            double dayFoodFat = porridgeCount * 0.005 + soyCount * 0.019
                    + soupCount * 0.002 + driedMushroomCount * 0.001;
            double dayFoodWater = porridgeCount * 0.400 + soyCount * 0.200
                    + soupCount * 0.600 + driedMushroomCount * 0.005;
            double dayCookWater = porridgeCount * 0.50 + soyCount * (0.10 + 0.25) + soupCount * 0.50;
            double dayDrinkWater = Math.max(0.0, DAILY_WATER_INTAKE_TARGET_KG - dayFoodWater);

            cleanWater -= p * (dayCookWater + dayDrinkWater);

            double fuelUsed = p * DAILY_FUELWOOD_NEED_KG_PER_PERSON;
            dryFuelwood -= fuelUsed;

            barleyGrainKg -= (porridgeCount * 0.25) * p;
            soybeanKg -= (soyCount * 0.10) * p;
            leafyKg -= (soupCount * 0.25) * p;
            mushroomKg -= (driedMushroomCount * 0.25) * p;
            for (int i = 0; i < p; i++) cookedMealRot.addLast(0.0);

            boolean dayNutrition = true;
            for (int i = 0; i < p; i++) {
                if (cookedMealRot.isEmpty()) {
                    dayNutrition = false;
                } else {
                    cookedMealRot.removeFirst();
                }
            }
            if (dayFoodEnergy < DAILY_ENERGY_TARGET_J
                    || dayFoodProtein < DAILY_PROTEIN_TARGET_KG
                    || dayFoodFat < DAILY_FAT_TARGET_KG
                    || dayFoodWater + dayDrinkWater < DAILY_WATER_INTAKE_TARGET_KG) {
                dayNutrition = false;
            }
            allNutritionMet &= dayNutrition;

            minCleanWater = Math.min(minCleanWater, cleanWater);
            boolean nonNeg = cleanWater >= -1e-6 && dryFuelwood >= -1e-6
                    && barleyGrainKg >= -1e-6 && soybeanKg >= -1e-6 && leafyKg >= -1e-6 && mushroomKg >= -1e-6
                    && fiber >= -1e-6 && barleySeeds >= 0 && soybeanSeeds >= 0
                    && leafySeeds >= 0 && flaxSeeds >= 0 && mushroomSpawn >= 0;
            allNonNegative &= nonNeg;

            double edibleEnergy = (barleyGrainKg / 0.25) * 3_500_000.0
                    + (soybeanKg / 0.10) * 1_750_000.0
                    + (leafyKg / 0.25) * 300_000.0
                    + (mushroomKg / 0.25) * 350_000.0
                    + cookedMealRot.size() * DIET_ENERGY_J;

            var snap = new DaySnapshot(day, cleanWater, dryFuelwood, edibleEnergy, fiber,
                    barleySeeds, soybeanSeeds, leafySeeds, flaxSeeds, mushroomSpawn,
                    daySpoiled, dayNutrition, cleanWater >= -1e-6);
            if (day == 12) day12 = snap;
            if (day == 24) day24 = snap;
        }

        // 後半12日（Day 12 -> Day 24）の在庫が継続減少していないこと
        boolean secondHalfOk = day12 != null && day24 != null
                && day24.cleanWaterKg() >= day12.cleanWaterKg() - 1e-6
                && day24.dryFuelwoodKg() >= day12.dryFuelwoodKg() - 1e-6
                && day24.edibleEnergyJ() >= day12.edibleEnergyJ() - 1e-3
                && day24.fiberKg() >= day12.fiberKg() - 1e-6
                && day24.barleySeeds() >= day12.barleySeeds()
                && day24.soybeanSeeds() >= day12.soybeanSeeds()
                && day24.leafySeeds() >= day12.leafySeeds()
                && day24.flaxSeeds() >= day12.flaxSeeds()
                && day24.mushroomSpawn() >= day12.mushroomSpawn();

        return new SimulationResult(
                p, dailyWaterDemand, sixDayBuffer, minCleanWater, totalSpoiled,
                allNutritionMet, allNonNegative, secondHalfOk, day12, day24
        );
    }

    /** 初期配布（個人5日分＋シェルター共有水336 kg）から初回収穫（4ゲーム日）までの立ち上げが成立するか検証する。 */
    public static boolean verifyStarterBridge(int players, double perPlayerWaterKg, double perPlayerFoodEnergyJ,
                                              double sharedShelterWaterKg, FarmBudget.Plan plan) {
        var budget = FarmBudget.evaluate(plan);
        double daysToFirstFullHarvest = 4.0;
        double foodNeed = players * DAILY_ENERGY_TARGET_J * daysToFirstFullHarvest;
        double drinkNeed = players * DAILY_WATER_INTAKE_TARGET_KG * daysToFirstFullHarvest;
        double farmNeed = (budget.foodWaterKgPerDay() + budget.auxWaterKgPerDay()) * daysToFirstFullHarvest;
        return players * perPlayerFoodEnergyJ >= foodNeed
                && players * perPlayerWaterKg >= drinkNeed
                && sharedShelterWaterKg >= farmNeed;
    }
}
