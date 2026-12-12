package io.github.rs0325.ashenfrontier.climate;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SeasonalSnowModelTest {
    @Test
    void snowfallRetainsByQualityWithoutMeltingAtOrBelowFreezing() {
        var r1 = SeasonalSnowModel.step(0.0, 0.0, 1.0e-3, false, 273.15, 2000.0);
        assertEquals(2.0, r1.rawSweKgM2(), 1e-12);
        assertEquals(0.0, r1.contaminatedSweKgM2(), 1e-12);
        assertEquals(0.0, r1.rawMeltKgM2(), 1e-12);
        assertEquals(0.0, r1.contaminatedMeltKgM2(), 1e-12);

        var r2 = SeasonalSnowModel.step(r1.rawSweKgM2(), r1.contaminatedSweKgM2(), 5.0e-4, true, 268.15, 2000.0);
        assertEquals(2.0, r2.rawSweKgM2(), 1e-12);
        assertEquals(1.0, r2.contaminatedSweKgM2(), 1e-12);
        assertEquals(0.0, r2.totalMeltKgM2(), 1e-12);
    }

    @Test
    void degreeDayMeltFollowsFormulaAndPreservesQualityRatio() {
        // k_m = 4.0 kg/(m²·K·GAME日), ΔT = 2.0 K, Δt = 0.5 GAME日 -> potential melt = 4.0 kg/m²
        double halfDay = 43_200.0;
        var res = SeasonalSnowModel.step(6.0, 2.0, 0.0, false, 275.15, halfDay);
        assertEquals(4.0, res.totalMeltKgM2(), 1e-12);
        assertEquals(3.0, res.rawMeltKgM2(), 1e-12);
        assertEquals(1.0, res.contaminatedMeltKgM2(), 1e-12);
        assertEquals(3.0, res.rawSweKgM2(), 1e-12);
        assertEquals(1.0, res.contaminatedSweKgM2(), 1e-12);

        // 残量を超える融雪ポテンシャルは残量ちょうどで打ち切り、負量にならない
        var full = SeasonalSnowModel.step(3.0, 1.0, 0.0, false, 283.15, 86_400.0);
        assertEquals(0.0, full.rawSweKgM2(), 1e-12);
        assertEquals(0.0, full.contaminatedSweKgM2(), 1e-12);
        assertEquals(3.0, full.rawMeltKgM2(), 1e-12);
        assertEquals(1.0, full.contaminatedMeltKgM2(), 1e-12);
    }

    @Test
    void intervalSplittingMatchesSingleInterval() {
        double totalDt = 21_600.0; // 0.25 GAME日
        // 1) 純降雪の分割一致
        var wholeSnow = SeasonalSnowModel.step(1.5, 0.5, 2.5e-4, true, 270.15, totalDt);
        double raw = 1.5, cont = 0.5;
        for (int i = 0; i < 10; i++) {
            var part = SeasonalSnowModel.step(raw, cont, 2.5e-4, true, 270.15, totalDt / 10.0);
            raw = part.rawSweKgM2();
            cont = part.contaminatedSweKgM2();
            assertEquals(0.0, part.totalMeltKgM2(), 1e-12);
        }
        assertEquals(wholeSnow.rawSweKgM2(), raw, 1e-12);
        assertEquals(wholeSnow.contaminatedSweKgM2(), cont, 1e-12);

        // 2) 品質混在SWEの純融雪の分割一致
        var wholeMelt = SeasonalSnowModel.step(6.0, 2.0, 0.0, false, 276.15, totalDt);
        raw = 6.0;
        cont = 2.0;
        double sumRawMelt = 0.0, sumContMelt = 0.0;
        for (int splits : new int[]{2, 3, 5, 12}) {
            raw = 6.0;
            cont = 2.0;
            sumRawMelt = 0.0;
            sumContMelt = 0.0;
            for (int i = 0; i < splits; i++) {
                var part = SeasonalSnowModel.step(raw, cont, 0.0, false, 276.15, totalDt / splits);
                raw = part.rawSweKgM2();
                cont = part.contaminatedSweKgM2();
                sumRawMelt += part.rawMeltKgM2();
                sumContMelt += part.contaminatedMeltKgM2();
            }
            assertEquals(wholeMelt.rawSweKgM2(), raw, 1e-11, "splits=" + splits);
            assertEquals(wholeMelt.contaminatedSweKgM2(), cont, 1e-11, "splits=" + splits);
            assertEquals(wholeMelt.rawMeltKgM2(), sumRawMelt, 1e-11, "splits=" + splits);
            assertEquals(wholeMelt.contaminatedMeltKgM2(), sumContMelt, 1e-11, "splits=" + splits);
        }

        // 3) みぞれ帯(273.65 K)で既存通常雪＋汚染降雪＋融雪が同時発生する区間の分割一致
        var wholeSleet = SeasonalSnowModel.step(5.0, 0.0, 1.5e-4, true, 273.65, totalDt);
        for (int splits : new int[]{2, 3, 5, 10}) {
            raw = 5.0;
            cont = 0.0;
            sumRawMelt = 0.0;
            sumContMelt = 0.0;
            for (int i = 0; i < splits; i++) {
                var part = SeasonalSnowModel.step(raw, cont, 1.5e-4, true, 273.65, totalDt / splits);
                raw = part.rawSweKgM2();
                cont = part.contaminatedSweKgM2();
                sumRawMelt += part.rawMeltKgM2();
                sumContMelt += part.contaminatedMeltKgM2();
            }
            assertEquals(wholeSleet.rawSweKgM2(), raw, 1e-10, "sleet splits=" + splits);
            assertEquals(wholeSleet.contaminatedSweKgM2(), cont, 1e-10, "sleet splits=" + splits);
            assertEquals(wholeSleet.rawMeltKgM2(), sumRawMelt, 1e-10, "sleet splits=" + splits);
            assertEquals(wholeSleet.contaminatedMeltKgM2(), sumContMelt, 1e-10, "sleet splits=" + splits);
        }
    }

    @Test
    void layersMappingFollowsTwoKgM2StepsUpToFourLayers() {
        assertEquals(0, SeasonalSnowModel.layersForSwe(0.0));
        assertEquals(0, SeasonalSnowModel.layersForSwe(1.999));
        assertEquals(1, SeasonalSnowModel.layersForSwe(2.0));
        assertEquals(1, SeasonalSnowModel.layersForSwe(3.999));
        assertEquals(2, SeasonalSnowModel.layersForSwe(4.0));
        assertEquals(3, SeasonalSnowModel.layersForSwe(6.0));
        assertEquals(4, SeasonalSnowModel.layersForSwe(8.0));
        assertEquals(4, SeasonalSnowModel.layersForSwe(50.0));
        assertEquals(0, SeasonalSnowModel.layersForSwe(Double.NaN));
        assertEquals(0, SeasonalSnowModel.layersForSwe(-5.0));
    }

    @Test
    void breakDeductionNeverProducesNegativeSwe() {
        assertEquals(2.0, SeasonalSnowModel.breakDeductionKgM2(1), 1e-12);
        assertEquals(4.0, SeasonalSnowModel.breakDeductionKgM2(2), 1e-12);
        assertEquals(8.0, SeasonalSnowModel.breakDeductionKgM2(4), 1e-12);
        assertEquals(8.0, SeasonalSnowModel.breakDeductionKgM2(8), 1e-12);
        assertEquals(0.0, SeasonalSnowModel.breakDeductionKgM2(0), 1e-12);

        var partial = SeasonalSnowModel.deduct(3.0, 1.0, 2.0);
        assertEquals(1.5, partial.rawSweKgM2(), 1e-12);
        assertEquals(0.5, partial.contaminatedSweKgM2(), 1e-12);
        assertEquals(2.0, partial.totalDeductedKgM2(), 1e-12);

        var over = SeasonalSnowModel.deduct(0.5, 0.5, 2.0);
        assertEquals(0.0, over.rawSweKgM2(), 1e-12);
        assertEquals(0.0, over.contaminatedSweKgM2(), 1e-12);
        assertEquals(1.0, over.totalDeductedKgM2(), 1e-12);

        var empty = SeasonalSnowModel.deduct(0.0, 0.0, 2.0);
        assertEquals(0.0, empty.totalSweKgM2(), 1e-12);
        assertEquals(0.0, empty.totalDeductedKgM2(), 1e-12);
    }

    @Test
    void invalidInputsThrow() {
        assertThrows(IllegalArgumentException.class, () -> SeasonalSnowModel.step(-1, 0, 0, false, 270, 10));
        assertThrows(IllegalArgumentException.class, () -> SeasonalSnowModel.step(0, 0, -1, false, 270, 10));
        assertThrows(IllegalArgumentException.class, () -> SeasonalSnowModel.step(0, 0, 0, false, Double.NaN, 10));
        assertThrows(IllegalArgumentException.class, () -> SeasonalSnowModel.step(0, 0, 0, false, 270, -1));
        assertThrows(IllegalArgumentException.class, () -> SeasonalSnowModel.deduct(-0.1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> SeasonalSnowModel.deduct(1, 0, -0.1));
    }
}
