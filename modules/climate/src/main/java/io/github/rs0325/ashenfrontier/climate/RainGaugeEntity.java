package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 簡易雨量計のBlockEntity（サーバー定期tickゼロ・C06保持登録なし）。
 * fromTick および段階的遅延積算の中間結果・未完了カーソルを保存し、
 * 長期運用時でも EnvironmentBudget 内で確実に前進して完了する。
 */
public final class RainGaugeEntity extends BlockEntity {
    private static final int MAX_CELLS_PER_CLICK = 2048;
    private static final long MAX_NANOS_PER_CLICK = 500_000L;

    public record AdvanceResult(
            boolean available,
            boolean completed,
            long fromTick,
            long throughTick,
            double totalRainKgM2,
            boolean contaminated,
            int latestEvents
    ) {}

    private long fromTick = -1L;
    private long accumulatedThroughTick = -1L;
    private double accumulatedRainKgM2;
    private boolean accumulatedContaminated;
    private int accumulatedEvents;
    private WeatherReplay pendingReplay;
    private CompoundTag pendingCursorTag;

    public RainGaugeEntity(BlockPos pos, BlockState state) {
        super(ClimateContent.RAIN_GAUGE_ENTITY.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide && fromTick < 0L) {
            reset(level.getGameTime());
        }
    }

    public long fromTick() {
        return fromTick;
    }

    public long accumulatedThroughTick() {
        return accumulatedThroughTick;
    }

    public void setFromTick(long tick) {
        reset(tick);
    }

    public void reset(long tick) {
        long clamped = Math.max(0L, tick);
        this.fromTick = clamped;
        this.accumulatedThroughTick = clamped;
        this.accumulatedRainKgM2 = 0.0;
        this.accumulatedContaminated = false;
        this.accumulatedEvents = 0;
        this.pendingReplay = null;
        this.pendingCursorTag = null;
        setChanged();
    }

    /**
     * 右クリック時にのみ EnvironmentBudget と有限上限内で遅延積算を進める。
     * 未完了でも中間積算とカーソルを保持するため、長期放置後でも必ず前進して完了する。
     */
    public AdvanceResult advanceObservation(ServerLevel serverLevel, long now) {
        if (fromTick < 0L || fromTick > now) {
            reset(now);
        }
        if (accumulatedThroughTick < fromTick || accumulatedThroughTick > now) {
            accumulatedThroughTick = fromTick;
            accumulatedRainKgM2 = 0.0;
            accumulatedContaminated = false;
            accumulatedEvents = 0;
            pendingReplay = null;
            pendingCursorTag = null;
        }
        if (pendingReplay == null && pendingCursorTag != null) {
            try {
                WeatherReplay restored = WeatherQuery.restoreCursor(serverLevel, pendingCursorTag);
                if (restored.acknowledged == accumulatedThroughTick && restored.to <= now) {
                    pendingReplay = restored;
                }
            } catch (RuntimeException ignored) {
                pendingReplay = null;
            }
            pendingCursorTag = null;
        }

        if (accumulatedThroughTick == now && pendingReplay == null) {
            // ゼロ長区間でも最新イベントを取得する
            WeatherState currentState = WeatherReplay.spatial(WeatherStore.get(serverLevel).current, worldPosition.getX(), worldPosition.getZ());
            accumulatedEvents = currentState.events();
            return new AdvanceResult(true, true, fromTick, now, accumulatedRainKgM2, accumulatedContaminated, accumulatedEvents);
        }

        if (pendingReplay == null || pendingReplay.complete()) {
            var opt = WeatherQuery.begin(serverLevel, worldPosition, accumulatedThroughTick, now);
            if (opt.isEmpty()) {
                return new AdvanceResult(false, false, fromTick, accumulatedThroughTick, accumulatedRainKgM2, accumulatedContaminated, accumulatedEvents);
            }
            pendingReplay = opt.get();
        }

        long startNs = System.nanoTime();
        long remainingBudget = EnvironmentBudget.remaining(serverLevel);
        long allowanceNs = remainingBudget > 0 ? Math.min(MAX_NANOS_PER_CLICK, remainingBudget) : MAX_NANOS_PER_CLICK;
        long deadline = startNs + allowanceNs;

        int cellsUsed = 0;
        while (!pendingReplay.complete() && cellsUsed < MAX_CELLS_PER_CLICK) {
            int stepBudget = Math.min(256, MAX_CELLS_PER_CLICK - cellsUsed);
            cellsUsed += pendingReplay.advance(stepBudget);
            consumePages(pendingReplay);
            if (System.nanoTime() >= deadline) break;
        }
        consumePages(pendingReplay);
        EnvironmentBudget.charge(serverLevel, System.nanoTime() - startNs);

        if (pendingReplay.complete()) {
            pendingReplay = null;
            if (accumulatedThroughTick < now) {
                // 保存済みカーソルの終端が現在時刻より前だった場合は次クリックで残りを継続
                setChanged();
                return new AdvanceResult(true, false, fromTick, accumulatedThroughTick, accumulatedRainKgM2, accumulatedContaminated, accumulatedEvents);
            }
            setChanged();
            return new AdvanceResult(true, true, fromTick, accumulatedThroughTick, accumulatedRainKgM2, accumulatedContaminated, accumulatedEvents);
        }

        setChanged();
        return new AdvanceResult(true, false, fromTick, accumulatedThroughTick, accumulatedRainKgM2, accumulatedContaminated, accumulatedEvents);
    }

    private void consumePages(WeatherReplay replay) {
        var pageOpt = replay.page();
        if (pageOpt.isEmpty()) return;
        var intervals = pageOpt.get().intervals();
        for (var interval : intervals) {
            accumulatedRainKgM2 += interval.rainKgM2();
            if (interval.rainKgM2() > 0.0 && interval.state().contaminatedRain()) {
                accumulatedContaminated = true;
            }
            accumulatedEvents = interval.state().events();
            accumulatedThroughTick = Math.max(accumulatedThroughTick, interval.endTick());
        }
        replay.acknowledge(intervals.getLast().endTick());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("format", 2);
        tag.putLong("from_tick", fromTick);
        tag.putLong("acc_through_tick", accumulatedThroughTick);
        tag.putDouble("acc_rain_kg_m2", accumulatedRainKgM2);
        tag.putBoolean("acc_contaminated", accumulatedContaminated);
        tag.putInt("acc_events", accumulatedEvents);
        if (pendingReplay != null && !pendingReplay.complete()) {
            tag.put("pending_cursor", WeatherQuery.saveCursor(pendingReplay));
        } else if (pendingCursorTag != null) {
            tag.put("pending_cursor", pendingCursorTag.copy());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.pendingReplay = null;
        this.pendingCursorTag = null;
        if (tag.contains("from_tick")) {
            this.fromTick = Math.max(0L, tag.getLong("from_tick"));
        }
        if (tag.getInt("format") >= 2) {
            this.accumulatedThroughTick = Math.max(this.fromTick, tag.getLong("acc_through_tick"));
            this.accumulatedRainKgM2 = Math.max(0.0, tag.getDouble("acc_rain_kg_m2"));
            this.accumulatedContaminated = tag.getBoolean("acc_contaminated");
            this.accumulatedEvents = tag.getInt("acc_events");
            if (tag.contains("pending_cursor")) {
                this.pendingCursorTag = tag.getCompound("pending_cursor").copy();
            }
        } else {
            this.accumulatedThroughTick = this.fromTick;
            this.accumulatedRainKgM2 = 0.0;
            this.accumulatedContaminated = false;
            this.accumulatedEvents = 0;
        }
    }
}
