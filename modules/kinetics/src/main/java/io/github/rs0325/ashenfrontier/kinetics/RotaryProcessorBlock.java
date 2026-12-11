package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.serialization.MapCodec;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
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
 * 回転動力による無人連続加工設備（石臼 millstone・木枠製材機 sawmill）。
 */
public final class RotaryProcessorBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public enum Kind {
        MILLSTONE(
                "millstone",
                RotaryMachinePhysics.MILLSTONE_REQ_TORQUE_NM,
                RotaryMachinePhysics.MILLSTONE_VISCOUS,
                RotaryMachinePhysics.MILLSTONE_MIN_OMEGA,
                RotaryMachinePhysics.MILLSTONE_RATED_OMEGA,
                RotaryMachinePhysics.MILLSTONE_RATED_TORQUE_NM,
                RotaryMachinePhysics.MILLSTONE_IDLE_FRICTION_NM,
                false
        ),
        SAWMILL(
                "sawmill",
                RotaryMachinePhysics.SAWMILL_REQ_TORQUE_NM,
                RotaryMachinePhysics.SAWMILL_VISCOUS,
                RotaryMachinePhysics.SAWMILL_MIN_OMEGA,
                RotaryMachinePhysics.SAWMILL_RATED_OMEGA,
                RotaryMachinePhysics.SAWMILL_RATED_TORQUE_NM,
                RotaryMachinePhysics.SAWMILL_IDLE_FRICTION_NM,
                true
        );

        private final String facilityPath;
        private final double reqTorqueNm;
        private final double viscousLoad;
        private final double minOmega;
        private final double ratedOmega;
        private final double ratedTorqueNm;
        private final double idleFrictionNm;
        private final boolean requiresSawBlade;

        Kind(String facilityPath, double reqTorqueNm, double viscousLoad, double minOmega,
             double ratedOmega, double ratedTorqueNm, double idleFrictionNm, boolean requiresSawBlade) {
            this.facilityPath = facilityPath;
            this.reqTorqueNm = reqTorqueNm;
            this.viscousLoad = viscousLoad;
            this.minOmega = minOmega;
            this.ratedOmega = ratedOmega;
            this.ratedTorqueNm = ratedTorqueNm;
            this.idleFrictionNm = idleFrictionNm;
            this.requiresSawBlade = requiresSawBlade;
        }

        public String facilityPath() { return facilityPath; }
        public double reqTorqueNm() { return reqTorqueNm; }
        public double viscousLoad() { return viscousLoad; }
        public double minOmega() { return minOmega; }
        public double ratedOmega() { return ratedOmega; }
        public double ratedTorqueNm() { return ratedTorqueNm; }
        public double idleFrictionNm() { return idleFrictionNm; }
        public boolean requiresSawBlade() { return requiresSawBlade; }
    }

    public static final MapCodec<RotaryProcessorBlock> CODEC = simpleCodec(props -> new RotaryProcessorBlock(Kind.MILLSTONE, props));
    private final Kind kind;

    public RotaryProcessorBlock(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public Kind kind() { return kind; }

    @Override
    protected MapCodec<RotaryProcessorBlock> codec() { return CODEC; }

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
        return new RotaryProcessorBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel serverLevel && placer instanceof ServerPlayer player
                && serverLevel.getBlockEntity(pos) instanceof RotaryProcessorBlockEntity entity) {
            entity.recordOperator(player);
        }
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
            if (level.getBlockEntity(pos) instanceof RotaryProcessorBlockEntity entity) {
                entity.dropContents(serverLevel);
            }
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
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer
                && serverLevel.getBlockEntity(pos) instanceof RotaryProcessorBlockEntity entity) {
            if (stack.is(KineticsContent.item("wooden_mallet"))) {
                handleMallet(serverLevel, pos, state, serverPlayer, stack, entity);
                return ItemInteractionResult.CONSUME;
            }
            if (!serverPlayer.isCreative()
                    && !ResearchManager.isUnlocked(serverPlayer, AshenFrontierCore.id("t1/rotary_processing"))) {
                serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.research_required",
                        Component.translatable("research.ashen_frontier.t1.rotary_processing")), true);
                return ItemInteractionResult.CONSUME;
            }
            entity.interactWithItem(serverLevel, serverPlayer, hand, stack);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer
                && serverLevel.getBlockEntity(pos) instanceof RotaryProcessorBlockEntity entity) {
            entity.interactEmptyHand(serverLevel, serverPlayer, hit.getDirection());
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    private void handleMallet(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player,
                              ItemStack mallet, RotaryProcessorBlockEntity entity) {
        var wear = mallet.get(ItemProperties.WEAR);
        if (wear != null && wear.value() + 1.0 > wear.maximum()) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
            return;
        }
        if (entity.isWornOut()) {
            if (!player.isCreative() && !consumeBoard(player)) {
                player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repair_needs_board"), true);
                return;
            }
            entity.repair(level);
            damageMallet(player, mallet);
            KineticNetworkManager.get(level).markTopologyDirty(pos);
            KineticNetworkManager.get(level).flushNow();
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repaired"), true);
            return;
        }
        Direction next = state.getValue(FACING).getClockWise();
        level.setBlock(pos, state.setValue(FACING, next), Block.UPDATE_ALL);
        damageMallet(player, mallet);
        KineticNetworkManager.get(level).markTopologyDirty(pos);
        KineticNetworkManager.get(level).flushNow();
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.rotated"), true);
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
