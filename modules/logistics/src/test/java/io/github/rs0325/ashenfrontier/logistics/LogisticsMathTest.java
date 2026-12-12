package io.github.rs0325.ashenfrontier.logistics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogisticsMathTest {
    @Test
    void crateMassLimitAllowsExactFitAndRejectsExcess() {
        // 32.0 kg 上限: 1.0 kg のアイテムは 32 個まで
        assertEquals(32, LogisticsMath.maxFitByMass(0.0, 32.0, 1.0, 64));
        assertEquals(2, LogisticsMath.maxFitByMass(30.0, 32.0, 1.0, 10));
        assertEquals(0, LogisticsMath.maxFitByMass(32.0, 32.0, 0.1, 10));
        // 64.0 kg 上限: 0.4 kg の整材板は 160 個まで
        assertEquals(160, LogisticsMath.maxFitByMass(0.0, 64.0, 0.4, 200));
        // 0.25 kg のアイテムは 32.0 kg で 128 個
        assertEquals(128, LogisticsMath.maxFitByMass(0.0, 32.0, 0.25, 200));
    }

    @Test
    void beltTorqueAndSpeedAndSpanSplittingFollowDesignFormula() {
        // τ_req = 1.5 + 0.4 L + 2.0 ΔY (ΔY >= 0)
        assertEquals(1.9, LogisticsMath.beltRequiredTorqueNm(1, 0), 1e-9);
        assertEquals(7.9, LogisticsMath.beltRequiredTorqueNm(16, 0), 1e-9);
        assertEquals(11.1, LogisticsMath.beltRequiredTorqueNm(4, 4), 1e-9);
        assertEquals(39.9, LogisticsMath.beltRequiredTorqueNm(16, 16), 1e-9);
        // 下り傾斜（ΔY < 0）は 0 へクランプ
        assertEquals(3.1, LogisticsMath.beltRequiredTorqueNm(4, -4), 1e-9);

        // v = 0.125 |ω|
        assertEquals(0.0625, LogisticsMath.beltSpeedMps(0.5), 1e-9);
        assertEquals(1.5, LogisticsMath.beltSpeedMps(-12.0), 1e-9);

        // 最大16 B分割
        assertEquals(List.of(16), LogisticsMath.splitSpanSizes(16));
        assertEquals(List.of(16, 4), LogisticsMath.splitSpanSizes(20));
        assertEquals(List.of(16, 16, 1), LogisticsMath.splitSpanSizes(33));
    }

    @Test
    void chuteTransferCapsBy8ItemsOr4Kg() {
        // 0.1 kg -> 4.0/0.1 = 40 -> 上限8個
        assertEquals(8, LogisticsMath.chuteMaxTransferCount(0.1));
        // 0.4 kg -> 4.0/0.4 = 10 -> 上限8個
        assertEquals(8, LogisticsMath.chuteMaxTransferCount(0.4));
        // 1.0 kg -> 4.0/1.0 = 4個
        assertEquals(4, LogisticsMath.chuteMaxTransferCount(1.0));
        // 3.5 kg -> 1個
        assertEquals(1, LogisticsMath.chuteMaxTransferCount(3.5));
        // 8.3 kg (単体4 kg超でも詰まらせないため1個)
        assertEquals(1, LogisticsMath.chuteMaxTransferCount(8.3));
    }

    @Test
    void sorterConditionsMatchSampleMassThresholdAndDryness() {
        assertTrue(LogisticsMath.matchesSorter(SorterMode.SAMPLE, true, 1.0, 0.5));
        assertFalse(LogisticsMath.matchesSorter(SorterMode.SAMPLE, false, 0.1, 0.0));

        assertTrue(LogisticsMath.matchesSorter(SorterMode.LIGHT_MASS, false, 0.24, 0.0));
        assertFalse(LogisticsMath.matchesSorter(SorterMode.LIGHT_MASS, false, 0.25, 0.0));

        assertFalse(LogisticsMath.matchesSorter(SorterMode.HEAVY_MASS, false, 0.24, 0.0));
        assertTrue(LogisticsMath.matchesSorter(SorterMode.HEAVY_MASS, false, 0.25, 0.0));
        assertTrue(LogisticsMath.matchesSorter(SorterMode.HEAVY_MASS, false, 1.0, 0.0));

        assertTrue(LogisticsMath.matchesSorter(SorterMode.DRY_ONLY, false, 1.0, 0.0));
        assertFalse(LogisticsMath.matchesSorter(SorterMode.DRY_ONLY, false, 1.0, 0.01));
    }
}
