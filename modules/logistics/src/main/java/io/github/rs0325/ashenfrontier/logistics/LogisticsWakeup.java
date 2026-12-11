package io.github.rs0325.ashenfrontier.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 保管箱・搬送設備の中身が変化したとき、隣接してスリープ中のシュート・コンベア・仕分け器だけを起床させる。
 */
final class LogisticsWakeup {
    private LogisticsWakeup() {}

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
