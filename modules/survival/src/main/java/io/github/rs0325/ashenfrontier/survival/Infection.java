package io.github.rs0325.ashenfrontier.survival;

import java.util.Arrays;

/**
 * 第1期感染3系統・創傷洗浄・包帯処置・遺物医薬品の純粋GAME秒モデル。
 * 仕様正本: docs/design/14-m3-climate-survival.md（#127確定節）。
 */
public final class Infection {
    public static final double PROPHYLAXIS_WINDOW_GAME_SECONDS = 21_600.0;
    public static final double TREATMENT_DURATION_GAME_SECONDS = 86_400.0;
    public static final double WOUND_UNTREATED_ESCALATION_SECONDS = 86_400.0;

    public static final double P0_ENTERIC_DROWNING = 0.25;
    public static final double P0_ENTERIC_CONTAMINATED_INTAKE = 0.60;
    public static final double P0_WOUND_TRAUMA = 0.15;
    public static final double P0_WOUND_CONTAMINATED = 0.30;
    public static final double P0_ZOONOTIC_BITE = 0.35;
    public static final double P0_ZOONOTIC_MEAT_BARE_HAND = 0.15;
    public static final double P0_ZOONOTIC_MEAT_TOOL = 0.05;

    public enum Type {
        ENTERIC("ashen_frontier:enteric_infection", 43_200.0, 172_800.0, 345_600.0),
        WOUND("ashen_frontier:wound_infection", 86_400.0, 259_200.0, 172_800.0),
        ZOONOTIC("ashen_frontier:zoonotic_bite_infection", 64_800.0, 259_200.0, 518_400.0);

        public final String id;
        public final double incubationSeconds;
        public final double activeSeconds;
        public final double immuneSeconds;

        Type(String id, double incubationSeconds, double activeSeconds, double immuneSeconds) {
            this.id = id;
            this.incubationSeconds = incubationSeconds;
            this.activeSeconds = activeSeconds;
            this.immuneSeconds = immuneSeconds;
        }
    }

    public enum Phase { NONE, INCUBATING, ACTIVE, IMMUNE }

    public static final class Track {
        public Phase phase = Phase.NONE;
        public double remainingGameSeconds;
        public double exposureAgeGameSeconds;
        public double untreatedActiveGameSeconds;
        public boolean prophylaxisAttempted;

        public Track copy() {
            var t = new Track();
            t.phase = phase;
            t.remainingGameSeconds = remainingGameSeconds;
            t.exposureAgeGameSeconds = exposureAgeGameSeconds;
            t.untreatedActiveGameSeconds = untreatedActiveGameSeconds;
            t.prophylaxisAttempted = prophylaxisAttempted;
            return t;
        }
    }

    public static final class State {
        public final Track[] tracks = { new Track(), new Track(), new Track() };
        public final int[] stages = new int[3];
        public double washRemainingGameSeconds;
        public double bandageRemainingGameSeconds;
        public boolean untreatedWoundExposure;
        public long rngSeed;
        public long rollSequence;

        public State() { this(0x5EED127L); }
        public State(long rngSeed) { this.rngSeed = rngSeed; }

        public Track track(Type type) { return tracks[type.ordinal()]; }
        public boolean washed() { return washRemainingGameSeconds > 0; }
        public boolean bandaged() { return bandageRemainingGameSeconds > 0; }
        public boolean washedAndBandaged() { return washed() && bandaged(); }

        public boolean hasActiveInfection() {
            for (var track : tracks) if (track.phase == Phase.ACTIVE) return true;
            return false;
        }

        public boolean needsWoundCare(double injury) {
            return injury >= 10.0 || untreatedWoundExposure
                    || tracks[Type.WOUND.ordinal()].phase == Phase.INCUBATING
                    || tracks[Type.WOUND.ordinal()].phase == Phase.ACTIVE
                    || tracks[Type.ZOONOTIC.ordinal()].phase == Phase.INCUBATING
                    || tracks[Type.ZOONOTIC.ordinal()].phase == Phase.ACTIVE;
        }

        public boolean canBandage(double injury) {
            return injury > 0.0 || needsWoundCare(injury);
        }

        public int severity() {
            int max = 0;
            for (int stage : stages) max = Math.max(max, stage);
            return max;
        }

        public double workFactor() { return new double[]{1.0, 0.9, 0.75, 0.5}[severity()]; }

        public State copy() {
            var s = new State(rngSeed);
            for (int i = 0; i < 3; i++) s.tracks[i] = tracks[i].copy();
            System.arraycopy(stages, 0, s.stages, 0, 3);
            s.washRemainingGameSeconds = washRemainingGameSeconds;
            s.bandageRemainingGameSeconds = bandageRemainingGameSeconds;
            s.untreatedWoundExposure = untreatedWoundExposure;
            s.rollSequence = rollSequence;
            return s;
        }
    }

    private Infection() {}

    /** seed固定・連番単調増加の一回抽選（SplitMix64、[0.0, 1.0)）。 */
    public static double nextRoll(State state) {
        long z = state.rngSeed ^ (++state.rollSequence * 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return (z >>> 11) * 0x1.0p-53;
    }

    public static boolean isSupportiveCareMet(Body body, Exposure.State exposure) {
        return (42.0 - body.water) < 1.4
                && body.energy > 5_000_000.0
                && body.core >= 309.15 && body.core < 312.15
                && exposure.stages[0] < 3
                && exposure.stages[1] < 3
                && exposure.stages[2] < 3
                && exposure.stages[6] < 3;
    }

    /** 単発曝露のサーバー側一回抽選。潜伏中・発症中・免疫中は上書きしない。 */
    public static boolean expose(State state, Type type, double baseProbability, double barrierReduction) {
        if (!Double.isFinite(baseProbability + barrierReduction)
                || baseProbability < 0 || baseProbability > 1
                || barrierReduction < 0 || barrierReduction > 1) {
            throw new IllegalArgumentException("感染抽選確率が不正です");
        }
        if (type == Type.WOUND || type == Type.ZOONOTIC) {
            state.untreatedWoundExposure = true;
        }
        var track = state.track(type);
        if (track.phase != Phase.NONE) return false;
        double effective = Math.clamp(baseProbability * (1.0 - barrierReduction), 0.0, 1.0);
        if (nextRoll(state) < effective) {
            track.phase = Phase.INCUBATING;
            track.remainingGameSeconds = type.incubationSeconds;
            track.exposureAgeGameSeconds = 0;
            track.untreatedActiveGameSeconds = 0;
            track.prophylaxisAttempted = false;
            return true;
        }
        return false;
    }

    /** ΔHP >= 2.0（ΔI >= 10）の被弾で既存創傷処置を無効化し再処置を要求する。 */
    public static void onWoundHit(State state, double damageHp) {
        if (damageHp >= 2.0) {
            state.washRemainingGameSeconds = 0;
            state.bandageRemainingGameSeconds = 0;
            state.untreatedWoundExposure = true;
        }
    }

    public static void applyWash(State state) {
        state.washRemainingGameSeconds = TREATMENT_DURATION_GAME_SECONDS;
        tryProphylaxis(state);
    }

    public static void applyBandage(State state) {
        state.bandageRemainingGameSeconds = TREATMENT_DURATION_GAME_SECONDS;
        tryProphylaxis(state);
    }

    /** 有限遺物 medical_supplies：進行中の3系統の残り発症期間を75%即時短縮し包帯処置を付与。 */
    public static void applyMedicalSupplies(State state) {
        for (var track : state.tracks) {
            if (track.phase == Phase.ACTIVE) {
                track.remainingGameSeconds *= 0.25;
            }
        }
        state.bandageRemainingGameSeconds = TREATMENT_DURATION_GAME_SECONDS;
        tryProphylaxis(state);
    }

    private static void tryProphylaxis(State state) {
        if (!state.washedAndBandaged()) return;
        state.untreatedWoundExposure = false;
        var wound = state.track(Type.WOUND);
        if (wound.phase == Phase.INCUBATING && !wound.prophylaxisAttempted
                && wound.exposureAgeGameSeconds <= PROPHYLAXIS_WINDOW_GAME_SECONDS + 1e-9) {
            wound.prophylaxisAttempted = true;
            clearTrack(wound);
        }
        var zoonotic = state.track(Type.ZOONOTIC);
        if (zoonotic.phase == Phase.INCUBATING && !zoonotic.prophylaxisAttempted
                && zoonotic.exposureAgeGameSeconds <= PROPHYLAXIS_WINDOW_GAME_SECONDS + 1e-9) {
            zoonotic.prophylaxisAttempted = true;
            if (nextRoll(state) < 0.5) {
                clearTrack(zoonotic);
            }
        }
    }

    private static void clearTrack(Track track) {
        track.phase = Phase.NONE;
        track.remainingGameSeconds = 0;
        track.exposureAgeGameSeconds = 0;
        track.untreatedActiveGameSeconds = 0;
    }

    /** 生理評価へ渡す現在の感染・処置モディファイアを算出する。 */
    public static Physiology.Modifier effects(State state) {
        boolean entericActive = state.track(Type.ENTERIC).phase == Phase.ACTIVE;
        boolean woundActive = state.track(Type.WOUND).phase == Phase.ACTIVE;
        boolean zoonoticActive = state.track(Type.ZOONOTIC).phase == Phase.ACTIVE;
        double coreShift = Math.max(woundActive ? 1.0 : 0.0, zoonoticActive ? 1.2 : 0.0);
        double extraWaterLoss = entericActive ? 1.5 : 0.0;
        double extraFatigue = zoonoticActive ? 2.0 : 0.0;
        double injuryMult = woundActive ? 0.5 : 1.0;
        return new Physiology.Modifier(coreShift, extraWaterLoss, extraFatigue,
                state.washedAndBandaged(), state.bandaged(), injuryMult);
    }

    /** GAME秒で潜伏・発症・免疫・処置タイマーを進める。境界分割により区間分割不変。 */
    public static void advance(State state, Body body, Exposure.State exposure, double gameSeconds) {
        if (!Double.isFinite(gameSeconds) || gameSeconds < 0) {
            throw new IllegalArgumentException("感染進行のGAME秒が不正です");
        }
        boolean supportive = isSupportiveCareMet(body, exposure);
        double remaining = gameSeconds;
        int guard = 0;
        while (remaining > 1e-9 && guard++ < 64) {
            double step = remaining;
            if (state.washRemainingGameSeconds > 0) step = Math.min(step, state.washRemainingGameSeconds);
            if (state.bandageRemainingGameSeconds > 0) step = Math.min(step, state.bandageRemainingGameSeconds);
            boolean treated = state.washedAndBandaged();
            for (var type : Type.values()) {
                var track = state.track(type);
                if (track.phase == Phase.NONE) continue;
                double rate = phaseRate(type, track.phase, supportive, treated);
                if (rate > 0 && track.remainingGameSeconds > 0) {
                    step = Math.min(step, track.remainingGameSeconds / rate);
                }
            }
            if (step <= 0) step = remaining;
            for (var type : Type.values()) {
                var track = state.track(type);
                if (track.phase == Phase.NONE) continue;
                double rate = phaseRate(type, track.phase, supportive, treated);
                if (track.phase == Phase.INCUBATING) {
                    track.exposureAgeGameSeconds += step;
                } else if (track.phase == Phase.ACTIVE && !treated) {
                    track.untreatedActiveGameSeconds += step;
                }
                track.remainingGameSeconds = Math.max(0.0, track.remainingGameSeconds - step * rate);
                if (track.remainingGameSeconds <= 1e-9) {
                    transition(type, track);
                }
            }
            state.washRemainingGameSeconds = Math.max(0.0, state.washRemainingGameSeconds - step);
            state.bandageRemainingGameSeconds = Math.max(0.0, state.bandageRemainingGameSeconds - step);
            if (state.washRemainingGameSeconds <= 1e-9) state.washRemainingGameSeconds = 0;
            if (state.bandageRemainingGameSeconds <= 1e-9) state.bandageRemainingGameSeconds = 0;
            remaining -= step;
        }
        refresh(state, supportive);
    }

    private static double phaseRate(Type type, Phase phase, boolean supportive, boolean treated) {
        if (phase != Phase.ACTIVE) return 1.0;
        if (!supportive) return 0.5;
        if (type == Type.ENTERIC) return 2.0;
        return treated ? 2.0 : 1.0;
    }

    private static void transition(Type type, Track track) {
        switch (track.phase) {
            case INCUBATING -> {
                track.phase = Phase.ACTIVE;
                track.remainingGameSeconds = type.activeSeconds;
                track.untreatedActiveGameSeconds = 0;
                track.prophylaxisAttempted = false;
            }
            case ACTIVE -> {
                track.phase = Phase.IMMUNE;
                track.remainingGameSeconds = type.immuneSeconds;
                track.untreatedActiveGameSeconds = 0;
                track.exposureAgeGameSeconds = 0;
                track.prophylaxisAttempted = false;
            }
            case IMMUNE -> clearTrack(track);
            case NONE -> {}
        }
    }

    public static void refresh(State state, boolean supportive) {
        var enteric = state.track(Type.ENTERIC);
        state.stages[0] = enteric.phase == Phase.ACTIVE ? (supportive ? 1 : 2) : 0;

        var wound = state.track(Type.WOUND);
        if (wound.phase == Phase.ACTIVE) {
            state.stages[1] = (!state.bandaged() && wound.untreatedActiveGameSeconds >= WOUND_UNTREATED_ESCALATION_SECONDS) ? 2 : 1;
        } else {
            state.stages[1] = 0;
        }

        var zoonotic = state.track(Type.ZOONOTIC);
        state.stages[2] = zoonotic.phase == Phase.ACTIVE ? 2 : 0;
    }
}
