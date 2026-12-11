package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.primitive.HandPumpPhysics;
import io.github.rs0325.ashenfrontier.primitive.HearthHeat;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RotaryMachinePhysicsTest {
    @Test
    void pumpTorqueAndSuctionLimitFollowPhysicalEquations() {
        assertEquals(4.0, RotaryMachinePhysics.pumpRequiredTorqueNm(0.0), 1e-9);
        assertEquals(6.84, RotaryMachinePhysics.pumpRequiredTorqueNm(4.0), 1e-9);
        assertEquals(8.97, RotaryMachinePhysics.pumpRequiredTorqueNm(7.0), 1e-9);

        // 標準大気圧 101325 Pa で実用吸上げ限界 ≈ 7.23 m
        double seaLevelMax = HandPumpPhysics.maxSuctionHeadM(101_325.0);
        assertTrue(seaLevelMax > 7.0 && seaLevelMax < 7.5);
        assertTrue(HandPumpPhysics.canLift(70, 63.0, 101_325.0));
        assertFalse(HandPumpPhysics.canLift(70, 62.0, 101_325.0));

        // 0.25 kg/rev: ω = 2π rad/s で 1 秒あたり 0.25 kg、最低角速度未満は 0
        assertEquals(0.25, RotaryMachinePhysics.pumpVolumeKg(2.0 * Math.PI, 1.0), 1e-9);
        assertEquals(0.0, RotaryMachinePhysics.pumpVolumeKg(0.4, 1.0), 1e-9);
    }

    @Test
    void bellowsAirflowScalesWithOmegaAndClampsAtRatedSpeed() {
        assertEquals(0.0, RotaryMachinePhysics.bellowsAirflowM3PerSec(0.5), 1e-9);
        assertEquals(0.002, RotaryMachinePhysics.bellowsAirflowM3PerSec(0.8), 1e-9);
        assertEquals(0.010, RotaryMachinePhysics.bellowsAirflowM3PerSec(4.0), 1e-9);
        assertEquals(0.020, RotaryMachinePhysics.bellowsAirflowM3PerSec(8.0), 1e-9);
        assertEquals(0.020, RotaryMachinePhysics.bellowsAirflowM3PerSec(16.0), 1e-9);
    }

    @Test
    void hearthForcedDraftIncreasesTemperatureFuelBurnAndExhaustProportionally() {
        assertEquals(120_000.0, HearthHeat.effectivePowerW(0.0), 1e-6);
        assertEquals(240_000.0, HearthHeat.effectivePowerW(0.020), 1e-6);
        assertEquals(1123.0, HearthHeat.effectiveMaximumK(0.0), 1e-6);
        assertEquals(1420.0, HearthHeat.effectiveMaximumK(0.020), 1e-6);

        HearthHeat natural = new HearthHeat();
        natural.addFuel(5.0, 15_000_000.0);
        HearthHeat forced = new HearthHeat();
        forced.addFuel(5.0, 15_000_000.0);

        HearthHeat.Step natStep = natural.advance(10.0, 720.0, 293.15, true, false, 973.0, 0.0);
        HearthHeat.Step frcStep = forced.advance(10.0, 720.0, 293.15, true, false, 973.0, 0.020);

        // 強制送風により燃料消費と化学発熱量（排煙比例量）がちょうど2倍になること
        assertEquals(natStep.burnedKg() * 2.0, frcStep.burnedKg(), 1e-9);
        assertEquals(natStep.chemicalJoules() * 2.0, frcStep.chemicalJoules(), 1e-6);

        // 十分加熱すると自然通風は 1123 K 頭打ち、強制送風は 1420 K へ到達すること
        for (int i = 0; i < 30; i++) {
            natStep = natural.advance(5.0, 360.0, 293.15, true, false, 973.0, 0.0);
            frcStep = forced.advance(5.0, 360.0, 293.15, true, false, 973.0, 0.020);
        }
        assertTrue(natStep.temperatureK() <= 1123.0 + 1e-6);
        assertTrue(frcStep.temperatureK() > 1400.0 && frcStep.temperatureK() <= 1420.0 + 1e-6);
    }
}
