package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.serialization.MapCodec;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 6方向3D接続と水没を持つ中・小鉄骨ブロック。64通りの接続形状を水と共有キャッシュする。 */
public final class RuinSteelFrameBlock extends Block implements SimpleWaterloggedBlock {
    public static final BooleanProperty NORTH = PipeBlock.NORTH;
    public static final BooleanProperty EAST = PipeBlock.EAST;
    public static final BooleanProperty SOUTH = PipeBlock.SOUTH;
    public static final BooleanProperty WEST = PipeBlock.WEST;
    public static final BooleanProperty UP = PipeBlock.UP;
    public static final BooleanProperty DOWN = PipeBlock.DOWN;
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    public static final Map<Direction, BooleanProperty> PROPERTY_BY_DIRECTION = PipeBlock.PROPERTY_BY_DIRECTION;

    final RuinGeometry core;
    final RuinGeometry arm;
    final RuinGeometry armX;
    private final VoxelShape[] shapes = new VoxelShape[64];

    RuinSteelFrameBlock(RuinGeometry core, RuinGeometry arm, RuinGeometry armX, Properties properties) {
        super(properties);
        this.core = core;
        this.arm = arm;
        this.armX = armX;
        registerDefaultState(stateDefinition.any()
                .setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false)
                .setValue(WEST, false).setValue(UP, false).setValue(DOWN, false)
                .setValue(WATERLOGGED, false));
        var coreShape = core.shape(core.boxes);
        for (int mask = 0; mask < 64; mask++) {
            var shape = coreShape;
            for (var direction : Direction.values()) {
                if ((mask & (1 << direction.get3DDataValue())) != 0) {
                    shape = Shapes.or(shape, arm.shape(armBoxesFor(direction)));
                }
            }
            shapes[mask] = shape;
        }
    }

    int[][] armBoxesFor(Direction direction) {
        return switch (direction) {
            case WEST -> armX.boxes;
            case EAST -> armX.oriented(Direction.SOUTH);
            default -> arm.oriented(direction);
        };
    }

    @Override protected MapCodec<? extends Block> codec() {
        return simpleCodec(properties -> new RuinSteelFrameBlock(core, arm, armX, properties));
    }

    private static boolean connectsTo(BlockState neighbor, BlockGetter level, BlockPos neighborPos, Direction direction) {
        var block = neighbor.getBlock();
        if (block instanceof RuinSteelFrameBlock) return true;
        var opposite = direction.getOpposite();
        if (block instanceof RuinBeamBlock) {
            return neighbor.isFaceSturdy(level, neighborPos, opposite)
                    || neighbor.getValue(RotatedPillarBlock.AXIS) == direction.getAxis();
        }
        return !isExceptionForConnection(neighbor) && neighbor.isFaceSturdy(level, neighborPos, opposite);
    }

    /** 構造物変換や設置時に共通の6方向接続を解決する。水没状態は変更しない。 */
    public BlockState resolveConnections(BlockState state, BlockGetter level, BlockPos pos) {
        for (var direction : Direction.values()) {
            var other = pos.relative(direction);
            state = state.setValue(PROPERTY_BY_DIRECTION.get(direction),
                    connectsTo(level.getBlockState(other), level, other, direction));
        }
        return state;
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var fluid = level.getFluidState(pos);
        return resolveConnections(defaultBlockState().setValue(WATERLOGGED, fluid.getType() == Fluids.WATER), level, pos);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        return state.setValue(PROPERTY_BY_DIRECTION.get(direction), connectsTo(neighbor, level, neighborPos, direction));
    }

    private static int shapeIndex(BlockState state) {
        int mask = 0;
        for (var direction : Direction.values()) {
            if (state.getValue(PROPERTY_BY_DIRECTION.get(direction))) {
                mask |= 1 << direction.get3DDataValue();
            }
        }
        return mask;
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes[shapeIndex(state)];
    }

    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes[shapeIndex(state)];
    }

    @Override protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return !state.getValue(WATERLOGGED);
    }

    @Override protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_180 -> state.setValue(NORTH, state.getValue(SOUTH)).setValue(EAST, state.getValue(WEST))
                    .setValue(SOUTH, state.getValue(NORTH)).setValue(WEST, state.getValue(EAST));
            case COUNTERCLOCKWISE_90 -> state.setValue(NORTH, state.getValue(EAST)).setValue(EAST, state.getValue(SOUTH))
                    .setValue(SOUTH, state.getValue(WEST)).setValue(WEST, state.getValue(NORTH));
            case CLOCKWISE_90 -> state.setValue(NORTH, state.getValue(WEST)).setValue(EAST, state.getValue(NORTH))
                    .setValue(SOUTH, state.getValue(EAST)).setValue(WEST, state.getValue(SOUTH));
            default -> state;
        };
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return switch (mirror) {
            case LEFT_RIGHT -> state.setValue(NORTH, state.getValue(SOUTH)).setValue(SOUTH, state.getValue(NORTH));
            case FRONT_BACK -> state.setValue(EAST, state.getValue(WEST)).setValue(WEST, state.getValue(EAST));
            default -> state;
        };
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN, WATERLOGGED);
    }
}
