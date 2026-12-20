package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NaturalPrimeMoverModelTest {
    private static final double STD_PRESSURE_PA = 101_325.0;
    private static final double STD_TEMP_K = 288.15; // ρ ≈ 1.225 kg/m³

    @Test
    void windmillBetzFormulaAndRatedClampMatchSpec() {
        double rho = NaturalPrimeMoverModel.airDensityKgM3(STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(1.225, rho, 1e-3, "標準大気密度 ≈ 1.225 kg/m³");

        // v_eff = 4.0 m/s -> 約154 W, ω_max = 4.0 rad/s
        var v4 = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                0.0, -4.0, 0, -1, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(KineticStatus.RUNNING, v4.status());
        assertEquals(4.0, v4.effectiveWindMps(), 1e-9);
        assertEquals(4.0, v4.source().maxOmegaRadS(), 1e-9);
        assertEquals(154.0, v4.powerMaxW(), 1.0, "4 m/sでおよそ154 W");

        // v_eff = 6.0 m/s -> 約519 W, ω_max = 6.0 rad/s
        var v6 = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                6.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(KineticStatus.RUNNING, v6.status());
        assertEquals(6.0, v6.source().maxOmegaRadS(), 1e-9);
        assertEquals(519.5, v6.powerMaxW(), 1.0, "6 m/sでおよそ519 W");

        // v_eff = 10.0 m/s -> 定格上限クランプ P_max = 1,200 W, ω_max = 10.0, τ_stall = 480 N·m
        var v10 = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                0.0, 10.0, 0, 1, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(KineticStatus.RUNNING, v10.status());
        assertEquals(10.0, v10.source().maxOmegaRadS(), 1e-9);
        assertEquals(480.0, v10.source().stallTorqueNm(), 1e-9);
        assertEquals(1200.0, v10.powerMaxW(), 1e-6);

        // v_eff = 13.0 m/s でも定格上限を超えない
        var v13 = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                13.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(1200.0, v13.powerMaxW(), 1e-6);
        assertEquals(10.0, v13.source().maxOmegaRadS(), 1e-9);
        assertEquals(480.0, v13.source().stallTorqueNm(), 1e-9);
    }

    @Test
    void windmillAirDensityWindDotProductAndCutIn() {
        // 低気圧・高温では出力低下、高気圧・低温では出力増加
        var lowDensity = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                5.0, 0.0, 1, 0, 85_000.0, 310.0);
        var highDensity = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                5.0, 0.0, 1, 0, 103_000.0, 260.0);
        assertTrue(highDensity.powerMaxW() > lowDensity.powerMaxW(), "空気密度に比例して出力が変化");

        // 直交風は v_eff = 0 で停止
        var crossWind = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                0.0, 8.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(KineticStatus.IDLE, crossWind.status());
        assertFalse(crossWind.source().isActive());

        // 逆向き風は同じ出力で符号反転
        var forward = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                5.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        var reverse = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                -5.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(-forward.source().preferredSign(), reverse.source().preferredSign());
        assertEquals(forward.powerMaxW(), reverse.powerMaxW(), 1e-9);

        // カットイン 2.0 m/s 未満は停止、2.0 m/s で稼働
        var belowCutIn = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                1.99, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(KineticStatus.IDLE, belowCutIn.status());
        var atCutIn = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, false,
                2.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(KineticStatus.RUNNING, atCutIn.status());
    }

    @Test
    void windmillStormProtectionAndSailWear() {
        // 暴風 > 14 m/s で spring 自動フェザリング保護時は出力0・摩耗ゼロ
        var feathered = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, true, false,
                16.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertTrue(feathered.stormActive());
        assertTrue(feathered.autoFeathered());
        assertFalse(feathered.source().isActive());
        var noWear = NaturalPrimeMoverModel.advanceStormWear(0.0, 0.0, 300.0, false);
        assertEquals(0.0, noWear.sailWear(), 1e-9);
        assertFalse(noWear.sailDamaged());

        // 手動ブレーキ時も出力0
        var braked = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, true, false, false,
                16.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertTrue(braked.brakedActive());
        assertFalse(braked.source().isActive());

        // 無保護暴風運転は60実秒ごとに +0.25、240実秒で上限到達・停止
        var step1 = NaturalPrimeMoverModel.advanceStormWear(0.0, 0.0, 60.0, true);
        assertEquals(0.25, step1.sailWear(), 1e-9);
        assertFalse(step1.sailDamaged());
        var step4 = NaturalPrimeMoverModel.advanceStormWear(step1.sailWear(), step1.stormSeconds(), 180.0, true);
        assertEquals(1.0, step4.sailWear(), 1e-9);
        assertTrue(step4.sailDamaged());

        var damagedEval = NaturalPrimeMoverModel.evaluateWindmill(
                false, false, false, false, false, true,
                8.0, 0.0, 1, 0, STD_PRESSURE_PA, STD_TEMP_K);
        assertEquals(KineticStatus.WORN_OUT, damagedEval.status());
        assertFalse(damagedEval.source().isActive());
    }

    @Test
    void waterwheelModesFreezeDepletedStillWaterSubmergedAndInterference() {
        // 下掛け 240 W (τ_stall=480, ω_max=2.0)
        var undershot = NaturalPrimeMoverModel.evaluateWaterwheel(true, false, false, false, false, 285.0, false);
        assertEquals(KineticStatus.RUNNING, undershot.status());
        assertEquals(NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT, undershot.mode());
        assertEquals(480.0, undershot.source().stallTorqueNm(), 1e-9);
        assertEquals(2.0, undershot.source().maxOmegaRadS(), 1e-9);
        assertEquals(240.0, 0.25 * undershot.source().stallTorqueNm() * undershot.source().maxOmegaRadS(), 1e-9);

        // 段差・胸掛け 480 W (τ_stall=800, ω_max=2.4)
        var breastshot = NaturalPrimeMoverModel.evaluateWaterwheel(true, false, false, true, false, 285.0, false);
        assertEquals(KineticStatus.RUNNING, breastshot.status());
        assertEquals(NaturalPrimeMoverModel.WaterwheelMode.BREASTSHOT, breastshot.mode());
        assertEquals(800.0, breastshot.source().stallTorqueNm(), 1e-9);
        assertEquals(2.4, breastshot.source().maxOmegaRadS(), 1e-9);
        assertEquals(480.0, 0.25 * breastshot.source().stallTorqueNm() * breastshot.source().maxOmegaRadS(), 1e-9);

        // 静水接触（海・湖）は NO_FLOW 停止、落差形状や氷点下でも NO_FLOW
        var stillFlat = NaturalPrimeMoverModel.evaluateWaterwheel(false, true, false, false, false, 285.0, false);
        assertEquals(KineticStatus.NO_FLOW, stillFlat.status());
        assertEquals(NaturalPrimeMoverModel.WaterwheelMode.NONE, stillFlat.mode());
        assertFalse(stillFlat.source().isActive());

        var stillWithDrop = NaturalPrimeMoverModel.evaluateWaterwheel(false, true, false, true, false, 285.0, false);
        assertEquals(KineticStatus.NO_FLOW, stillWithDrop.status());
        assertFalse(stillWithDrop.source().isActive());

        var stillCold = NaturalPrimeMoverModel.evaluateWaterwheel(false, true, false, false, false, 260.0, false);
        assertEquals(KineticStatus.NO_FLOW, stillCold.status());
        assertFalse(stillCold.source().isActive());

        // 優先順: 流水+静水混在は稼働優先、枯渇+静水は DEPLETED 優先、上半分水没/干渉は OBSTRUCTED 最優先
        var flowingOverStill = NaturalPrimeMoverModel.evaluateWaterwheel(true, true, false, false, false, 285.0, false);
        assertEquals(KineticStatus.RUNNING, flowingOverStill.status());
        assertEquals(NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT, flowingOverStill.mode());

        var depletedOverStill = NaturalPrimeMoverModel.evaluateWaterwheel(false, true, true, false, false, 285.0, false);
        assertEquals(KineticStatus.DEPLETED, depletedOverStill.status());

        var obstructedOverStill = NaturalPrimeMoverModel.evaluateWaterwheel(false, true, false, false, true, 285.0, false);
        assertEquals(KineticStatus.OBSTRUCTED, obstructedOverStill.status());

        // 凍結停止 (T <= 273.15 K、流水源あり)
        var frozen = NaturalPrimeMoverModel.evaluateWaterwheel(true, false, false, false, false, 273.15, false);
        assertEquals(KineticStatus.FROZEN, frozen.status());
        assertFalse(frozen.source().isActive());

        // 水のない陸上は氷点下でも IDLE（FROZEN 誤表示しない）
        var dryCold = NaturalPrimeMoverModel.evaluateWaterwheel(false, false, false, false, false, 260.0, false);
        assertEquals(KineticStatus.IDLE, dryCold.status());
        assertFalse(dryCold.source().isActive());

        // 枯渇停止
        var depleted = NaturalPrimeMoverModel.evaluateWaterwheel(false, false, true, false, false, 285.0, false);
        assertEquals(KineticStatus.DEPLETED, depleted.status());
        assertFalse(depleted.source().isActive());

        // 完全水没・同軸3B以内干渉は OBSTRUCTED (τ=0)
        var submerged = NaturalPrimeMoverModel.evaluateWaterwheel(true, false, false, false, true, 285.0, false);
        assertEquals(KineticStatus.OBSTRUCTED, submerged.status());
        assertFalse(submerged.source().isActive());

        var interfered = NaturalPrimeMoverModel.evaluateWaterwheel(true, false, false, false, false, 285.0, true);
        assertEquals(KineticStatus.OBSTRUCTED, interfered.status());
        assertFalse(interfered.source().isActive());
    }
}
