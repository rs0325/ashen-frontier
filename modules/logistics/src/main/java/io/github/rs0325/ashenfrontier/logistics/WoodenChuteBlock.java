package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.kinetics.KineticsContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 木製重力シュート（動力不要）。
 * 真下（OUTLET=DOWN、垂直90°）または斜め下（OUTLET=N/S/E/W、水平1+下1の45°）へのみ重力搬送し、
 * 水平横移動・上り移動は行わない。RS信号でシャッター閉鎖、空/満杯時はスリープする。
 */
public final class WoodenChuteBlock extends Block implements EntityBlock {
    public static final DirectionProperty OUTLET = DirectionProperty.create("outlet",
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 16, 14);

    public WoodenChuteBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(OUTLET, Direction.DOWN)
                .setValue(POWERED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(OUTLET, POWERED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction clicked = ctx.getClickedFace();
        Direction outlet;
        if (clicked.getAxis().isHorizontal()) {
            outlet = clicked.getOpposite();
        } else if (ctx.getPlayer() != null && ctx.getPlayer().isShiftKeyDown()) {
            outlet = ctx.getHorizontalDirection();
        } else {
            outlet = Direction.DOWN;
        }
        boolean powered = ctx.getLevel().hasNeighborSignal(ctx.getClickedPos());
        return defaultBlockState().setValue(OUTLET, outlet).setValue(POWERED, powered);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        Direction out = state.getValue(OUTLET);
        return out == Direction.DOWN ? state : state.setValue(OUTLET, rotation.rotate(out));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        Direction out = state.getValue(OUTLET);
        return out == Direction.DOWN ? state : state.setValue(OUTLET, mirror.mirror(out));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WoodenChuteBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof WoodenChuteBlockEntity chute) {
            chute.wakeUp(serverLevel);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (level.isClientSide) return;
        boolean nowPowered = level.hasNeighborSignal(pos);
        if (nowPowered != state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, nowPowered), Block.UPDATE_ALL);
        }
        if (!nowPowered && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof WoodenChuteBlockEntity chute) {
            chute.wakeUp(serverLevel);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof WoodenChuteBlockEntity chute) {
            chute.onScheduledTick(level);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;

        if (stack.is(KineticsContent.item("wooden_mallet"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (!LogisticsActions.consumeMallet(serverPlayer, stack)) {
                    return ItemInteractionResult.CONSUME;
                }
                Direction next = cycleOutlet(state.getValue(OUTLET));
                level.setBlock(pos, state.setValue(OUTLET, next), Block.UPDATE_ALL);
                if (level.getBlockEntity(pos) instanceof WoodenChuteBlockEntity chute) {
                    chute.wakeUp(serverLevel);
                }
                serverPlayer.displayClientMessage(Component.translatable("logistics.ashen_frontier.chute.outlet",
                        Component.translatable("logistics.ashen_frontier.dir." + next.getSerializedName())), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.isClientSide) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof WoodenChuteBlockEntity chute) {
            ItemStack leftover = chute.insert(serverPlayer.serverLevel(), Direction.UP, stack.copy(), false);
            if (leftover.getCount() != stack.getCount()) {
                if (!serverPlayer.isCreative()) {
                    stack.setCount(leftover.getCount());
                }
                return ItemInteractionResult.CONSUME;
            }
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof WoodenChuteBlockEntity chute) {
            ItemStack taken = chute.extract(serverPlayer.serverLevel(), Direction.DOWN, 64, false);
            if (!taken.isEmpty()) {
                if (!serverPlayer.getInventory().add(taken)) {
                    serverPlayer.drop(taken, false);
                }
                return InteractionResult.CONSUME;
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
                && level.getBlockEntity(pos) instanceof WoodenChuteBlockEntity chute) {
            ItemStack held = chute.buffer();
            if (!held.isEmpty()) {
                Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, held);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    public static Direction cycleOutlet(Direction current) {
        return switch (current) {
            case DOWN -> Direction.NORTH;
            case NORTH -> Direction.EAST;
            case EAST -> Direction.SOUTH;
            case SOUTH -> Direction.WEST;
            default -> Direction.DOWN;
        };
    }

    /** シュートの重力排出先座標（真下または斜め45°下のみ）。 */
    public static BlockPos targetPos(BlockPos selfPos, Direction outlet) {
        if (outlet == Direction.DOWN || outlet == Direction.UP) {
            return selfPos.below();
        }
        return selfPos.relative(outlet).below();
    }
}
