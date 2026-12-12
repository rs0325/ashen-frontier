package io.github.rs0325.ashenfrontier.primitive;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HearthHeatTest {
    @Test
    void fuelEnergyAndMassReachExactZeroAndNeverProduceFreeHeat() {
        var heat = new HearthHeat();
        heat.addFuel(1, 16_000_000);
        var step = heat.advance(200, (200) * 72, 293.15, true, true);
        assertEquals(16_000_000, step.chemicalJoules());
        assertEquals(1, step.burnedKg());
        assertEquals(0, heat.fuelJoules());
        assertEquals(0, heat.remainingKg());
        assertTrue(step.storedJoules() + step.processJoules() <= step.chemicalJoules());
        var cooling = heat.advance(30, (30) * 72, 293.15, true, true);
        assertEquals(0, cooling.chemicalJoules());
        assertEquals(0, cooling.processJoules());
        assertTrue(cooling.storedJoules() < 0);
    }

    @Test
    void intervalPartitionAndStoredFuelPreserveTheSamePhysicalState() {
        var whole = new HearthHeat();
        var split = new HearthHeat();
        whole.addFuel(2, 16_000_000);
        split.addFuel(2, 16_000_000);
        var all = whole.advance(400, (400) * 72, 293.15, true, false);
        double burned = 0;
        double retained = 0;
        for (int i = 0; i < 400; i++) {
            var part = split.advance(1, (1) * 72, 293.15, true, false);
            burned += part.burnedKg();
            retained += part.storedJoules();
        }
        assertEquals(all.burnedKg(), burned, 1e-10);
        assertEquals(all.storedJoules(), retained, 1e-7);
        assertEquals(whole.temperatureK(), split.temperatureK(), 1e-8);
        assertEquals(0, split.fuelJoules());
        var restored = new HearthHeat();
        restored.restore(whole.fuelJoules(), whole.heatingValueJKg(), whole.temperatureK());
        assertEquals(whole.advance(10, (10) * 72, 280, false, false), restored.advance(10, (10) * 72, 280, false, false));
    }

    @Test
    void passiveCoolingUsesGameSecondsWithoutBurningOrProcessing() {
        var heat = new HearthHeat();
        heat.restore(16000000, 16000000, 1000);
        var cooled = heat.advance(0, 7200, 293.15, false, false);
        double expected = 293.15 + (1000 - 293.15) * Math.exp(-1);
        assertEquals(expected, heat.temperatureK(), 1e-10);
        assertEquals(16000000, heat.fuelJoules());
        assertEquals(0, cooled.chemicalJoules());
        assertEquals(0, cooled.processSeconds());
        assertEquals(500 * (expected - 1000), cooled.storedJoules(), 1e-7);
        assertEquals(0, heat.advance(0, 0, 293.15, false, false).storedJoules());
    }

    @Test
    void invalidPhysicalInputsAreRejected() {
        var heat = new HearthHeat();
        assertThrows(IllegalArgumentException.class, () -> heat.addFuel(0, 16_000_000));
        assertThrows(IllegalArgumentException.class, () -> heat.addFuel(1, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> heat.advance(-1, (-1) * 72, 293, true, false));
        assertThrows(IllegalArgumentException.class, () -> heat.advance(1, (1) * 72, 0, true, false));
        assertThrows(IllegalArgumentException.class, () -> heat.advance(1, -1, 293, true, false));
        assertThrows(IllegalArgumentException.class, () -> heat.restore(-1, 16_000_000, 293));
    }

    @Test
    void fuelExhaustionChecksProcessHeatBeforeTheUnpoweredCoolingTail() {
        var whole = new HearthHeat();
        whole.restore(30_000, 16_000_000, 973.1);
        var one = whole.advance(1, 72, 293.15, true, true);
        var split = new HearthHeat();
        split.restore(30_000, 16_000_000, 973.1);
        var powered = split.advance(0.25, 18, 293.15, true, true);
        var cooling = split.advance(0.75, 54, 293.15, true, true);
        assertEquals(4500, one.processJoules(), 1e-9);
        assertEquals(powered.processJoules() + cooling.processJoules(), one.processJoules(), 1e-9);
        assertEquals(split.temperatureK(), whole.temperatureK(), 1e-9);
    }

    @Test
    void burnModesSeparateFiringBoilingAndSimmerWhilePreservingForcedDraftAndPartitionEquivalence() {
        assertEquals(120_000.0, HearthHeat.effectivePowerW(HearthHeat.BurnMode.FIRING, 0.0), 1e-6);
        assertEquals(240_000.0, HearthHeat.effectivePowerW(HearthHeat.BurnMode.FIRING, HearthHeat.MAX_FORCED_DRAFT_M3_S), 1e-6);
        assertEquals(240_000.0, HearthHeat.effectivePowerW(HearthHeat.BurnMode.SIMMER, HearthHeat.MAX_FORCED_DRAFT_M3_S), 1e-6);
        assertEquals(72_000.0, HearthHeat.effectivePowerW(HearthHeat.BurnMode.BOILING, 0.0), 1e-6);
        assertEquals(16_000.0, HearthHeat.effectivePowerW(HearthHeat.BurnMode.SIMMER, 0.0), 1e-6);

        // 煮沸モード(72 kW * 25% = 18 kW)は鍋供給18 kWを維持しつつ燃料消費を60%に抑える
        var boil = new HearthHeat();
        boil.restore(16_000_000, 16_000_000, 500.0);
        var boilStep = boil.advance(10, 720, 293.15, true, true, 373.15, 0.0, HearthHeat.BurnMode.BOILING);
        assertEquals(720_000.0, boilStep.chemicalJoules(), 1e-6);
        assertEquals(180_000.0, boilStep.processJoules(), 1e-6);
        assertEquals(0.045, boilStep.burnedKg(), 1e-9);

        // 弱火モード(16 kW * 15%)は343.15 K / 373.15 Kで進行し、区間分割と同値
        var whole = new HearthHeat();
        var split = new HearthHeat();
        whole.restore(16_000_000, 16_000_000, 400.0);
        split.restore(16_000_000, 16_000_000, 400.0);
        var wStep = whole.advance(120, 120 * 72, 293.15, true, true, 373.15, 0.0, HearthHeat.BurnMode.SIMMER);
        double splitBurned = 0;
        double splitProcessJ = 0;
        for (int i = 0; i < 120; i++) {
            var pStep = split.advance(1, 72, 293.15, true, true, 373.15, 0.0, HearthHeat.BurnMode.SIMMER);
            splitBurned += pStep.burnedKg();
            splitProcessJ += pStep.processJoules();
        }
        assertEquals(0.120, wStep.burnedKg(), 1e-9);
        assertEquals(wStep.burnedKg(), splitBurned, 1e-9);
        assertEquals(wStep.processJoules(), splitProcessJ, 1e-6);
        assertEquals(whole.temperatureK(), split.temperatureK(), 1e-8);

        // 炉脇乾燥棚の有効炉温境界(423.15 K)
        assertTrue(HearthHeat.hearthSideRackTempK(293.15, 423.15) >= 323.15);
        assertTrue(HearthHeat.hearthSideRackTempK(293.15, 420.0) < 323.15);
    }
}
