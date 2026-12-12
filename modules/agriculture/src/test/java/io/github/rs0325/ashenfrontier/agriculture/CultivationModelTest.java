package io.github.rs0325.ashenfrontier.agriculture;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CultivationModelTest {
    @Test
    void cropGrowthMatchesSplitIntervalAccumulationAndStopsWhenDryOrCold() {
        double oneDay = CropSpecies.SECONDS_PER_GAME_DAY;
        var single = CultivationModel.advanceCrop(CropSpecies.BARLEY, 0, 1.0, 1.0, oneDay * 4, 293.15);
        assertEquals(CropSpecies.BARLEY.cycleGameSeconds(), single.progressSeconds(), 1e-6);
        assertEquals(1.0 - 0.60, single.waterReserveKg(), 1e-6);
        assertFalse(single.stopped());
        assertEquals(3, CultivationModel.stage(CropSpecies.BARLEY, single.progressSeconds()));

        // 分割積算が単一区間と一致すること
        double progress = 0;
        double water = 1.0;
        for (int i = 0; i < 8; i++) {
            var step = CultivationModel.advanceCrop(CropSpecies.BARLEY, progress, water, 1.0, oneDay * 0.5, 293.15);
            progress = step.progressSeconds();
            water = step.waterReserveKg();
        }
        assertEquals(single.progressSeconds(), progress, 1e-6);
        assertEquals(single.waterReserveKg(), water, 1e-6);

        // 乾燥停止と途中枯渇の部分進行
        var partial = CultivationModel.advanceCrop(CropSpecies.BARLEY, 0, 0.075, 1.0, oneDay, 293.15);
        assertEquals(oneDay * 0.5, partial.progressSeconds(), 1e-6);
        assertEquals(0.0, partial.waterReserveKg(), 1e-9);
        assertEquals("dry", partial.stopReason());

        var dry = CultivationModel.advanceCrop(CropSpecies.BARLEY, partial.progressSeconds(), 0.0, 1.0, oneDay, 293.15);
        assertEquals(partial.progressSeconds(), dry.progressSeconds(), 1e-6);
        assertEquals("dry", dry.stopReason());

        // 低温・高温停止
        var cold = CultivationModel.advanceCrop(CropSpecies.SOYBEAN, 0, 1.0, 1.0, oneDay, 275.15);
        assertEquals(0.0, cold.progressSeconds(), 1e-9);
        assertEquals(1.0, cold.waterReserveKg(), 1e-9);
        assertEquals("cold", cold.stopReason());

        var hot = CultivationModel.advanceCrop(CropSpecies.LEAFY_GREENS, 0, 1.0, 1.0, oneDay, 310.15);
        assertEquals(0.0, hot.progressSeconds(), 1e-9);
        assertEquals("hot", hot.stopReason());
    }

    @Test
    void soilQualityProgressionAndGrowthFactors() {
        var degraded = CultivationModel.SoilQuality.fromBlockPath("degraded_soil");
        assertNotNull(degraded);
        assertEquals("poor_soil", degraded.improvedId);
        var poor = CultivationModel.SoilQuality.fromBlockPath(degraded.improvedId);
        assertEquals("dirt", poor.improvedId);
        var dirt = CultivationModel.SoilQuality.fromBlockPath(poor.improvedId);
        assertEquals("fertile_soil", dirt.improvedId);
        var fertile = CultivationModel.SoilQuality.fromBlockPath(dirt.improvedId);
        assertFalse(fertile.canImprove());

        var slow = CultivationModel.advanceCrop(CropSpecies.FLAX, 0, 1.0, poor.growthFactor, CropSpecies.SECONDS_PER_GAME_DAY, 293.15);
        assertEquals(CropSpecies.SECONDS_PER_GAME_DAY * 0.5, slow.progressSeconds(), 1e-6);
    }

    @Test
    void yieldAndReseedConservationMatchesDesignSpec() {
        assertEquals(0.40, CropSpecies.BARLEY.grossYieldKg(), 1e-9);
        assertTrue(CropSpecies.BARLEY.reseedMassKg() >= 0.025);
        assertEquals(0.25, CropSpecies.SOYBEAN.grossYieldKg(), 1e-9);
        assertEquals(0.1, CropSpecies.SOYBEAN.reseedMassKg() / CropSpecies.SOYBEAN.grossYieldKg(), 1e-9);
        assertEquals(0.25, CropSpecies.LEAFY_GREENS.grossYieldKg(), 1e-9);
        assertEquals(4, CropSpecies.LEAFY_SEED_MODE_YIELD);
        assertEquals(6.0, CropSpecies.COPPICE_WILLOW.cycleGameDays, 1e-9);
        assertEquals(3.0, CropSpecies.OYSTER_MUSHROOM.cycleGameDays, 1e-9);
    }

    @Test
    void compostAndMushroomBedLifecycleRules() {
        double day = CropSpecies.SECONDS_PER_GAME_DAY;
        var compostDry = CultivationModel.advanceCompost(0, 0.2, day, 293.15);
        assertEquals("dry", compostDry.stopReason());
        var compostCold = CultivationModel.advanceCompost(0, 0.5, day, 270.15);
        assertEquals("cold", compostCold.stopReason());
        var compostDone = CultivationModel.advanceCompost(0, 0.5, day * 4, 293.15);
        assertEquals(CultivationModel.COMPOST_CYCLE_GAME_SECONDS, compostDone.progressSeconds(), 1e-6);
        assertFalse(compostDone.stopped());

        assertEquals("unheated", CultivationModel.inoculationBlockReason(false, false, 293.15));
        assertEquals("too_hot", CultivationModel.inoculationBlockReason(true, false, 340.0));
        assertEquals("spent", CultivationModel.inoculationBlockReason(true, true, 293.15));
        assertEquals("", CultivationModel.inoculationBlockReason(true, false, 293.15));

        var mushroomDry = CultivationModel.advanceMushroom(0, day, 293.15, 0.20);
        assertEquals("dry", mushroomDry.stopReason());
        var mushroomDone = CultivationModel.advanceMushroom(0, day * 3, 290.15, 0.65);
        assertEquals(CropSpecies.OYSTER_MUSHROOM.cycleGameSeconds(), mushroomDone.progressSeconds(), 1e-6);
    }

    @Test
    void sixteenAndSixtyFourPlotBudgetsAndResidueExclusivity() {
        var one = FarmBudget.evaluate(FarmBudget.onePersonBaseline());
        assertEquals(16, FarmBudget.onePersonBaseline().totalFoodPlots());
        assertTrue(one.reseedSustainable());
        assertTrue(one.residueBalanced());
        assertTrue(one.netBarleyKgPerDay() >= 0.50);
        assertTrue(one.netSoybeanKgPerDay() >= 0.225 - 1e-9);
        assertTrue(one.netLeafyKgPerDay() >= 0.25);
        assertEquals(2.40, one.foodWaterKgPerDay(), 1e-6);
        assertTrue(one.fiberKgPerDay() > 0);
        assertTrue(one.dryFuelwoodKgPerDay() > 0);

        var four = FarmBudget.evaluate(FarmBudget.fourPersonExpanded());
        assertEquals(64, FarmBudget.fourPersonExpanded().totalFoodPlots());
        assertTrue(four.reseedSustainable());
        assertTrue(four.residueBalanced());
        assertEquals(one.netBarleyKgPerDay() * 4.0, four.netBarleyKgPerDay(), 1e-6);
        assertEquals(one.foodWaterKgPerDay() * 4.0, four.foodWaterKgPerDay(), 1e-6);
        assertEquals(one.totalWaterKgPerDay() * 4.0, four.totalWaterKgPerDay(), 1e-6);

        // 残渣の二重利用（堆肥＋菌床が残渣供給を上回る計画）は収支不成立となる
        var overAllocated = FarmBudget.evaluate(new FarmBudget.Plan(1, 8, 4, 3, 1, 4, 6, 6, 3));
        assertFalse(overAllocated.residueBalanced());
    }

    @Test
    void sanctuaryRegenerationAndWaterNutrientBudgets() {
        var initial = new SanctuaryModel.State(0, 1.0, 2.0);
        assertFalse(initial.ready());
        assertEquals("regenerating", initial.blockReason());

        // 2 GAME日未満では不可
        var oneDay = SanctuaryModel.advance(initial, CropSpecies.SECONDS_PER_GAME_DAY, 293.15, CropSpecies.BARLEY);
        assertFalse(oneDay.ready());

        // 2 GAME日以上で水・栄養予算が足りれば再取得可
        var ready = SanctuaryModel.advance(oneDay, CropSpecies.SECONDS_PER_GAME_DAY, 293.15, CropSpecies.BARLEY);
        assertTrue(ready.ready());
        var after1 = SanctuaryModel.extract(ready);
        assertEquals(0.0, after1.regenSeconds(), 1e-9);
        assertEquals(0.5, after1.waterBudgetKg(), 1e-9);
        assertEquals(1.0, after1.nutrientBudget(), 1e-9);

        // 2回目の再取得で水予算が尽き、3回目は水不足で拒否される
        var ready2 = SanctuaryModel.advance(after1, SanctuaryModel.REGEN_GAME_SECONDS, 293.15, CropSpecies.BARLEY);
        assertTrue(ready2.ready());
        var after2 = SanctuaryModel.extract(ready2);
        var regrown3 = SanctuaryModel.advance(after2, SanctuaryModel.REGEN_GAME_SECONDS, 293.15, CropSpecies.BARLEY);
        assertFalse(regrown3.ready());
        assertEquals("water_budget", regrown3.blockReason());

        // 水だけ補給すると次は栄養不足になる
        var watered = SanctuaryModel.addWater(regrown3, 1.0);
        assertEquals("nutrient_budget", watered.blockReason());
        var refilled = SanctuaryModel.addNutrient(watered, 1.0);
        assertTrue(refilled.ready());
    }
}
