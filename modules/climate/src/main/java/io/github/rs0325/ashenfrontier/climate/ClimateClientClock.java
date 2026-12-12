package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.time.DayLengthHistory;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import io.github.rs0325.ashenfrontier.world.MapCoordinates;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/** 同期済みの日長履歴からサーバーと一致するGAME秒・太陽位置を評価するクライアント時計。 */
public final class ClimateClientClock {
    private static volatile DayLengthHistory history;

    private ClimateClientClock() {}

    static void accept(List<DayLengthHistory.Change> changes) {
        if (changes == null || changes.isEmpty()) return;
        history = new DayLengthHistory(changes);
    }

    public static void clear() {
        history = null;
    }

    public static OptionalDouble gameSecondsAt(long gameTime, float partialTick) {
        DayLengthHistory current = history;
        if (current == null || gameTime < 0L) return OptionalDouble.empty();
        double base = GameTime.gameSeconds(0L, gameTime, current);
        long ticksPerDay = current.intervals(0L, gameTime).getLast().ticksPerDay();
        double frac = Math.clamp(partialTick, 0.0f, 1.0f) * 86400.0 / ticksPerDay;
        return OptionalDouble.of(base + frac);
    }

    public static Optional<SolarPosition> solarAt(double z, long gameTime, float partialTick) {
        OptionalDouble seconds = gameSecondsAt(gameTime, partialTick);
        if (seconds.isEmpty()) return Optional.empty();
        double clampedZ = Math.clamp(z, MapCoordinates.MIN, MapCoordinates.MAX);
        double latitude = MapCoordinates.latitude(clampedZ);
        return Optional.of(ClimateModel.sun(latitude, seconds.getAsDouble()));
    }
}
