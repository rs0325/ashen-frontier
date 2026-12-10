package io.github.rs0325.ashenfrontier.core.catalog;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;

/** フルブロックの劣化ガラス。同系統の隣接接触面を相互にカリングし、採光・非窒息を保つ。 */
public final class RuinGlassBlock extends TransparentBlock {
    RuinGlassBlock(Properties properties) {
        super(properties.noOcclusion()
                .isValidSpawn((state, level, pos, type) -> false)
                .isRedstoneConductor((state, level, pos) -> false)
                .isSuffocating((state, level, pos) -> false)
                .isViewBlocking((state, level, pos) -> false));
    }

    @Override
    protected boolean skipRendering(BlockState state, BlockState adjacentState, Direction side) {
        return adjacentState.getBlock() instanceof RuinGlassBlock || super.skipRendering(state, adjacentState, side);
    }
}
