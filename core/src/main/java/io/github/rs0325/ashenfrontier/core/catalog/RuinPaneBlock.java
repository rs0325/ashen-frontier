package io.github.rs0325.ashenfrontier.core.catalog;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 標準paneの状態・水・回転を使い、接続先と破損形状を維持しつつ枠線・エンティティ衝突をフルブロックにする。 */
public final class RuinPaneBlock extends IronBarsBlock {
    final RuinGeometry arm;

    RuinPaneBlock(boolean broken, Properties properties) {
        super(properties);
        arm = broken ? RuinGeometry.BROKEN_PANE_ARM : RuinGeometry.PANE_ARM;
        for (int mask = 0; mask < 16; mask++) {
            var shape = RuinGeometry.PANE_POST.shape(RuinGeometry.PANE_POST.boxes);
            for (var direction : Direction.Plane.HORIZONTAL)
                if ((mask & (1 << direction.get2DDataValue())) != 0)
                    shape = Shapes.or(shape, arm.shape(arm.oriented(direction)));
            shapeByIndex[mask] = shape;
            collisionShapeByIndex[mask] = shape;
        }
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return context == CollisionContext.empty() ? super.getCollisionShape(state, level, pos, context) : Shapes.block();
    }

    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return !state.getValue(WATERLOGGED);
    }

    /** 制作時と設置時に同じ接続先を判定する。faceは相手から窓へ向く支持面。 */
    private static boolean connectsTo(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        var block = state.getBlock();
        if (block instanceof RuinPaneBlock || state.is(Blocks.GLASS_PANE)) return true;
        var id = BuiltInRegistries.BLOCK.getKey(block);
        if (id.getNamespace().equals("minecraft") && block instanceof StainedGlassPaneBlock) return true;
        if (id.getNamespace().equals("ashen_frontier") && switch (id.getPath()) {
            case "clear_glass_window", "clouded_glass_window", "cracked_glass_window", "broken_glass_window" -> true;
            default -> false;
        }) return true;
        return !isExceptionForConnection(state) && state.isCollisionShapeFullBlock(level, pos)
                && state.isFaceSturdy(level, pos, face);
    }

    /** 全棟の読取ビューにも使える四方接続解決。水の状態は変更しない。 */
    public BlockState resolveConnections(BlockState state, BlockGetter level, BlockPos pos) {
        for (var direction : Direction.Plane.HORIZONTAL) {
            var other = pos.relative(direction);
            state = state.setValue(PROPERTY_BY_DIRECTION.get(direction),
                    connectsTo(level.getBlockState(other), level, other, direction.getOpposite()));
        }
        return state;
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return resolveConnections(super.getStateForPlacement(context), context.getLevel(), context.getClickedPos());
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        var updated = super.updateShape(state, direction, neighbor, level, pos, neighborPos);
        return direction.getAxis().isHorizontal()
                ? updated.setValue(PROPERTY_BY_DIRECTION.get(direction),
                        connectsTo(neighbor, level, neighborPos, direction.getOpposite())) : updated;
    }
}
