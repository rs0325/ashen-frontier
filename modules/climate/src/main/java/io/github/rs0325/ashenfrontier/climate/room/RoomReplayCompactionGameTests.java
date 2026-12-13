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
import java.util.concurrent.atomic.AtomicBoolean;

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

    private static int focusIdle(Object region) throws Exception {
        var field = region.getClass().getDeclaredField("replayFocusIdle");
        field.setAccessible(true);
        return field.getInt(region);
    }

    private static int focusBudget(Object region) throws Exception {
        var field = region.getClass().getDeclaredField("replayFocusBudget");
        field.setAccessible(true);
        return field.getInt(region);
    }

    private static long longField(Object region, String name) throws Exception {
        var field = region.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getLong(region);
    }

    private static int replaySplits(Object region) throws Exception {
        var field = region.getClass().getDeclaredField("replaySplits");
        field.setAccessible(true);
        return field.getInt(region);
    }

    @SuppressWarnings("unchecked")
    private static Map.Entry<Long, ?> compactionAnchor(Object region) throws Exception {
        var field = region.getClass().getDeclaredField("compactionAnchor");
        field.setAccessible(true);
        return (Map.Entry<Long, ?>) field.get(region);
    }

    private static RoomPhysics.Amount snapshotExchange(Object snapshot) throws Exception {
        var method = snapshot.getClass().getDeclaredMethod("exchange");
        method.setAccessible(true);
        return (RoomPhysics.Amount) method.invoke(snapshot);
    }

    private static RoomPhysics.State snapshotState(Object snapshot) throws Exception {
        var method = snapshot.getClass().getDeclaredMethod("state");
        method.setAccessible(true);
        return (RoomPhysics.State) method.invoke(snapshot);
    }

    private static long historyCheckpoint(RoomAir rooms) throws Exception {
        var historyField = RoomAir.class.getDeclaredField("history");
        historyField.setAccessible(true);
        var history = historyField.get(rooms);
        var checkpoint = history.getClass().getDeclaredMethod("checkpoint");
        checkpoint.setAccessible(true);
        return (long) checkpoint.invoke(history);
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

    private static BlockPos regionAnchorPos(Object region) throws Exception {
        var cells = region.getClass().getDeclaredField("cells");
        cells.setAccessible(true);
        return BlockPos.of(((long[]) cells.get(region))[0]);
    }

    private static void ensureWeatherReady(EnvironmentConnectionGameTests.Fixture f, BlockPos airPos, long tick) throws Exception {
        ensureWeatherRange(f, airPos, tick, tick);
    }

    private static void ensureWeatherRange(EnvironmentConnectionGameTests.Fixture f, BlockPos airPos, long from, long to) throws Exception {
        var provider = EnvironmentProvider.get(f.level);
        var data = EnvironmentProvider.class.getDeclaredMethod("data", BlockPos.class, long.class, long.class);
        data.setAccessible(true);
        for (int n = 0; n < 20_000; n++) {
            var res = (Optional<?>) data.invoke(provider, airPos, from, to);
            if (res.isPresent()) return;
            provider.work(Long.MAX_VALUE, 8192);
        }
        throw new IllegalStateException("気象フレーム準備が完了しません range=" + from + ".." + to);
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
                    double heat = step < 60 ? 2_000.0 : 0.0;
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

            // 5ゲーム日へ前進し、r.checkpointsをnow付近へ進めてcutを追い出した状態で save/load しても
            // compactionAnchor と中間時刻・現在時刻の状態および retained/exchange 内訳が変わらないことを検証
            long firstCut = historyCheckpoint(rooms);
            tick = FIVE_GAME_DAYS;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(tick);
            f.ready(h, 0, tick);
            var beforeNowSample = readyRoom(f, rooms, airPos, tick);
            h.assertTrue((Long) mapField(region, "checkpoints").firstKey() > firstCut,
                    "現在時刻照会でr.checkpointsがfirstCutより先へ進んでいること firstKey=" + mapField(region, "checkpoints").firstKey() + " cut=" + firstCut);
            long midTick = firstCut + 600L;
            clearSamples(rooms);
            var beforeMidSample = readyRoom(f, rooms, airPos, midTick);
            var beforeBalance = rooms.balance().orElseThrow();

            var anchorSaved = rooms.save(new CompoundTag(), f.level.registryAccess());
            var anchorRestored = RoomAir.load(f.level, anchorSaved);
            var outsideField = RoomAir.class.getDeclaredField("outside");
            outsideField.setAccessible(true);
            var revisionField = RoomAir.class.getDeclaredField("outsideRevision");
            revisionField.setAccessible(true);
            anchorRestored.outside((RoomAir.Outside) outsideField.get(rooms),
                    (java.util.function.LongSupplier) revisionField.get(rooms));
            var anchorRestoredRegion = activeRegion(anchorRestored, airPos.asLong());
            h.assertTrue(mapField(anchorRestoredRegion, "checkpoints").size() <= 2,
                    "復元後の永続checkpointsは2件以内");
            var restoredAnchor = compactionAnchor(anchorRestoredRegion);
            h.assertTrue(restoredAnchor != null && restoredAnchor.getKey() == firstCut,
                    "save/load+outside接続後もcompactionAnchorがfirstCutに復元されること anchor=" + restoredAnchor + " cut=" + firstCut);
            var afterMidSample = readyRoom(f, anchorRestored, airPos, midTick);
            var afterNowSample = readyRoom(f, anchorRestored, airPos, tick);
            var afterBalance = anchorRestored.balance().orElseThrow();
            assertSampleClose(h, afterMidSample, beforeMidSample, 1e-9, "save/load前後の中間時刻状態");
            assertSampleClose(h, afterNowSample, beforeNowSample, 1e-9, "save/load前後の現在時刻状態");
            assertAmountClose(h, afterBalance.retained(), beforeBalance.retained(), 1e-9, "save/load前後の残留量");
            assertAmountClose(h, afterBalance.exchange(), beforeBalance.exchange(), 1e-9, "save/load前後の交換量");

            // 3.2ゲーム日超＋EnvironmentBudget有効下で、実際に recent > LIMIT の圧縮延期状態を作ってから save/load を検証
            // まず FIVE_GAME_DAYS 付近で1回圧縮を起こし、旧tick[0..6000]のrecentをすべて排出してアンカーを FIVE_GAME_DAYS 付近へ進める
            while (historyCheckpoint(rooms) < FIVE_GAME_DAYS) {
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
                tick = next;
            }
            // さらに 4 ゲーム日（> 3.2日 = 128フレーム）先へ進め、未照会のまま（r.checkpoints を進めず）
            // 屋外履歴だけ準備した状態で、新cutが前回アンカーから128フレーム超となる条件で budget 分割延期を確実に踏む
            var regionPos = regionAnchorPos(region);
            long anchorBeforeGap = historyCheckpoint(rooms);
            tick += 4L * 24_000L;
            ((PrimaryLevelData) f.level.getLevelData()).setGameTime(tick);
            ensureWeatherRange(f, regionPos, anchorBeforeGap, tick);
            ensureWeatherReady(f, airPos, tick);
            clearReplayState(region);
            EnvironmentBudget.activate(f.level);
            try {
                boolean sawDeferredOverLimit = false;
                for (int step = 0; step < 400 && !sawDeferredOverLimit; step++) {
                    long next = tick + 20;
                    ((PrimaryLevelData) f.level.getLevelData()).setGameTime(next);
                    ensureWeatherReady(f, regionPos, next);
                    ensureWeatherReady(f, airPos, next);
                    for (int p = 0; p < 4; p++) {
                        double heat = 55.0;
                        double co2 = 0.004;
                        double o2 = 0.005;
                        rooms.respiration(players[p], ++sequences[p], airPos, tick, next, o2, co2, heat);
                        totalHeat += heat;
                        totalCo2 += co2;
                        totalO2 -= o2;
                        if (rooms.retention().recent() > RoomHistory.LIMIT) {
                            sawDeferredOverLimit = true;
                            break;
                        }
                    }
                    tick = next;
                }
                h.assertTrue(sawDeferredOverLimit && rooms.retention().recent() > RoomHistory.LIMIT,
                        "3.2日超・予算有効下の再圧縮で実際にrecent>LIMITの延期状態を踏むこと recent=" + rooms.retention().recent());

                // 延期状態の直前に参照バランスを取得し、延期状態で save/load しても例外にならず状態が不変であることを検証
                EnvironmentBudget.deactivate(f.level);
                ensureWeatherRange(f, regionPos, historyCheckpoint(rooms), tick);
                var preDeferredSaveBalance = rooms.balance().orElseThrow();
                var preDeferredSaveSample = readyRoom(f, rooms, airPos, tick);
                EnvironmentBudget.activate(f.level);

                var midSave = rooms.save(new CompoundTag(), f.level.registryAccess());
                h.assertTrue(midSave.getList("emissions", 12).size() <= RoomHistory.LIMIT,
                        "延期状態の保存時emissionsはLIMIT以内 size=" + midSave.getList("emissions", 12).size());
                var midRestored = RoomAir.load(f.level, midSave);
                midRestored.outside((RoomAir.Outside) outsideField.get(rooms),
                        (java.util.function.LongSupplier) revisionField.get(rooms));
                EnvironmentBudget.deactivate(f.level);
                ensureWeatherRange(f, regionPos, historyCheckpoint(midRestored), tick);
                var postDeferredSaveBalance = midRestored.balance().orElseThrow();
                var postDeferredSaveSample = readyRoom(f, midRestored, airPos, tick);
                assertSampleClose(h, postDeferredSaveSample, preDeferredSaveSample, 1e-6, "延期圧縮save/load前後の現在時刻状態");
                assertAmountClose(h, postDeferredSaveBalance.retained(), preDeferredSaveBalance.retained(), 1e-4, "延期圧縮save/load前後の残留量");
                assertAmountClose(h, postDeferredSaveBalance.exchange(), preDeferredSaveBalance.exchange(), 1e-4, "延期圧縮save/load前後の交換量");
                committedEntry = committed(region);
                h.assertTrue(committedEntry == null || committedEntry.getKey() <= 0,
                        "3.2日超の再圧縮後も保持登録committed=0を追い越さない committed=" + committedEntry);
                EnvironmentBudget.activate(f.level);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }

            // outside未接続で1024件超過した場合も履歴が無制限に伸びず save/load・再接続後の収支が保たれることを確認
            var detached = copy(rooms, f, true);
            readyRoom(f, rooms, airPos, tick);
            var detachedBefore = rooms.balance().orElseThrow();
            double detachedAddedHeat = 0;
            detached.outside(null);
            long detachedTick = tick;
            UUID detachedSrc = new UUID(292, 19);
            for (int n = 1; n <= 1100; n++) {
                detached.respiration(detachedSrc, n, airPos, detachedTick, detachedTick, 0, 0, 10.0);
                detachedAddedHeat += 10.0;
                h.assertTrue(detached.retention().recent() <= RoomHistory.LIMIT,
                        "outside未接続時もrecentがLIMITを超えて無制限に伸びない n=" + n + " recent=" + detached.retention().recent());
            }
            var detachedSave = detached.save(new CompoundTag(), f.level.registryAccess());
            h.assertTrue(detachedSave.getList("emissions", 12).size() <= RoomHistory.LIMIT,
                    "outside未接続時の保存でもemissionsはLIMIT以内");
            var detachedRestored = RoomAir.load(f.level, detachedSave);
            detachedRestored.outside((RoomAir.Outside) outsideField.get(rooms),
                    (java.util.function.LongSupplier) revisionField.get(rooms));
            readyRoom(f, detachedRestored, airPos, tick);
            var detachedAfter = detachedRestored.balance().orElseThrow();
            double expectedDetachedTotalHeat = detachedBefore.retained().heatJ() + detachedBefore.exchange().heatJ() + detachedAddedHeat;
            double actualDetachedTotalHeat = detachedAfter.retained().heatJ() + detachedAfter.exchange().heatJ();
            h.assertTrue(Math.abs(actualDetachedTotalHeat - expectedDetachedTotalHeat) < 1e-3,
                    "outside未接続保存・再接続後も総熱収支が保存される actual=" + actualDetachedTotalHeat + " expected=" + expectedDetachedTotalHeat);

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
        // 1室の境界欠落で他室の状態（温度・ガス・retained/exchange）を巻き添えにしないことと、履歴の無制限膨張防止を検証
        verifyMultiRoomCompactionIsolation(h);
        // 3.2日超・予算有効下で初回分割カーソルより前への遅延通知が連打されても2*LIMITで圧縮完了し再分割を繰り返さないことを検証
        verifyLateBurstCompactionBoundAndNoResplit(h);
        // 新室（cut <= r.from）および replayFrom < cut < r.from の室で保持登録境界を追い越して commit しないことを検証
        verifyRetentionFrontierOnNewAndFlattenedRooms(h);
        h.succeed();
    }

    private static void verifyMultiRoomCompactionIsolation(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long start = level.getGameTime();
        var clock = (PrimaryLevelData) level.getLevelData();
        var original = RoomAir.get(level);
        var originA = h.absolutePos(new BlockPos(2, 2, 2));
        var originB = h.absolutePos(new BlockPos(7, 2, 2));
        var originC = h.absolutePos(new BlockPos(12, 2, 2));
        try {
            buildVentedBox(level, originA);
            buildVentedBox(level, originB);
            buildVentedBox(level, originC);

            var emptyTag = new CompoundTag();
            emptyTag.putInt("format", 10);
            emptyTag.put("retention", RoomRetentionCodec.save(new RoomRetention()));
            var rooms = RoomAir.load(level, emptyTag);
            var refRooms = RoomAir.load(level, emptyTag);
            level.getDataStorage().set(RoomAir.ID, rooms);

            var blockRoomB = new AtomicBoolean(false);
            RoomAir.Outside selective = (lvl, pos, from, to) -> {
                if (blockRoomB.get() && pos.getX() >= originB.getX() - 1 && pos.getX() <= originB.getX() + 2) {
                    return Optional.empty();
                }
                return syntheticOutside(1L).intervals(lvl, pos, from, to);
            };
            rooms.outside(selective);
            refRooms.outside(syntheticOutside(1L));

            for (var pos : List.of(originA, originB, originC)) {
                for (int n = 0; n < 256 && !rooms.sample(pos, start).confirmed(); n++) rooms.work();
                for (int n = 0; n < 256 && !refRooms.sample(pos, start).confirmed(); n++) refRooms.work();
                h.assertTrue(rooms.sample(pos, start).confirmed() && refRooms.sample(pos, start).confirmed(),
                        "複数室分離検証用の室が確定 pos=" + pos);
            }
            // Room A と Room B に保持登録（start）を置き、r.committed を進めない状態にする
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 401), 1, originA, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "RoomA保持登録");
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 402), 1, originB, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "RoomB保持登録");
            // refRooms にも同じ保持登録を直接入れる
            level.getDataStorage().set(RoomAir.ID, refRooms);
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 401), 1, originA, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "RefRoomA保持登録");
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 402), 1, originB, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "RefRoomB保持登録");
            level.getDataStorage().set(RoomAir.ID, rooms);

            UUID[] srcA = {new UUID(292, 411), new UUID(292, 412), new UUID(292, 413), new UUID(292, 414)};
            UUID srcB = new UUID(292, 415);
            long[] seqA = new long[4];
            long seqB = 0;
            long now = start;

            // Room B に少量通知（history に載せる）、Room A に強い不均一熱量（前半高熱・後半0）を 1020 件まで投入
            for (int step = 0; step < 254; step++) {
                now++;
                clock.setGameTime(now);
                if (step < 4) {
                    rooms.respiration(srcB, ++seqB, originB, now - 1, now, 0.002, 0.002, 100.0);
                    refRooms.respiration(srcB, seqB, originB, now - 1, now, 0.002, 0.002, 100.0);
                }
                for (int p = 0; p < 4; p++) {
                    double heat = step < 60 ? 1_500.0 : 0.0;
                    rooms.respiration(srcA[p], ++seqA[p], originA, now - 1, now, 0.0025, 0.002, heat);
                    refRooms.respiration(srcA[p], seqA[p], originA, now - 1, now, 0.0025, 0.002, heat);
                }
            }
            // Room C（無関係室）の checkpoint を作っておく
            h.assertTrue(rooms.sample(originC, now).confirmed(), "RoomCの現在状態確定");
            var regionC = activeRegion(rooms, originC.asLong());
            h.assertTrue(!mapField(regionC, "checkpoints").isEmpty(), "RoomCにcheckpointがある");

            // Room B の屋外境界だけ欠落させた状態で LIMIT 超過→強制保存圧縮を発火
            blockRoomB.set(true);
            for (int step = 0; step < 5; step++) {
                now++;
                clock.setGameTime(now);
                for (int p = 0; p < 4; p++) {
                    rooms.respiration(srcA[p], ++seqA[p], originA, now - 1, now, 0.0025, 0.002, 0.0);
                    refRooms.respiration(srcA[p], seqA[p], originA, now - 1, now, 0.0025, 0.002, 0.0);
                }
            }
            h.assertTrue(rooms.retention().recent() > RoomHistory.LIMIT,
                    "RoomB境界欠落により圧縮が一時延期されていること recent=" + rooms.retention().recent());

            // save() で強制圧縮しても Room A の状態・retained/exchange・compactionAnchor と Room C の checkpoints が巻き添えで壊れない
            var saved = rooms.save(new CompoundTag(), level.registryAccess());
            h.assertTrue(saved.getList("emissions", 12).size() <= RoomHistory.LIMIT,
                    "強制圧縮後の保存emissionsはLIMIT以内 size=" + saved.getList("emissions", 12).size());
            h.assertTrue(!mapField(regionC, "checkpoints").isEmpty(),
                    "無関係なRoomCのcheckpointsがRoomB境界欠落で消去されないこと");

            var restored = RoomAir.load(level, saved);
            restored.outside(selective);
            long cut = historyCheckpoint(restored);
            var restoredRegionA = activeRegion(restored, originA.asLong());
            var refRegionA = activeRegion(refRooms, originA.asLong());
            var restoredAnchorA = compactionAnchor(restoredRegionA);
            var refAnchorA = compactionAnchor(refRegionA);
            h.assertTrue(restoredAnchorA != null && refAnchorA != null && restoredAnchorA.getKey().equals(refAnchorA.getKey()),
                    "RoomB境界欠落時でもRoomAのcompactionAnchorが保存復元される restored=" + restoredAnchorA + " ref=" + refAnchorA);
            assertAmountClose(h, snapshotExchange(restoredAnchorA.getValue()), snapshotExchange(refAnchorA.getValue()), 1e-6,
                    "RoomAのcompactionAnchor交換量");
            var restoredAnchorState = snapshotState(restoredAnchorA.getValue());
            var refAnchorState = snapshotState(refAnchorA.getValue());
            h.assertTrue(Math.abs(restoredAnchorState.temperatureK() - refAnchorState.temperatureK()) < 1e-6
                            && Math.abs(restoredAnchorState.co2() - refAnchorState.co2()) < 1e-9
                            && Math.abs(restoredAnchorState.oxygen() - refAnchorState.oxygen()) < 1e-9,
                    "RoomAのcompactionAnchor温度・ガスが参照と一致");

            long midTickA = cut + 10;
            assertSampleClose(h, restored.sample(originA, midTickA), refRooms.sample(originA, midTickA), 1e-6,
                    "RoomB境界欠落・強制保存圧縮後のRoomA中間時刻状態");
            assertSampleClose(h, restored.sample(originA, now), refRooms.sample(originA, now), 1e-6,
                    "RoomB境界欠落・強制保存圧縮後のRoomA現在時刻状態");

            // save() を呼ばずに Room B 境界欠落のまま大量通知を続けても履歴が無制限に膨張しないこと
            for (int step = 0; step < 650; step++) {
                now++;
                clock.setGameTime(now);
                for (int p = 0; p < 4; p++) {
                    restored.respiration(srcA[p], ++seqA[p], originA, now - 1, now, 0.0025, 0.002, 10.0);
                    refRooms.respiration(srcA[p], seqA[p], originA, now - 1, now, 0.0025, 0.002, 10.0);
                }
                h.assertTrue(restored.retention().recent() <= RoomHistory.LIMIT * 2,
                        "境界欠落継続中でもrecentは2*LIMITを超えず無制限膨張しない recent=" + restored.retention().recent());
            }
            assertSampleClose(h, restored.sample(originA, now), refRooms.sample(originA, now), 1e-6,
                    "境界欠落継続・上限圧縮後もRoomAの状態が参照と一致");
        } finally {
            clearBox(level, originA);
            clearBox(level, originB);
            clearBox(level, originC);
            clock.setGameTime(start);
            level.getDataStorage().set(RoomAir.ID, original);
        }
    }

    private static void verifyLateBurstCompactionBoundAndNoResplit(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long start = level.getGameTime();
        var clock = (PrimaryLevelData) level.getLevelData();
        var original = RoomAir.get(level);
        var origin = h.absolutePos(new BlockPos(2, 2, 2));
        try {
            buildVentedBox(level, origin);
            var emptyTag = new CompoundTag();
            emptyTag.putInt("format", 10);
            emptyTag.put("retention", RoomRetentionCodec.save(new RoomRetention()));
            var rooms = RoomAir.load(level, emptyTag);
            level.getDataStorage().set(RoomAir.ID, rooms);
            rooms.outside(syntheticOutside(600L));
            for (int n = 0; n < 256 && !rooms.sample(origin, start).confirmed(); n++) rooms.work();
            h.assertTrue(rooms.sample(origin, start).confirmed(), "遅延連打検証用の室が確定");
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 501), 1, origin, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "遅延連打検証用の保持登録");

            var region = activeRegion(rooms, origin.asLong());
            mapField(region, "checkpoints").clear();
            clearReplayState(region);

            // 3.2日超（120,000 tick 先）へ 1,020 件投入し、未照会のまま初回分割カーソル（start+76,800付近）より前の遅延通知を連打
            UUID[] players = {new UUID(292, 511), new UUID(292, 512), new UUID(292, 513), new UUID(292, 514)};
            long[] seq = new long[4];
            double totalHeat = 0;
            long futureBase = start + 120_000L;
            long now = futureBase;
            for (int step = 0; step < 255; step++) {
                long next = now + 20;
                clock.setGameTime(next);
                for (int p = 0; p < 4; p++) {
                    rooms.respiration(players[p], ++seq[p], origin, now, next, 0.002, 0.002, 40.0);
                    totalHeat += 40.0;
                }
                now = next;
            }
            h.assertTrue(rooms.retention().recent() == 1020, "遅延連打前のrecent=1020 actual=" + rooms.retention().recent());

            UUID furnace = new UUID(292, 515);
            long furnaceSeq = 0;
            int splitsBefore = replaySplits(region);
            boolean sawForcedCompactionToLimit = false;
            EnvironmentBudget.activate(level);
            try {
                // 初回分割カーソル（start + 76,800付近）より前の [start+100 .. start+21,300] へ 1,060 件連続投入
                for (int k = 0; k < 1060; k++) {
                    long a = start + 100L + k * 20L;
                    rooms.respiration(furnace, ++furnaceSeq, origin, a, a + 20L, 0.001, 0.001, 25.0);
                    totalHeat += 25.0;
                    var ret = rooms.retention();
                    h.assertTrue(ret.recent() <= RoomHistory.LIMIT * 2,
                            "遅延通知連打下でもrecentが2*LIMITを超えない k=" + k + " recent=" + ret.recent());
                    if (ret.cumulative() > 0 && ret.recent() <= RoomHistory.LIMIT) {
                        sawForcedCompactionToLimit = true;
                    }
                }
            } finally {
                EnvironmentBudget.deactivate(level);
            }
            int splitsDuringBurst = replaySplits(region) - splitsBefore;
            h.assertTrue(sawForcedCompactionToLimit && rooms.retention().cumulative() > 0
                            && rooms.retention().recent() <= RoomHistory.LIMIT * 2,
                    "2*LIMIT到達時に圧縮が完了してLIMIT以内へ戻る saw=" + sawForcedCompactionToLimit
                            + " recent=" + rooms.retention().recent() + " cumulative=" + rooms.retention().cumulative());
            h.assertTrue(splitsDuringBurst > 0 && splitsDuringBurst <= 4,
                    "同じbaseからの再分割を連打せず初回分割のみで抑止される splits=" + splitsDuringBurst);
            var committedEntry = committed(region);
            h.assertTrue(committedEntry == null || committedEntry.getKey() <= start,
                    "遅延連打圧縮後も保持登録startを追い越さない committed=" + committedEntry);
            var balance = rooms.balance().orElseThrow();
            double actualHeat = balance.retained().heatJ() + balance.exchange().heatJ();
            h.assertTrue(Math.abs(actualHeat - totalHeat) < 1e-3,
                    "遅延連打圧縮後も総熱収支が一致 actual=" + actualHeat + " expected=" + totalHeat);
        } finally {
            clearBox(level, origin);
            clock.setGameTime(start);
            level.getDataStorage().set(RoomAir.ID, original);
        }
    }

    private static void verifyRetentionFrontierOnNewAndFlattenedRooms(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long start = level.getGameTime();
        var clock = (PrimaryLevelData) level.getLevelData();
        var original = RoomAir.get(level);
        var origin = h.absolutePos(new BlockPos(2, 2, 2));
        var originB = h.absolutePos(new BlockPos(7, 2, 2));
        try {
            // (A) 構成変更で生成された新室に対して cut <= r.from の圧縮が起きても保持登録 start を追い越して commit しない
            buildVentedBox(level, origin);
            var vent = origin.offset(1, 1, 0);
            var emptyTag = new CompoundTag();
            emptyTag.putInt("format", 10);
            emptyTag.put("retention", RoomRetentionCodec.save(new RoomRetention()));
            var rooms = RoomAir.load(level, emptyTag);
            level.getDataStorage().set(RoomAir.ID, rooms);
            rooms.outside(syntheticOutside(1L));
            for (int n = 0; n < 256 && !rooms.sample(origin, start).confirmed(); n++) rooms.work();
            h.assertTrue(rooms.sample(origin, start).confirmed(), "新室保持境界検証用の初期室が確定");
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 601), 1, origin, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "初期室への保持登録");

            UUID[] src = {new UUID(292, 611), new UUID(292, 612), new UUID(292, 613), new UUID(292, 614)};
            long[] seq = new long[4];
            long now = start;
            // 480 件を newRoomFrom 未満へ、520 件を [newRoomFrom-1, newRoomFrom] へ投入（計 1,000 件）
            for (int step = 0; step < 120; step++) {
                now++;
                clock.setGameTime(now);
                for (int p = 0; p < 4; p++) {
                    rooms.respiration(src[p], ++seq[p], origin, now - 1, now, 0.002, 0.002, 30.0);
                }
            }
            now++;
            clock.setGameTime(now);
            long newRoomFrom = now;
            UUID preBurst = new UUID(292, 615);
            for (int k = 1; k <= 520; k++) {
                rooms.respiration(preBurst, k, origin, newRoomFrom - 1, newRoomFrom, 0.001, 0.001, 10.0);
            }
            // now = newRoomFrom で開口を閉鎖し新室 r2（r2.from = newRoomFrom）を生成
            level.setBlock(vent, Blocks.STONE.defaultBlockState(), 3);
            rooms.changed(vent);
            for (int n = 0; n < 256 && !rooms.sample(origin, now).confirmed(); n++) rooms.work();
            var region2 = activeRegion(rooms, origin.asLong());
            h.assertTrue(longField(region2, "from") == newRoomFrom, "新室のfromが構成変更時刻と一致");

            // r2 へ [newRoomFrom, newRoomFrom+1] の通知を 30 件入れると 513 番目の to がちょうど newRoomFrom == r2.from になる
            now++;
            clock.setGameTime(now);
            UUID postBurst = new UUID(292, 616);
            for (int k = 1; k <= 30; k++) {
                rooms.respiration(postBurst, k, origin, newRoomFrom, now, 0.001, 0.001, 10.0);
            }
            h.assertTrue(historyCheckpoint(rooms) == newRoomFrom,
                    "圧縮境界がr2.fromに到達 cut=" + historyCheckpoint(rooms) + " r2.from=" + newRoomFrom);
            h.assertTrue(committed(region2) == null,
                    "cut==r2.fromの圧縮でも保持登録startより先へr2.committedを進めない committed=" + committed(region2));
            var anchor2 = compactionAnchor(region2);
            h.assertTrue(anchor2 != null && anchor2.getKey() == newRoomFrom,
                    "cut==r2.fromの圧縮ではr2.compactionAnchorが設定される anchor=" + anchor2);
            // その後 now を進めて r2 の区間へ追加入力しても committed=now へ進まない
            now += 10;
            clock.setGameTime(now);
            rooms.respiration(postBurst, 31, origin, newRoomFrom, newRoomFrom + 1, 0.001, 0.001, 15.0);
            h.assertTrue(committed(region2) == null,
                    "r2への追加入力でもr2.committedがnowへ進まない committed=" + committed(region2));

            // (B) replayFrom < cut < r.from の室で保持登録 start より先へ commit せず r.from の compactionAnchor を保存復元できる
            clearBox(level, origin);
            buildVentedBox(level, originB);
            var rooms2 = RoomAir.load(level, emptyTag);
            level.getDataStorage().set(RoomAir.ID, rooms2);
            rooms2.outside(syntheticOutside(1L));
            clock.setGameTime(start);
            // origin は最初は屋外として観測・保持登録し、originB は室内として登録
            h.assertTrue(rooms2.sample(origin, start).confirmed(), "originを屋外として初期観測");
            for (int n = 0; n < 256 && !rooms2.sample(originB, start).confirmed(); n++) rooms2.work();
            h.assertTrue(rooms2.sample(originB, start).confirmed(), "originBの室が確定");
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 621), 1, origin, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "originの保持登録(start)");
            h.assertTrue(EnvironmentRetention.request(level, new UUID(292, 622), 1, originB, start, start, 0,
                    EnvironmentRetention.Action.RETAIN).orElse(false), "originBの保持登録(start)");

            // originB へ 1,030 件投入して 1 回目圧縮を起こした後、origin の累積履歴（from=start）がある状態で新室(r.from > cut)を構築
            UUID srcB = new UUID(292, 624);
            long seqB = 0;
            long t2 = start;
            for (int k = 0; k < 1030; k++) {
                t2++;
                clock.setGameTime(t2);
                rooms2.respiration(srcB, ++seqB, originB, t2 - 1, t2, 0.001, 0.001, 20.0);
            }
            long cut1 = historyCheckpoint(rooms2);
            var historyField = RoomAir.class.getDeclaredField("history");
            historyField.setAccessible(true);
            var historyObj = (RoomHistory) historyField.get(rooms2);
            historyObj.add(new RoomHistory.Entry(origin.asLong(), start, cut1, new RoomPhysics.Amount(500.0, 0, 0.01, -0.01)));

            long buildTick = t2 + 500L;
            clock.setGameTime(buildTick);
            buildVentedBox(level, origin);
            rooms2.changed(origin);
            for (int n = 0; n < 256 && !rooms2.sample(origin, buildTick).confirmed(); n++) rooms2.work();
            var inheritedRegion = activeRegion(rooms2, origin.asLong());
            h.assertTrue(longField(inheritedRegion, "replayFrom") == start && longField(inheritedRegion, "from") == buildTick,
                    "replayFrom < from の室が生成される replayFrom=" + longField(inheritedRegion, "replayFrom") + " from=" + longField(inheritedRegion, "from"));
            h.assertTrue(committed(inheritedRegion) == null, "新室の初期committedはnull");

            // buildTick より前の tick 帯（t2+1..t2+200 < buildTick）を含む再圧縮（cut2 < buildTick）を起こす
            long tComp = t2;
            for (int k = 0; k < 600; k++) {
                tComp = Math.min(buildTick - 10, tComp + 1);
                rooms2.respiration(srcB, ++seqB, originB, tComp - 1, tComp, 0.001, 0.001, 20.0);
            }
            long cut2 = historyCheckpoint(rooms2);
            h.assertTrue(longField(inheritedRegion, "replayFrom") < cut2 && cut2 < longField(inheritedRegion, "from"),
                    "replayFrom < cut2 < r.from の圧縮条件が成立 replayFrom=" + longField(inheritedRegion, "replayFrom")
                            + " cut2=" + cut2 + " from=" + longField(inheritedRegion, "from"));
            h.assertTrue(committed(inheritedRegion) == null,
                    "replayFrom < cut < r.from 圧縮でも保持登録startより先へcommittedを進めない committed=" + committed(inheritedRegion));
            var anchorFrom = compactionAnchor(inheritedRegion);
            h.assertTrue(anchorFrom != null && anchorFrom.getKey() == buildTick,
                    "replayFrom < cut < r.from の室にr.fromのcompactionAnchorが設定される anchor=" + anchorFrom + " from=" + buildTick);

            // save/load + outside接続後も r.from の compactionAnchor と状態が復元される
            var beforeInherited = rooms2.sample(origin, buildTick);
            var saved2 = rooms2.save(new CompoundTag(), level.registryAccess());
            var restored2 = RoomAir.load(level, saved2);
            restored2.outside(syntheticOutside(1L));
            var restoredInherited = activeRegion(restored2, origin.asLong());
            var restoredAnchorFrom = compactionAnchor(restoredInherited);
            h.assertTrue(restoredAnchorFrom != null && restoredAnchorFrom.getKey() == buildTick,
                    "save/load後もr.fromのcompactionAnchorが復元される anchor=" + restoredAnchorFrom);
            assertSampleClose(h, restored2.sample(origin, buildTick), beforeInherited, 1e-9,
                    "replayFrom < cut < r.from 室のsave/load前後状態");
        } finally {
            clearBox(level, origin);
            clearBox(level, originB);
            clock.setGameTime(start);
            level.getDataStorage().set(RoomAir.ID, original);
        }
    }

    private static void buildVentedBox(ServerLevel level, BlockPos origin) {
        for (int x = -1; x <= 2; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
            boolean wall = x == -1 || x == 2 || y == -1 || y == 1 || z == -1 || z == 1;
            level.setBlock(origin.offset(x, y, z), (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
        }
        level.setBlock(origin.offset(1, 1, 0), Blocks.AIR.defaultBlockState(), 3);
    }

    private static void clearBox(ServerLevel level, BlockPos origin) {
        for (int x = -1; x <= 2; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
            level.setBlock(origin.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
        }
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

                // (1) 前進する now が分割再生で完了した際にフォーカスがゾンビ化しないことを検証
                mapField(multiRegion, "checkpoints").clear();
                clearReplayState(multiRegion);
                now = TWO_AND_HALF_YEARS;
                boolean nowSawSplit = false, nowDone = false;
                for (int iter = 1; iter <= 64; iter++) {
                    now += 20;
                    ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                    clearSamples(multiYear);
                    int beforeSplits = replaySplits(multiRegion);
                    if (multiYear.sample(airPos, now).confirmed()) {
                        nowDone = true;
                        break;
                    }
                    if (replaySplits(multiRegion) > beforeSplits) nowSawSplit = true;
                }
                h.assertTrue(nowDone && nowSawSplit && focusCursor(multiRegion) == -1L,
                        "前進するnowの分割完了後にフォーカスがゾンビ化しない done=" + nowDone + " split=" + nowSawSplit + " focus=" + focusCursor(multiRegion));

                // (2) base == tick 早期 return でフォーカスがゾンビ化しないことを検証
                clearReplayState(multiRegion);
                int stepsToExact = 0;
                while (focusCursor(multiRegion) < 120_000L && stepsToExact < 16) {
                    clearSamples(multiYear);
                    h.assertTrue(!multiYear.sample(airPos, 500_000L).confirmed(), "128フレーム超の分割境界を計測(" + (stepsToExact + 1) + "回目)");
                    stepsToExact++;
                }
                long exactTarget = focusCursor(multiRegion);
                h.assertTrue(stepsToExact >= 2 && exactTarget >= 120_000L && exactTarget < 500_000L,
                        "128フレーム超の正確な分割境界を取得 steps=" + stepsToExact + " target=" + exactTarget);
                clearReplayState(multiRegion);
                clearSamples(multiYear);
                int splitsBeforeEarly = replaySplits(multiRegion);
                h.assertTrue(!multiYear.sample(airPos, exactTarget).confirmed() && replaySplits(multiRegion) > splitsBeforeEarly,
                        "消費者AがexactTargetで初回分割してフォーカス取得 target=" + exactTarget);
                for (int n = 0; n < stepsToExact - 1; n++) {
                    clearSamples(multiYear);
                    h.assertTrue(!multiYear.sample(airPos, exactTarget + 200_000L).confirmed(),
                            "別消費者BがexactTargetちょうどまでreplayCheckpointを進める(" + (n + 1) + "回目)");
                }
                h.assertTrue(replayMap.containsKey(exactTarget),
                        "exactTargetがreplayCheckpointsに存在する keys=" + replayMap.keySet());
                clearSamples(multiYear);
                var earlyHit = multiYear.sample(airPos, exactTarget);
                h.assertTrue(earlyHit.confirmed() && focusCursor(multiRegion) == -1L,
                        "base==tick早期returnでフォーカスが解除される confirmed=" + earlyHit.confirmed() + " focus=" + focusCursor(multiRegion));

                // (3) 途中離脱（ゾンビ候補）＋上限16超過（20消費者）＋前進するnowの同時競合でも飢餓せず全件完了することを検証
                now = 1_750_000L;
                ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                clearReplayState(multiRegion);
                clearSamples(multiYear);
                // 途中離脱する消費者（100,000）がフォーカスを取得したまま二度と照会しない
                h.assertTrue(!multiYear.sample(airPos, 100_000L).confirmed(), "途中離脱消費者が初回分割");
                h.assertTrue(focusCursor(multiRegion) > 0, "途中離脱消費者がフォーカス取得");

                int consumerCount = 20;
                long[] targets = new long[consumerCount];
                boolean[] done = new boolean[consumerCount];
                for (int k = 0; k < consumerCount; k++) targets[k] = 160_000L + k * 80_000L;
                int finished = 0;
                int crowdRounds = 0;
                for (int round = 1; round <= 400 && finished < consumerCount; round++) {
                    crowdRounds = round;
                    now += 20;
                    ((PrimaryLevelData) f.level.getLevelData()).setGameTime(now);
                    clearSamples(multiYear);
                    var curSample = multiYear.sample(airPos, now);
                    if (!curSample.confirmed()) {
                        // now も競合中に前進し続ける
                        h.assertTrue(replayMap.size() <= 16, "now分割中も上限16以内");
                    }
                    for (int k = 0; k < consumerCount; k++) {
                        if (done[k]) continue;
                        clearSamples(multiYear);
                        if (multiYear.sample(airPos, targets[k]).confirmed()) {
                            done[k] = true;
                            finished++;
                        }
                        h.assertTrue(replayMap.size() <= 16, "20消費者競合中も上限16以内 size=" + replayMap.size());
                    }
                }
                h.assertTrue(finished == consumerCount,
                        "途中離脱+20消費者+前進nowでも飢餓せず全消費者完了 finished=" + finished + "/" + consumerCount + " rounds=" + crowdRounds);
                clearSamples(multiYear);
                h.assertTrue(multiYear.sample(airPos, now).confirmed(), "20消費者完了後も現在時刻照会が確定");

                LogUtils.getLogger().info("#292 split_replay_converged five_day_iters={} one_year_iters={} fill16_iters={} multi_iters={} crowd20_rounds={}",
                        fiveDayIterations, oneYearIterations, fillIters, multiIters, crowdRounds);
            } finally {
                EnvironmentBudget.deactivate(f.level);
            }
        }
        // 前進する now が分割中に 128 フレーム境界を跨ぐ場合と、過去フォーカス保持者が r.checkpoints 経由で進む場合の追従を検証
        verifyFocusTrackingAcrossBoundaryAndCheckpoints(h);
        h.succeed();
    }

    private static void verifyFocusTrackingAcrossBoundaryAndCheckpoints(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long start = level.getGameTime();
        var clock = (PrimaryLevelData) level.getLevelData();
        var original = RoomAir.get(level);
        var origin = h.absolutePos(new BlockPos(2, 2, 2));
        try {
            buildVentedBox(level, origin);
            var emptyTag = new CompoundTag();
            emptyTag.putInt("format", 10);
            emptyTag.put("retention", RoomRetentionCodec.save(new RoomRetention()));
            var rooms = RoomAir.load(level, emptyTag);
            level.getDataStorage().set(RoomAir.ID, rooms);
            rooms.outside(syntheticOutside(600L));
            for (int n = 0; n < 256 && !rooms.sample(origin, start).confirmed(); n++) rooms.work();
            h.assertTrue(rooms.sample(origin, start).confirmed(), "フォーカス追従検証用の室が確定");
            var region = activeRegion(rooms, origin.asLong());

            long b1 = ((start / 600L) + 128L) * 600L;
            long b2 = b1 + 128L * 600L;

            EnvironmentBudget.activate(level);
            try {
                // (a) 前進する now が 128 フレーム境界 b2 を跨ぐケース（b2 - 10 で開始し、2回目で b2 + 10 へ跨ぐ）
                mapField(region, "checkpoints").clear();
                clearReplayState(region);
                clock.setGameTime(b2 - 10L);
                clearSamples(rooms);
                h.assertTrue(!rooms.sample(origin, b2 - 10L).confirmed(), "1回目分割でb1に到達");
                h.assertTrue(focusCursor(region) == b1, "1回目分割のフォーカスがb1 cursor=" + focusCursor(region) + " expected=" + b1);

                clock.setGameTime(b2 + 10L);
                clearSamples(rooms);
                h.assertTrue(!rooms.sample(origin, b2 + 10L).confirmed(), "境界b2を跨いだ2回目分割");
                h.assertTrue(focusCursor(region) == b2 && focusIdle(region) == 0,
                        "128フレーム境界跨ぎでも新カーソルb2がフォーカス保護される cursor=" + focusCursor(region) + " idle=" + focusIdle(region));

                clock.setGameTime(b2 + 30L);
                clearSamples(rooms);
                h.assertTrue(rooms.sample(origin, b2 + 30L).confirmed(), "3回目で前進nowが完了");
                h.assertTrue(focusCursor(region) == -1L && focusBudget(region) == 16,
                        "境界跨ぎ完了後にフォーカス即解除・budget倍増なし focus=" + focusCursor(region) + " budget=" + focusBudget(region));

                // (b) 過去フォーカス保持者（isCurrent=false）の途中で別照会が r.checkpoints を進めた場合も新カーソルが保護される
                mapField(region, "checkpoints").clear();
                clearReplayState(region);
                long farTarget = b2 + 300_000L;
                clock.setGameTime(farTarget + 6_000L);
                clearSamples(rooms);
                h.assertTrue(!rooms.sample(origin, farTarget).confirmed(), "保持者Bが初回分割でb1を取得");
                h.assertTrue(focusCursor(region) == b1, "保持者Bのフォーカスがb1");

                // 別照会が b2 - 600 で完了し、r.checkpoints に b2 - 1200 付近を書き込む
                long helperTick = b2 - 600L;
                clearSamples(rooms);
                h.assertTrue(rooms.sample(origin, helperTick).confirmed(), "別照会がr.checkpointsをb2手前へ進める");
                long latestCp = (Long) mapField(region, "checkpoints").lastKey();
                h.assertTrue(latestCp > b1 && latestCp < farTarget, "r.checkpointsがb1より先へ進んだ cp=" + latestCp);

                // 保持者Bが r.checkpoints（latestCp != b1）起点で次分割した際、新カーソルへ追従して保護される
                clearSamples(rooms);
                h.assertTrue(!rooms.sample(origin, farTarget).confirmed(), "保持者Bがr.checkpoints起点で次分割");
                h.assertTrue(focusCursor(region) > latestCp && focusIdle(region) == 0,
                        "r.checkpoints経由の進行でもフォーカスが新カーソルへ追従しidle増加しない cursor=" + focusCursor(region) + " idle=" + focusIdle(region));
            } finally {
                EnvironmentBudget.deactivate(level);
            }
        } finally {
            clearBox(level, origin);
            clock.setGameTime(start);
            level.getDataStorage().set(RoomAir.ID, original);
        }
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
            int beforeSplits = replaySplits(region);
            var pastSample = rooms.sample(airPos, pastTick);
            if (!pastSample.confirmed()) {
                if (replaySplits(region) > beforeSplits) {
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
        var origin = h.absolutePos(new BlockPos(2, 2, 2));
        try {
            // 開口ありの室で開始し、不均一熱量の時間分布が retained/exchange 内訳に強く効く条件を作る
            buildVentedBox(level, origin);
            var vent = origin.offset(1, 1, 0);
            RoomAir.Outside tickOutside = (lvl, pos, from, to) -> {
                var rows = new java.util.ArrayList<RoomAir.Boundary>();
                if (from == to) rows.add(new RoomAir.Boundary(from, to, ORACLE_AIR));
                for (long t = from; t < to; t++) rows.add(new RoomAir.Boundary(t, t + 1, ORACLE_AIR));
                return Optional.of(rows);
            };
            rooms.outside(tickOutside);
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

            // EnvironmentBudget有効下・4人同室・強い不均一熱量（前半高熱1000J・後半0J）で1,024件超圧縮＋分割再生を踏む
            UUID[] players = {new UUID(292, 91), new UUID(292, 92), new UUID(292, 93), new UUID(292, 94)};
            long[] seq = new long[4];
            long now = start;
            EnvironmentBudget.activate(level);
            try {
                for (int step = 0; step < 260; step++) {
                    now++;
                    clock.setGameTime(now);
                    for (int p = 0; p < 4; p++) {
                        double heat = step < 60 ? 1_000.0 : 0.0;
                        double co2 = 0.002, o2 = 0.0025;
                        rooms.respiration(players[p], ++seq[p], origin, now - 1, now, o2, co2, heat);
                        oracle.input(now - 1, now, origin.asLong(), new RoomPhysics.Amount(heat, 0, co2, -o2), now);
                    }
                }
                h.assertTrue(rooms.retention().recent() <= RoomHistory.LIMIT && rooms.retention().cumulative() > 0,
                        "RoomOracle検証で圧縮が発生 recent=" + rooms.retention().recent() + " cumulative=" + rooms.retention().cumulative());
                var region = activeRegion(rooms, origin.asLong());
                int splitsAfterCompaction = replaySplits(region);
                h.assertTrue(splitsAfterCompaction > 0,
                        "RoomOracle検証で128区間分割再生が実際に発生 splits=" + splitsAfterCompaction);
                var committedEntry = committed(region);
                h.assertTrue(committedEntry == null || committedEntry.getKey() <= start,
                        "RoomOracle検証でもr.committedが保持登録startを追い越さない committed=" + committedEntry);

                // 現在時刻照会を分割再生で完了させ、r.checkpoints を now 付近へ進めて cut を追い出す
                boolean reachedNow = false;
                for (int n = 0; n < 32 && !reachedNow; n++) {
                    clearSamples(rooms);
                    reachedNow = rooms.sample(origin, now).confirmed();
                }
                h.assertTrue(reachedNow, "現在時刻照会が分割再生で完了");

                // 保存復元（compactionAnchor を失うと不均一熱量が平滑化され RoomOracle と大きく乖離する）
                var midSaved = rooms.save(new CompoundTag(), level.registryAccess());
                rooms = RoomAir.load(level, midSaved);
                level.getDataStorage().set(RoomAir.ID, rooms);
                rooms.outside(tickOutside);

                // 圧縮境界より後の過去区間へ遅延放熱を投入し、now付近のr.checkpointsを失効させて compactionAnchor + 分割再生を強制する
                long cut = historyCheckpoint(rooms);
                long lateFrom = cut + 10, lateTo = cut + 20;
                UUID furnace = new UUID(292, 95);
                rooms.respiration(furnace, 1, origin, lateFrom, lateTo, 0.02, 0.015, 25_000.0);
                oracle.input(lateFrom, lateTo, origin.asLong(), new RoomPhysics.Amount(25_000.0, 0, 0.015, -0.02), now);

                // 予算有効下で遅延放熱後の過去再生・現在時刻再生を分割実行
                var restoredRegion = activeRegion(rooms, origin.asLong());
                int splitsBeforeLateReplay = replaySplits(restoredRegion);
                boolean lateConverged = false;
                for (int n = 0; n < 32 && !lateConverged; n++) {
                    clearSamples(rooms);
                    lateConverged = rooms.sample(origin, now).confirmed();
                }
                h.assertTrue(lateConverged && replaySplits(restoredRegion) > splitsBeforeLateReplay,
                        "保存復元＋遅延放熱後もcompactionAnchor起点の分割再生が完了 splits=" + replaySplits(restoredRegion));
            } finally {
                EnvironmentBudget.deactivate(level);
            }

            // 開口閉鎖→通知→開放の構成変更と保存復元を挟む
            now++;
            clock.setGameTime(now);
            level.setBlock(vent, Blocks.STONE.defaultBlockState(), 3);
            rooms.changed(vent);
            for (int n = 0; n < 256 && !rooms.sample(origin, now).confirmed(); n++) rooms.work();
            oracle.record(now);

            now++;
            clock.setGameTime(now);
            rooms.respiration(players[0], ++seq[0], origin, now - 1, now, 0.0025, 0.002, 500.0);
            oracle.input(now - 1, now, origin.asLong(), new RoomPhysics.Amount(500.0, 0, 0.002, -0.0025), now);

            now++;
            clock.setGameTime(now);
            level.setBlock(vent, Blocks.AIR.defaultBlockState(), 3);
            rooms.changed(vent);
            for (int n = 0; n < 256 && !rooms.sample(origin, now).confirmed(); n++) rooms.work();
            oracle.record(now);

            // 最終保存復元後に RoomOracle の独立収支と照合
            var saved = rooms.save(new CompoundTag(), level.registryAccess());
            var restored = RoomAir.load(level, saved);
            restored.outside(tickOutside);
            var actual = restored.balance().orElseThrow();
            var expected = oracle.evaluate(now).total();
            assertAmountClose(h, actual.retained(), expected.amount(), 1e-4, "RoomOracle独立残留量");
            assertAmountClose(h, actual.exchange(), expected.exchange(), 1e-4, "RoomOracle独立交換量");
        } finally {
            clearBox(level, origin);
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
