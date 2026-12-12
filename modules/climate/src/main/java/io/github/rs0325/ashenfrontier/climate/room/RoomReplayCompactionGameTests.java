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
import java.util.Optional;
import java.util.UUID;

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RoomReplayCompactionGameTests {
    private static final long FIVE_GAME_DAYS = 5L * 24_000L;
    private static final long ONE_GAME_YEAR = 24L * 24_000L;
    private static final long TWO_AND_HALF_YEARS = 60L * 24_000L;
    private static final RoomPhysics.Air ORACLE_AIR = new RoomPhysics.Air(293.15, 101325, 0, 420e-6, 0.2095, 1.5);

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

    private static void clearReplayState(Object region) throws Exception {
        var clear = RoomAir.class.getDeclaredMethod("clearReplayCheckpoints", region.getClass());
        clear.setAccessible(true);
        clear.invoke(null, region);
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

    private static long focusCursor(Object region) throws Exception {
        var field = region.getClass().getDeclaredField("replayFocusCursor");
        field.setAccessible(true);
        return field.getLong(region);
    }

    private static RoomAir.Outside syntheticOutside(long intervalTicks) {
        return (lvl, pos, from, to) -> {
            var rows = new java.util.ArrayList<RoomAir.Boundary>();
            if (from == to) {
                rows.add(new RoomAir.Boundary(from, to, ORACLE_AIR));
                return Optional.of(rows);
            }
            long cur = from;
            while (cur < to) {
                long next = Math.min(to, ((cur / intervalTicks) + 1) * intervalTicks);
                rows.add(new RoomAir.Boundary(cur, next, ORACLE_AIR));
                cur = next;
            }
            return Optional.of(rows);
        };
    }

    private static void ensureWeatherReady(EnvironmentConnectionGameTests.Fixture f, BlockPos airPos, long tick) throws Exception {
        var provider = EnvironmentProvider.get(f.level);
        var data = EnvironmentProvider.class.getDeclaredMethod("data", BlockPos.class, long.class, long.class);
        data.setAccessible(true);
        for (int n = 0; n < 20_000; n++) {
            var res = (Optional<?>) data.invoke(provider, airPos, tick, tick);
            if (res.isPresent()) return;
            provider.work(Long.MAX_VALUE, 8192);
        }
        throw new IllegalStateException("気象フレーム準備が完了しません tick=" + tick);
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 600, batch = "room_replay_292")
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

            // 3.2ゲーム日超（5ゲーム日）＋EnvironmentBudget有効下で古い保持登録を残したまま再圧縮・保存復元を検証
            tick = FIVE_GAME_DAYS;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(tick);
            f.ready(h, 0, tick);

            EnvironmentBudget.activate(f.level);
            try {
                // 圧縮延期が起きても save/load が LIMIT 超過例外で壊れないこと、再圧縮がアンカーで即完了することを検証
                for (int round = 0; round < 2; round++) {
                    for (int step = 0; step < 300; step++) {
                        long next = tick + 20;
                        ((PrimaryLevelData) f.level.getLevelData()).setGameTime(next);
                        ensureWeatherReady(f, airPos, next);
                        for (int p = 0; p < 4; p++) {
                            double heat = 55.0;
                            double co2 = 0.004;
                            double o2 = 0.005;
                            rooms.respiration(players[p], ++sequences[p], airPos, tick, next, o2, co2, heat);
                            totalHeat += heat;
                            totalCo2 += co2;
                            totalO2 -= o2;
                        }
                        if (step == 260) {
                            // 1024件超過直後に保存・復元しても RoomHistory.restore が例外を投げない
                            var midSave = rooms.save(new CompoundTag(), f.level.registryAccess());
                            h.assertTrue(midSave.getList("emissions", 12).size() <= RoomHistory.LIMIT,
                                    "保存時emissionsはLIMIT以内 size=" + midSave.getList("emissions", 12).size());
                            RoomAir.load(f.level, midSave);
                        }
                        tick = next;
                    }
                    h.assertTrue(rooms.retention().recent() <= RoomHistory.LIMIT,
                            "3.2日超・予算有効下の再圧縮が完了しLIMIT以内 round=" + round + " recent=" + rooms.retention().recent());
                    committedEntry = committed(region);
                    h.assertTrue(committedEntry == null || committedEntry.getKey() <= 0,
                            "3.2日超の再圧縮後も保持登録committed=0を追い越さない committed=" + committedEntry);
                }
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }

            // outside未接続で1024件超過した場合も save/load が壊れないことを確認
            var detached = copy(rooms, f, true);
            detached.outside(null);
            long detachedTick = tick;
            UUID detachedSrc = new UUID(292, 19);
            for (int n = 1; n <= 1100; n++) {
                detached.respiration(detachedSrc, n, airPos, detachedTick, detachedTick, 0, 0, 10.0);
            }
            var detachedSave = detached.save(new CompoundTag(), f.level.registryAccess());
            h.assertTrue(detachedSave.getList("emissions", 12).size() <= RoomHistory.LIMIT,
                    "outside未接続時の保存でもemissionsはLIMIT以内");
            RoomAir.load(f.level, detachedSave);

            // 保持登録を 2,400 へ進めた後の再圧縮境界と収支一致
            h.assertTrue(EnvironmentRetention.request(f.level, foodOwner, 1, airPos, 0, 2_400, 0,
                    EnvironmentRetention.Action.COMMIT).orElse(false), "食品保持を2400へ確定");
            h.assertTrue(EnvironmentRetention.request(f.level, furnaceOwner, 1, airPos, 0, 2_400, 0,
                    EnvironmentRetention.Action.COMMIT).orElse(false), "設備保持を2400へ確定");
            for (int step = 0; step < 300; step++) {
                long next = tick + 20;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(next);
                ensureWeatherReady(f, airPos, next);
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

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 800, batch = "room_replay_292")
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

            // 5ゲーム日（120,000 tick > 3.2日）
            now = FIVE_GAME_DAYS;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
            f.ready(h, 0, now);

            EnvironmentBudget.activate(f.level);
            try {
                var region = activeRegion(rooms, airPos.asLong());
                clearReplayState(region);
                int fiveDayIterations = convergeUnderConcurrentCurrentQueries(h, f, rooms, airPos, 96_000L, now, 40, true);
                h.assertTrue(mapField(region, "checkpoints").size() <= 2,
                        "永続checkpointsは2件以内 size=" + mapField(region, "checkpoints").size());
                h.assertTrue(mapField(region, "replayCheckpoints").size() <= 16,
                        "非永続replayCheckpointsは有界 size=" + mapField(region, "replayCheckpoints").size());

                // 1ゲーム年（576,000 tick）
                now = ONE_GAME_YEAR;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                f.ready(h, 0, now);
                clearReplayState(region);
                int oneYearIterations = convergeUnderConcurrentCurrentQueries(h, f, rooms, airPos, 480_000L, now, 64, true);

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
                convergeUnderConcurrentCurrentQueries(h, f, restored, airPos, 480_000L, f.level.getGameTime(), 64, true);
                var afterRestore = restored.sample(airPos, 480_000L);
                h.assertTrue(afterRestore.confirmed() && afterRestore.equals(beforeRestore),
                        "保存復元後の分割再生結果が一致 before=" + beforeRestore + " after=" + afterRestore);

                // 2.5ゲーム年（1,440,000 tick = 2,400フレーム > 16分割）で上限16追い出しを実際に踏み、
                // 最小キー未満の過去照会・未来照会・現在時刻照会の3者並行でも自己消去ライブロックしないことを検証
                // （RoomAirの分割再生経路自体は実気象と同一のため、2,400フレームの軽量Outsideで高速に全追い出しを踏む）
                var multiYear = copy(rooms, f, true);
                multiYear.outside(syntheticOutside(600L));
                now = TWO_AND_HALF_YEARS;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                var multiRegion = activeRegion(multiYear, airPos.asLong());
                clearReplayState(multiRegion);
                int fillIters = 0;
                for (int iter = 1; iter <= 64; iter++) {
                    fillIters = iter;
                    clearSamples(multiYear);
                    if (multiYear.sample(airPos, 1_350_000L).confirmed()) break;
                }
                var replayMap = mapField(multiRegion, "replayCheckpoints");
                h.assertTrue(replayMap.size() == 16 && (Long) replayMap.firstKey() > 96_000L,
                        "上限16満杯かつ最小キーが96,000超の状態に到達 size=" + replayMap.size() + " min=" + replayMap.firstKey());
                for (int iter = 1; iter <= 64; iter++) {
                    clearSamples(multiYear);
                    if (multiYear.sample(airPos, now).confirmed()) break;
                }

                // 満杯状態から最小キー未満の過去(96,000)と別時間帯(1,400,000)と現在時刻を並行競合させる
                boolean pastDone = false, futureDone = false, pastSawSplit = false;
                int multiIters = 0;
                for (int iter = 1; iter <= 64 && (!pastDone || !futureDone); iter++) {
                    multiIters = iter;
                    now += 20;
                    ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                    clearSamples(multiYear);
                    var cur = multiYear.sample(airPos, now);
                    h.assertTrue(cur.confirmed(), "現在時刻照会は確定を維持");
                    if (!pastDone) {
                        clearSamples(multiYear);
                        var past = multiYear.sample(airPos, 96_000L);
                        if (past.confirmed()) pastDone = true;
                        else pastSawSplit = true;
                    }
                    if (!futureDone) {
                        clearSamples(multiYear);
                        var fut = multiYear.sample(airPos, 1_400_000L);
                        if (fut.confirmed()) futureDone = true;
                    }
                    h.assertTrue(replayMap.size() <= 16, "並行追い出し中もreplayCheckpointsは16件以内");
                }
                h.assertTrue(pastDone && futureDone && pastSawSplit,
                        "上限16満杯・最小キー未満の過去照会でも自己消去ライブロックせず完了 past=" + pastDone + " fut=" + futureDone + " split=" + pastSawSplit);

                LogUtils.getLogger().info("#292 split_replay_converged five_day_iters={} one_year_iters={} fill16_iters={} multi_iters={}",
                        fiveDayIterations, oneYearIterations, fillIters, multiIters);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
        }
        h.succeed();
    }

    private static int convergeUnderConcurrentCurrentQueries(GameTestHelper h, EnvironmentConnectionGameTests.Fixture f,
                                                             RoomAir rooms, BlockPos airPos, long pastTick,
                                                             long currentStart, int maxIterations,
                                                             boolean requirePastSplit) throws Exception {
        long current = currentStart;
        boolean pastSawSplit = false;
        var region = activeRegion(rooms, airPos.asLong());
        for (int iter = 1; iter <= maxIterations; iter++) {
            current += 20;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(current);
            ensureWeatherReady(f, airPos, current);
            clearSamples(rooms);

            // 現在時刻照会（毎秒相当）と過去分割再生照会を毎ステップ交互に呼ぶ
            var currentSample = rooms.sample(airPos, current);
            clearSamples(rooms);
            long beforeCursor = focusCursor(region);
            int beforeSize = mapField(region, "replayCheckpoints").size();
            var pastSample = rooms.sample(airPos, pastTick);
            if (!pastSample.confirmed()) {
                if (focusCursor(region) != beforeCursor || mapField(region, "replayCheckpoints").size() != beforeSize) {
                    pastSawSplit = true;
                } else {
                    // 気象フレームキャッシュが過去区間を追い出していた場合は気象再生ジョブだけ進める
                    EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 1_000_000);
                }
                continue;
            }
            if (!currentSample.confirmed()) {
                EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 1_000_000);
                continue;
            }
            if (requirePastSplit) {
                h.assertTrue(pastSawSplit, "pastSample側で128区間超の分割再生が実際に発生した上で収束すること pastTick=" + pastTick);
            }
            return iter;
        }
        throw new AssertionError("過去分割再生が" + maxIterations + "回以内に収束しない pastTick=" + pastTick + " current=" + current);
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 600, batch = "room_replay_292")
    public static void splitReplayMatchesUncachedAndOracleAcrossLateHeatGeometryDayLengthAndRestore(GameTestHelper h) throws Exception {
        // Part A: 実気象・予算有効下での遅延放熱・日長変更（失効直接検証）・構成変更（開放→閉鎖）・保存復元と replayEnabled 切替一致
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
            readyRoom(f, actual, airPos, now);
            clearReplayState(activeRegion(actual, airPos.asLong()));

            long pastTick = 96_000L;
            EnvironmentBudget.activate(f.level);
            try {
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, pastTick, now, 40, true);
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

            // 3. 遅延熱通知（checkpoint後でinvalidate、checkpoint前でprojectPast+commit）
            actual.respiration(furnace, 1, airPos, 40_000L, 42_000L, 0.1, 0.08, 120_000.0);
            reference.respiration(furnace, 1, airPos, 40_000L, 42_000L, 0.1, 0.08, 120_000.0);
            readyRoom(f, actual, airPos, now);
            clearReplayState(activeRegion(actual, airPos.asLong()));
            EnvironmentBudget.activate(f.level);
            try {
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, pastTick, now, 40, true);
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
            readyRoom(f, actual, airPos, now);
            clearReplayState(activeRegion(actual, airPos.asLong()));
            EnvironmentBudget.activate(f.level);
            try {
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, pastTick, now, 40, true);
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

            // 4. 日長変更（変更時刻以降のreplayCheckpointsが存在する状態からoutsideRevision更新で直接失効を検証）
            long changeTick = now;
            now += FIVE_GAME_DAYS;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
            f.ready(h, 0, now);
            readyRoom(f, actual, airPos, now);
            var actualRegion = activeRegion(actual, airPos.asLong());
            clearReplayState(actualRegion);
            EnvironmentBudget.activate(f.level);
            try {
                // changeTick以降に跨る過去照会で、changeTickより後のreplayCheckpointを生成させる
                long postChangeTarget = changeTick + 96_000L;
                convergeUnderConcurrentCurrentQueries(h, f, actual, airPos, postChangeTarget, now, 40, true);
                var replayMap = mapField(actualRegion, "replayCheckpoints");
                h.assertTrue(!replayMap.isEmpty() && (Long) replayMap.lastKey() > changeTick,
                        "日長変更前にchangeTick以降のreplayCheckpointが存在すること map=" + replayMap.keySet());

                // 日長変更を適用し、直後の照会でreplayCheckpointsが失効することを直接確認
                now = f.level.getGameTime();
                changeDayLength(f.level, now, 12_000);
                now += 12_000;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                ensureWeatherReady(f, airPos, now);
                clearSamples(actual);
                actual.sample(airPos, now);
                h.assertTrue(replayMap.isEmpty(),
                        "outsideRevision更新で古いreplayCheckpointsが直接失効すること size=" + replayMap.size());
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
            clearSamples(actual);
            clearSamples(reference);
            var fastAfterDayChange = readyRoom(f, actual, airPos, now);
            var coldAfterDayChange = readyRoom(f, reference, airPos, now);
            h.assertTrue(fastAfterDayChange.equals(coldAfterDayChange),
                    "日長変更後もキャッシュ有無で一致 actual=" + fastAfterDayChange + " ref=" + coldAfterDayChange);

            // 5. 構成変更（予算有効下で開口の開放→閉鎖と旧室過去照会）＋保存復元
            var wallPos = f.pos.offset(2, 1, 0);
            long beforeOpenTick = now - 600;
            EnvironmentBudget.activate(f.level);
            try {
                f.level.setBlock(wallPos, Blocks.AIR.defaultBlockState(), 3);
                actual.changed(wallPos);
                reference.changed(wallPos);
                var openActual = readyRoom(f, actual, airPos, now);
                var openRef = readyRoom(f, reference, airPos, now);
                assertSampleClose(h, openActual, openRef, 1e-9, "開口開放後");

                now += 600;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                ensureWeatherReady(f, airPos, now);

                f.level.setBlock(wallPos, Blocks.STONE.defaultBlockState(), 3);
                actual.changed(wallPos);
                reference.changed(wallPos);
                var closedActual = readyRoom(f, actual, airPos, now);
                var closedRef = readyRoom(f, reference, airPos, now);
                assertSampleClose(h, closedActual, closedRef, 1e-9, "開口閉鎖後");

                // 旧室の過去照会もキャッシュ有無で一致
                clearSamples(actual);
                clearSamples(reference);
                var retiredActual = readyRoom(f, actual, airPos, beforeOpenTick);
                var retiredRef = readyRoom(f, reference, airPos, beforeOpenTick);
                assertSampleClose(h, retiredActual, retiredRef, 1e-9, "旧室の過去照会");
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }

            now += 600;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
            ensureWeatherReady(f, airPos, now);

            actual = copy(actual, f, true);
            reference = copy(reference, f, false);
            var fastFinal = readyRoom(f, actual, airPos, now);
            var coldFinal = readyRoom(f, reference, airPos, now);
            assertSampleClose(h, fastFinal, coldFinal, 1e-9, "構成変更・保存復元後");

            var actualBalance = actual.balance().orElseThrow();
            var refBalance = reference.balance().orElseThrow();
            assertAmountClose(h, actualBalance.retained(), refBalance.retained(), 1e-9, "残留量");
            assertAmountClose(h, actualBalance.exchange(), refBalance.exchange(), 1e-9, "交換量");
        }

        // Part B: RoomOracle との独立収支比較（保持登録＋1024件超圧縮＋遅延放熱＋構成変更開放→閉鎖＋保存復元）
        verifyIndependentRoomOracleBalance(h);
        h.succeed();
    }

    private static void verifyIndependentRoomOracleBalance(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long start = level.getGameTime();
        var clock = (PrimaryLevelData) level.getLevelData();
        var original = RoomAir.get(level);
        var emptyTag = new CompoundTag();
        emptyTag.putInt("format", 10);
        emptyTag.put("retention", RoomRetentionCodec.save(new RoomRetention()));
        var rooms = RoomAir.load(level, emptyTag);
        level.getDataStorage().set(RoomAir.ID, rooms);
        try {
            var origin = h.absolutePos(new BlockPos(2, 2, 2));
            for (int x = -1; x <= 2; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
                boolean wall = x == -1 || x == 2 || y == -1 || y == 1 || z == -1 || z == 1;
                level.setBlock(origin.offset(x, y, z), (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
            }
            rooms.outside((lvl, pos, from, to) -> {
                var rows = new java.util.ArrayList<RoomAir.Boundary>();
                if (from == to) rows.add(new RoomAir.Boundary(from, to, ORACLE_AIR));
                for (long t = from; t < to; t++) rows.add(new RoomAir.Boundary(t, t + 1, ORACLE_AIR));
                return Optional.of(rows);
            });
            var oracle = new RoomOracle(h, List.of(origin, origin.east()), start);
            var sample = rooms.sample(origin, start);
            for (int n = 0; n < 256 && sample.status() == RoomAir.Status.SCANNING; n++) {
                rooms.work();
                sample = rooms.sample(origin, start);
            }
            h.assertTrue(sample.confirmed(), "RoomOracle検証用の室が確定");
            oracle.record(start);

            var leaseOwner = new UUID(292, 99);
            h.assertTrue(EnvironmentRetention.request(level, leaseOwner, 1, origin, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "RoomOracle検証用の保持登録");

            // 4人同室相当で1,024件超を通知し圧縮を発生させる（保持登録はstartに留めたまま）
            UUID[] players = {new UUID(292, 91), new UUID(292, 92), new UUID(292, 93), new UUID(292, 94)};
            long[] seq = new long[4];
            long now = start;
            for (int step = 0; step < 260; step++) {
                now++;
                clock.setGameTime(now);
                for (int p = 0; p < 4; p++) {
                    double heat = 40.0, co2 = 0.002, o2 = 0.0025;
                    rooms.respiration(players[p], ++seq[p], origin, now - 1, now, o2, co2, heat);
                    oracle.input(now - 1, now, origin.asLong(), new RoomPhysics.Amount(heat, 0, co2, -o2), now);
                }
            }
            h.assertTrue(rooms.retention().recent() <= RoomHistory.LIMIT && rooms.retention().cumulative() > 0,
                    "RoomOracle検証で圧縮が発生");
            var region = activeRegion(rooms, origin.asLong());
            var committedEntry = committed(region);
            h.assertTrue(committedEntry == null || committedEntry.getKey() <= start,
                    "RoomOracle検証でもr.committedが保持登録startを追い越さない");

            // 開口開放→閉鎖と保存復元を挟む（屋根セルを直接空へ開放→閉鎖）
            var vent = origin.offset(1, 1, 0);
            now++;
            clock.setGameTime(now);
            level.setBlock(vent, Blocks.AIR.defaultBlockState(), 3);
            rooms.changed(vent);
            for (int n = 0; n < 256 && !rooms.sample(origin, now).confirmed(); n++) rooms.work();
            oracle.record(now);

            now++;
            clock.setGameTime(now);
            rooms.respiration(players[0], ++seq[0], origin, now - 1, now, 0.0025, 0.002, 50.0);
            oracle.input(now - 1, now, origin.asLong(), new RoomPhysics.Amount(50.0, 0, 0.002, -0.0025), now);

            now++;
            clock.setGameTime(now);
            level.setBlock(vent, Blocks.STONE.defaultBlockState(), 3);
            rooms.changed(vent);
            for (int n = 0; n < 256 && !rooms.sample(origin, now).confirmed(); n++) rooms.work();
            oracle.record(now);

            // 保存復元後に RoomOracle の独立収支と照合
            var saved = rooms.save(new CompoundTag(), level.registryAccess());
            var restored = RoomAir.load(level, saved);
            restored.outside((lvl, pos, from, to) -> {
                var rows = new java.util.ArrayList<RoomAir.Boundary>();
                if (from == to) rows.add(new RoomAir.Boundary(from, to, ORACLE_AIR));
                for (long t = from; t < to; t++) rows.add(new RoomAir.Boundary(t, t + 1, ORACLE_AIR));
                return Optional.of(rows);
            });
            var actual = restored.balance().orElseThrow();
            var expected = oracle.evaluate(now).total();
            assertAmountClose(h, actual.retained(), expected.amount(), 1e-4, "RoomOracle独立残留量");
            assertAmountClose(h, actual.exchange(), expected.exchange(), 1e-4, "RoomOracle独立交換量");
        } finally {
            clock.setGameTime(start);
            level.getDataStorage().set(RoomAir.ID, original);
        }
    }

    private static void assertSampleClose(GameTestHelper h, RoomAir.Sample a, RoomAir.Sample b, double eps, String label) {
        var sa = a.state().orElseThrow();
        var sb = b.state().orElseThrow();
        h.assertTrue(a.status() == b.status() && a.covered() == b.covered() && a.ventilated() == b.ventilated()
                        && a.accuracy() == b.accuracy() && Math.abs(a.volumeM3() - b.volumeM3()) < eps
                        && Math.abs(a.flowM3S() - b.flowM3S()) < eps
                        && Math.abs(sa.temperatureK() - sb.temperatureK()) < eps
                        && Math.abs(sa.co() - sb.co()) < eps
                        && Math.abs(sa.co2() - sb.co2()) < eps
                        && Math.abs(sa.oxygen() - sb.oxygen()) < eps,
                label + "がキャッシュ有無で一致 actual=" + a + " ref=" + b);
    }

    private static void assertAmountClose(GameTestHelper h, RoomPhysics.Amount a, RoomPhysics.Amount b, double eps, String label) {
        h.assertTrue(Math.abs(a.heatJ() - b.heatJ()) < eps
                        && Math.abs(a.coMol() - b.coMol()) < eps
                        && Math.abs(a.co2Mol() - b.co2Mol()) < eps
                        && Math.abs(a.oxygenMol() - b.oxygenMol()) < eps,
                label + "が一致 actual=" + a + " expected=" + b);
    }
}
