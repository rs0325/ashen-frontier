package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;

/**
 * バニラチェスト・樽向けの内部専用LogisticsEndpointアダプタ。
 * 設計正本に従い、ドロッパー・ディスペンサー・ホッパーには接続しない。
 * 搬入出・プレイヤーGUI操作の双方で隣接スリープ中の搬送設備を起床させる。
 */
public final class VanillaStorageAdapters {
    private static boolean registered;

    private VanillaStorageAdapters() {}

    public static void register() {
        if (registered) return;
        registered = true;
        LogisticsEndpoint.Registry.registerAdapter(ChestBlockEntity.class, chest -> new ContainerEndpoint(
                chest.getBlockPos(),
                level -> {
                    var state = chest.getBlockState();
                    if (state.getBlock() instanceof ChestBlock chestBlock) {
                        Container resolved = ChestBlock.getContainer(chestBlock, state, level, chest.getBlockPos(), true);
                        if (resolved != null) return resolved;
                    }
                    return chest;
                }
        ));
        LogisticsEndpoint.Registry.registerAdapter(BarrelBlockEntity.class, barrel -> new ContainerEndpoint(
                barrel.getBlockPos(),
                level -> barrel
        ));
        NeoForge.EVENT_BUS.addListener(VanillaStorageAdapters::onContainerClose);
    }

    private static void onContainerClose(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getContainer() instanceof ChestMenu chestMenu)) return;
        wakeForContainer(player.serverLevel(), chestMenu.getContainer());
    }

    private static void wakeForContainer(ServerLevel level, Container container) {
        if (container instanceof ChestBlockEntity chest) {
            wakeVanillaBlock(level, chest.getBlockPos());
        } else if (container instanceof BarrelBlockEntity barrel) {
            LogisticsWakeup.wakeAdjacent(level, barrel.getBlockPos());
        } else if (container instanceof CompoundContainer compound) {
            // ダブルチェストの両側座標の隣接搬送設備を起床させる
            for (BlockEntity be : findCompoundHalves(level, compound)) {
                LogisticsWakeup.wakeAdjacent(level, be.getBlockPos());
            }
        }
    }

    private static java.util.List<BlockEntity> findCompoundHalves(ServerLevel level, CompoundContainer compound) {
        java.util.List<BlockEntity> halves = new java.util.ArrayList<>(2);
        try {
            var f1 = CompoundContainer.class.getDeclaredField("container1");
            var f2 = CompoundContainer.class.getDeclaredField("container2");
            f1.setAccessible(true);
            f2.setAccessible(true);
            if (f1.get(compound) instanceof BlockEntity b1) halves.add(b1);
            if (f2.get(compound) instanceof BlockEntity b2) halves.add(b2);
        } catch (ReflectiveOperationException ignored) {
            // リフレクション不可時は無視
        }
        return halves;
    }

    private static void wakeVanillaBlock(ServerLevel level, BlockPos pos) {
        LogisticsWakeup.wakeAdjacent(level, pos);
        if (!level.hasChunkAt(pos)) return;
        var state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            Direction connected = ChestBlock.getConnectedDirection(state);
            LogisticsWakeup.wakeAdjacent(level, pos.relative(connected));
        }
    }

    @FunctionalInterface
    private interface ContainerResolver {
        Container resolve(ServerLevel level);
    }

    private record ContainerEndpoint(BlockPos anchorPos, ContainerResolver resolver) implements LogisticsEndpoint {
        @Override
        public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
            if (stack.isEmpty()) return ItemStack.EMPTY;
            Container container = resolver.resolve(level);
            if (container == null) return stack.copy();

            int remaining = stack.getCount();
            int size = container.getContainerSize();

            // 1. 既存同種スタックへマージ
            for (int i = 0; i < size && remaining > 0; i++) {
                ItemStack existing = container.getItem(i);
                if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, stack)
                        && container.canPlaceItem(i, stack)) {
                    int limit = Math.min(container.getMaxStackSize(stack), existing.getMaxStackSize());
                    int space = limit - existing.getCount();
                    if (space > 0) {
                        int move = Math.min(space, remaining);
                        if (!simulate) {
                            existing.grow(move);
                        }
                        remaining -= move;
                    }
                }
            }

            // 2. 空きスロットへ配置
            for (int i = 0; i < size && remaining > 0; i++) {
                if (container.getItem(i).isEmpty() && container.canPlaceItem(i, stack)) {
                    int limit = Math.min(container.getMaxStackSize(stack), stack.getMaxStackSize());
                    int move = Math.min(limit, remaining);
                    if (!simulate) {
                        ItemStack placed = stack.copy();
                        placed.setCount(move);
                        container.setItem(i, placed);
                    }
                    remaining -= move;
                }
            }

            if (!simulate && remaining < stack.getCount()) {
                container.setChanged();
                wakeVanillaBlock(level, anchorPos);
            }
            if (remaining <= 0) return ItemStack.EMPTY;
            ItemStack leftover = stack.copy();
            leftover.setCount(remaining);
            return leftover;
        }

        @Override
        public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
            if (maxCount <= 0) return ItemStack.EMPTY;
            Container container = resolver.resolve(level);
            if (container == null) return ItemStack.EMPTY;

            int size = container.getContainerSize();
            for (int i = 0; i < size; i++) {
                ItemStack existing = container.getItem(i);
                if (!existing.isEmpty()) {
                    int take = Math.min(maxCount, existing.getCount());
                    ItemStack result = existing.copy();
                    result.setCount(take);
                    if (!simulate) {
                        existing.shrink(take);
                        if (existing.isEmpty()) {
                            container.setItem(i, ItemStack.EMPTY);
                        }
                        container.setChanged();
                        wakeVanillaBlock(level, anchorPos);
                    }
                    return result;
                }
            }
            return ItemStack.EMPTY;
        }
    }
}
