package io.github.rs0325.ashenfrontier.logistics;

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
 * 木製重力シュートのBlockEntity。
 * 内部1スタック保持。20 tickごとに最大8個または4.0 kgを真下/斜め45°下へ重力移送し、
 * 空・下流満杯・RS遮断時はスケジュールを止めてスリープ（0 tick負荷）する。
 */
public final class WoodenChuteBlockEntity extends BlockEntity implements LogisticsEndpoint {
    private ItemStack buffer = ItemStack.EMPTY;
    private boolean scheduled;
    private boolean ticking;
    private int executedTickCount;

    public WoodenChuteBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.WOODEN_CHUTE_ENTITY.get(), pos, state);
    }

    public ItemStack buffer() {
        return buffer;
    }

    public boolean isSleeping() {
        return !scheduled;
    }

    public int executedTickCount() {
        return executedTickCount;
    }

    public void wakeUp(ServerLevel level) {
        if (isRemoved() || ticking) return;
        if (getBlockState().getValue(WoodenChuteBlock.POWERED)) {
            scheduled = false;
            return;
        }
        if (!scheduled && canDoWork(level)) {
            scheduled = true;
            level.scheduleTick(worldPosition, getBlockState().getBlock(), LogisticsMath.CHUTE_INTERVAL_TICKS);
        }
    }

    public void onScheduledTick(ServerLevel level) {
        scheduled = false;
        if (isRemoved()) return;
        BlockState state = getBlockState();
        if (state.getValue(WoodenChuteBlock.POWERED)) {
            return;
        }
        ticking = true;
        try {
            executedTickCount++;

            boolean moved = false;

            // 1. 内部バッファから真下または斜め45°下へ押し出し
            if (!buffer.isEmpty()) {
                moved |= pushToDownstream(level, state);
            }

            // 2. 直上の搬送窓口から内部バッファへ重力吸い込み
            moved |= pullFromUpstream(level);

            if (moved) {
                setChanged();
                LogisticsWakeup.wakeAdjacent(level, worldPosition);
            }

            // 次周期に処理できる見込みがあるときのみ再スケジュール（空・下流満杯時はスリープ）
            if (canDoWork(level)) {
                scheduled = true;
                level.scheduleTick(worldPosition, state.getBlock(), LogisticsMath.CHUTE_INTERVAL_TICKS);
            }
        } finally {
            ticking = false;
        }
    }

    private boolean pushToDownstream(ServerLevel level, BlockState state) {
        Direction outlet = state.getValue(WoodenChuteBlock.OUTLET);
        BlockPos destPos = WoodenChuteBlock.targetPos(worldPosition, outlet);
        Optional<EndpointWithSide> target = resolveDownstream(level, destPos, outlet);
        if (target.isEmpty()) return false;

        int maxMove = LogisticsMath.chuteMaxTransferCount(CrateInventory.unitMassKg(buffer));
        int count = Math.min(maxMove, buffer.getCount());
        if (count <= 0) return false;

        ItemStack slice = buffer.copy();
        slice.setCount(count);
        var finalized = StationFoodAging.finalizeTransferStack(level, worldPosition, slice, level.getGameTime());
        if (finalized.isEmpty()) return false;
        ItemStack leftover = target.get().endpoint().insert(level, target.get().side(), finalized.get(), false);
        int transferred = count - leftover.getCount();
        if (transferred > 0) {
            buffer.shrink(transferred);
            if (buffer.isEmpty()) buffer = ItemStack.EMPTY;
            return true;
        }
        return false;
    }

    private boolean pullFromUpstream(ServerLevel level) {
        Optional<LogisticsEndpoint> above = LogisticsEndpoint.Registry.find(level, worldPosition.above(), Direction.DOWN);
        if (above.isEmpty()) return false;

        int space = buffer.isEmpty() ? 64 : (buffer.getMaxStackSize() - buffer.getCount());
        if (space <= 0) return false;

        ItemStack preview = above.get().extract(level, Direction.DOWN, Math.min(LogisticsMath.CHUTE_MAX_ITEMS, space), true);
        if (preview.isEmpty()) return false;
        if (!buffer.isEmpty() && !ItemStack.isSameItemSameComponents(buffer, preview)) return false;

        int cap = Math.min(space, LogisticsMath.chuteMaxTransferCount(CrateInventory.unitMassKg(preview)));
        if (cap <= 0) return false;

        ItemStack pulled = above.get().extract(level, Direction.DOWN, cap, false);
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
        if (state.getValue(WoodenChuteBlock.POWERED)) return false;

        if (!buffer.isEmpty()) {
            Direction outlet = state.getValue(WoodenChuteBlock.OUTLET);
            BlockPos destPos = WoodenChuteBlock.targetPos(worldPosition, outlet);
            Optional<EndpointWithSide> target = resolveDownstream(level, destPos, outlet);
            if (target.isPresent()) {
                ItemStack probe = buffer.copy();
                probe.setCount(1);
                var finalizedProbe = StationFoodAging.finalizeTransferStack(level, worldPosition, probe, level.getGameTime());
                if (finalizedProbe.isPresent()) {
                    ItemStack leftover = target.get().endpoint().insert(level, target.get().side(), finalizedProbe.get(), true);
                    if (leftover.isEmpty()) return true;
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

    private record EndpointWithSide(LogisticsEndpoint endpoint, Direction side) {}

    private static Optional<EndpointWithSide> resolveDownstream(ServerLevel level, BlockPos destPos, Direction outlet) {
        Optional<LogisticsEndpoint> fromTop = LogisticsEndpoint.Registry.find(level, destPos, Direction.UP);
        if (fromTop.isPresent()) {
            return Optional.of(new EndpointWithSide(fromTop.get(), Direction.UP));
        }
        if (outlet.getAxis().isHorizontal()) {
            Direction side = outlet.getOpposite();
            Optional<LogisticsEndpoint> fromSide = LogisticsEndpoint.Registry.find(level, destPos, side);
            if (fromSide.isPresent()) {
                return Optional.of(new EndpointWithSide(fromSide.get(), side));
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean acceptsSide(Direction side) {
        return true;
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || side == Direction.DOWN) return stack.copy();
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
        if (buffer.isEmpty() || maxCount <= 0) return ItemStack.EMPTY;
        int take = Math.min(maxCount, buffer.getCount());
        ItemStack out = buffer.copy();
        out.setCount(take);
        var finalized = StationFoodAging.finalizeTransferStack(level, worldPosition, out, level.getGameTime());
        if (finalized.isEmpty()) return ItemStack.EMPTY;
        if (!simulate) {
            buffer.shrink(take);
            if (buffer.isEmpty()) buffer = ItemStack.EMPTY;
            setChanged();
            wakeUp(level);
        }
        return finalized.get();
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
        if (!buffer.isEmpty()) {
            tag.put("buffer", buffer.save(registries));
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        buffer = tag.contains("buffer") ? ItemStack.parseOptional(registries, tag.getCompound("buffer")) : ItemStack.EMPTY;
    }
}
