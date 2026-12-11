package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceDefinition;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.world.DynamicWaterSources;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.math.BigDecimal;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 気象セルの液体降水（および#178融雪入力）をcoreの有限水源台帳（WaterSources.applyRecharge）へ接続するサーバーサービス。
 * 共有EnvironmentBudget内で動作し、通常時は確定済み気象フレームをO(水源数)で反映する。
 */
public final class HydrologyService {
    private static final class Catchup {
        WeatherFrame frame;
        WeatherModel.Step work;
        long clockRevision;
        long settingsTick;
    }

    private static final Map<ServerLevel, HydrologyModel.MeltInput> MELT_INPUTS = new IdentityHashMap<>();
    private static final Map<ServerLevel, Catchup> CATCHUPS = new IdentityHashMap<>();

    private HydrologyService() {}

    static void install() {
        NeoForge.EVENT_BUS.addListener(HydrologyService::tick);
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel level) detach(level);
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            MELT_INPUTS.entrySet().removeIf(e -> e.getKey().getServer() == event.getServer());
            CATCHUPS.entrySet().removeIf(e -> e.getKey().getServer() == event.getServer());
        });
    }

    static void detach(ServerLevel level) {
        MELT_INPUTS.remove(level);
        CATCHUPS.remove(level);
    }

    static void reset() {
        MELT_INPUTS.clear();
        CATCHUPS.clear();
    }

    /** #178（季節積雪S1）の融雪入力を接続する。解除はMeltInput.ZEROを渡す。 */
    public static void setMeltInput(ServerLevel level, HydrologyModel.MeltInput meltInput) {
        Objects.requireNonNull(level);
        Objects.requireNonNull(meltInput);
        if (meltInput == HydrologyModel.MeltInput.ZERO) MELT_INPUTS.remove(level);
        else MELT_INPUTS.put(level, meltInput);
    }

    static HydrologyModel.MeltInput meltInput(ServerLevel level) {
        return MELT_INPUTS.getOrDefault(level, HydrologyModel.MeltInput.ZERO);
    }

    private static void tick(ServerTickEvent.Pre event) {
        work(event.getServer().overworld());
    }

    /** 確定済み気象フレームから全有限水源の涵養を進める。共有EnvironmentBudgetへ実時間を計上する。 */
    public static void work(ServerLevel level) {
        var versionOpt = ClimateQuery.mapVersion(level);
        if (versionOpt.isEmpty()) return;
        var definitions = WaterSources.definitions(level);
        if (definitions.isEmpty()) return;
        long budgetStart = System.nanoTime(), remaining = EnvironmentBudget.remaining(level);
        if (remaining <= 0) return;
        try {
            var weather = WeatherStore.get(level);
            long targetTick = Math.min(weather.current.tick(), level.getGameTime());
            if (targetTick <= 0) return;
            long minThrough = Long.MAX_VALUE;
            for (var def : definitions) {
                if (def.stock().isEmpty()) continue;
                long through = WaterSources.rechargeThroughTick(level, def.key());
                if (through < minThrough) minThrough = through;
            }
            if (minThrough >= targetTick) {
                CATCHUPS.remove(level);
                return;
            }
            var weights = DynamicWaterSources.weatherCellWeights(versionOpt.get());
            var melt = meltInput(level);
            // 通常進行：直前確定フレームが[previous.tick, current.tick]を覆っている場合は再計算ゼロで即反映する。
            if (minThrough >= weather.previous.tick()
                    && weather.previous.tick() < targetTick
                    && weather.timeline.next(weather.previous.tick(), weather.time) == weather.current.tick()) {
                CATCHUPS.remove(level);
                applyFrameRange(level, definitions, weather.previous, weather.previous.tick(), targetTick,
                        weather.time, weights, melt);
                return;
            }
            // 遅延・追いつき進行：checkpointから共有予算内で1ステップずつ進めて確定する。
            long deadline = budgetStart + Math.min(remaining, AshenFrontierClimate.WEATHER_MICROS.get() * 1000L);
            int maxCells = AshenFrontierClimate.WEATHER_CELL_BUDGET.get();
            advanceCatchup(level, definitions, weather, minThrough, targetTick, weights, melt, maxCells, deadline);
        } finally {
            EnvironmentBudget.charge(level, System.nanoTime() - budgetStart);
        }
    }

    private static void advanceCatchup(ServerLevel level, List<WaterSourceDefinition> definitions,
                                       WeatherStore weather, long minThrough, long targetTick,
                                       Map<String, DynamicWaterSources.CellWeights> weights,
                                       HydrologyModel.MeltInput melt, int maxCells, long deadline) {
        long settingsTick = weather.timeline.changes().getLast().tick();
        var catchup = CATCHUPS.computeIfAbsent(level, ignored -> new Catchup());
        if (catchup.frame == null || catchup.clockRevision != weather.clockRevision
                || catchup.settingsTick != settingsTick || catchup.frame.tick() > minThrough) {
            var checkpoint = weather.checkpoints.floorEntry(minThrough);
            if (checkpoint == null) return;
            catchup.frame = checkpoint.getValue();
            if (weather.previous.tick() <= minThrough && weather.previous.tick() > catchup.frame.tick()) {
                catchup.frame = weather.previous;
            }
            catchup.work = null;
            catchup.clockRevision = weather.clockRevision;
            catchup.settingsTick = settingsTick;
        }
        int used = 0;
        while (used < maxCells && System.nanoTime() < deadline) {
            long frameStart = catchup.frame.tick();
            long frameEnd = weather.timeline.next(frameStart, weather.time);
            if (frameEnd <= targetTick) {
                if (frameEnd > minThrough) {
                    applyFrameRange(level, definitions, catchup.frame, frameStart, frameEnd,
                            weather.time, weights, melt);
                    minThrough = Math.max(minThrough, frameEnd);
                }
                if (frameEnd == targetTick) {
                    CATCHUPS.remove(level);
                    return;
                }
            } else {
                // 現在フレームがtargetTickを跨ぐ場合（理論上targetTick == weather.current.tick()なので通常は起きない）
                if (frameStart < targetTick) {
                    applyFrameRange(level, definitions, catchup.frame, frameStart, targetTick,
                            weather.time, weights, melt);
                }
                CATCHUPS.remove(level);
                return;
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

    private static void applyFrameRange(ServerLevel level, List<WaterSourceDefinition> definitions,
                                        WeatherFrame frame, long frameStart, long frameEnd,
                                        WeatherTime time, Map<String, DynamicWaterSources.CellWeights> weights,
                                        HydrologyModel.MeltInput melt) {
        var store = HydrologyStore.get(level);
        for (var def : definitions) {
            if (def.stock().isEmpty()) continue;
            var key = def.key();
            long through = WaterSources.rechargeThroughTick(level, key);
            if (through >= frameEnd || through < frameStart) continue;
            double deltaGameSeconds = time.seconds(frameEnd) - time.seconds(through);
            applySingleSource(level, store, def, frame, through, frameEnd, deltaGameSeconds, weights, melt);
        }
    }

    /** 指定フレームと区間を全有限水源へ適用する（GameTest・単体結合検証からも同一経路を利用）。 */
    static void applyFrame(ServerLevel level, WeatherFrame frame, long fromTick, long toTick,
                           double deltaGameSeconds, Map<String, DynamicWaterSources.CellWeights> weights,
                           HydrologyModel.MeltInput melt) {
        var definitions = WaterSources.definitions(level);
        if (definitions.isEmpty()) return;
        var store = HydrologyStore.get(level);
        for (var def : definitions) {
            if (def.stock().isEmpty()) continue;
            applySingleSource(level, store, def, frame, fromTick, toTick, deltaGameSeconds, weights, melt);
        }
    }

    private static void applySingleSource(ServerLevel level, HydrologyStore store, WaterSourceDefinition def,
                                          WeatherFrame frame, long fromTick, long toTick,
                                          double deltaGameSeconds, Map<String, DynamicWaterSources.CellWeights> weights,
                                          HydrologyModel.MeltInput melt) {
        var key = def.key();
        var specOpt = HydrologyModel.spec(key);
        BigDecimal deltaMg = BigDecimal.ZERO;
        if (specOpt.isPresent()) {
            var spec = specOpt.get();
            if (spec.acceptance() != HydrologyModel.RainAcceptance.NONE
                    && def.quality().getNamespace().equals("ashen_frontier")
                    && spec.qualityPath().equals(def.quality().getPath())) {
                var cellWeights = weights.get(key.localKey());
                if (cellWeights != null) {
                    deltaMg = HydrologyModel.intervalRechargeMg(spec, cellWeights, frame,
                            fromTick, toTick, deltaGameSeconds, melt);
                }
            }
        }
        BigDecimal remainder = store.remainder(key);
        var acc = HydrologyModel.accumulate(remainder, deltaMg);
        var result = WaterSources.applyRecharge(level, key, def.quality(), fromTick, toTick, acc.offeredMg());
        if (result.committedNow()) {
            store.commit(key, acc.nextRemainderMg(), toTick);
        }
    }
}
