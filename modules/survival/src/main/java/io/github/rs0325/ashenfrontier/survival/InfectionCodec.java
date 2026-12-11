package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.NbtLists;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Infection.State のNBTシリアライザ（PhysiologyData format=4 用）。 */
final class InfectionCodec {
    private InfectionCodec() {}

    static CompoundTag write(Infection.State state) {
        var tag = new CompoundTag();
        tag.putDouble("wash", state.washRemainingGameSeconds);
        tag.putDouble("bandage", state.bandageRemainingGameSeconds);
        tag.putBoolean("untreated_wound", state.untreatedWoundExposure);
        tag.putLong("rng_seed", state.rngSeed);
        tag.putLong("roll_sequence", state.rollSequence);
        tag.putIntArray("stages", state.stages);
        var tracks = new ListTag();
        for (var track : state.tracks) {
            var row = new CompoundTag();
            row.putInt("phase", track.phase.ordinal());
            row.putDouble("remaining", track.remainingGameSeconds);
            row.putDouble("exposure_age", track.exposureAgeGameSeconds);
            row.putDouble("untreated_active", track.untreatedActiveGameSeconds);
            row.putBoolean("prophylaxis_attempted", track.prophylaxisAttempted);
            tracks.add(row);
        }
        tag.put("tracks", tracks);
        return tag;
    }

    static Infection.State read(CompoundTag tag) {
        require(tag, "wash", Tag.TAG_DOUBLE);
        require(tag, "bandage", Tag.TAG_DOUBLE);
        require(tag, "untreated_wound", Tag.TAG_BYTE);
        require(tag, "rng_seed", Tag.TAG_LONG);
        require(tag, "roll_sequence", Tag.TAG_LONG);
        require(tag, "stages", Tag.TAG_INT_ARRAY);
        require(tag, "tracks", Tag.TAG_LIST);

        double wash = tag.getDouble("wash");
        double bandage = tag.getDouble("bandage");
        long rollSequence = tag.getLong("roll_sequence");
        if (!Double.isFinite(wash) || wash < 0 || wash > Infection.TREATMENT_DURATION_GAME_SECONDS + 1e-6
                || !Double.isFinite(bandage) || bandage < 0 || bandage > Infection.TREATMENT_DURATION_GAME_SECONDS + 1e-6
                || rollSequence < 0) {
            throw new IllegalArgumentException("感染処置・抽選連番の保存値が不正です");
        }
        int[] stages = tag.getIntArray("stages");
        if (stages.length != 3) throw new IllegalArgumentException("感染段階列の長さが不正です");
        for (int s : stages) if (s < 0 || s > 2) throw new IllegalArgumentException("感染段階が不正です");

        var list = NbtLists.read(tag, "tracks", Tag.TAG_COMPOUND);
        if (list.size() != 3) throw new IllegalArgumentException("感染系統数が不正です");

        var state = new Infection.State(tag.getLong("rng_seed"));
        state.washRemainingGameSeconds = wash;
        state.bandageRemainingGameSeconds = bandage;
        state.untreatedWoundExposure = tag.getBoolean("untreated_wound");
        state.rollSequence = rollSequence;
        System.arraycopy(stages, 0, state.stages, 0, 3);

        var phases = Infection.Phase.values();
        for (int i = 0; i < 3; i++) {
            var row = list.getCompound(i);
            require(row, "phase", Tag.TAG_INT);
            require(row, "remaining", Tag.TAG_DOUBLE);
            require(row, "exposure_age", Tag.TAG_DOUBLE);
            require(row, "untreated_active", Tag.TAG_DOUBLE);
            require(row, "prophylaxis_attempted", Tag.TAG_BYTE);
            int ordinal = row.getInt("phase");
            if (ordinal < 0 || ordinal >= phases.length) throw new IllegalArgumentException("感染フェーズが不正です");
            double remaining = row.getDouble("remaining");
            double exposureAge = row.getDouble("exposure_age");
            double untreatedActive = row.getDouble("untreated_active");
            if (!Double.isFinite(remaining + exposureAge + untreatedActive)
                    || remaining < 0 || exposureAge < 0 || untreatedActive < 0) {
                throw new IllegalArgumentException("感染タイマーが不正です");
            }
            var track = state.tracks[i];
            track.phase = phases[ordinal];
            track.remainingGameSeconds = remaining;
            track.exposureAgeGameSeconds = exposureAge;
            track.untreatedActiveGameSeconds = untreatedActive;
            track.prophylaxisAttempted = row.getBoolean("prophylaxis_attempted");
        }
        return state;
    }

    private static void require(CompoundTag tag, String key, int type) {
        if (!tag.contains(key, type)) throw new IllegalArgumentException("感染保存の必須項目がありません: " + key);
    }
}
