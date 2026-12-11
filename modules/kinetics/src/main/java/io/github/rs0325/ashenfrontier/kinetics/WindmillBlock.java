package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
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
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 帆布風車ブロック（軸直交5×5 B包絡、水平4方向）。
 * 正面（FACING）が受風ローター側、背面（FACING.getOpposite()）が同軸出力ポート。
 * 空手右クリックで手動ブレーキ切替、core:springで暴風自動フェザリング組込、fiber_clothで帆布修理を行う。
 */
public final class WindmillBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape HUB_X = Block.box(0, 3, 3, 16, 13, 13);
    private static final VoxelShape HUB_Z = Block.box(3, 3, 0, 13, 13, 16);

    public WindmillBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.X ? HUB_X : HUB_Z;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WindmillBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel serverLevel) {
            if (!oldState.is(state.getBlock()) && serverLevel.getBlockEntity(pos) instanceof WindmillBlockEntity mill) {
                mill.scheduleIfAbsent(serverLevel, 1);
            }
            KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            if (level.getBlockEntity(pos) instanceof WindmillBlockEntity mill && mill.hasSpringGovernor()) {
                Containers.dropItemStack(serverLevel, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                        new ItemStack(RelicContent.item("spring")));
            }
            KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof WindmillBlockEntity mill) {
            mill.onScheduledTick(level);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.is(KineticsContent.item("wooden_mallet"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (!checkResearch(serverPlayer)) return ItemInteractionResult.CONSUME;
                var wear = stack.get(ItemProperties.WEAR);
                if (wear != null && wear.value() + 1.0 > wear.maximum()) {
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
                    return ItemInteractionResult.CONSUME;
                }
                Direction next = state.getValue(FACING).getClockWise();
                serverLevel.setBlock(pos, state.setValue(FACING, next), Block.UPDATE_ALL);
                if (!serverPlayer.isCreative() && wear != null) {
                    stack.set(ItemProperties.WEAR, ItemProperties.Wear.of(Math.min(wear.maximum(), wear.value() + 1.0), wear.maximum()));
                }
                if (serverLevel.getBlockEntity(pos) instanceof WindmillBlockEntity mill) {
                    mill.evaluateNow(serverLevel);
                }
                KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
                KineticNetworkManager.get(serverLevel).flushNow();
                serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.rotated"), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.is(RelicContent.item("spring"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (!checkResearch(serverPlayer)) return ItemInteractionResult.CONSUME;
                if (serverLevel.getBlockEntity(pos) instanceof WindmillBlockEntity mill) {
                    if (mill.hasSpringGovernor()) {
                        serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.windmill.spring_already"), true);
                        return ItemInteractionResult.CONSUME;
                    }
                    mill.installSpringGovernor(serverLevel);
                    if (!serverPlayer.isCreative()) stack.shrink(1);
                    KineticNetworkManager.get(serverLevel).flushNow();
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.windmill.spring_installed"), true);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.is(PrimitiveContent.item("fiber_cloth"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (!checkResearch(serverPlayer)) return ItemInteractionResult.CONSUME;
                if (serverLevel.getBlockEntity(pos) instanceof WindmillBlockEntity mill) {
                    if (mill.sailWear() <= 0.0 && !mill.isSailDamaged()) {
                        serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.windmill.sail_intact"), true);
                        return ItemInteractionResult.CONSUME;
                    }
                    mill.repairSail(serverLevel);
                    if (!serverPlayer.isCreative()) stack.shrink(1);
                    KineticNetworkManager.get(serverLevel).flushNow();
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.windmill.sail_repaired"), true);
                }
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
                && serverLevel.getBlockEntity(pos) instanceof WindmillBlockEntity mill) {
            if (serverPlayer.isShiftKeyDown()) {
                if (!checkResearch(serverPlayer)) return InteractionResult.CONSUME;
                mill.toggleBrake(serverLevel);
                KineticNetworkManager.get(serverLevel).flushNow();
            } else {
                mill.evaluateNow(serverLevel);
                KineticNetworkManager.get(serverLevel).flushNow();
            }
            mill.describe(serverPlayer);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    private static boolean checkResearch(ServerPlayer player) {
        if (player.isCreative()) return true;
        if (ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/natural_prime_movers"))) return true;
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.research_required",
                Component.translatable("research.ashen_frontier.t1.natural_prime_movers")), true);
        return false;
    }
}
