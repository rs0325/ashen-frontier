package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 回転できる静的な破断材。廃墟建材は枠線・エンティティ衝突をフルブロックとし、自然物はモデルと同じ固定boxを使う。 */
final class RuinBlock extends HorizontalDirectionalBlock {
    final RuinGeometry geometry;
    private final boolean fullBlock;
    private final VoxelShape[] shapes = new VoxelShape[4];

    RuinBlock(RuinGeometry geometry, Properties properties) {
        this(geometry, properties, false);
    }

    RuinBlock(RuinGeometry geometry, Properties properties, boolean fullBlock) {
        super(properties);
        this.geometry = geometry;
        this.fullBlock = fullBlock;
        for (var direction : Direction.Plane.HORIZONTAL) {
            shapes[direction.get2DDataValue()] = geometry.shape(geometry.oriented(direction));
        }
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(properties -> new RuinBlock(geometry, properties, fullBlock));
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return fullBlock ? Shapes.block() : shapes[state.getValue(FACING).get2DDataValue()];
    }

    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return fullBlock && context != CollisionContext.empty() ? Shapes.block() : shapes[state.getValue(FACING).get2DDataValue()];
    }

    @Override protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes[state.getValue(FACING).get2DDataValue()];
    }

    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return fullBlock || super.propagatesSkylightDown(state, level, pos);
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }
}
