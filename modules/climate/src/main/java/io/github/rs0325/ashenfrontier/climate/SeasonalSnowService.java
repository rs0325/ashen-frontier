package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.IntToDoubleFunction;

/**
 * 季節積雪（#178 S1）のサーバーサービス。
 * 気象降雪をSWE台帳へ保留し、Degree-Day融雪を#136 HydrologyServiceへ品質別に一度だけ渡し、
 * ロード中適格地表へ128列/tick上限キューでバニラ雪層(1〜4層)を反映する。
 */
public final class SeasonalSnowService {
    private static final class Catchup {
        WeatherFrame frame;
        WeatherModel.Step work;
        long clockRevision;
        long settingsTick;
    }

    private static final class LevelState {
        final SeasonalSnowSurface surface = new SeasonalSnowSurface();
        final LongOpenHashSet recentlyBroken = new LongOpenHashSet();
        final double[] scratchRaw = new double[WeatherFrame.CELLS];
        final double[] scratchCont = new double[WeatherFrame.CELLS];
        final int[] scratchMeltCells = new int[WeatherFrame.CELLS];
        final double[] scratchRawMelts = new double[WeatherFrame.CELLS];
        final double[] scratchContMelts = new double[WeatherFrame.CELLS];
        boolean meltAttached;
        Catchup catchup;
    }

    private static final Map<ServerLevel, LevelState> STATES = new IdentityHashMap<>();

    private SeasonalSnowService() {}

    static void install(IEventBus modBus) {
        SeasonalSnowChunk.register(modBus);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::started);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::tick);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::postTick);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, SeasonalSnowService::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::onBlockDrops);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::onBlockPlace);
        NeoForge.EVENT_BUS.addListener(SeasonalSnowService::onExplosionDetonate);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, SeasonalSnowService::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel level) detach(level);
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) ->
                STATES.entrySet().removeIf(e -> e.getKey().getServer() == event.getServer()));
    }

    static void detach(ServerLevel level) {
        STATES.remove(level);
    }

    static void reset() {
        STATES.clear();
    }

    private static LevelState state(ServerLevel level) {
        return STATES.computeIfAbsent(level, ignored -> new LevelState());
    }

    /** 指定レベルへ季節積雪の融雪入力をHydrologyServiceへ接続する。 */
    public static void attach(ServerLevel level) {
        var st = state(level);
        if (st.meltAttached) return;
        st.meltAttached = true;
        HydrologyService.setMeltInput(level, new HydrologyModel.MeltInput() {
            @Override
            public double meltKgM2(int cell, long fromTick, long toTick, boolean contaminated) {
                return SeasonalSnowStore.get(level).meltKgM2(cell, fromTick, toTick, contaminated);
            }

            @Override
            public long readyThroughTick() {
                return SeasonalSnowStore.get(level).throughTick();
            }
        });
    }

    private static void started(ServerStartedEvent event) {
        var level = event.getServer().overworld();
        if (ClimateQuery.mapVersion(level).isEmpty()) return;
        SeasonalSnowStore.get(level);
        attach(level);
    }

    private static void tick(ServerTickEvent.Pre event) {
        work(event.getServer().overworld());
    }

    private static void postTick(ServerTickEvent.Post event) {
        for (var st : STATES.values()) {
            st.recentlyBroken.clear();
        }
    }

    private static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        if (ClimateQuery.mapVersion(level).isEmpty()) return;
        state(level).surface.onChunkLoad(chunk, SeasonalSnowStore.get(level));
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var st = STATES.get(level);
        if (st != null) st.surface.onChunkUnload(event.getChunk().getPos());
    }

    private static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var state = event.getState();
        if (!state.is(Blocks.SNOW)) return;
        BlockPos pos = event.getPos();
        if (!SeasonalSnowChunk.isSeasonal(level, pos)) return;
        int layers = state.getValue(SnowLayerBlock.LAYERS);
        handleSeasonalBreak(level, pos, layers, true);
    }

    private static void onBlockDrops(BlockDropsEvent event) {
        var state = event.getState();
        if (!state.is(Blocks.SNOW)) return;
        ServerLevel level = event.getLevel();
        BlockPos pos = event.getPos();
        var st = STATES.get(level);
        if (st != null && st.recentlyBroken.remove(pos.asLong())) {
            // 直前のBreakEventで減算済み：バニラ雪玉・雪層ドロップのみ抑止する。
            event.getDrops().clear();
            return;
        }
        if (SeasonalSnowChunk.isSeasonal(level, pos)) {
            // 支持ブロック破壊・水流・爆発等による非プレイヤー破壊でもドロップ抑止＋SWE減算を行う。
            event.getDrops().clear();
            handleSeasonalBreak(level, pos, state.getValue(SnowLayerBlock.LAYERS), false);
        }
    }

    private static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snap : multi.getReplacedBlockSnapshots()) {
                BlockPos snapPos = snap.getPos();
                if (!SeasonalSnowChunk.isSeasonal(level, snapPos)) continue;
                if (level.getBlockState(snapPos).is(Blocks.SNOW)) {
                    event.setCanceled(true);
                    return;
                }
                int layers = snap.getState().is(Blocks.SNOW)
                        ? snap.getState().getValue(SnowLayerBlock.LAYERS)
                        : SeasonalSnowChunk.layers(level, snapPos);
                handleSeasonalBreak(level, snapPos, layers, false);
            }
            return;
        }
        BlockPos pos = event.getPos();
        if (!SeasonalSnowChunk.isSeasonal(level, pos)) return;
        if (event.getPlacedBlock().is(Blocks.SNOW)) {
            // 季節雪へのプレイヤー雪層重ね置きは分離破綻・増殖を防ぐため拒否する（アイテムも消費させない）。
            event.setCanceled(true);
            return;
        }
        int layers = event.getBlockSnapshot().getState().is(Blocks.SNOW)
                ? event.getBlockSnapshot().getState().getValue(SnowLayerBlock.LAYERS)
                : SeasonalSnowChunk.layers(level, pos);
        handleSeasonalBreak(level, pos, layers, false);
    }

    private static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        for (var pos : event.getAffectedBlocks()) {
            var blockState = level.getBlockState(pos);
            if (!blockState.is(Blocks.SNOW)) continue;
            if (!SeasonalSnowChunk.isSeasonal(level, pos)) continue;
            int layers = blockState.getValue(SnowLayerBlock.LAYERS);
            handleSeasonalBreak(level, pos, layers, false);
            // onExplosionHitでの雪玉ドロップを抑止するため、爆発破壊前に空気へ置換する。
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getState().is(Blocks.SNOW)) return;
        BlockPos pos = event.getPos();
        int layers = SeasonalSnowChunk.layers(level, pos);
        if (layers <= 0) return;
        // 溶岩流・落下ブロック着地等の非プレイヤー置換を捕捉し、追跡解除とSWE減算を行う。
        handleSeasonalBreak(level, pos, layers, false);
    }

    private static void handleSeasonalBreak(ServerLevel level, BlockPos pos, int layers, boolean recordRecent) {
        int removedLayers = SeasonalSnowChunk.unmark(level, pos);
        int effectiveLayers = layers > 0 ? layers : removedLayers;
        if (effectiveLayers <= 0) return;
        double deduct = SeasonalSnowModel.breakDeductionKgM2(effectiveLayers);
        SeasonalSnowStore.get(level).deductColumnBreak(pos.getX(), pos.getZ(), deduct);
        if (recordRecent) {
            state(level).recentlyBroken.add(pos.asLong());
        }
    }

    /** 確定済み気象からSWE・融雪台帳を進め、有界キューでロード中地表雪層を更新する。 */
    public static int work(ServerLevel level) {
        long remaining = EnvironmentBudget.remaining(level);
        if (remaining <= 0) return 0;
        long budgetStart = System.nanoTime();
        try {
            if (ClimateQuery.mapVersion(level).isEmpty()) return 0;
            attach(level);
            var st = state(level);
            var store = SeasonalSnowStore.get(level);
            var weather = WeatherStore.get(level);

            long minHydroThrough = minWaterSourceThrough(level);
            if (minHydroThrough != Long.MAX_VALUE) {
                store.pruneMeltRecordsBefore(minHydroThrough);
            } else {
                store.trimMeltRecordsToLimit();
            }

            long targetTick = Math.min(weather.current.tick(), level.getGameTime());
            long deadline = budgetStart + Math.min(remaining, AshenFrontierClimate.WEATHER_MICROS.get() * 1000L);

            if (store.throughTick() < targetTick && System.nanoTime() < deadline) {
                advanceLedger(level, st, store, weather, targetTick, minHydroThrough != Long.MAX_VALUE, deadline);
            }

            int columnBudget = AshenFrontierClimate.SEASONAL_SNOW_COLUMNS_PER_TICK.get();
            // 後続のHydrologyService・室内更新を飢餓させないよう、地表反映は残余予算の半分（上限300µs）までに制限する。
            long surfaceDeadline = Math.min(deadline, budgetStart + Math.min(remaining / 2L, 300_000L));
            if (columnBudget > 0 && st.surface.hasPendingWork() && System.nanoTime() < surfaceDeadline) {
                return st.surface.processQueue(level, store, columnBudget, surfaceDeadline);
            }
            return 0;
        } finally {
            EnvironmentBudget.charge(level, System.nanoTime() - budgetStart);
        }
    }

    private static void advanceLedger(ServerLevel level, LevelState st, SeasonalSnowStore store,
                                      WeatherStore weather, long targetTick, boolean hasWaterSources, long deadline) {
        // 1) 直近確定フレームキャッシュ(recentFrames)から再計算ゼロで連続処理する。
        while (store.throughTick() < targetTick && System.nanoTime() < deadline) {
            if (hasWaterSources && store.meltRecordCount() >= SeasonalSnowStore.MAX_MELT_RECORDS) break;
            long through = store.throughTick();
            var cached = weather.recentFrames.floorEntry(through);
            if (cached == null) break;
            var frame = cached.getValue();
            long frameStart = frame.tick();
            long frameEnd = weather.timeline.next(frameStart, weather.time);
            if (frameEnd <= through || frameEnd > targetTick) break;
            applyWeatherFrame(st, store, weather, frame, through, frameEnd);
        }
        if (store.throughTick() >= targetTick) {
            st.catchup = null;
            return;
        }
        if (hasWaterSources && store.meltRecordCount() >= SeasonalSnowStore.MAX_MELT_RECORDS) {
            return;
        }
        // 2) recentFrames範囲外の長期遅延はcheckpointから予算内追いつきする。
        int maxCells = AshenFrontierClimate.WEATHER_CELL_BUDGET.get();
        advanceCatchup(st, store, weather, targetTick, hasWaterSources, maxCells, deadline);
    }

    private static void advanceCatchup(LevelState st, SeasonalSnowStore store, WeatherStore weather,
                                       long targetTick, boolean hasWaterSources, int maxCells, long deadline) {
        long through = store.throughTick();
        long settingsTick = weather.timeline.changes().getLast().tick();
        if (st.catchup == null) st.catchup = new Catchup();
        var catchup = st.catchup;
        if (catchup.frame == null || catchup.clockRevision != weather.clockRevision
                || catchup.settingsTick != settingsTick || catchup.frame.tick() > through) {
            var checkpoint = weather.checkpoints.floorEntry(through);
            if (checkpoint == null) return;
            var best = checkpoint.getValue();
            var recent = weather.recentFrames.floorEntry(through);
            if (recent != null && recent.getKey() > best.tick()) best = recent.getValue();
            if (weather.previous.tick() <= through && weather.previous.tick() > best.tick()) {
                best = weather.previous;
            }
            catchup.frame = best;
            catchup.work = null;
            catchup.clockRevision = weather.clockRevision;
            catchup.settingsTick = settingsTick;
        }
        int used = 0;
        while (used < maxCells && System.nanoTime() < deadline) {
            if (hasWaterSources && store.meltRecordCount() >= SeasonalSnowStore.MAX_MELT_RECORDS) break;
            through = store.throughTick();
            long frameStart = catchup.frame.tick();
            long frameEnd = weather.timeline.next(frameStart, weather.time);
            if (frameEnd <= targetTick) {
                if (frameEnd > through) {
                    applyWeatherFrame(st, store, weather, catchup.frame, Math.max(frameStart, through), frameEnd);
                }
                if (frameEnd == targetTick) {
                    st.catchup = null;
                    return;
                }
            } else {
                if (frameStart < targetTick && through < targetTick) {
                    applyWeatherFrame(st, store, weather, catchup.frame, Math.max(frameStart, through), targetTick);
                }
                st.catchup = null;
                return;
            }
            var nextCached = weather.recentFrames.get(frameEnd);
            if (nextCached == null) nextCached = weather.checkpoints.get(frameEnd);
            if (nextCached != null) {
                catchup.frame = nextCached;
                catchup.work = null;
                continue;
            }
            if (catchup.work == null) {
                catchup.work = weather.model.step(catchup.frame, frameEnd,
                        weather.timeline.at(frameEnd), weather.time, WeatherStore.GRACE_END);
            }
            if (catchup.work.cursor < WeatherFrame.CELLS) {
                int before = catchup.work.cursor;
                catchup.work.advance(Math.min(32, maxCells - used));
                used += catchup.work.cursor - before;
            }
            if (catchup.work.cursor == WeatherFrame.CELLS) {
                catchup.frame = catchup.work.result();
                catchup.work = null;
            }
        }
    }

    private static void applyWeatherFrame(LevelState st, SeasonalSnowStore store, WeatherStore weather,
                                          WeatherFrame frame, long fromTick, long toTick) {
        double deltaGameSeconds = HydrologyModel.deltaGameSeconds(fromTick, toTick, weather.time.dayLength(fromTick)).doubleValue();
        double days = weather.time.seconds(frame.tick()) / 86400.0;
        double seasonal = -Math.cos(2.0 * Math.PI * (days / 24.0 - 0.04));
        double dailyPhase = -Math.cos(2.0 * Math.PI * (days + 0.125));
        commitWeatherStep(st, store, frame, fromTick, toTick, deltaGameSeconds,
                cell -> weather.model.temperatureWithPhase(cell, seasonal, dailyPhase) + frame.get(cell, WeatherFrame.T));
    }

    /** テスト・結合検証用：明示的な気温と気象フレームで1区間を適用する。 */
    static void applyFrameForTest(ServerLevel level, WeatherFrame frame, long fromTick, long toTick,
                                  double deltaGameSeconds, double temperatureK) {
        attach(level);
        commitWeatherStep(state(level), SeasonalSnowStore.get(level), frame, fromTick, toTick,
                deltaGameSeconds, cell -> temperatureK);
    }

    private static void commitWeatherStep(LevelState st, SeasonalSnowStore store, WeatherFrame frame,
                                          long fromTick, long toTick, double deltaGameSeconds,
                                          IntToDoubleFunction temperatureByCell) {
        double[] nextRaw = st.scratchRaw;
        double[] nextCont = st.scratchCont;
        int[] meltCells = st.scratchMeltCells;
        double[] rawMelts = st.scratchRawMelts;
        double[] contMelts = st.scratchContMelts;
        int meltCount = 0;

        for (int cell = 0; cell < WeatherFrame.CELLS; cell++) {
            double oldRaw = store.rawSwe(cell);
            double oldCont = store.contaminatedSwe(cell);
            double oldTotal = oldRaw + oldCont;
            double snowRate = frame.get(cell, WeatherFrame.SNOW);
            boolean contaminated = WeatherState.isContaminatedRain(
                    (int) frame.get(cell, WeatherFrame.EVENTS),
                    frame.get(cell, WeatherFrame.POLLUTION));
            double tempK = temperatureByCell.applyAsDouble(cell);
            var step = SeasonalSnowModel.step(oldRaw, oldCont, snowRate, contaminated, tempK, deltaGameSeconds);
            nextRaw[cell] = step.rawSweKgM2();
            nextCont[cell] = step.contaminatedSweKgM2();
            if (step.rawMeltKgM2() > 0.0 || step.contaminatedMeltKgM2() > 0.0) {
                meltCells[meltCount] = cell;
                rawMelts[meltCount] = step.rawMeltKgM2();
                contMelts[meltCount] = step.contaminatedMeltKgM2();
                meltCount++;
            }
            if (SeasonalSnowModel.layersForSwe(oldTotal) != SeasonalSnowModel.layersForSwe(step.totalSweKgM2())
                    || (store.hasClearedInCell(cell) && Math.abs(step.totalSweKgM2() - oldTotal) > 1e-9)) {
                st.surface.enqueueCell(cell);
            }
        }
        SeasonalSnowStore.MeltRecord record = meltCount == 0 ? null : new SeasonalSnowStore.MeltRecord(
                fromTick, toTick,
                java.util.Arrays.copyOf(meltCells, meltCount),
                java.util.Arrays.copyOf(rawMelts, meltCount),
                java.util.Arrays.copyOf(contMelts, meltCount));
        store.commitInterval(fromTick, toTick, nextRaw, nextCont, record);
    }

    static void enqueueChunkForTest(ServerLevel level, ChunkPos pos) {
        state(level).surface.enqueueChunk(pos);
    }

    static int processSurfaceForTest(ServerLevel level, int maxColumns) {
        var st = state(level);
        return st.surface.processQueue(level, SeasonalSnowStore.get(level), maxColumns, Long.MAX_VALUE);
    }

    static long estimatedMemoryBytes(ServerLevel level) {
        long bytes = SeasonalSnowStore.get(level).estimatedMemoryBytes();
        var st = STATES.get(level);
        if (st != null) bytes += st.surface.estimatedMemoryBytes(level);
        return bytes;
    }

    private static long minWaterSourceThrough(ServerLevel level) {
        if (WaterSources.accessProvider(level).isEmpty()) return Long.MAX_VALUE;
        var definitions = WaterSources.definitions(level);
        if (definitions.isEmpty()) return Long.MAX_VALUE;
        long min = Long.MAX_VALUE;
        for (var def : definitions) {
            if (def.stock().isEmpty()) continue;
            long through = WaterSources.rechargeThroughTick(level, def.key());
            if (through < min) min = through;
        }
        return min;
    }
}
