package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection.Piece;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection.Slot;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentWear;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EquipmentProtectionTest {
    private static Piece paddedHood(double k) {
        return new Piece(Slot.HEAD, 0.02325, 0.40, 0.15, 1.0, 0.15, 0.04, 0.0, 0.0, 0.0, 0.0, 0.0, k);
    }
    private static Piece paddedWorkCoat(double k) {
        return new Piece(Slot.CHEST, 0.10075, 0.38, 0.25, 1.0, 0.0, 0.14, 0.0, 0.0, 0.20, 0.15, 0.0, k);
    }
    private static Piece paddedTrousers(double k) {
        return new Piece(Slot.LEGS, 0.06975, 0.38, 0.20, 1.0, 0.0, 0.11, 0.0, 0.0, 0.20, 0.12, 0.0, k);
    }
    private static Piece workBoots(double k) {
        return new Piece(Slot.FEET, 0.01550, 0.35, 0.15, 1.0, 0.0, 0.08, 0.20, 2.0, 0.10, 0.10, 0.0, k);
    }
    private static Piece fiberBoots(double k) {
        return new Piece(Slot.FEET, 0.00930, 0.45, 0.05, 1.0, 0.0, 0.04, 0.10, 1.0, 0.05, 0.05, 0.0, k);
    }
    private static Piece protectiveGloves(double k) {
        return new Piece(Slot.HANDS, 0.00775, 0.35, 0.0, 1.0, 0.0, 0.06, 0.0, 0.0, 0.0, 0.10, 0.90, k);
    }
    private static Piece fiberGloves(double k) {
        return new Piece(Slot.HANDS, 0.00465, 0.45, 0.0, 1.0, 0.0, 0.03, 0.0, 0.0, 0.0, 0.05, 0.60, k);
    }
    private static Piece fiberRainCape(double k) {
        return new Piece(Slot.CHEST, 0.02325, 0.25, 0.65, 1.0, 0.0, 0.05, 0.0, 0.0, 0.0, 0.0, 0.0, k);
    }
    private static Piece fiberHat(double k) {
        return new Piece(Slot.HEAD, 0.00775, 0.45, 0.15, 0.70, 0.0, 0.02, 0.0, 0.0, 0.0, 0.0, 0.0, k);
    }
    private static Piece clothDustMask(double k) {
        return new Piece(Slot.HEAD, 0.00310, 0.45, 0.0, 1.0, 0.40, 0.01, 0.0, 0.0, 0.0, 0.0, 0.0, k);
    }
    private static Piece cartridgeRespirator(double k) {
        return new Piece(Slot.HEAD, 0.00465, 0.40, 0.05, 1.0, 0.90, 0.03, 0.0, 0.0, 0.0, 0.0, 0.0, k);
    }
    private static Piece workJacket(double k) {
        return new Piece(Slot.CHEST, 0.06200, 0.40, 0.45, 1.0, 0.0, 0.18, 0.0, 0.0, 0.25, 0.20, 0.0, k);
    }

    private static EquipmentProtection fullColdGear(double k) {
        return EquipmentProtection.fromPieces(List.of(
                paddedHood(k), paddedWorkCoat(k), paddedTrousers(k), workBoots(k), protectiveGloves(k)
        ));
    }

    @Test
    void coldWeatherFullGearMaintainsCoreAtMinus10CWind5Mps() {
        var coldWind = new Physiology.Air(263.15, 0.5, 5.0, 0.0, 101325.0, 21200.0, 0.0, false, false);
        var full = fullColdGear(1.0);
        assertEquals(0.372, full.dryThermalResistance(false), 1e-6, "防寒フル装備は 2.40 clo = 0.372 m^2*K/W");
        assertEquals(0.527, full.dryThermalResistance(true), 1e-6, "睡眠寝具込みは 3.40 clo = 0.527 m^2*K/W");

        var bareBody = new Body();
        var cladBody = new Body();
        Physiology.evaluate(bareBody, coldWind, Activity.WALK, 3600, 0, Physiology.Modifier.NONE, EquipmentProtection.NONE);
        Physiology.evaluate(cladBody, coldWind, Activity.WALK, 3600, 0, Physiology.Modifier.NONE, full);

        assertTrue(cladBody.core >= 309.5, "防寒フル装備で-10℃風速5m/s歩行時の深部体温を維持できる: " + cladBody.core);
        assertEquals(0.0, cladBody.damage, "防寒フル装備で寒冷損傷なし");
        assertTrue(cladBody.level(0) <= 1, "防寒フル装備で中・重度寒冷に入らない level=" + cladBody.level(0));
        assertTrue(bareBody.core < cladBody.core, "未装備は防寒装備より深部体温が低下する bare=" + bareBody.core + " clad=" + cladBody.core);
        assertTrue(bareBody.skin < cladBody.skin - 5.0, "未装備は皮膚温が大きく低下する bare=" + bareBody.skin + " clad=" + cladBody.skin);
        assertTrue(bareBody.level(0) > cladBody.level(0) && bareBody.level(0) >= 2,
                "未装備では防寒装備より寒冷段階が進行する bare=" + bareBody.level(0) + " clad=" + cladBody.level(0));
    }

    @Test
    void lowPermeabilityRainCapeAndHeavyGearIncreaseHeatStrainInHotWork() {
        var hotHumid = new Physiology.Air(308.15, 0.70, 0.2, 0.0, 101325.0, 21200.0, 0.0, true, false);
        var rainCape = EquipmentProtection.fromPieces(List.of(fiberRainCape(1.0)));
        var heavyCold = fullColdGear(1.0);

        assertTrue(rainCape.effectiveVaporPermeability(false) < 0.45, "低透湿雨蓑は合成透湿指数を下げる");

        var bare = new Body();
        var cape = new Body();
        var heavy = new Body();
        Physiology.evaluate(bare, hotHumid, Activity.HEAVY, 1800, 0, Physiology.Modifier.NONE, EquipmentProtection.NONE);
        Physiology.evaluate(cape, hotHumid, Activity.HEAVY, 1800, 0, Physiology.Modifier.NONE, rainCape);
        Physiology.evaluate(heavy, hotHumid, Activity.HEAVY, 1800, 0, Physiology.Modifier.NONE, heavyCold);

        assertTrue(cape.core > bare.core, "雨蓑着用は蒸発制限により暑熱負荷が上昇する");
        assertTrue(heavy.core > bare.core, "重防寒着の高温重作業は暑熱負荷が上昇する");
        assertTrue(cape.water < bare.water || cape.core > bare.core, "発汗・蓄熱の物理トレードオフが働く");
    }

    @Test
    void totalThermalResistanceClampedAt350Clo() {
        var extreme = new Piece(Slot.CHEST, 0.40, 0.40, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0);
        var protection = EquipmentProtection.fromPieces(List.of(extreme));
        assertEquals(EquipmentProtection.MAX_TOTAL_THERMAL_RESISTANCE, protection.dryThermalResistance(true), 1e-12);
    }

    @Test
    void fiberHatReducesDirectSolarAbsorptionAndDegradesWithWear() {
        var sunny = new Physiology.Air(303.15, 0.4, 0.5, 900.0, 101325.0, 21200.0, 0.0, false, false);
        var intactHat = EquipmentProtection.fromPieces(List.of(fiberHat(1.0)));
        var wornHat = EquipmentProtection.fromPieces(List.of(fiberHat(0.5)));
        var brokenHat = EquipmentProtection.fromPieces(List.of(fiberHat(0.0)));

        assertEquals(0.70, intactHat.solarTransmittance(), 1e-12);
        assertEquals(0.85, wornHat.solarTransmittance(), 1e-12);
        assertEquals(1.00, brokenHat.solarTransmittance(), 1e-12);

        var bare = new Body();
        var hatted = new Body();
        var worn = new Body();
        Physiology.evaluate(bare, sunny, Activity.REST, 600, 0, Physiology.Modifier.NONE, EquipmentProtection.NONE);
        Physiology.evaluate(hatted, sunny, Activity.REST, 600, 0, Physiology.Modifier.NONE, intactHat);
        Physiology.evaluate(worn, sunny, Activity.REST, 600, 0, Physiology.Modifier.NONE, wornHat);

        assertTrue(hatted.skin < worn.skin && worn.skin < bare.skin, "編み笠は直達日射を30%遮蔽し損耗で15%になる");
    }

    @Test
    void rainReductionAppliesToRainOnlyAndNeverSubmerged() {
        var rainy = new Physiology.Air(290.15, 0.9, 1.0, 0.0, 101325.0, 21200.0, 0.5, false, false);
        var submerged = new Physiology.Air(290.15, 0.9, 1.0, 0.0, 101325.0, 21200.0, 0.0, false, true);
        var rainGear = EquipmentProtection.fromPieces(List.of(
                fiberHat(1.0),       // 0.15
                fiberRainCape(1.0),  // 0.65
                paddedTrousers(1.0), // 0.20 -> sum 1.00, clamped 0.85
                workBoots(1.0)       // 0.15
        ));
        assertEquals(0.85, rainGear.rainReduction(), 1e-12, "雨濡れ軽減上限は 0.85");

        var bare = new Body();
        var clad = new Body();
        Physiology.evaluate(bare, rainy, Activity.REST, 10, 0, Physiology.Modifier.NONE, EquipmentProtection.NONE);
        Physiology.evaluate(clad, rainy, Activity.REST, 10, 0, Physiology.Modifier.NONE, rainGear);
        assertEquals(0.5, bare.wet, 1e-9);
        assertEquals(0.5 * 0.15, clad.wet, 1e-9, "降雨濡れは (1 - η_rain) 倍に減衰");

        var drowned = new Body();
        Physiology.evaluate(drowned, submerged, Activity.REST, 1, 0, Physiology.Modifier.NONE, rainGear);
        assertEquals(1.0, drowned.wet, 1e-12, "水中没水は軽減せず即 w = 1.0");
    }

    @Test
    void dustMasksReduceDustAndParticleInhalationButNotGasHypoxiaOrExternalGamma() {
        var cloth = EquipmentProtection.fromPieces(List.of(clothDustMask(1.0)));
        var respirator = EquipmentProtection.fromPieces(List.of(cartridgeRespirator(1.0)));
        assertEquals(0.60, cloth.dustTransmittance(), 1e-12);
        assertEquals(0.10, respirator.dustTransmittance(), 1e-12);

        // CO, CO2, low O2, high dust
        var toxicAir = new Exposure.Air(250e-6, 0.04, 12000.0, 1.0e-6, false);
        var bare = new Exposure.State();
        var clothState = new Exposure.State();
        var respState = new Exposure.State();
        Exposure.mining(bare, 1e-3, 1e-4, 1000.0, true);
        Exposure.mining(clothState, 1e-3, 1e-4, 1000.0, true);
        Exposure.mining(respState, 1e-3, 1e-4, 1000.0, true);

        for (int i = 0; i < 30; i++) {
            Exposure.advance(bare, toxicAir, Activity.HEAVY, 1.0, 72.0, 0.0, 1.0);
            Exposure.advance(clothState, toxicAir, Activity.HEAVY, 1.0, 72.0, 0.0, cloth.dustTransmittance());
            Exposure.advance(respState, toxicAir, Activity.HEAVY, 1.0, 72.0, 0.0, respirator.dustTransmittance());
        }

        // Dust integral and inhaled lead/PCB/Bq scale strictly by P_dust
        assertEquals(bare.integral[3] * 0.60, clothState.integral[3], 1e-12);
        assertEquals(bare.integral[3] * 0.10, respState.integral[3], 1e-12);
        assertEquals(bare.inhaledLead * 0.60, clothState.inhaledLead, 1e-12);
        assertEquals(bare.inhaledLead * 0.10, respState.inhaledLead, 1e-12);
        assertEquals(bare.inhaledPcb * 0.10, respState.inhaledPcb, 1e-12);
        assertEquals(bare.inhaledBq * 0.60, clothState.inhaledBq, 1e-12);
        assertEquals(bare.inhaledBq * 0.10, respState.inhaledBq, 1e-12);
        assertTrue(respState.load[3] < clothState.load[3] && clothState.load[3] < bare.load[3]);

        // CO / CO2 / O2 hypoxia are strictly 0% reduced
        for (int i = 0; i < 3; i++) {
            assertEquals(bare.load[i], clothState.load[i], 1e-12, "ガス・酸欠負荷は非軽減 idx=" + i);
            assertEquals(bare.load[i], respState.load[i], 1e-12, "ガス・酸欠負荷は非軽減 idx=" + i);
            assertEquals(bare.integral[i], respState.integral[i], 1e-12);
        }

        // External gamma radiation is strictly 0% reduced
        var gamma = List.of(new Exposure.Source(1e-5, 1e-5, 0.0));
        Exposure.radiation(bare, gamma, 10.0, 720.0, true);
        Exposure.radiation(respState, gamma, 10.0, 720.0, true);
        assertEquals(bare.externalLower, respState.externalLower, 1e-15);
        assertEquals(bare.externalUpper, respState.externalUpper, 1e-15);
    }

    @Test
    void cutFallAndInfectionBarriersRespectCapsAndWearStages() {
        var maxSet = EquipmentProtection.fromPieces(List.of(
                paddedHood(1.0),       // cut 0.04
                workJacket(1.0),       // cut 0.18, wound 0.25, bite 0.20
                paddedTrousers(1.0),   // cut 0.11, wound 0.20, bite 0.12
                workBoots(1.0),        // cut 0.08, fall 0.20/2.0, wound 0.10, bite 0.10
                protectiveGloves(1.0)  // cut 0.06, bite 0.10, hand 0.90
        ));
        // cut: 0.04+0.18+0.11+0.08+0.06 = 0.47 -> capped 0.45
        assertEquals(0.45, maxSet.cutReduction(), 1e-12);
        assertEquals(5.5, maxSet.applyCutReduction(10.0), 1e-12);
        // wound: 0.25+0.20+0.10 = 0.55 -> capped 0.50
        assertEquals(0.50, maxSet.woundBarrier(), 1e-12);
        // bite: 0.20+0.12+0.10+0.10 = 0.52 -> capped 0.45
        assertEquals(0.45, maxSet.biteReduction(), 1e-12);
        // hand: 0.90
        assertEquals(0.90, maxSet.handContactReduction(), 1e-12);
        // fall: 20% capped at 2.0 HP
        assertEquals(4.0, maxSet.applyFallReduction(5.0), 1e-12);
        assertEquals(18.0, maxSet.applyFallReduction(20.0), 1e-12);

        // Fiber boots (10% cap 1.0 HP) & fiber gloves (hand 0.60)
        var fiberSet = EquipmentProtection.fromPieces(List.of(fiberBoots(1.0), fiberGloves(1.0)));
        assertEquals(4.5, fiberSet.applyFallReduction(5.0), 1e-12);
        assertEquals(14.0, fiberSet.applyFallReduction(15.0), 1e-12);
        assertEquals(0.60, fiberSet.handContactReduction(), 1e-12);

        // Wear stages: <75% => 1.0, 75..100% => 0.5, >=100% => 0.0
        assertEquals(1.0, EquipmentWear.factor(74.0, 100.0));
        assertEquals(0.5, EquipmentWear.factor(75.0, 100.0));
        assertEquals(0.0, EquipmentWear.factor(100.0, 100.0));

        var wornBoots = EquipmentProtection.fromPieces(List.of(workBoots(0.5)));
        assertEquals(0.10, wornBoots.fallReduction(), 1e-12);
        assertEquals(1.0, wornBoots.fallMaxReductionHp(), 1e-12);
        assertEquals(9.0, wornBoots.applyFallReduction(10.0), 1e-12);

        var brokenSet = fullColdGear(0.0);
        assertEquals(EquipmentProtection.NONE, brokenSet, "破断(k_wear=0)は追加性能0%");
    }
}
