package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/**
 * バニラチェスト・樽向けの内部専用LogisticsEndpointアダプタ。
 * 設計正本に従い、ドロッパー・ディスペンサー・ホッパーには接続しない。
 */
public final class VanillaStorageAdapters {
    private static boolean registered;

    private VanillaStorageAdapters() {}

    public static void register() {
        if (registered) return;
        registered = true;
        LogisticsEndpoint.Registry.registerAdapter(ChestBlockEntity.class, chest -> new ContainerEndpoint(
                level -> {
                    var state = chest.getBlockState();
                    if (state.getBlock() instanceof ChestBlock chestBlock) {
                        Container resolved = ChestBlock.getContainer(chestBlock, state, level, chest.getBlockPos(), true);
                        if (resolved != null) return resolved;
                    }
                    return chest;
                }
        ));
        LogisticsEndpoint.Registry.registerAdapter(BarrelBlockEntity.class, barrel -> new ContainerEndpoint(level -> barrel));
    }

    @FunctionalInterface
    private interface ContainerResolver {
        Container resolve(ServerLevel level);
    }

    private record ContainerEndpoint(ContainerResolver resolver) implements LogisticsEndpoint {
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
                    }
                    return result;
                }
            }
            return ItemStack.EMPTY;
        }
    }
}
