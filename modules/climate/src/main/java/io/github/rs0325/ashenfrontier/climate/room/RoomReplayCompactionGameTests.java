package io.github.rs0325.ashenfrontier.climate.room;

import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.climate.AshenFrontierClimate;
import io.github.rs0325.ashenfrontier.climate.EnvironmentConnectionGameTests;
import io.github.rs0325.ashenfrontier.climate.EnvironmentProvider;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.UUID;

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RoomReplayCompactionGameTests {
    private static final long FIVE_GAME_DAYS = 5L * 24_000L;
    private static final long ONE_GAME_YEAR = 24L * 24_000L;

    private static Object activeRegion(RoomAir rooms, long position) throws Exception {
        var field = RoomAir.class.getDeclaredField("regions");
        field.setAccessible(true);
        Object found = null;
        for (var r : (List<?>) field.get(rooms)) {
            var to = r.getClass().getDeclaredField("to");
            to.setAccessible(true);
            var cells = r.getClass().getDeclaredField("cells");
            cells.setAccessible(true);
            if (to.getLong(r) == Long.MAX_VALUE && Arrays.binarySearch((long[]) cells.get(r), position) >= 0) found = r;
        }
        if (found == null) throw new IllegalStateException("現在有効な室がありません");
        return found;
    }

    @SuppressWarnings("unchecked")
    private static Map.Entry<Long, ?> committed(Object region) throws Exception {
        var field = region.getClass().getDeclaredField("committed");
        field.setAccessible(true);
        return (Map.Entry<Long, ?>) field.get(region);
    }

    @SuppressWarnings("unchecked")
    private static NavigableMap<Long, ?> mapField(Object region, String name) throws Exception {
        var field = region.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (NavigableMap<Long, ?>) field.get(region);
    }

    private static void clearSamples(RoomAir rooms) throws Exception {
        var method = RoomAir.class.getDeclaredMethod("clearSamples");
        method.setAccessible(true);
        method.invoke(rooms);
    }

    private static RoomAir copy(RoomAir source, EnvironmentConnectionGameTests.Fixture f, boolean replay) throws Exception {
        var tag = source.save(new CompoundTag(), f.level.registryAccess());
        var result = RoomAir.load(f.level, tag);
        var outside = RoomAir.class.getDeclaredField("outside");
        outside.setAccessible(true);
        var revision = RoomAir.class.getDeclaredField("outsideRevision");
        revision.setAccessible(true);
        result.outside((RoomAir.Outside) outside.get(source), (java.util.function.LongSupplier) revision.get(source));
        var enabled = RoomAir.class.getDeclaredField("replayEnabled");
        enabled.setAccessible(true);
        enabled.setBoolean(result, replay);
        return result;
    }

    private static void changeDayLength(ServerLevel level, long tick, long ticksPerDay) throws Exception {
        var clockClass = Class.forName("io.github.rs0325.ashenfrontier.climate.ClimateClock");
        var getClock = clockClass.getDeclaredMethod("get", ServerLevel.class);
        getClock.setAccessible(true);
        var clock = getClock.invoke(null, level);
        var change = clockClass.getDeclaredMethod("changeDayLength", long.class, long.class);
        change.setAccessible(true);
        if (!(boolean) change.invoke(clock, tick, ticksPerDay)) {
            throw new AssertionError("日長変更に失敗しました tick=" + tick);
        }
        var history = clockClass.getDeclaredMethod("history");
        history.setAccessible(true);
        var revision = clockClass.getDeclaredMethod("revision");
        revision.setAccessible(true);
        var weatherClass = Class.forName("io.github.rs0325.ashenfrontier.climate.WeatherStore");
        var getWeather = weatherClass.getDeclaredMethod("get", ServerLevel.class);
        getWeather.setAccessible(true);
        var weather = getWeather.invoke(null, level);
        var updateClock = weatherClass.getDeclaredMethod("clock",
                io.github.rs0325.ashenfrontier.core.time.DayLengthHistory.class, long.class, long.class);
        updateClock.setAccessible(true);
        updateClock.invoke(weather, history.invoke(clock), revision.invoke(clock), tick);
    }

    private static RoomAir.Sample readyRoom(EnvironmentConnectionGameTests.Fixture f, RoomAir rooms, BlockPos pos, long tick) {
        for (int n = 0; n < 20_000; n++) {
            var sample = rooms.sample(pos, tick);
            if (sample.confirmed()) return sample;
            EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 8192);
            rooms.work();
        }
        throw new IllegalStateException("室の有限作業が完了しません tick=" + tick);
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 400, batch = "room_replay_292")
    public static void compactionRespectsRetentionFrontierAndConservesBalance(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms = RoomAir.get(f.level);
            var airPos = f.pos.above();
            f.ready(h, 0, 0);

            var foodOwner = new UUID(292, 1);
            var furnaceOwner = new UUID(292, 2);
            h.assertTrue(EnvironmentRetention.request(f.level, foodOwner, 1, airPos, 0, 0, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "食品保持登録");
            h.assertTrue(EnvironmentRetention.request(f.level, furnaceOwner, 1, airPos, 0, 0, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "設備保持登録");

            double totalHeat = 0, totalCo2 = 0, totalO2 = 0;
            UUID[] players = {new UUID(292, 11), new UUID(292, 12), new UUID(292, 13), new UUID(292, 14)};
            long[] sequences = new long[4];
            long tick = 0;
            for (int step = 0; step < 300; step++) {
                long next = tick + 20;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(next);
                if (next % 600 == 0) f.ready(h, 0, next);
                for (int p = 0; p < 4; p++) {
                    double heat = step < 60 ? 120.0 : 40.0;
                    double co2 = 0.004;
                    double o2 = 0.005;
                    rooms.respiration(players[p], ++sequences[p], airPos, tick, next, o2, co2, heat);
                    totalHeat += heat;
                    totalCo2 += co2;
                    totalO2 -= o2;
                }
                tick = next;
            }

            var retention = rooms.retention();
            h.assertTrue(retention.recent() <= RoomHistory.LIMIT && retention.cumulative() > 0,
                    "1024件超で履歴圧縮が実行される recent=" + retention.recent() + " cumulative=" + retention.cumulative());

            var region = activeRegion(rooms, airPos.asLong());
            var committedEntry = committed(region);
            h.assertTrue(committedEntry == null || committedEntry.getKey() <= 0,
                    "保持登録の最小committed=0を追い越さない committed=" + committedEntry);

            h.assertTrue(EnvironmentRetention.request(f.level, foodOwner, 1, airPos, 0, 2_400, 0,
                    EnvironmentRetention.Action.COMMIT).orElse(false), "食品保持を2400へ確定");
            h.assertTrue(EnvironmentRetention.request(f.level, furnaceOwner, 1, airPos, 0, 2_400, 0,
                    EnvironmentRetention.Action.COMMIT).orElse(false), "設備保持を2400へ確定");

            for (int step = 0; step < 300; step++) {
                long next = tick + 20;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(next);
                if (next % 600 == 0) f.ready(h, 0, next);
                for (int p = 0; p < 4; p++) {
                    double heat = 60.0;
                    double co2 = 0.004;
                    double o2 = 0.005;
                    rooms.respiration(players[p], ++sequences[p], airPos, tick, next, o2, co2, heat);
                    totalHeat += heat;
                    totalCo2 += co2;
                    totalO2 -= o2;
                }
                tick = next;
            }

            committedEntry = committed(region);
            h.assertTrue(committedEntry == null || committedEntry.getKey() <= 2_400,
                    "再圧縮後も保持登録の最小committed=2400を追い越さない committed=" + committedEntry);

            readyRoom(f, rooms, airPos, tick);
            var balance = rooms.balance().orElseThrow();
            double actualHeat = balance.retained().heatJ() + balance.exchange().heatJ();
            double actualCo2 = balance.retained().co2Mol() + balance.exchange().co2Mol();
            double actualO2 = balance.retained().oxygenMol() + balance.exchange().oxygenMol();
            h.assertTrue(Math.abs(actualHeat - totalHeat) < 1e-3,
                    "圧縮後も熱収支が一致 actual=" + actualHeat + " expected=" + totalHeat);
            h.assertTrue(Math.abs(actualCo2 - totalCo2) < 1e-6,
                    "圧縮後もCO2収支が一致 actual=" + actualCo2 + " expected=" + totalCo2);
            h.assertTrue(Math.abs(actualO2 - totalO2) < 1e-6,
                    "圧縮後もO2収支が一致 actual=" + actualO2 + " expected=" + totalO2);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 600, batch = "room_replay_292")
    public static void splitReplayPastQueryConvergesUnderConcurrentCurrentTimeQueries(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms = RoomAir.get(f.level);
            var airPos = f.pos.above();
            f.ready(h, 0, 0);

            var delayedOwner = new UUID(292, 20);
            h.assertTrue(EnvironmentRetention.request(f.level, delayedOwner, 1, airPos, 0, 0, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "遅延消費者の保持登録");

            UUID[] players = {new UUID(292, 21), new UUID(292, 22), new UUID(292, 23), new UUID(292, 24)};
            long[] sequences = new long[4];
            long now = 0;
            for (int step = 0; step < 300; step++) {
                long next = now + 20;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(next);
                if (next % 600 == 0) f.ready(h, 0, next);
                for (int p = 0; p < 4; p++) {
                    rooms.respiration(players[p], ++sequences[p], airPos, now, next, 0.005, 0.004, 80.0);
                }
                now = next;
            }
            h.assertTrue(rooms.retention().recent() <= RoomHistory.LIMIT && rooms.retention().cumulative() > 0,
                    "4人同室1200通知で履歴圧縮が発生");

            // 5ゲーム日（120,000 tick > 3.2日）へ進めて気象フレームを準備
            now = FIVE_GAME_DAYS;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
            f.ready(h, 0, now);

            EnvironmentBudget.activate(f.level);
            try {
                var region = activeRegion(rooms, airPos.asLong());
                mapField(region, "replayCheckpoints").clear();
                int fiveDayIterations = convergeUnderConcurrentCurrentQueries(h, f, rooms, airPos, 96_000L, now, 40);
                h.assertTrue(mapField(region, "checkpoints").size() <= 2,
                        "永続checkpointsは2件以内 size=" + mapField(region, "checkpoints").size());
                h.assertTrue(mapField(region, "replayCheckpoints").size() <= 16,
                        "非永続replayCheckpointsは有界 size=" + mapField(region, "replayCheckpoints").size());

                // 1ゲーム年（576,000 tick）へ進めて同様に競合収束を検証
                now = ONE_GAME_YEAR;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                f.ready(h, 0, now);
                mapField(region, "replayCheckpoints").clear();
                int oneYearIterations = convergeUnderConcurrentCurrentQueries(h, f, rooms, airPos, 480_000L, now, 64);

                h.assertTrue(mapField(region, "checkpoints").size() <= 2, "1年後も永続checkpointsは2件以内");
                h.assertTrue(mapField(region, "replayCheckpoints").size() <= 16, "1年後もreplayCheckpointsは16件以内");

                // 保存復元でformat=10・永続checkpoints<=2を維持し、replayCheckpointsは保存しない
                var beforeRestore = rooms.sample(airPos, 480_000L);
                h.assertTrue(beforeRestore.confirmed(), "保存前の過去照会が確定");
                var saved = rooms.save(new CompoundTag(), f.level.registryAccess());
                h.assertTrue(saved.getInt("format") == 10, "保存形式format=10を維持");
                var restored = RoomAir.load(f.level, saved);
                var outside = RoomAir.class.getDeclaredField("outside");
                outside.setAccessible(true);
                var revision = RoomAir.class.getDeclaredField("outsideRevision");
                revision.setAccessible(true);
                restored.outside((RoomAir.Outside) outside.get(rooms), (java.util.function.LongSupplier) revision.get(rooms));
                var restoredRegion = activeRegion(restored, airPos.asLong());
                h.assertTrue(mapField(restoredRegion, "replayCheckpoints").isEmpty(),
                        "非永続replayCheckpointsは保存されない");
                h.assertTrue(mapField(restoredRegion, "checkpoints").size() <= 2,
                        "復元後の永続checkpointsは2件以内");
                convergeUnderConcurrentCurrentQueries(h, f, restored, airPos, 480_000L, f.level.getGameTime(), 64);
                var afterRestore = restored.sample(airPos, 480_000L);
                h.assertTrue(afterRestore.confirmed() && afterRestore.equals(beforeRestore),
                        "保存復元後の分割再生結果が一致 before=" + beforeRestore + " after=" + afterRestore);

                LogUtils.getLogger().info("#292 split_replay_converged five_day_iters={} one_year_iters={}",
                        fiveDayIterations, oneYearIterations);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
        }
        h.succeed();
    }

    private static int convergeUnderConcurrentCurrentQueries(GameTestHelper h, EnvironmentConnectionGameTests.Fixture f,
                                                             RoomAir rooms, BlockPos airPos, long pastTick,
                                                             long currentStart, int maxIterations) throws Exception {
        long current = currentStart;
        boolean sawSplit = false;
        for (int iter = 1; iter <= maxIterations; iter++) {
            current += 20;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(current);
            clearSamples(rooms);

            // 現在時刻照会（毎秒相当）と過去分割再生照会を毎ステップ交互に呼ぶ
            var currentSample = rooms.sample(airPos, current);
            if (!currentSample.confirmed()) {
                sawSplit = true;
                EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 8192);
                clearSamples(rooms);
                currentSample = rooms.sample(airPos, current);
            }
            clearSamples(rooms);
            var pastSample = rooms.sample(airPos, pastTick);
            if (!pastSample.confirmed() || !currentSample.confirmed()) {
                sawSplit = true;
                continue;
            }
            h.assertTrue(sawSplit, "128区間超の分割再生が実際に発生した上で収束すること pastTick=" + pastTick);
            return iter;
        }
        throw new AssertionError("過去分割再生が" + maxIterations + "回以内に収束しない pastTick=" + pastTick + " current=" + current);
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 600, batch = "room_replay_292")
    public static void splitReplayMatchesUncachedAndOracleAcrossLateHeatGeometryDayLengthAndRestore(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            var baseRooms = RoomAir.get(f.level);
            var airPos = f.pos.above();
            f.ready(h, 0, 0);

            var leaseOwner = new UUID(292, 30);
            h.assertTrue(EnvironmentRetention.request(f.level, leaseOwner, 1, airPos, 0, 0, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "保持登録");

            var actual = copy(baseRooms, f, true);
            var reference = copy(baseRooms, f, false);

            UUID breath = new UUID(292, 31);
            UUID furnace = new UUID(292, 32);
            long breathSeq = 0;

            // 1. 4人相当の1200通知＋圧縮
            long now = 0;
            for (int step = 0; step < 300; step++) {
                long next = now + 20;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(next);
                if (next % 600 == 0) f.ready(h, 0, next);
                for (int p = 0; p < 4; p++) {
                    actual.respiration(breath, ++breathSeq, airPos, now, next, 0.004, 0.003, 50.0);
                    reference.respiration(breath, breathSeq, airPos, now, next, 0.004, 0.003, 50.0);
                }
                now = next;
            }

            // 2. 5ゲーム日へ前進し、予算付き分割再生と現在時刻照会の競合下で一致を検証
            now = FIVE_GAME_DAYS;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
            f.ready(h, 0, now);

            long pastTick = 96_000L;
            EnvironmentBudget.activate(f.level);
            try {
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, pastTick, now, 40);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
            now = f.level.getGameTime();
            clearSamples(actual);
            clearSamples(reference);
            var fastPast = readyRoom(f, actual, airPos, pastTick);
            var coldPast = readyRoom(f, reference, airPos, pastTick);
            h.assertTrue(fastPast.equals(coldPast),
                    "分割再生キャッシュ有無で過去照会が一致 actual=" + fastPast + " ref=" + coldPast);

            // 3. 遅延熱通知（未読込から復帰した炉の過去放熱: checkpoint後でinvalidate、checkpoint前でprojectPast+commit）
            actual.respiration(furnace, 1, airPos, 40_000L, 42_000L, 0.1, 0.08, 120_000.0);
            reference.respiration(furnace, 1, airPos, 40_000L, 42_000L, 0.1, 0.08, 120_000.0);
            EnvironmentBudget.activate(f.level);
            try {
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, pastTick, now, 40);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
            now = f.level.getGameTime();
            clearSamples(actual);
            clearSamples(reference);
            var fastAfterLate = readyRoom(f, actual, airPos, now);
            var coldAfterLate = readyRoom(f, reference, airPos, now);
            h.assertTrue(fastAfterLate.equals(coldAfterLate),
                    "遅延熱通知(invalidate)後もキャッシュ有無で一致 actual=" + fastAfterLate + " ref=" + coldAfterLate);

            actual.respiration(furnace, 2, airPos, 1_000L, 2_000L, 0.05, 0.04, 60_000.0);
            reference.respiration(furnace, 2, airPos, 1_000L, 2_000L, 0.05, 0.04, 60_000.0);
            EnvironmentBudget.activate(f.level);
            try {
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, pastTick, now, 40);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
            now = f.level.getGameTime();
            clearSamples(actual);
            clearSamples(reference);
            var fastAfterProject = readyRoom(f, actual, airPos, now);
            var coldAfterProject = readyRoom(f, reference, airPos, now);
            h.assertTrue(fastAfterProject.equals(coldAfterProject),
                    "遅延熱通知(projectPast)後もキャッシュ有無で一致 actual=" + fastAfterProject + " ref=" + coldAfterProject);

            // 4. 日長変更（outsideRevision更新によるreplayCheckpoints失効）
            changeDayLength(f.level, now, 12_000);
            now += 12_000;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
            f.ready(h, 0, now);
            EnvironmentBudget.activate(f.level);
            try {
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, pastTick, now, 40);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
            now = f.level.getGameTime();
            clearSamples(actual);
            clearSamples(reference);
            var fastAfterDayChange = readyRoom(f, actual, airPos, now);
            var coldAfterDayChange = readyRoom(f, reference, airPos, now);
            h.assertTrue(fastAfterDayChange.equals(coldAfterDayChange),
                    "日長変更後もキャッシュ有無で一致 actual=" + fastAfterDayChange + " ref=" + coldAfterDayChange);

            // 5. 構成変更（開口の開放・閉鎖）＋保存復元
            var wallPos = f.pos.offset(2, 1, 0);
            f.level.setBlock(wallPos, Blocks.AIR.defaultBlockState(), 3);
            actual.changed(wallPos);
            reference.changed(wallPos);
            readyRoom(f, actual, airPos, now);
            readyRoom(f, reference, airPos, now);
            now += 600;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
            f.ready(h, 0, now);

            actual = copy(actual, f, true);
            reference = copy(reference, f, false);
            var fastFinal = readyRoom(f, actual, airPos, now);
            var coldFinal = readyRoom(f, reference, airPos, now);
            h.assertTrue(fastFinal.equals(coldFinal),
                    "構成変更・保存復元後もキャッシュ有無で一致 actual=" + fastFinal + " ref=" + coldFinal);

            // 6. 収支一致の最終検査（actualとreferenceのbalance一致）
            var actualBalance = actual.balance().orElseThrow();
            var refBalance = reference.balance().orElseThrow();
            assertAmountClose(h, actualBalance.retained(), refBalance.retained(), 1e-9, "残留量");
            assertAmountClose(h, actualBalance.exchange(), refBalance.exchange(), 1e-9, "交換量");
        }
        h.succeed();
    }

    private static void assertAmountClose(GameTestHelper h, RoomPhysics.Amount a, RoomPhysics.Amount b, double eps, String label) {
        h.assertTrue(Math.abs(a.heatJ() - b.heatJ()) < eps
                        && Math.abs(a.coMol() - b.coMol()) < eps
                        && Math.abs(a.co2Mol() - b.co2Mol()) < eps
                        && Math.abs(a.oxygenMol() - b.oxygenMol()) < eps,
                label + "がキャッシュ有無で一致 actual=" + a + " ref=" + b);
    }
}
