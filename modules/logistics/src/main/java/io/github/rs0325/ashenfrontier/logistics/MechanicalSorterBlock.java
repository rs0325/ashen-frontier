package io.github.rs0325.ashenfrontier.logistics;

import com.mojang.serialization.MapCodec;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 機械式仕分け器（動力不要・2方向分岐）。
 * 上面/背面から搬入し、本線（FACING）と分岐（CWまたはCCW）へ20 tickごとに最大4個振り分ける。
 */
public final class MechanicalSorterBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<MechanicalSorterBlock> CODEC = simpleCodec(MechanicalSorterBlock::new);
    public static final BooleanProperty BRANCH_LEFT = BooleanProperty.create("branch_left");

    public MechanicalSorterBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(BRANCH_LEFT, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, BRANCH_LEFT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection()).setValue(BRANCH_LEFT, false);
    }

    public static Direction branchDirection(BlockState state) {
        Direction main = state.getValue(FACING);
        return state.getValue(BRANCH_LEFT) ? main.getCounterClockWise() : main.getClockWise();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MechanicalSorterBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof MechanicalSorterBlockEntity sorter) {
            sorter.wakeUp(serverLevel);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof MechanicalSorterBlockEntity sorter) {
            sorter.wakeUp(serverLevel);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof MechanicalSorterBlockEntity sorter) {
            sorter.onScheduledTick(level);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;

        if (stack.is(KineticsContent.item("wooden_mallet"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer
                    && level.getBlockEntity(pos) instanceof MechanicalSorterBlockEntity sorter) {
                if (!LogisticsActions.consumeMallet(serverPlayer, stack)) {
                    return ItemInteractionResult.CONSUME;
                }
                boolean nextLeft = !state.getValue(BRANCH_LEFT);
                level.setBlock(pos, state.setValue(BRANCH_LEFT, nextLeft), Block.UPDATE_ALL);
                sorter.wakeUp(serverLevel);
                serverPlayer.displayClientMessage(Component.translatable(
                        nextLeft ? "logistics.ashen_frontier.sorter.branch_left" : "logistics.ashen_frontier.sorter.branch_right"), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.isClientSide) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!(player instanceof ServerPlayer serverPlayer)
                || !(level.getBlockEntity(pos) instanceof MechanicalSorterBlockEntity sorter)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        if (sorter.mode() == SorterMode.SAMPLE) {
            sorter.setSample(stack);
            sorter.wakeUp(serverPlayer.serverLevel());
            serverPlayer.displayClientMessage(Component.translatable("logistics.ashen_frontier.sorter.sample_set",
                    stack.getHoverName()), true);
            return ItemInteractionResult.CONSUME;
        }

        ItemStack leftover = sorter.insert(serverPlayer.serverLevel(), Direction.UP, stack.copy(), false);
        if (leftover.getCount() != stack.getCount()) {
            if (!serverPlayer.isCreative()) {
                stack.setCount(leftover.getCount());
            }
            return ItemInteractionResult.CONSUME;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof MechanicalSorterBlockEntity sorter) {
            if (serverPlayer.isShiftKeyDown()) {
                SorterMode next = sorter.cycleMode();
                sorter.wakeUp(serverPlayer.serverLevel());
                serverPlayer.displayClientMessage(Component.translatable("logistics.ashen_frontier.sorter.mode_changed",
                        Component.translatable(next.translationKey())), true);
            } else if (!sorter.buffer().isEmpty()) {
                // 両出口詰まり等で滞留した内部バッファを素手右クリックで安全に回収できるようにする
                ItemStack taken = sorter.takeBufferManual(serverPlayer.serverLevel());
                if (!taken.isEmpty() && !serverPlayer.getInventory().add(taken)) {
                    serverPlayer.drop(taken, false);
                }
            } else if (sorter.mode() == SorterMode.SAMPLE && !sorter.sample().isEmpty()) {
                sorter.clearSample();
                serverPlayer.displayClientMessage(Component.translatable("logistics.ashen_frontier.sorter.sample_cleared"), true);
            } else {
                serverPlayer.displayClientMessage(Component.translatable("logistics.ashen_frontier.sorter.mode_changed",
                        Component.translatable(sorter.mode().translationKey())), true);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
                && level.getBlockEntity(pos) instanceof MechanicalSorterBlockEntity sorter) {
            ItemStack held = sorter.buffer();
            if (!held.isEmpty()) {
                Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, held);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
