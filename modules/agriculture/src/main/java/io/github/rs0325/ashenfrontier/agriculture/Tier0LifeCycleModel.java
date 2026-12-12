package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;
import io.github.rs0325.ashenfrontier.core.food.IntakeRules;
import io.github.rs0325.ashenfrontier.primitive.BoilingHeat;
import io.github.rs0325.ashenfrontier.primitive.HearthHeat;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 1人/4人の初回収穫後24ゲーム日（6日無雨・2日弱日照込み）の生活循環を
 * 実 HearthHeat / BoilingHeat と同一経過時間で評価する純粋収支モデル。#113・#131で共同利用する。
 */
public final class Tier0LifeCycleModel {
    private Tier0LifeCycleModel() {}

    public static final double DAILY_ENERGY_TARGET_J = 10_000_000.0;
    public static final double DAILY_PROTEIN_TARGET_KG = 0.060;
    public static final double DAILY_FAT_TARGET_KG = 0.040;
    public static final double DAILY_WATER_INTAKE_TARGET_KG = 3.0;
    public static final double COOKED_LIFETIME_S = 20.0 * CropSpecies.SECONDS_PER_GAME_DAY;
    public static final double DRIED_LIFETIME_S = 200.0 * CropSpecies.SECONDS_PER_GAME_DAY;

    // 設計13 確定値（2026-12-12 ユーザー承認）
    public static final double FUELWOOD_HEATING_VALUE_J_KG = 16_000_000.0;
    public static final double BOIL_BATCH_CLEAN_WATER_KG = 3.8;
    public static final double PORRIDGE_BATCH_SECONDS = 120.0;       // 2食/バッチ（弱火16 kW）
    public static final double BOILED_SOY_BATCH_SECONDS = 180.0;     // 2食/バッチ（弱火16 kW）
    public static final double VEGETABLE_SOUP_BATCH_SECONDS = 90.0;  // 1食/バッチ（弱火16 kW）
    public static final double SUBSTRATE_HEAT_BATCH_SECONDS = 60.0;  // 1床/バッチ（弱火16 kW）
    public static final double FOOD_DRYING_GAME_SECONDS = 21_600.0;  // 6 GAME時間（炉温 >= 423.15 K）
    public static final double REAL_TO_GAME_SECONDS = 72.0;          // 参照日長 24,000 tick = 1,200 実秒
    public static final double STANDARD_PRESSURE_PA = 101_325.0;

    // ろ過布1枚(繊維1.0 kg)は10バッチ(濁水40 kg -> 清浄水34.2 kg)で交換、火口は1着火0.1 kg
    public static final double CLEAN_WATER_KG_PER_FILTER_CLOTH = 34.2;
    public static final double FIBER_KG_PER_FILTER_CLOTH = 1.0;
    public static final double DAILY_TINDER_FIBER_KG_PER_PERSON = 0.10;
    // 保全区画維持の上乗せ水予算（1人あたり 0.25 kg/日）
    public static final double SANCTUARY_WATER_KG_PER_PERSON_DAY = 0.25;

    // 標準食（毎日固定: 粥2 + 煮大豆2 + 野菜汁1）の水需要
    public static final double DIET_DRINKING_WATER_KG = 1.20;
    public static final double DIET_COOKING_WATER_KG = 2.20; // 粥1.0 + 浸漬0.2 + 煮大豆0.5 + 野菜汁0.5

    public record DayWeather(double tempK, double rainfallMm, double solarFactor) {}

    public record HearthDayUsage(
            double fuelBurnedKg,
            double totalRunRealSeconds,
            double dryingEligibleGameSeconds,
            double avgRackTempK
    ) {}

    public record StartupFuelBudget(
            int players,
            double firingFuelKg,
            double boilingFuelKg,
            double cookingAndSubstrateFuelKg,
            double totalFuelKg,
            int wildBranchesNeededPerPerson
    ) {}

    private static final class FoodLot {
        double kg;
        double rotSeconds;

        FoodLot(double kg, double rotSeconds) {
            this.kg = kg;
            this.rotSeconds = rotSeconds;
        }
    }

    public record DaySnapshot(
            int day,
            double cleanWaterKg,
            double rawWaterKg,
            double dryFuelwoodKg,
            double barleyGrainKg,
            double soybeanKg,
            double leafyKg,
            double mushroomTotalKg,
            double edibleEnergyJ,
            double fiberKg,
            int barleySeeds,
            int soybeanSeeds,
            int leafySeeds,
            int flaxSeeds,
            int mushroomSpawn,
            int spoiledLots,
            boolean nutritionMet,
            boolean waterPositive
    ) {}

    public record SimulationResult(
            int players,
            double dailyCleanWaterDemandKg,
            double dailyRawWaterDemandKg,
            double sixDayDrySpellWaterBufferKg,
            double minCleanWaterKg,
            double totalFuelBurnedKg,
            double avgDailyFuelPerPersonKg,
            double totalFiberConsumedKg,
            int totalDriedMushroomBatchesCompleted,
            int totalSpoiledLots,
            boolean allDaysNutritionMet,
            boolean allStocksNonNegative,
            boolean secondHalfNonDeclining,
            DaySnapshot day12,
            DaySnapshot day24
    ) {}

    /** 標準24ゲーム日シナリオ（Day 4〜9が無雨6日、Day 6〜7が弱日照2日、Day 10〜12で降雨回復後に後半12日の定常収支を評価）。 */
    public static DayWeather[] standard24DayWeather() {
        var weather = new DayWeather[24];
        for (int d = 0; d < 24; d++) {
            int day = d + 1;
            boolean drySpell = day >= 4 && day <= 9;
            boolean weakSun = day == 6 || day == 7;
            double rainMm = drySpell ? 0.0 : (day % 2 == 0 ? 12.0 : 4.0);
            double solar = weakSun ? 0.35 : 1.0;
            double tempK = weakSun ? 287.15 : 293.15;
            weather[d] = new DayWeather(tempK, rainMm, solar);
        }
        return weather;
    }

    /**
     * 実 HearthHeat / BoilingHeat で1日分の水煮沸・標準食調理・菌床基質加熱を評価し、
     * 実消費薪量・実稼働秒・炉脇乾燥棚の有効乾燥GAME秒を返す。
     */
    public static HearthDayUsage simulateHearthOperations(
            double ambientK, double pressurePa,
            double boilCleanWaterKg,
            int porridgeBatches, int soyBatches, int soupBatches,
            double substrateBatches) {
        var hearth = new HearthHeat();
        hearth.addFuel(200.0, FUELWOOD_HEATING_VALUE_J_KG);
        double burnedKg = 0.0;
        double runRealSeconds = 0.0;
        double dryingGameSec = 0.0;
        double rackTempWeighted = 0.0;

        // 1. 水煮沸（72 kW・鍋伝熱25%＝18 kW、373.15 K開始、実BoilingHeatで予熱＋60 s連続保持）
        double boilBatches = boilCleanWaterKg / BOIL_BATCH_CLEAN_WATER_KG;
        if (boilBatches > 1e-9) {
            // 炉体初回予熱（373.15 K到達まで）
            while (Double.isNaN(hearth.temperatureK()) || hearth.temperatureK() < 373.15) {
                var pre = hearth.advance(1.0, REAL_TO_GAME_SECONDS, ambientK, true, false, 373.15, 0.0, HearthHeat.BurnMode.BOILING);
                burnedKg += pre.burnedKg();
                runRealSeconds += 1.0;
                double rackT = HearthHeat.hearthSideRackTempK(ambientK, pre.temperatureK());
                if (rackT >= 323.15 && rackT <= 333.15) {
                    dryingGameSec += REAL_TO_GAME_SECONDS;
                    rackTempWeighted += rackT * REAL_TO_GAME_SECONDS;
                }
            }
            // 1バッチ分の実煮沸時間・燃料を BoilingHeat で実測
            var batchRef = measureOneBoilBatch(hearth, ambientK, pressurePa);
            burnedKg += batchRef.fuelBurnedKg() * boilBatches;
            runRealSeconds += batchRef.totalRunRealSeconds() * boilBatches;
            dryingGameSec += batchRef.dryingEligibleGameSeconds() * boilBatches;
            rackTempWeighted += batchRef.avgRackTempK() * batchRef.dryingEligibleGameSeconds() * boilBatches;
        }

        // 2. 調理（弱火 16 kW、開始炉温 373.15 K）と菌床基質加熱（弱火 16 kW、開始炉温 343.15 K）
        double cookingSeconds = porridgeBatches * PORRIDGE_BATCH_SECONDS
                + soyBatches * BOILED_SOY_BATCH_SECONDS
                + soupBatches * VEGETABLE_SOUP_BATCH_SECONDS;
        double substrateSeconds = substrateBatches * SUBSTRATE_HEAT_BATCH_SECONDS;

        if (cookingSeconds + substrateSeconds > 1e-9) {
            // 煮沸を行わなかった無雨日は調理開始前に 373.15 K まで予熱する
            double startTargetK = cookingSeconds > 0 ? 373.15 : 343.15;
            while (Double.isNaN(hearth.temperatureK()) || hearth.temperatureK() < startTargetK) {
                var pre = hearth.advance(1.0, REAL_TO_GAME_SECONDS, ambientK, true, false, startTargetK, 0.0, HearthHeat.BurnMode.SIMMER);
                burnedKg += pre.burnedKg();
                runRealSeconds += 1.0;
                double rackT = HearthHeat.hearthSideRackTempK(ambientK, pre.temperatureK());
                if (rackT >= 323.15 && rackT <= 333.15) {
                    dryingGameSec += REAL_TO_GAME_SECONDS;
                    rackTempWeighted += rackT * REAL_TO_GAME_SECONDS;
                }
            }
            double remaining = cookingSeconds + substrateSeconds;
            while (remaining > 1e-9) {
                double dt = Math.min(1.0, remaining);
                double gdt = dt * REAL_TO_GAME_SECONDS;
                var step = hearth.advance(dt, gdt, ambientK, true, true, 343.15, 0.0, HearthHeat.BurnMode.SIMMER);
                burnedKg += step.burnedKg();
                runRealSeconds += dt;
                double rackT = HearthHeat.hearthSideRackTempK(ambientK, step.temperatureK());
                if (rackT >= 323.15 && rackT <= 333.15) {
                    dryingGameSec += gdt;
                    rackTempWeighted += rackT * gdt;
                }
                remaining -= dt;
            }
        }

        // 3. 消火後の余熱冷却（炉温 >= 423.15 K の間は炉脇乾燥棚が有効）
        if (Double.isFinite(hearth.temperatureK()) && hearth.temperatureK() >= HearthHeat.RACK_MIN_HEARTH_K) {
            for (int s = 0; s < 300; s++) {
                var cool = hearth.advance(0.0, REAL_TO_GAME_SECONDS, ambientK, false, false, 343.15, 0.0, HearthHeat.BurnMode.SIMMER);
                double rackT = HearthHeat.hearthSideRackTempK(ambientK, cool.temperatureK());
                if (rackT >= 323.15 && rackT <= 333.15) {
                    dryingGameSec += REAL_TO_GAME_SECONDS;
                    rackTempWeighted += rackT * REAL_TO_GAME_SECONDS;
                } else {
                    break;
                }
            }
        }

        double avgRackT = dryingGameSec > 0 ? rackTempWeighted / dryingGameSec : ambientK;
        return new HearthDayUsage(burnedKg, runRealSeconds, dryingGameSec, avgRackT);
    }

    private static HearthDayUsage measureOneBoilBatch(HearthHeat sourceHearth, double ambientK, double pressurePa) {
        var hearth = new HearthHeat();
        hearth.addFuel(50.0, FUELWOOD_HEATING_VALUE_J_KG);
        // 呼び出し元の炉温（373.15 K 以上）を引き継ぐため、1回昇温して整合させる
        while (Double.isNaN(hearth.temperatureK()) || hearth.temperatureK() < Math.max(373.15, sourceHearth.temperatureK())) {
            hearth.advance(1.0, REAL_TO_GAME_SECONDS, ambientK, true, false, 373.15, 0.0, HearthHeat.BurnMode.BOILING);
        }
        var boiler = new BoilingHeat();
        double holdNeeded = BoilingHeat.holdSeconds(0.0);
        double heldSeconds = 0.0;
        double vaporJ = 0.0;
        double burnedKg = 0.0;
        double elapsedReal = 0.0;
        double dryingGameSec = 0.0;
        double rackTempWeighted = 0.0;
        for (int s = 0; s < 600 && (heldSeconds < holdNeeded || vaporJ < BoilingHeat.EVAPORATION_J - 1e-6); s++) {
            var hStep = hearth.advance(1.0, REAL_TO_GAME_SECONDS, ambientK, true, true, 373.15, 0.0, HearthHeat.BurnMode.BOILING);
            var bStep = boiler.advance(hStep.processSeconds(), REAL_TO_GAME_SECONDS, ambientK, pressurePa, hStep.processJoules());
            if (bStep.interrupted()) {
                heldSeconds = 0.0;
                vaporJ = 0.0;
            }
            heldSeconds += bStep.hotSeconds();
            vaporJ += bStep.vaporJoules();
            burnedKg += hStep.burnedKg();
            elapsedReal += 1.0;
            double rackT = HearthHeat.hearthSideRackTempK(ambientK, hStep.temperatureK());
            if (rackT >= 323.15 && rackT <= 333.15) {
                dryingGameSec += REAL_TO_GAME_SECONDS;
                rackTempWeighted += rackT * REAL_TO_GAME_SECONDS;
            }
        }
        // 煮沸後の炉温（高温）を sourceHearth へ反映
        while (sourceHearth.temperatureK() < hearth.temperatureK() - 1.0) {
            sourceHearth.advance(1.0, REAL_TO_GAME_SECONDS, ambientK, true, false, 373.15, 0.0, HearthHeat.BurnMode.BOILING);
        }
        double avgRackT = dryingGameSec > 0 ? rackTempWeighted / dryingGameSec : ambientK;
        return new HearthDayUsage(burnedKg, elapsedReal, dryingGameSec, avgRackT);
    }

    /**
     * 初回収穫後の24ゲーム日シミュレーションを実行する（非食用区画は標準運用の生水灌水）。
     */
    public static SimulationResult simulate24Days(FarmBudget.Plan plan, DayWeather[] weather) {
        return simulate24Days(plan, weather, true);
    }

    /**
     * 初回収穫後の24ゲーム日シミュレーションを実行する。
     * 実 HearthHeat / BoilingHeat による燃料消費・作物成長（実水残量結合）・腐敗・炉脇乾燥棚・繊維消費・
     * 毎日の標準食（粥2・煮大豆2・野菜汁1）を同一経過時間で評価する。
     *
     * @param rawWaterForNonFoodPlots true のとき非食用区画（亜麻・ヤナギ）へ未煮沸の生水を灌水する（標準運用）
     */
    public static SimulationResult simulate24Days(FarmBudget.Plan plan, DayWeather[] weather, boolean rawWaterForNonFoodPlots) {
        if (weather.length != 24) throw new IllegalArgumentException("24日分の気象配列が必要です");
        int p = plan.players();
        var budget = FarmBudget.evaluate(plan);

        // 非食用区画（亜麻・ヤナギ）の灌水需要
        double nonFoodCropWaterPerDay = plan.flaxPlots() * CropSpecies.FLAX.waterKgPerGameDay
                + plan.willowPlots() * CropSpecies.COPPICE_WILLOW.waterKgPerGameDay;
        double rawWaterDemand = rawWaterForNonFoodPlots ? nonFoodCropWaterPerDay : 0.0;
        double cleanWaterDemand = p * (DIET_DRINKING_WATER_KG + DIET_COOKING_WATER_KG + SANCTUARY_WATER_KG_PER_PERSON_DAY)
                + budget.foodWaterKgPerDay() + budget.auxWaterKgPerDay() - rawWaterDemand;

        // 6日無雨備蓄（生活基礎36 kg/人以上に灌水・補助・保全区を上乗せ）
        double sixDayCleanBuffer = Math.max(36.0 * p, cleanWaterDemand * 6.0) + 12.0 * p;
        double sixDayRawBuffer = rawWaterDemand > 0 ? rawWaterDemand * 6.0 + 4.0 * p : 0.0;
        double cleanWater = sixDayCleanBuffer;
        double rawWater = sixDayRawBuffer;

        // 乾燥薪（ヤナギ1周期6日分）・繊維・種・菌種の初回収穫直後の運転在庫
        double dryFuelwood = 12.0 * p;
        double wetFuelwoodQueue = 0.0;
        double fiber = 2.0 * p;
        double totalFiberConsumed = 0.0;
        double totalFuelBurned = 0.0;

        // 収穫物・乾燥棚・乾燥品・調理済み食品のFIFOロットキュー（腐敗進行を全品目で評価）
        Deque<FoodLot> barleyLots = new ArrayDeque<>();
        Deque<FoodLot> soybeanLots = new ArrayDeque<>();
        Deque<FoodLot> leafyLots = new ArrayDeque<>();
        Deque<FoodLot> freshMushroomLots = new ArrayDeque<>();
        Deque<FoodLot> dryingRackMushrooms = new ArrayDeque<>();
        Deque<FoodLot> driedMushroomLots = new ArrayDeque<>();
        Deque<FoodLot> cookedMealLots = new ArrayDeque<>();

        barleyLots.addLast(new FoodLot(1.5 * p, 0.0));
        soybeanLots.addLast(new FoodLot(0.8 * p, 0.0));
        leafyLots.addLast(new FoodLot(1.0 * p, 0.0));
        freshMushroomLots.addLast(new FoodLot(0.5 * p, 0.0));
        driedMushroomLots.addLast(new FoodLot(0.08 * p, 0.0));
        for (int i = 0; i < p * 2; i++) cookedMealLots.addLast(new FoodLot(1.0, 0.0));

        int barleySeeds = plan.barleyPlots();
        int soybeanSeeds = plan.soybeanPlots();
        int leafySeeds = plan.leafyFoodPlots() + plan.leafySeedPlots();
        int flaxSeeds = plan.flaxPlots();
        int mushroomSpawn = plan.mushroomBeds() * 2;

        double barleyProg = 0, soyProg = 0, leafyProg = 0, flaxProg = 0, willowProg = 0, mushProg = 0;
        double barleyWater = 0.3, soyWater = 0.3, leafyWater = 0.3, flaxWater = 0.2, willowWater = 0.2;
        double minCleanWater = cleanWater;
        int totalSpoiled = 0;
        int totalDriedCompleted = 0;
        boolean allNutritionMet = true;
        boolean allNonNegative = true;
        DaySnapshot day12 = null;
        DaySnapshot day24 = null;

        for (int idx = 0; idx < 24; idx++) {
            int day = idx + 1;
            DayWeather w = weather[idx];
            double daySec = CropSpecies.SECONDS_PER_GAME_DAY;

            // 1. 全食品ロット（生鮮収穫物・調理済み・乾燥品）の腐敗を同一経過時間で更新
            int daySpoiled = 0;
            daySpoiled += ageLots(barleyLots, daySec, w.tempK(), COOKED_LIFETIME_S);
            daySpoiled += ageLots(soybeanLots, daySec, w.tempK(), COOKED_LIFETIME_S);
            daySpoiled += ageLots(leafyLots, daySec, w.tempK(), COOKED_LIFETIME_S);
            daySpoiled += ageLots(freshMushroomLots, daySec, w.tempK(), COOKED_LIFETIME_S);
            daySpoiled += ageLots(driedMushroomLots, daySec, w.tempK(), DRIED_LIFETIME_S);
            daySpoiled += ageLots(cookedMealLots, daySec, w.tempK(), COOKED_LIFETIME_S);

            // 2. 乾燥棚の生薪（前日収穫分）を1ゲーム日自然乾燥させて乾燥薪へ移す（燃料0 kg）
            dryFuelwood += wetFuelwoodQueue;
            wetFuelwoodQueue = 0.0;

            // 3. 水供給（無雨日は雨水・煮沸とも0で備蓄のみ消費。標準運用では太陽熱蒸留に依存せず全量を煮沸で賄う）
            double maxCleanStorage = sixDayCleanBuffer;
            double maxRawStorage = sixDayRawBuffer;
            double boiledCleanWaterToday = 0.0;
            double filteredCleanWaterToday = 0.0;
            if (w.rainfallMm() > 0) {
                double rainRawTotal = p * 2.0 * w.rainfallMm() * 0.7;
                double rawAdded = Math.min(Math.max(0.0, maxRawStorage - rawWater), rainRawTotal);
                rawWater += rawAdded;
                double rainCleanAvailable = Math.max(0.0, rainRawTotal - rawAdded) * 0.95;
                double pumpedAndBoiled = p * 20.0 * 0.855;
                double cleanNeedCap = Math.max(0.0, maxCleanStorage - cleanWater);
                double addedFromBoil = Math.min(cleanNeedCap, rainCleanAvailable + pumpedAndBoiled);
                cleanWater += addedFromBoil;
                boiledCleanWaterToday = Math.max(0.0, addedFromBoil);
                filteredCleanWaterToday = Math.min(pumpedAndBoiled, boiledCleanWaterToday);
            }

            // 繊維消費: ろ過布交換(10バッチ=34.2 kg清浄水ごとに1.0 kg) + 毎日の着火用火口(0.10 kg/人日)
            double clothFiberUsed = (filteredCleanWaterToday / CLEAN_WATER_KG_PER_FILTER_CLOTH) * FIBER_KG_PER_FILTER_CLOTH;
            double tinderFiberUsed = p * DAILY_TINDER_FIBER_KG_PER_PERSON;
            double fiberUsedToday = clothFiberUsed + tinderFiberUsed;
            fiber -= fiberUsedToday;
            totalFiberConsumed += fiberUsedToday;

            // 4. 実炉（HearthHeat + BoilingHeat）で当日の水煮沸・標準食調理・菌床基質加熱の燃料を実計算
            // 1人あたり毎日: 粥2食(1バッチ120s) + 煮大豆2食(1バッチ180s) + 野菜汁1食(1バッチ90s) + 基質加熱(2/3バッチ40s)
            double substrateBatchesPerPerson = (plan.mushroomBeds() / (double) p) / CropSpecies.OYSTER_MUSHROOM.cycleGameDays;
            HearthDayUsage perPersonHearth = simulateHearthOperations(
                    w.tempK(), STANDARD_PRESSURE_PA,
                    boiledCleanWaterToday / p,
                    1, 1, 1,
                    substrateBatchesPerPerson);
            double fuelUsedToday = perPersonHearth.fuelBurnedKg() * p;
            dryFuelwood -= fuelUsedToday;
            totalFuelBurned += fuelUsedToday;

            // 5. 炉脇乾燥棚のヒラタケ乾燥完了（実炉稼働＋余熱で 21,600 GAME秒＝6時間以上確保できた日に完了）
            if (perPersonHearth.dryingEligibleGameSeconds() >= FOOD_DRYING_GAME_SECONDS
                    && dryFuelwood >= -1e-6 && !dryingRackMushrooms.isEmpty()) {
                double dryTempK = perPersonHearth.avgRackTempK();
                while (!dryingRackMushrooms.isEmpty()) {
                    FoodLot rackLot = dryingRackMushrooms.removeFirst();
                    double agedFreshRot = ItemPropertyMath.rotProgress(
                            rackLot.rotSeconds, FOOD_DRYING_GAME_SECONDS, dryTempK, 293.15, 2.0);
                    if (agedFreshRot >= COOKED_LIFETIME_S) {
                        daySpoiled++;
                    } else {
                        double inheritedDriedRot = IntakeRules.inheritedRot(
                                agedFreshRot, "oyster_mushroom", "dried_mushrooms");
                        double driedKg = (rackLot.kg / 0.25) * 0.04;
                        driedMushroomLots.addLast(new FoodLot(driedKg, inheritedDriedRot));
                        totalDriedCompleted += (int) Math.round(rackLot.kg / 0.25);
                    }
                }
            }
            totalSpoiled += daySpoiled;

            // 6. 実水残量から作物・菌床・堆肥・保全区へ実際に灌水し、CultivationModelで成長評価
            double solarGrowthFactor = 0.75 + 0.25 * Math.clamp(w.solarFactor(), 0.0, 1.0);
            double cleanIrrNeed = budget.foodWaterKgPerDay()
                    + (budget.auxWaterKgPerDay() - rawWaterDemand)
                    + p * SANCTUARY_WATER_KG_PER_PERSON_DAY;
            double cleanIrrRatio = cleanIrrNeed <= 0 ? 1.0 : Math.clamp(cleanWater / cleanIrrNeed, 0.0, 1.0);
            cleanWater -= cleanIrrNeed * cleanIrrRatio;

            double rawIrrRatio = rawWaterDemand <= 0 ? cleanIrrRatio : Math.clamp(rawWater / rawWaterDemand, 0.0, 1.0);
            rawWater -= rawWaterDemand * rawIrrRatio;

            barleyWater = Math.min(CultivationModel.MAX_PLOT_WATER_KG, barleyWater + CropSpecies.BARLEY.waterKgPerGameDay * cleanIrrRatio);
            soyWater = Math.min(CultivationModel.MAX_PLOT_WATER_KG, soyWater + CropSpecies.SOYBEAN.waterKgPerGameDay * cleanIrrRatio);
            leafyWater = Math.min(CultivationModel.MAX_PLOT_WATER_KG, leafyWater + CropSpecies.LEAFY_GREENS.waterKgPerGameDay * cleanIrrRatio);
            flaxWater = Math.min(CultivationModel.MAX_PLOT_WATER_KG, flaxWater + CropSpecies.FLAX.waterKgPerGameDay * rawIrrRatio);
            willowWater = Math.min(CultivationModel.MAX_PLOT_WATER_KG, willowWater + CropSpecies.COPPICE_WILLOW.waterKgPerGameDay * rawIrrRatio);

            var barleyStep = CultivationModel.advanceCrop(CropSpecies.BARLEY, barleyProg, barleyWater, solarGrowthFactor, daySec, w.tempK());
            barleyProg = barleyStep.progressSeconds();
            barleyWater = barleyStep.waterReserveKg();

            var soyStep = CultivationModel.advanceCrop(CropSpecies.SOYBEAN, soyProg, soyWater, solarGrowthFactor, daySec, w.tempK());
            soyProg = soyStep.progressSeconds();
            soyWater = soyStep.waterReserveKg();

            var leafyStep = CultivationModel.advanceCrop(CropSpecies.LEAFY_GREENS, leafyProg, leafyWater, solarGrowthFactor, daySec, w.tempK());
            leafyProg = leafyStep.progressSeconds();
            leafyWater = leafyStep.waterReserveKg();

            var flaxStep = CultivationModel.advanceCrop(CropSpecies.FLAX, flaxProg, flaxWater, solarGrowthFactor, daySec, w.tempK());
            flaxProg = flaxStep.progressSeconds();
            flaxWater = flaxStep.waterReserveKg();

            var willowStep = CultivationModel.advanceCrop(CropSpecies.COPPICE_WILLOW, willowProg, willowWater, solarGrowthFactor, daySec, w.tempK());
            willowProg = willowStep.progressSeconds();
            willowWater = willowStep.waterReserveKg();

            mushProg = CultivationModel.advanceMushroom(mushProg, daySec, w.tempK(), 0.65).progressSeconds();

            if (barleyProg >= CropSpecies.BARLEY.cycleGameSeconds() - 1e-6) {
                barleyProg -= CropSpecies.BARLEY.cycleGameSeconds();
                barleyLots.addLast(new FoodLot(plan.barleyPlots() * CropSpecies.BARLEY.netEdibleYieldKg(), 0.0));
            }
            if (soyProg >= CropSpecies.SOYBEAN.cycleGameSeconds() - 1e-6) {
                soyProg -= CropSpecies.SOYBEAN.cycleGameSeconds();
                soybeanLots.addLast(new FoodLot(plan.soybeanPlots() * CropSpecies.SOYBEAN.netEdibleYieldKg(), 0.0));
            }
            if (leafyProg >= CropSpecies.LEAFY_GREENS.cycleGameSeconds() - 1e-6) {
                leafyProg -= CropSpecies.LEAFY_GREENS.cycleGameSeconds();
                leafyLots.addLast(new FoodLot(plan.leafyFoodPlots() * CropSpecies.LEAFY_GREENS.netEdibleYieldKg(), 0.0));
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
                freshMushroomLots.addLast(new FoodLot(plan.mushroomBeds() * CropSpecies.OYSTER_MUSHROOM.grossYieldKg(), 0.0));
                mushroomSpawn += plan.mushroomBeds() * (CropSpecies.MUSHROOM_SPAWN_YIELD - 1);
            }

            // 生ヒラタケの余剰分（0.50 kg/人まで）を炉脇乾燥棚へ仕込む
            double toDryKg = Math.min(0.50 * p, sumLots(freshMushroomLots));
            if (toDryKg >= 0.25 * p) {
                double batchKg = Math.floor(toDryKg / 0.25) * 0.25;
                double takenRot = consumeLotsMaxRot(freshMushroomLots, batchKg);
                if (takenRot >= 0) {
                    dryingRackMushrooms.addLast(new FoodLot(batchKg, takenRot));
                }
            }

            // 7. 毎日の確定標準食（粥2 + 煮大豆2 + 野菜汁1 + 飲水1.2 kg）を調理・摂取
            double dayFoodEnergy = 2 * 3_500_000.0 + 2 * 1_750_000.0 + 300_000.0;
            double dayFoodProtein = 2 * 0.025 + 2 * 0.035 + 0.005;
            double dayFoodFat = 2 * 0.005 + 2 * 0.019 + 0.002;
            double dayFoodWater = 2 * 0.400 + 2 * 0.200 + 0.600;
            double dayDrinkWater = Math.max(0.0, DAILY_WATER_INTAKE_TARGET_KG - dayFoodWater);

            cleanWater -= p * (DIET_COOKING_WATER_KG + dayDrinkWater);

            double barleyRot = consumeLotsMaxRot(barleyLots, 0.50 * p);
            double soyRot = consumeLotsMaxRot(soybeanLots, 0.20 * p);
            double leafyRot = consumeLotsMaxRot(leafyLots, 0.25 * p);

            boolean ingredientsOk = barleyRot >= 0 && soyRot >= 0 && leafyRot >= 0;
            double cookedRot = Math.max(barleyRot, Math.max(soyRot, leafyRot));
            if (ingredientsOk) {
                for (int i = 0; i < p; i++) cookedMealLots.addLast(new FoodLot(1.0, cookedRot));
            }

            boolean dayNutrition = ingredientsOk;
            for (int i = 0; i < p; i++) {
                if (cookedMealLots.isEmpty()) {
                    dayNutrition = false;
                } else {
                    cookedMealLots.removeFirst();
                }
            }
            if (dayFoodEnergy < DAILY_ENERGY_TARGET_J
                    || dayFoodProtein < DAILY_PROTEIN_TARGET_KG
                    || dayFoodFat < DAILY_FAT_TARGET_KG
                    || dayFoodWater + dayDrinkWater < DAILY_WATER_INTAKE_TARGET_KG) {
                dayNutrition = false;
            }
            allNutritionMet &= dayNutrition;

            double barleyKgNow = sumLots(barleyLots);
            double soybeanKgNow = sumLots(soybeanLots);
            double leafyKgNow = sumLots(leafyLots);
            double freshMushKgNow = sumLots(freshMushroomLots);
            double dryingMushKgNow = sumLots(dryingRackMushrooms);
            double driedMushKgNow = sumLots(driedMushroomLots);
            double mushroomTotalFreshEq = freshMushKgNow + dryingMushKgNow + (driedMushKgNow / 0.04) * 0.25;

            minCleanWater = Math.min(minCleanWater, cleanWater);
            boolean nonNeg = cleanWater >= -1e-6 && rawWater >= -1e-6 && dryFuelwood >= -1e-6
                    && ingredientsOk && fiber >= -1e-6
                    && barleySeeds >= 0 && soybeanSeeds >= 0
                    && leafySeeds >= 0 && flaxSeeds >= 0 && mushroomSpawn >= 0;
            allNonNegative &= nonNeg;

            double edibleEnergy = (barleyKgNow / 0.25) * 3_500_000.0
                    + (soybeanKgNow / 0.10) * 1_750_000.0
                    + (leafyKgNow / 0.25) * 300_000.0
                    + (mushroomTotalFreshEq / 0.25) * 350_000.0
                    + cookedMealLots.size() * DAILY_ENERGY_TARGET_J;

            var snap = new DaySnapshot(day, cleanWater, rawWater, dryFuelwood,
                    barleyKgNow, soybeanKgNow, leafyKgNow, mushroomTotalFreshEq,
                    edibleEnergy, fiber, barleySeeds, soybeanSeeds, leafySeeds, flaxSeeds, mushroomSpawn,
                    daySpoiled, dayNutrition, cleanWater >= -1e-6);
            if (day == 12) day12 = snap;
            if (day == 24) day24 = snap;
        }

        // 後半12日（Day 12 -> Day 24）の在庫が品目別に継続減少していないこと
        boolean secondHalfOk = day12 != null && day24 != null
                && day24.cleanWaterKg() >= day12.cleanWaterKg() - 1e-6
                && day24.rawWaterKg() >= day12.rawWaterKg() - 1e-6
                && day24.dryFuelwoodKg() >= day12.dryFuelwoodKg() - 1e-6
                && day24.barleyGrainKg() >= day12.barleyGrainKg() - 1e-6
                && day24.soybeanKg() >= day12.soybeanKg() - 1e-6
                && day24.leafyKg() >= day12.leafyKg() - 1e-6
                && day24.mushroomTotalKg() >= day12.mushroomTotalKg() - 1e-6
                && day24.fiberKg() >= day12.fiberKg() - 1e-6
                && day24.barleySeeds() >= day12.barleySeeds()
                && day24.soybeanSeeds() >= day12.soybeanSeeds()
                && day24.leafySeeds() >= day12.leafySeeds()
                && day24.flaxSeeds() >= day12.flaxSeeds()
                && day24.mushroomSpawn() >= day12.mushroomSpawn();

        return new SimulationResult(
                p, cleanWaterDemand, rawWaterDemand, sixDayCleanBuffer, minCleanWater,
                totalFuelBurned, totalFuelBurned / (24.0 * p),
                totalFiberConsumed, totalDriedCompleted, totalSpoiled,
                allNutritionMet, allNonNegative, secondHalfOk, day12, day24
        );
    }

    /**
     * Day 1〜7（初回萌芽ヤナギの乾燥完了Day 7まで）の立ち上げ燃料（野生枯れ枝）を実HearthHeat/BoilingHeatで評価する。
     * Day 1〜4は初期配布食料・水で繋ぎ、土器焼成2バッチ/人＋Day 5〜6の調理・煮沸・初回菌床基質加熱を対象とする。
     */
    public static StartupFuelBudget evaluateStartupFuelBudget(int players, double ambientK) {
        // 1. 土器焼成（基本土鍋＋ろ過槽用土鍋の2バッチ/人、120 kW・973 K昇温＋120 s焼成）
        var firingHearth = new HearthHeat();
        firingHearth.addFuel(50.0, FUELWOOD_HEATING_VALUE_J_KG);
        double firingKgPerPerson = 0.0;
        while (Double.isNaN(firingHearth.temperatureK()) || firingHearth.temperatureK() < 973.0) {
            firingKgPerPerson += firingHearth.advance(1.0, REAL_TO_GAME_SECONDS, ambientK, true, false, 973.0, 0.0, HearthHeat.BurnMode.FIRING).burnedKg();
        }
        // 2バッチ連続焼成（各120 s）
        for (int s = 0; s < 240; s++) {
            firingKgPerPerson += firingHearth.advance(1.0, REAL_TO_GAME_SECONDS, ambientK, true, true, 973.0, 0.0, HearthHeat.BurnMode.FIRING).burnedKg();
        }

        // 2. Day 5〜6（2日分）の調理・菌床基質加熱・飲用/調理用の清浄水煮沸（2日×3.4 kg = 6.8 kg/人）
        double day56CookKg = 0.0;
        double day56BoilKg = 0.0;
        for (int d = 0; d < 2; d++) {
            var cookOnly = simulateHearthOperations(ambientK, STANDARD_PRESSURE_PA, 0.0, 1, 1, 1, 1.0);
            var withBoil = simulateHearthOperations(ambientK, STANDARD_PRESSURE_PA, 3.4, 1, 1, 1, 1.0);
            day56CookKg += cookOnly.fuelBurnedKg();
            day56BoilKg += Math.max(0.0, withBoil.fuelBurnedKg() - cookOnly.fuelBurnedKg());
        }

        double totalPerPerson = firingKgPerPerson + day56BoilKg + day56CookKg;
        int wildBranchesPerPerson = (int) Math.ceil(totalPerPerson); // 野生枯れ枝 1本 = 1.0 kg 乾薪相当
        return new StartupFuelBudget(
                players,
                firingKgPerPerson * players,
                day56BoilKg * players,
                day56CookKg * players,
                totalPerPerson * players,
                wildBranchesPerPerson
        );
    }

    private static int ageLots(Deque<FoodLot> lots, double daySec, double tempK, double lifetimeS) {
        int spoiled = 0;
        int n = lots.size();
        for (int i = 0; i < n; i++) {
            FoodLot lot = lots.removeFirst();
            lot.rotSeconds = ItemPropertyMath.rotProgress(lot.rotSeconds, daySec, tempK, 293.15, 2.0);
            if (lot.rotSeconds >= lifetimeS) {
                spoiled++;
            } else {
                lots.addLast(lot);
            }
        }
        return spoiled;
    }

    private static double sumLots(Deque<FoodLot> lots) {
        double sum = 0.0;
        for (FoodLot lot : lots) sum += lot.kg;
        return sum;
    }

    /** FIFOで指定kgを消費し、消費ロット中の最大腐敗秒を返す。在庫不足時は -1.0。 */
    private static double consumeLotsMaxRot(Deque<FoodLot> lots, double needKg) {
        if (needKg <= 1e-9) return 0.0;
        if (sumLots(lots) < needKg - 1e-9) return -1.0;
        double remaining = needKg;
        double maxRot = 0.0;
        while (remaining > 1e-9 && !lots.isEmpty()) {
            FoodLot head = lots.peekFirst();
            maxRot = Math.max(maxRot, head.rotSeconds);
            if (head.kg <= remaining + 1e-9) {
                remaining -= head.kg;
                lots.removeFirst();
            } else {
                head.kg -= remaining;
                remaining = 0.0;
            }
        }
        return maxRot;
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
