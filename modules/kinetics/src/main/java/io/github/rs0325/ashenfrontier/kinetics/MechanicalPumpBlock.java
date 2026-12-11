package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.serialization.MapCodec;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.phys.BlockHitResult;

/**
 * 動力揚水ポンプ（mechanical_pump）。
 * 背面または上面の回転軸から動力を受けて直下の有限水源から16 kg水槽へ無人揚水する。
 */
public final class MechanicalPumpBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<MechanicalPumpBlock> CODEC = simpleCodec(MechanicalPumpBlock::new);

    public MechanicalPumpBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<MechanicalPumpBlock> codec() { return CODEC; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MechanicalPumpBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel serverLevel) {
            KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.is(KineticsContent.item("wooden_mallet"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer
                    && serverLevel.getBlockEntity(pos) instanceof MechanicalPumpBlockEntity entity) {
                var wear = stack.get(ItemProperties.WEAR);
                if (wear != null && wear.value() + 1.0 > wear.maximum()) {
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
                    return ItemInteractionResult.CONSUME;
                }
                if (entity.isWornOut()) {
                    if (!serverPlayer.isCreative() && !consumeBoard(serverPlayer)) {
                        serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repair_needs_board"), true);
                        return ItemInteractionResult.CONSUME;
                    }
                    entity.repair();
                    damageMallet(serverPlayer, stack);
                    KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
                    KineticNetworkManager.get(serverLevel).flushNow();
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repaired"), true);
                    return ItemInteractionResult.CONSUME;
                }
                Direction next = state.getValue(FACING).getClockWise();
                serverLevel.setBlock(pos, state.setValue(FACING, next), Block.UPDATE_ALL);
                damageMallet(serverPlayer, stack);
                KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
                KineticNetworkManager.get(serverLevel).flushNow();
                serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.rotated"), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.has(RelicProperties.CONTENT_MASS.get())) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer
                    && serverLevel.getBlockEntity(pos) instanceof MechanicalPumpBlockEntity entity) {
                entity.interactContainer(serverLevel, serverPlayer, hand);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer
                && serverLevel.getBlockEntity(pos) instanceof MechanicalPumpBlockEntity entity) {
            entity.refreshIntake(serverLevel);
            entity.describe(serverPlayer);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    private static boolean consumeBoard(ServerPlayer player) {
        var board = KineticsContent.item("timber_board");
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(board) && !s.isEmpty()) {
                s.shrink(1);
                return true;
            }
        }
        return false;
    }

    private static void damageMallet(ServerPlayer player, ItemStack mallet) {
        if (player.isCreative()) return;
        var wear = mallet.get(ItemProperties.WEAR);
        if (wear != null) {
            mallet.set(ItemProperties.WEAR, ItemProperties.Wear.of(Math.min(wear.maximum(), wear.value() + 1.0), wear.maximum()));
        }
    }
}
