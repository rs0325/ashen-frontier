package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.primitive.StationFoodAging;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/**
 * 機械式仕分け器のBlockEntity。
 * 上面・背面入力を20 tickごとに最大4個、分岐出口（一致）または本線出口（不一致/溢れ）へ振り分ける。
 * 空または両出口満杯時はスリープ（0 tick負荷）する。
 */
public final class MechanicalSorterBlockEntity extends BlockEntity implements LogisticsEndpoint {
    private ItemStack buffer = ItemStack.EMPTY;
    private ItemStack sample = ItemStack.EMPTY;
    private SorterMode mode = SorterMode.SAMPLE;
    private boolean scheduled;
    private boolean ticking;
    private int executedTickCount;

    public MechanicalSorterBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.MECHANICAL_SORTER_ENTITY.get(), pos, state);
    }

    public ItemStack buffer() {
        return buffer;
    }

    /** 詰まり時にプレイヤーが内部バッファを手動回収する。 */
    public ItemStack takeBufferManual(ServerLevel level) {
        if (buffer.isEmpty()) return ItemStack.EMPTY;
        ItemStack out = buffer.copy();
        buffer = ItemStack.EMPTY;
        setChanged();
        LogisticsWakeup.wakeAdjacent(level, worldPosition);
        wakeUp(level);
        return out;
    }

    public ItemStack sample() {
        return sample;
    }

    public SorterMode mode() {
        return mode;
    }

    public boolean isSleeping() {
        return !scheduled;
    }

    public int executedTickCount() {
        return executedTickCount;
    }

    public void setSample(ItemStack stack) {
        if (stack.isEmpty()) {
            sample = ItemStack.EMPTY;
        } else {
            // 型ゲージ見本: Item種別のみ比較するため1個コピーとして保持
            sample = new ItemStack(stack.getItem(), 1);
        }
        setChanged();
    }

    public void clearSample() {
        sample = ItemStack.EMPTY;
        setChanged();
    }

    public SorterMode cycleMode() {
        mode = mode.next();
        setChanged();
        return mode;
    }

    public void setMode(SorterMode newMode) {
        mode = newMode == null ? SorterMode.SAMPLE : newMode;
        setChanged();
    }

    public boolean matches(ItemStack stack) {
        if (stack.isEmpty()) return false;
        boolean sampleMatch = !sample.isEmpty() && stack.is(sample.getItem());
        double unitMass = CrateInventory.unitMassKg(stack);
        double moisture = stack.getOrDefault(NatureProperties.MOISTURE.get(), 0.0);
        return LogisticsMath.matchesSorter(mode, sampleMatch, unitMass, moisture);
    }

    public void wakeUp(ServerLevel level) {
        if (isRemoved() || ticking) return;
        if (!scheduled && canDoWork(level)) {
            scheduled = true;
            level.scheduleTick(worldPosition, getBlockState().getBlock(), LogisticsMath.SORTER_INTERVAL_TICKS);
        }
    }

    public void onScheduledTick(ServerLevel level) {
        scheduled = false;
        if (isRemoved()) return;
        ticking = true;
        try {
            executedTickCount++;

            boolean moved = false;
            if (!buffer.isEmpty()) {
                moved |= dispatchBuffer(level);
            }
            moved |= pullFromAbove(level);

            if (moved) {
                setChanged();
                LogisticsWakeup.wakeAdjacent(level, worldPosition);
            }

            if (canDoWork(level)) {
                scheduled = true;
                level.scheduleTick(worldPosition, getBlockState().getBlock(), LogisticsMath.SORTER_INTERVAL_TICKS);
            }
        } finally {
            ticking = false;
        }
    }

    private boolean dispatchBuffer(ServerLevel level) {
        BlockState state = getBlockState();
        Direction mainDir = state.getValue(MechanicalSorterBlock.FACING);
        Direction branchDir = MechanicalSorterBlock.branchDirection(state);

        int count = Math.min(LogisticsMath.SORTER_MAX_ITEMS, buffer.getCount());
        if (count <= 0) return false;

        ItemStack slice = buffer.copy();
        slice.setCount(count);
        var finalized = StationFoodAging.finalizeTransferStack(level, worldPosition, slice, level.getGameTime());
        if (finalized.isEmpty()) return false;
        slice = finalized.get();
        boolean matched = matches(slice);

        ItemStack remaining = slice;
        if (matched) {
            Optional<LogisticsEndpoint> branch = LogisticsEndpoint.Registry.find(
                    level, worldPosition.relative(branchDir), branchDir.getOpposite());
            if (branch.isPresent()) {
                remaining = branch.get().insert(level, branchDir.getOpposite(), remaining, false);
            }
        }
        // 不一致または分岐出口から溢れた分は本線出口へ送る
        if (!remaining.isEmpty()) {
            Optional<LogisticsEndpoint> main = LogisticsEndpoint.Registry.find(
                    level, worldPosition.relative(mainDir), mainDir.getOpposite());
            if (main.isPresent()) {
                remaining = main.get().insert(level, mainDir.getOpposite(), remaining, false);
            }
        }

        int moved = count - remaining.getCount();
        if (moved > 0) {
            buffer.shrink(moved);
            if (buffer.isEmpty()) buffer = ItemStack.EMPTY;
            return true;
        }
        return false;
    }

    private boolean pullFromAbove(ServerLevel level) {
        Optional<LogisticsEndpoint> above = LogisticsEndpoint.Registry.find(level, worldPosition.above(), Direction.DOWN);
        if (above.isEmpty()) return false;
        int space = buffer.isEmpty() ? 64 : (buffer.getMaxStackSize() - buffer.getCount());
        if (space <= 0) return false;

        int ask = Math.min(LogisticsMath.SORTER_MAX_ITEMS, space);
        ItemStack preview = above.get().extract(level, Direction.DOWN, ask, true);
        if (preview.isEmpty()) return false;
        if (!buffer.isEmpty() && !ItemStack.isSameItemSameComponents(buffer, preview)) return false;

        ItemStack pulled = above.get().extract(level, Direction.DOWN, ask, false);
        if (pulled.isEmpty()) return false;
        if (buffer.isEmpty()) {
            buffer = pulled;
        } else {
            buffer.grow(pulled.getCount());
        }
        return true;
    }

    private boolean canDoWork(ServerLevel level) {
        BlockState state = getBlockState();
        Direction mainDir = state.getValue(MechanicalSorterBlock.FACING);
        Direction branchDir = MechanicalSorterBlock.branchDirection(state);

        if (!buffer.isEmpty()) {
            ItemStack probe = buffer.copy();
            probe.setCount(1);
            var finalizedProbe = StationFoodAging.finalizeTransferStack(level, worldPosition, probe, level.getGameTime());
            if (finalizedProbe.isPresent()) {
                probe = finalizedProbe.get();
                if (matches(probe)) {
                    Optional<LogisticsEndpoint> branch = LogisticsEndpoint.Registry.find(
                            level, worldPosition.relative(branchDir), branchDir.getOpposite());
                    if (branch.isPresent() && branch.get().insert(level, branchDir.getOpposite(), probe, true).isEmpty()) {
                        return true;
                    }
                }
                Optional<LogisticsEndpoint> main = LogisticsEndpoint.Registry.find(
                        level, worldPosition.relative(mainDir), mainDir.getOpposite());
                if (main.isPresent() && main.get().insert(level, mainDir.getOpposite(), probe, true).isEmpty()) {
                    return true;
                }
            }
        }

        int space = buffer.isEmpty() ? 64 : (buffer.getMaxStackSize() - buffer.getCount());
        if (space > 0) {
            Optional<LogisticsEndpoint> above = LogisticsEndpoint.Registry.find(level, worldPosition.above(), Direction.DOWN);
            if (above.isPresent()) {
                ItemStack probe = above.get().extract(level, Direction.DOWN, 1, true);
                if (!probe.isEmpty() && (buffer.isEmpty() || ItemStack.isSameItemSameComponents(buffer, probe))) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean acceptsSide(Direction side) {
        Direction facing = getBlockState().getValue(MechanicalSorterBlock.FACING);
        return side == Direction.UP || side == facing.getOpposite();
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || !acceptsSide(side)) return stack.copy();
        if (buffer.isEmpty()) {
            int move = Math.min(stack.getMaxStackSize(), stack.getCount());
            if (!simulate) {
                buffer = stack.copy();
                buffer.setCount(move);
                setChanged();
                wakeUp(level);
            }
            if (move >= stack.getCount()) return ItemStack.EMPTY;
            ItemStack leftover = stack.copy();
            leftover.setCount(stack.getCount() - move);
            return leftover;
        }
        if (!ItemStack.isSameItemSameComponents(buffer, stack)) {
            return stack.copy();
        }
        int space = buffer.getMaxStackSize() - buffer.getCount();
        if (space <= 0) return stack.copy();
        int move = Math.min(space, stack.getCount());
        if (!simulate) {
            buffer.grow(move);
            setChanged();
            wakeUp(level);
        }
        if (move >= stack.getCount()) return ItemStack.EMPTY;
        ItemStack leftover = stack.copy();
        leftover.setCount(stack.getCount() - move);
        return leftover;
    }

    @Override
    public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            LogisticsWakeup.trackSleeper(serverLevel, worldPosition);
            wakeUp(serverLevel);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level instanceof ServerLevel serverLevel) {
            LogisticsWakeup.untrackSleeper(serverLevel, worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("mode", mode.id());
        if (!buffer.isEmpty()) tag.put("buffer", buffer.save(registries));
        if (!sample.isEmpty()) tag.put("sample", sample.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        mode = SorterMode.byId(tag.getString("mode"));
        buffer = tag.contains("buffer") ? ItemStack.parseOptional(registries, tag.getCompound("buffer")) : ItemStack.EMPTY;
        sample = tag.contains("sample") ? ItemStack.parseOptional(registries, tag.getCompound("sample")) : ItemStack.EMPTY;
    }
}
