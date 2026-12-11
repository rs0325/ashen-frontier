package io.github.rs0325.ashenfrontier.survival;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InfectionTest {
    private static final Physiology.Air MILD = new Physiology.Air(296.15, 0.5, 0.2, 0, 101325, 21200, 0, true, false);

    private static Body healthyBody() {
        var b = new Body();
        b.water = 42.0;
        b.energy = 18_000_000;
        b.protein = 0.12;
        b.fat = 0.08;
        b.core = 309.95;
        b.skin = 306.85;
        Physiology.refresh(b);
        return b;
    }

    private static long findSeedForFirstRoll(double threshold, boolean below) {
        for (long seed = 1; seed < 10_000; seed++) {
            var s = new Infection.State(seed);
            double r = Infection.nextRoll(s);
            if (below ? r < threshold : r >= threshold) return seed;
        }
        throw new AssertionError("適切なテストseedが見つかりません");
    }

    @Test
    void entericLifecycleSupportiveAndUnsupportiveRates() {
        var body = healthyBody();
        var exp = new Exposure.State();
        var state = new Infection.State(findSeedForFirstRoll(Infection.P0_ENTERIC_CONTAMINATED_INTAKE, true));

        assertTrue(Infection.expose(state, Infection.Type.ENTERIC, Infection.P0_ENTERIC_CONTAMINATED_INTAKE, 0.0));
        assertEquals(Infection.Phase.INCUBATING, state.track(Infection.Type.ENTERIC).phase);
        assertEquals(0, state.stages[0], "潜伏中は主観段階0");

        // 潜伏 0.5 GAME日 (43,200 s)
        Infection.advance(state, body, exp, 43_200.0);
        assertEquals(Infection.Phase.ACTIVE, state.track(Infection.Type.ENTERIC).phase);
        assertEquals(1, state.stages[0], "支持療法成立時は段階1");
        assertEquals(1.5, Infection.effects(state).extraWaterLossKgPerGameDay(), 1e-9);

        // 支持療法成立時は 2.0倍（標準2.0日 -> 最短1.0日 = 86,400 s で回復）
        Infection.advance(state, body, exp, 86_400.0);
        assertEquals(Infection.Phase.IMMUNE, state.track(Infection.Type.ENTERIC).phase);
        assertEquals(0, state.stages[0]);
        assertEquals(345_600.0, state.track(Infection.Type.ENTERIC).remainingGameSeconds, 1e-6);

        // 免疫中は再感染しない
        long seqBefore = state.rollSequence;
        assertFalse(Infection.expose(state, Infection.Type.ENTERIC, 1.0, 0.0));
        assertEquals(seqBefore, state.rollSequence, "免疫中は抽選連番を消費しない");

        // 免疫 4.0 GAME日 (345,600 s) で解消
        Infection.advance(state, body, exp, 345_600.0);
        assertEquals(Infection.Phase.NONE, state.track(Infection.Type.ENTERIC).phase);

        // 不成立（脱水 D >= 1.4 kg）時は 0.5倍進行・段階2で永久固定化しない
        body.water = 40.0;
        assertFalse(Infection.isSupportiveCareMet(body, exp));
        assertTrue(Infection.expose(state, Infection.Type.ENTERIC, 1.0, 0.0));
        Infection.advance(state, body, exp, 43_200.0);
        assertEquals(Infection.Phase.ACTIVE, state.track(Infection.Type.ENTERIC).phase);
        assertEquals(2, state.stages[0], "脱水悪化時は段階2");
        Infection.advance(state, body, exp, 172_800.0);
        assertEquals(Infection.Phase.ACTIVE, state.track(Infection.Type.ENTERIC).phase, "0.5倍なので2.0日ではまだ半分残り");
        assertEquals(86_400.0, state.track(Infection.Type.ENTERIC).remainingGameSeconds, 1e-6);
        Infection.advance(state, body, exp, 172_800.0);
        assertEquals(Infection.Phase.IMMUNE, state.track(Infection.Type.ENTERIC).phase, "最長4.0日で必ず終息");
    }

    @Test
    void woundProphylaxisWithinWindowAndUntreatedEscalation() {
        var body = healthyBody();
        var exp = new Exposure.State();
        var state = new Infection.State(1);

        assertTrue(Infection.expose(state, Infection.Type.WOUND, 1.0, 0.0));
        Infection.advance(state, body, exp, 20_000.0); // 21,600 s 以内
        Infection.applyWash(state);
        assertEquals(Infection.Phase.INCUBATING, state.track(Infection.Type.WOUND).phase, "洗浄だけでは解除されない");
        Infection.applyBandage(state);
        assertEquals(Infection.Phase.NONE, state.track(Infection.Type.WOUND).phase, "0.25 GAME日以内の洗浄＋包帯で潜伏解除");

        // 期限超過（21,600 s超）では潜伏解除されない
        var late = new Infection.State(2);
        assertTrue(Infection.expose(late, Infection.Type.WOUND, 1.0, 0.0));
        Infection.advance(late, body, exp, 22_000.0);
        Infection.applyWash(late);
        Infection.applyBandage(late);
        assertEquals(Infection.Phase.INCUBATING, late.track(Infection.Type.WOUND).phase, "期限超過では解除されない");

        // 発症：未処置1日経過で段階1→2、深部体温基準+1.0 K、負傷回復0.5倍
        var active = new Infection.State(3);
        assertTrue(Infection.expose(active, Infection.Type.WOUND, 1.0, 0.0));
        Infection.advance(active, body, exp, 86_400.0);
        assertEquals(Infection.Phase.ACTIVE, active.track(Infection.Type.WOUND).phase);
        assertEquals(1, active.stages[1]);
        var mod = Infection.effects(active);
        assertEquals(1.0, mod.coreSetpointShiftK(), 1e-9);
        assertEquals(0.5, mod.injuryRecoveryMultiplier(), 1e-9);

        Infection.advance(active, body, exp, 86_400.0);
        assertEquals(2, active.stages[1], "未処置で1日経過後は段階2");
    }

    @Test
    void zoonoticProphylaxisIsFiftyPercentSingleRollAndCausesFeverAndFatigue() {
        var body = healthyBody();
        var exp = new Exposure.State();

        int cleared = 0;
        int total = 200;
        long failedSeed = -1;
        for (long seed = 1; seed <= total; seed++) {
            var s = new Infection.State(seed);
            assertTrue(Infection.expose(s, Infection.Type.ZOONOTIC, 1.0, 0.0));
            Infection.applyWash(s);
            Infection.applyBandage(s);
            if (s.track(Infection.Type.ZOONOTIC).phase == Infection.Phase.NONE) cleared++;
            else if (failedSeed < 0) failedSeed = seed;
        }
        assertTrue(cleared > 70 && cleared < 130, "50%解除の分布確認: " + cleared + "/" + total);
        assertTrue(failedSeed > 0);

        // 失敗後に再洗浄・再包帯しても一回判定でリロールされない
        var retry = new Infection.State(failedSeed);
        assertTrue(Infection.expose(retry, Infection.Type.ZOONOTIC, 1.0, 0.0));
        Infection.applyWash(retry);
        Infection.applyBandage(retry);
        assertEquals(Infection.Phase.INCUBATING, retry.track(Infection.Type.ZOONOTIC).phase);
        long seqAfterFirst = retry.rollSequence;
        Infection.applyWash(retry);
        Infection.applyBandage(retry);
        assertEquals(seqAfterFirst, retry.rollSequence, "再処置で予防判定を再抽選しない");
        assertEquals(Infection.Phase.INCUBATING, retry.track(Infection.Type.ZOONOTIC).phase);

        // 発症中効果: 段階2, 体温+1.2 K, 疲労+2点/GAME時
        Infection.advance(retry, body, exp, 64_800.0);
        assertEquals(Infection.Phase.ACTIVE, retry.track(Infection.Type.ZOONOTIC).phase);
        assertEquals(2, retry.stages[2]);
        assertEquals(0.75, retry.workFactor(), 1e-9);
        var mod = Infection.effects(retry);
        assertEquals(1.2, mod.coreSetpointShiftK(), 1e-9);
        assertEquals(2.0, mod.extraFatiguePerGameHour(), 1e-9);
    }

    @Test
    void severeInjuryRecoveryRequiresWashAndBandageAndResetsOnHeavyHit() {
        var untreated = healthyBody();
        untreated.injury = 50.0;
        Physiology.refresh(untreated);
        Physiology.evaluate(untreated, MILD, Activity.REST, 50, 3600, Physiology.Modifier.NONE);
        assertEquals(50.0, untreated.injury, 1e-9, "未処置の重傷(I>=40)は自然回復0");

        var treatedRest = healthyBody();
        treatedRest.injury = 50.0;
        Physiology.refresh(treatedRest);
        var mod = new Physiology.Modifier(0, 0, 0, true, true, 1.0);
        Physiology.evaluate(treatedRest, MILD, Activity.REST, 50, 3600, mod);
        assertEquals(48.5, treatedRest.injury, 0.05, "洗浄＋包帯中の安静は -1.5 点/GAME時");

        var treatedSleep = healthyBody();
        treatedSleep.injury = 50.0;
        Physiology.refresh(treatedSleep);
        Physiology.evaluate(treatedSleep, MILD, Activity.SLEEP, 50, 3600, mod);
        assertEquals(47.0, treatedSleep.injury, 0.05, "洗浄＋包帯中の睡眠は -3.0 点/GAME時");

        // ΔHP >= 2.0 の被弾で処置無効化
        var inf = new Infection.State(1);
        Infection.applyWash(inf);
        Infection.applyBandage(inf);
        assertTrue(inf.washedAndBandaged());
        Infection.onWoundHit(inf, 1.5);
        assertTrue(inf.washedAndBandaged(), "軽微被弾(<2.0)では処置維持");
        Infection.onWoundHit(inf, 2.0);
        assertFalse(inf.washed());
        assertFalse(inf.bandaged());
    }

    @Test
    void medicalSuppliesReducesActiveRemainingBy75PercentAndAppliesBandage() {
        var body = healthyBody();
        var exp = new Exposure.State();
        var state = new Infection.State(1);
        assertTrue(Infection.expose(state, Infection.Type.ENTERIC, 1.0, 0.0));
        Infection.advance(state, body, exp, 43_200.0);
        assertEquals(172_800.0, state.track(Infection.Type.ENTERIC).remainingGameSeconds, 1e-6);

        Infection.applyMedicalSupplies(state);
        assertEquals(43_200.0, state.track(Infection.Type.ENTERIC).remainingGameSeconds, 1e-6, "残り発症期間を75%即時短縮");
        assertTrue(state.bandaged(), "包帯処置(1.0 GAME日)を付与");
        assertEquals(86_400.0, state.bandageRemainingGameSeconds, 1e-6);
    }

    @Test
    void splitInvarianceAndFeverAndWaterLossIntegration() {
        var wholeBody = healthyBody();
        var splitBody = healthyBody();
        var exp = new Exposure.State();
        var whole = new Infection.State(1);
        var split = new Infection.State(1);

        Infection.expose(whole, Infection.Type.WOUND, 1.0, 0.0);
        Infection.expose(split, Infection.Type.WOUND, 1.0, 0.0);
        Infection.applyWash(whole);
        Infection.applyWash(split);

        Infection.advance(whole, wholeBody, exp, 200_000.0);
        for (int i = 0; i < 200; i++) Infection.advance(split, splitBody, exp, 1_000.0);

        assertEquals(whole.track(Infection.Type.WOUND).phase, split.track(Infection.Type.WOUND).phase);
        assertEquals(whole.track(Infection.Type.WOUND).remainingGameSeconds, split.track(Infection.Type.WOUND).remainingGameSeconds, 1e-6);
        assertEquals(whole.washRemainingGameSeconds, split.washRemainingGameSeconds, 1e-6);

        // 腸管感染の基礎水分損失加算 (+1.5 kg/GAME日)
        var normal = healthyBody();
        var sick = healthyBody();
        Physiology.evaluate(normal, MILD, Activity.REST, 600, 43_200, Physiology.Modifier.NONE);
        Physiology.evaluate(sick, MILD, Activity.REST, 600, 43_200, new Physiology.Modifier(0, 1.5, 0, false, false, 1.0));
        assertEquals(0.75, normal.water - sick.water, 0.05, "0.5 GAME日で +0.75 kg 多く水分消費");
    }

    @Test
    void subsequentZoonoticExposureClearsPriorWashAndBandage() {
        var state = new Infection.State(1);
        Infection.applyWash(state);
        Infection.applyBandage(state);
        assertTrue(state.washedAndBandaged());

        // HP減少のない汚染肉接触でも先行処置がリセットされる
        assertTrue(Infection.expose(state, Infection.Type.ZOONOTIC, 1.0, 0.0));
        assertFalse(state.washed(), "後発の汚染接触で先行の洗浄がクリアされる");
        assertFalse(state.bandaged(), "後発の汚染接触で先行の包帯がクリアされる");

        // 再洗浄せずに包帯だけ巻いても予防判定は走らない
        long seqBefore = state.rollSequence;
        Infection.applyBandage(state);
        assertEquals(seqBefore, state.rollSequence, "未洗浄の包帯だけでは予防抽選が走らない");
        assertEquals(Infection.Phase.INCUBATING, state.track(Infection.Type.ZOONOTIC).phase);
    }
}
