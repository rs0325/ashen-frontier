package io.github.rs0325.ashenfrontier.logistics;

import com.mojang.serialization.MapCodec;
import io.github.rs0325.ashenfrontier.kinetics.KineticsContent;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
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
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashSet;
import java.util.Set;

/**
 * 織布ベルトコンベア（回転動力駆動・最大16 B一体スパン・水平および45°昇降傾斜対応）。
 * ItemEntityを一切生成せずスパン内部スロット列で搬送し、終端満杯時は整列停止してスリープする。
 */
public final class BeltConveyorBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<BeltConveyorBlock> CODEC = simpleCodec(BeltConveyorBlock::new);
    public static final EnumProperty<BeltSlope> SLOPE = EnumProperty.create("slope", BeltSlope.class);

    private static final VoxelShape FLAT_SHAPE = Block.box(0, 0, 0, 16, 6, 16);
    private static final VoxelShape SLOPED_SHAPE = Block.box(0, 0, 0, 16, 12, 16);

    public BeltConveyorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(SLOPE, BeltSlope.FLAT));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SLOPE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState()
                .setValue(FACING, ctx.getHorizontalDirection())
                .setValue(SLOPE, BeltSlope.FLAT);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(SLOPE) == BeltSlope.FLAT ? FLAT_SHAPE : SLOPED_SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BeltConveyorBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
            BeltConveyorBlockEntity.notifySpanTopologyChanged(serverLevel, pos);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof BeltConveyorBlockEntity belt) {
            belt.onNeighborChanged(serverLevel);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof BeltConveyorBlockEntity belt) {
            belt.onScheduledTick(level);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (stack.is(KineticsContent.item("wooden_mallet"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                BeltConveyorBlockEntity.SpanInfo curSpan = BeltConveyorBlockEntity.resolveSpan(serverLevel, pos);
                if (serverLevel.getBlockEntity(curSpan.controller()) instanceof BeltConveyorBlockEntity ctrl && ctrl.isWornOut()) {
                    if (!serverPlayer.isCreative() && !consumeRepairBeltOrBoard(serverPlayer)) {
                        serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repair_needs_board"), true);
                        return ItemInteractionResult.CONSUME;
                    }
                    if (!LogisticsActions.consumeMallet(serverPlayer, stack)) {
                        return ItemInteractionResult.CONSUME;
                    }
                    ctrl.repairSpan(serverLevel);
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repaired"), true);
                    return ItemInteractionResult.SUCCESS;
                }
                if (!LogisticsActions.consumeMallet(serverPlayer, stack)) {
                    return ItemInteractionResult.CONSUME;
                }
                // 変更前の全スパン構成員と周囲ベルトをシードとして収集し、分断後の無動力稼働を防ぐ
                Set<BlockPos> seeds = new HashSet<>(BeltConveyorBlockEntity.collectFullLine(serverLevel, pos, null));
                seeds.add(pos.immutable());
                boolean reversed = serverPlayer.isShiftKeyDown();
                BlockState updated = reversed
                        ? state.setValue(FACING, state.getValue(FACING).getOpposite())
                        : state.setValue(SLOPE, state.getValue(SLOPE).next());
                level.setBlock(pos, updated, Block.UPDATE_ALL);
                BeltConveyorBlockEntity.notifySplitSeedsChanged(serverLevel, seeds);
                KineticNetworkManager.get(serverLevel).flushNow();
                if (reversed) {
                    serverPlayer.displayClientMessage(Component.translatable("logistics.ashen_frontier.belt.facing",
                            Component.translatable("logistics.ashen_frontier.dir." + updated.getValue(FACING).getSerializedName())), true);
                } else {
                    serverPlayer.displayClientMessage(Component.translatable(
                            "logistics.ashen_frontier.belt.slope." + updated.getValue(SLOPE).getSerializedName()), true);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.isClientSide) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof BeltConveyorBlockEntity belt) {
            ItemStack leftover = belt.insert(serverPlayer.serverLevel(), Direction.UP, stack.copy(), false);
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
                && level.getBlockEntity(pos) instanceof BeltConveyorBlockEntity belt) {
            ItemStack taken = belt.extract(serverPlayer.serverLevel(), Direction.UP, 64, false);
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
        boolean replaced = !state.is(newState.getBlock());
        if (replaced && !level.isClientSide && level instanceof ServerLevel serverLevel) {
            Set<BlockPos> seeds = new HashSet<>(BeltConveyorBlockEntity.collectFullLine(serverLevel, pos, null));
            seeds.remove(pos);
            if (level.getBlockEntity(pos) instanceof BeltConveyorBlockEntity belt) {
                ItemStack held = belt.item();
                if (!held.isEmpty()) {
                    Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, held);
                }
            }
            super.onRemove(state, level, pos, newState, movedByPiston);
            KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
            BeltConveyorBlockEntity.notifySplitSeedsChanged(serverLevel, seeds);
            return;
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    private static boolean consumeRepairBeltOrBoard(ServerPlayer player) {
        var belt = KineticsContent.item("woven_belt");
        var board = KineticsContent.item("timber_board");
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!s.isEmpty() && (s.is(belt) || s.is(board))) {
                s.shrink(1);
                return true;
            }
        }
        return false;
    }
}
