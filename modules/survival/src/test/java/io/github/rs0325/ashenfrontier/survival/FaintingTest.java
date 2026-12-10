package io.github.rs0325.ashenfrontier.survival;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FaintingTest {
    @Test
    void rescueFixesLethalValuesAndPreservesLongTermState() {
        var body = new Body();
        body.core = 306.0;
        body.skin = 285.0;
        body.wet = 0.9;
        body.coldFeeling = 120;
        body.coldStrong = 90;
        body.coldDanger = 400;
        body.water = 35.0;
        body.energy = 0;
        body.emptyEnergy = 120_000;
        body.stamina = 0;
        body.exhausted = true;
        body.damage = 4.5;
        // 保持すべき長期状態・デバフ
        body.protein = 0.01;
        body.fat = 0.01;
        body.vitaminC = 10 * 86400;
        body.vitaminFat = 15 * 86400;
        body.emptyProtein = 100_000;
        body.emptyFat = 100_000;
        body.fatigue = 85;
        body.sleepDebt = 50_000;
        body.mental = 25;
        body.injury = 55;
        body.wearFraction = 0.75;
        Physiology.refresh(body);

        var exposure = new Exposure.State();
        exposure.load[0] = 1.5; // CO 致命
        exposure.load[1] = 1.4; // CO2 致命
        exposure.load[2] = 1.3; // O2不足 致命
        exposure.load[3] = 0.8; // 粉じん（保持）
        exposure.load[4] = 1.5e-6; // 鉛（保持）
        exposure.load[5] = 8e-6; // PCB（保持）
        exposure.load[6] = 0.45; // 放射線負荷（保持）
        exposure.externalLower = 0.02;
        exposure.externalUpper = 0.03;
        exposure.committedLower = 0.01;
        exposure.committedUpper = 0.015;
        exposure.oralLead = 1e-5;
        exposure.oralPcb = 2e-5;
        exposure.pulse = 1e-6;
        exposure.damage = 3.0;
        exposure.grace = 0;
        exposure.notified = true;
        exposure.notificationTick = 100;
        Exposure.refresh(exposure);

        Fainting.applyRescue(body, exposure);

        // 致命値は救命域へ補正される
        assertEquals(Fainting.RESCUE_CORE_MIN, body.core, 1e-9);
        assertEquals(Fainting.RESCUE_SKIN_MIN, body.skin, 1e-9);
        assertEquals(0, body.wet, 1e-9);
        assertEquals(0, body.coldDanger, 1e-9);
        assertEquals(Fainting.RESCUE_WATER_MIN, body.water, 1e-9);
        assertEquals(Fainting.RESCUE_ENERGY_MIN, body.energy, 1e-9);
        assertEquals(0, body.emptyEnergy, 1e-9);
        assertEquals(Fainting.RESCUE_STAMINA_MIN, body.stamina, 1e-9);
        assertFalse(body.exhausted);
        assertEquals(0, body.damage, 1e-9);

        // 長期状態・デバフは保持される
        assertEquals(0.01, body.protein, 1e-9);
        assertEquals(0.01, body.fat, 1e-9);
        assertEquals(10 * 86400, body.vitaminC, 1e-9);
        assertEquals(15 * 86400, body.vitaminFat, 1e-9);
        assertEquals(85, body.fatigue, 1e-9);
        assertEquals(50_000, body.sleepDebt, 1e-9);
        assertEquals(25, body.mental, 1e-9);
        assertEquals(55, body.injury, 1e-9);
        assertEquals(0.75, body.wearFraction, 1e-9);
        assertTrue(body.level(9) >= 2, "疲労デバフを保持する");
        assertTrue(body.level(10) >= 2, "睡眠負債デバフを保持する");
        assertTrue(body.level(12) >= 3, "重傷デバフを保持する");

        // 急性ガス負荷とダメージ端数は救命域へ補正され、長期曝露と累積Svは保持される
        assertEquals(Fainting.RESCUE_ACUTE_GAS_MAX, exposure.load[0], 1e-9);
        assertEquals(Fainting.RESCUE_ACUTE_GAS_MAX, exposure.load[1], 1e-9);
        assertEquals(Fainting.RESCUE_ACUTE_GAS_MAX, exposure.load[2], 1e-9);
        assertEquals(0, exposure.pulse, 1e-9);
        assertEquals(0, exposure.damage, 1e-9);
        assertEquals(30, exposure.grace, 1e-9);
        assertFalse(exposure.notified);
        assertEquals(-1, exposure.notificationTick);
        assertEquals(0.8, exposure.load[3], 1e-9);
        assertEquals(1.5e-6, exposure.load[4], 1e-12);
        assertEquals(8e-6, exposure.load[5], 1e-12);
        assertEquals(0.45, exposure.load[6], 1e-9);
        assertEquals(0.02, exposure.externalLower, 1e-9);
        assertEquals(0.03, exposure.externalUpper, 1e-9);
        assertEquals(0.01, exposure.committedLower, 1e-9);
        assertEquals(0.015, exposure.committedUpper, 1e-9);

        // 復帰直後の快適環境で連続気絶（追加ダメージ）しない
        var shelterAir = new Physiology.Air(295.15, 0.5, 0.1, 0, 101325, 21200, 0, true, false);
        Physiology.advance(body, shelterAir, Activity.REST, 600, 600 * 72);
        assertEquals(0, body.damage, 1e-9, "救命補正直後に連続気絶ダメージが発生しない");
    }

    @Test
    void rescueClampsHyperthermiaAndDoesNotWorsenHealthyValues() {
        var hot = new Body();
        hot.core = 314.0;
        hot.skin = 312.0;
        hot.warmFeeling = 200;
        var exposure = new Exposure.State();

        Fainting.applyRescue(hot, exposure);
        assertEquals(Fainting.RESCUE_CORE_MAX, hot.core, 1e-9);
        assertEquals(Fainting.RESCUE_SKIN_MAX, hot.skin, 1e-9);
        assertEquals(0, hot.warmFeeling, 1e-9);
        assertEquals(42.0, hot.water, 1e-9, "十分な水分を下げない");
        assertEquals(20_000_000, hot.energy, 1e-9, "十分なエネルギーを下げない");
        assertEquals(100.0, hot.stamina, 1e-9, "十分なスタミナを下げない");
    }

    @Test
    void recoveryPermissionAllowsOwnerAndSameTeamOnly() {
        UUID owner = UUID.randomUUID();
        UUID teammate = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();

        assertTrue(Fainting.canRecover(owner, "team-a", owner, "team-a"));
        assertTrue(Fainting.canRecover(owner, "team-a", owner, "team-b"), "本人はチーム変更後も回収できる");
        assertTrue(Fainting.canRecover(owner, "", owner, ""), "本人はチーム未所属でも回収できる");
        assertTrue(Fainting.canRecover(owner, "team-a", teammate, "team-a"), "同チームは回収できる");
        assertFalse(Fainting.canRecover(owner, "team-a", outsider, "team-b"), "別チームは拒否される");
        assertFalse(Fainting.canRecover(owner, "", outsider, ""), "無所属の他人は拒否される");
        assertFalse(Fainting.canRecover(owner, null, outsider, null));
        assertFalse(Fainting.canRecover(null, "team-a", outsider, "team-a"));
        assertFalse(Fainting.canRecover(owner, "team-a", null, "team-a"));
    }

    @Test
    void rescuePreservesLongTermHysteresisStages() {
        var body = new Body();
        // 負傷 >= 40 で stage 3 到達後、ヒステリシス維持帯 (35 <= injury < 40) に下げる
        body.injury = 45;
        Physiology.refresh(body);
        assertEquals(3, body.level(12));
        body.injury = 36;
        Physiology.refresh(body);
        assertEquals(3, body.level(12), "負傷のヒステリシス stage 3 を維持");

        var exposure = new Exposure.State();
        // 粉じん >= 0.5 で stage 2 到達後、ヒステリシス維持帯 (0.4 <= load < 0.5) に下げる
        exposure.load[3] = 0.6;
        Exposure.refresh(exposure);
        assertEquals(2, exposure.stages[3]);
        exposure.load[3] = 0.45;
        Exposure.refresh(exposure);
        assertEquals(2, exposure.stages[3], "粉じんのヒステリシス stage 2 を維持");

        Fainting.applyRescue(body, exposure);

        assertEquals(3, body.level(12), "救命補正後も負傷のヒステリシス段階が下がらない");
        assertEquals(2, exposure.stages[3], "救命補正後も粉じんのヒステリシス段階が下がらない");
    }
}
