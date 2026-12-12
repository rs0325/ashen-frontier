package io.github.rs0325.ashenfrontier.climate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 簡易雨量計のBlockEntity（サーバー定期tickゼロ・C06保持登録なし）。
 * 設置またはリセット時刻 fromTick のみを保存し、右クリック時に遅延積算する。
 */
public final class RainGaugeEntity extends BlockEntity {
    private long fromTick = -1L;

    public RainGaugeEntity(BlockPos pos, BlockState state) {
        super(ClimateContent.RAIN_GAUGE_ENTITY.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide && fromTick < 0L) {
            fromTick = level.getGameTime();
            setChanged();
        }
    }

    public long fromTick() {
        return fromTick;
    }

    public void setFromTick(long tick) {
        this.fromTick = Math.max(0L, tick);
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("format", 1);
        tag.putLong("from_tick", fromTick);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("from_tick")) {
            this.fromTick = Math.max(0L, tag.getLong("from_tick"));
        }
    }
}
