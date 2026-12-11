package io.github.rs0325.ashenfrontier.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 保管箱・搬送設備の中身が変化したとき、隣接してスリープ中のシュート・コンベア・仕分け器だけを起床させる。
 * またチャンク境界で隣接チャンクが後からロードされた際にも取りこぼしなく起床させる。
 */
final class LogisticsWakeup {
    private static final Map<ServerLevel, Set<BlockPos>> LOADED_SLEEPERS = new IdentityHashMap<>();

    private LogisticsWakeup() {}

    static void trackSleeper(ServerLevel level, BlockPos pos) {
        LOADED_SLEEPERS.computeIfAbsent(level, k -> new HashSet<>()).add(pos.immutable());
    }

    static void untrackSleeper(ServerLevel level, BlockPos pos) {
        Set<BlockPos> set = LOADED_SLEEPERS.get(level);
        if (set != null) set.remove(pos);
    }

    static void onLevelUnload(ServerLevel level) {
        LOADED_SLEEPERS.remove(level);
    }

    static void wakeBorderChutesAndSorters(ServerLevel level, ChunkPos loadedChunk) {
        Set<BlockPos> set = LOADED_SLEEPERS.get(level);
        if (set == null || set.isEmpty()) return;
        for (BlockPos pos : List.copyOf(set)) {
            int dx = Math.abs((pos.getX() >> 4) - loadedChunk.x);
            int dz = Math.abs((pos.getZ() >> 4) - loadedChunk.z);
            if (dx <= 1 && dz <= 1 && (dx + dz <= 1)) {
                wakeAt(level, pos);
            }
        }
    }

    static void wakeAdjacent(ServerLevel level, BlockPos pos) {
        for (Direction dir : Direction.values()) {
            wakeAt(level, pos.relative(dir));
        }
        // 斜め45°シュート（上＋水平1マス）や傾斜コンベア（上/下＋水平1マス）にも通知する
        for (Direction h : Direction.Plane.HORIZONTAL) {
            wakeAt(level, pos.above().relative(h));
            wakeAt(level, pos.below().relative(h));
        }
    }

    static void wakeAt(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof WoodenChuteBlockEntity chute) {
            chute.wakeUp(level);
        } else if (be instanceof MechanicalSorterBlockEntity sorter) {
            sorter.wakeUp(level);
        } else if (be instanceof BeltConveyorBlockEntity belt) {
            belt.wakeSpan(level);
        }
    }
}
