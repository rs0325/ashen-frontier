package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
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
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 回転動力伝動機構および人力クランクの共通ブロック。
 * 軸向き・クランク面・クラッチ断続・プーリー径比・木槌整備・ベルト接続・研究解放ゲートを扱う。
 */
public class KineticBlock extends Block implements EntityBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;
    public static final BooleanProperty ENGAGED = BooleanProperty.create("engaged");
    public static final BooleanProperty PIN_INTACT = BooleanProperty.create("pin_intact");
    public static final BooleanProperty LARGE_PULLEY = BooleanProperty.create("large_pulley");

    private static final VoxelShape SHAFT_X = Block.box(0, 6, 6, 16, 10, 10);
    private static final VoxelShape SHAFT_Y = Block.box(6, 0, 6, 10, 16, 10);
    private static final VoxelShape SHAFT_Z = Block.box(6, 6, 0, 10, 10, 16);
    private static final VoxelShape GEAR_X = Block.box(5, 1, 1, 11, 15, 15);
    private static final VoxelShape GEAR_Y = Block.box(1, 5, 1, 15, 11, 15);
    private static final VoxelShape GEAR_Z = Block.box(1, 1, 5, 15, 15, 11);
    private static final VoxelShape PULLEY_X = Block.box(3, 2, 2, 13, 14, 14);
    private static final VoxelShape PULLEY_Y = Block.box(2, 3, 2, 14, 13, 14);
    private static final VoxelShape PULLEY_Z = Block.box(2, 2, 3, 14, 14, 13);

    private final KineticPartType partType;

    public KineticBlock(KineticPartType partType, Properties properties) {
        super(properties);
        this.partType = partType;
        BlockState def = stateDefinition.any();
        if (partType == KineticPartType.HAND_CRANK) {
            def = def.setValue(FACING, Direction.NORTH);
        } else {
            def = def.setValue(AXIS, Direction.Axis.Y);
        }
        if (partType == KineticPartType.WOODEN_CLUTCH) {
            def = def.setValue(ENGAGED, true).setValue(PIN_INTACT, true);
        }
        if (partType == KineticPartType.WOODEN_PULLEY) {
            def = def.setValue(LARGE_PULLEY, false);
        }
        registerDefaultState(def);
    }

    public KineticPartType partType() {
        return partType;
    }

    public Direction.Axis getAxis(BlockState state) {
        if (partType == KineticPartType.HAND_CRANK) {
            return state.getValue(FACING).getAxis();
        }
        return state.getValue(AXIS);
    }

    /** 非フルブロックの回転部材はBER単一描画とし、静止チャンク描画との二重描画（Zファイティング）を防ぐ。 */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return partType.fullBlock() ? RenderShape.MODEL : RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        // サブクラスで各ブロック固有のプロパティを登録する
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (partType == KineticPartType.HAND_CRANK) {
            return defaultBlockState().setValue(FACING, context.getClickedFace());
        }
        BlockState state = defaultBlockState().setValue(AXIS, context.getClickedFace().getAxis());
        if (partType == KineticPartType.WOODEN_CLUTCH) {
            boolean powered = context.getLevel().hasNeighborSignal(context.getClickedPos());
            state = state.setValue(ENGAGED, !powered).setValue(PIN_INTACT, true);
        }
        return state;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (partType.fullBlock()) return Shapes.block();
        Direction.Axis axis = getAxis(state);
        if (partType == KineticPartType.WOODEN_SHAFT) {
            return switch (axis) {
                case X -> SHAFT_X;
                case Y -> SHAFT_Y;
                case Z -> SHAFT_Z;
            };
        }
        if (partType.isGear() || partType == KineticPartType.HAND_CRANK) {
            return switch (axis) {
                case X -> GEAR_X;
                case Y -> GEAR_Y;
                case Z -> GEAR_Z;
            };
        }
        return switch (axis) {
            case X -> PULLEY_X;
            case Y -> PULLEY_Y;
            case Z -> PULLEY_Z;
        };
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new KineticBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel serverLevel) {
            if (partType == KineticPartType.WOODEN_CLUTCH
                    && serverLevel.getBlockEntity(pos) instanceof KineticBlockEntity kinetic) {
                kinetic.initRedstoneState(serverLevel.hasNeighborSignal(pos));
            }
            KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof KineticBlockEntity kinetic && kinetic.beltPartner() != null) {
                BlockPos partner = kinetic.beltPartner();
                boolean shouldDrop = kinetic.unlinkBeltOnRemove(serverLevel);
                if (shouldDrop) {
                    Containers.dropItemStack(serverLevel, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            new ItemStack(KineticsContent.item("woven_belt")));
                }
                if (serverLevel.hasChunkAt(partner)) {
                    KineticNetworkManager.get(serverLevel).markTopologyDirty(partner);
                }
            }
            KineticNetworkManager.get(serverLevel).markTopologyDirty(pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (partType == KineticPartType.WOODEN_CLUTCH && level instanceof ServerLevel serverLevel) {
            if (serverLevel.getBlockEntity(pos) instanceof KineticBlockEntity kinetic) {
                kinetic.onRedstoneChanged(serverLevel, state, serverLevel.hasNeighborSignal(pos));
            }
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof KineticBlockEntity kinetic) {
            kinetic.onScheduledTick(level);
        }
    }

    private boolean checkResearchUnlocked(ServerPlayer player) {
        if (player.isCreative() || partType.requiredResearch() == null) return true;
        if (ResearchManager.isUnlocked(player, AshenFrontierCore.id(partType.requiredResearch()))) return true;
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.research_required",
                Component.translatable("research.ashen_frontier." + partType.requiredResearch().replace('/', '.'))), true);
        return false;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.is(KineticsContent.item("wooden_mallet"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (!checkResearchUnlocked(serverPlayer)) return ItemInteractionResult.CONSUME;
                handleMallet(serverLevel, pos, state, serverPlayer, stack);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (partType == KineticPartType.WOODEN_PULLEY && stack.is(KineticsContent.item("woven_belt"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (!checkResearchUnlocked(serverPlayer)) return ItemInteractionResult.CONSUME;
                handleBeltLink(serverLevel, pos, state, serverPlayer, stack);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (partType == KineticPartType.WOODEN_BEARING_BLOCK && stack.is(KineticsContent.item("plant_oil"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (serverLevel.getBlockEntity(pos) instanceof KineticBlockEntity kinetic) {
                    var wear = stack.get(ItemProperties.WEAR);
                    double used = wear != null ? wear.value() : 0.0;
                    double max = wear != null ? wear.maximum() : RotaryMachinePhysics.PLANT_OIL_MAX_USES;
                    if (used >= max) {
                        if (!serverPlayer.isCreative()) stack.shrink(1);
                        return ItemInteractionResult.CONSUME;
                    }
                    kinetic.applyLubrication(serverLevel, RotaryMachinePhysics.PLANT_OIL_DURATION_SECONDS);
                    KineticNetworkManager.get(serverLevel).flushNow();
                    if (!serverPlayer.isCreative()) {
                        double nextUsed = used + 1.0;
                        if (nextUsed >= max) {
                            stack.shrink(1);
                        } else {
                            stack.set(ItemProperties.WEAR, ItemProperties.Wear.of(nextUsed, max));
                        }
                    }
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.lubricated"), true);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (partType == KineticPartType.WOODEN_BEARING_BLOCK && stack.is(RelicContent.item("lubricant_can"))) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                if (serverLevel.getBlockEntity(pos) instanceof KineticBlockEntity kinetic) {
                    kinetic.applyLubrication(serverLevel, 1800.0);
                    KineticNetworkManager.get(serverLevel).flushNow();
                    if (!serverPlayer.isCreative()) stack.shrink(1);
                    serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.lubricated"), true);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        if (!(serverLevel.getBlockEntity(pos) instanceof KineticBlockEntity kinetic)) {
            return InteractionResult.PASS;
        }
        if (partType == KineticPartType.HAND_CRANK) {
            if (!checkResearchUnlocked(serverPlayer)) return InteractionResult.CONSUME;
            kinetic.crank(serverLevel, serverPlayer);
            return InteractionResult.CONSUME;
        }
        if (partType == KineticPartType.WOODEN_CLUTCH) {
            if (!checkResearchUnlocked(serverPlayer)) return InteractionResult.CONSUME;
            if (!state.getValue(PIN_INTACT)) {
                serverPlayer.displayClientMessage(Component.translatable("kinetics.ashen_frontier.clutch_sheared"), true);
                return InteractionResult.CONSUME;
            }
            boolean next = !state.getValue(ENGAGED);
            kinetic.setManualClutchEngaged(serverLevel, state, next);
            KineticNetworkManager.get(serverLevel).flushNow();
            serverPlayer.displayClientMessage(Component.translatable(
                    next ? "kinetics.ashen_frontier.clutch_engaged" : "kinetics.ashen_frontier.clutch_disengaged"), true);
            return InteractionResult.CONSUME;
        }
        kinetic.describe(serverPlayer);
        return InteractionResult.CONSUME;
    }

    private void handleMallet(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player, ItemStack mallet) {
        var wear = mallet.get(ItemProperties.WEAR);
        if (wear != null && wear.value() + 1.0 > wear.maximum()) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof KineticBlockEntity kinetic)) return;

        if (kinetic.isWornOut() || (partType == KineticPartType.WOODEN_CLUTCH && !state.getValue(PIN_INTACT))) {
            if (kinetic.isWornOut() && !player.isCreative()) {
                if (!consumeBoard(player)) {
                    player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repair_needs_board"), true);
                    return;
                }
            }
            kinetic.repair(level);
            if (partType == KineticPartType.WOODEN_CLUTCH && !state.getValue(PIN_INTACT)) {
                level.setBlock(pos, state.setValue(PIN_INTACT, true), Block.UPDATE_ALL);
            }
            damageMallet(player, mallet);
            KineticNetworkManager.get(level).markTopologyDirty(pos);
            KineticNetworkManager.get(level).flushNow();
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.repaired"), true);
            return;
        }

        if (partType == KineticPartType.WOODEN_PULLEY) {
            if (player.isShiftKeyDown() && kinetic.beltPartner() != null) {
                BlockPos partner = kinetic.beltPartner();
                boolean shouldDrop = kinetic.unlinkBeltOnRemove(level);
                if (shouldDrop) {
                    ItemStack belt = new ItemStack(KineticsContent.item("woven_belt"));
                    if (!player.getInventory().add(belt)) player.drop(belt, false);
                }
                KineticNetworkManager.get(level).markTopologyDirty(pos);
                if (level.hasChunkAt(partner)) {
                    KineticNetworkManager.get(level).markTopologyDirty(partner);
                }
                KineticNetworkManager.get(level).flushNow();
                player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_unlinked"), true);
                return;
            }
            if (!player.isShiftKeyDown()) {
                boolean nextLarge = !state.getValue(LARGE_PULLEY);
                level.setBlock(pos, state.setValue(LARGE_PULLEY, nextLarge), Block.UPDATE_ALL);
                damageMallet(player, mallet);
                KineticNetworkManager.get(level).markTopologyDirty(pos);
                KineticNetworkManager.get(level).flushNow();
                player.displayClientMessage(Component.translatable(
                        nextLarge ? "kinetics.ashen_frontier.pulley_large" : "kinetics.ashen_frontier.pulley_standard"), true);
                return;
            }
        }

        BlockState rotated;
        if (partType == KineticPartType.HAND_CRANK) {
            Direction[] dirs = Direction.values();
            Direction next = dirs[(state.getValue(FACING).ordinal() + 1) % dirs.length];
            rotated = state.setValue(FACING, next);
        } else {
            Direction.Axis current = state.getValue(AXIS);
            Direction.Axis next = switch (current) {
                case X -> Direction.Axis.Y;
                case Y -> Direction.Axis.Z;
                case Z -> Direction.Axis.X;
            };
            rotated = state.setValue(AXIS, next);
        }
        level.setBlock(pos, rotated, Block.UPDATE_ALL);
        damageMallet(player, mallet);
        KineticNetworkManager.get(level).markTopologyDirty(pos);
        KineticNetworkManager.get(level).flushNow();
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.rotated"), true);
    }

    private void handleBeltLink(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player, ItemStack beltStack) {
        BlockPos anchor = beltStack.get(KineticsProperties.BELT_ANCHOR.get());
        if (anchor == null) {
            beltStack.set(KineticsProperties.BELT_ANCHOR.get(), pos.immutable());
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_anchor_set",
                    pos.getX(), pos.getY(), pos.getZ()), true);
            return;
        }
        if (anchor.equals(pos)) {
            beltStack.remove(KineticsProperties.BELT_ANCHOR.get());
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_anchor_cleared"), true);
            return;
        }
        // 未ロードチャンクの同期ロードを防ぐため、距離とロード状態を先に検証する
        Direction.Axis axis = state.getValue(AXIS);
        int alongAxis = switch (axis) {
            case X -> Math.abs(pos.getX() - anchor.getX());
            case Y -> Math.abs(pos.getY() - anchor.getY());
            case Z -> Math.abs(pos.getZ() - anchor.getZ());
        };
        double dist = Math.sqrt(pos.distSqr(anchor));
        if (alongAxis != 0 || dist < 2.0 - 1e-6 || dist > 6.0 + 1e-6) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_distance_invalid"), true);
            return;
        }
        if (!level.hasChunkAt(anchor)) {
            beltStack.remove(KineticsProperties.BELT_ANCHOR.get());
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_invalid"), true);
            return;
        }
        BlockState anchorState = level.getBlockState(anchor);
        if (!(anchorState.getBlock() instanceof KineticBlock anchorBlock)
                || anchorBlock.partType() != KineticPartType.WOODEN_PULLEY
                || !(level.getBlockEntity(anchor) instanceof KineticBlockEntity anchorEntity)
                || !(level.getBlockEntity(pos) instanceof KineticBlockEntity thisEntity)) {
            beltStack.remove(KineticsProperties.BELT_ANCHOR.get());
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_invalid"), true);
            return;
        }
        if (anchorState.getValue(AXIS) != axis) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_axis_mismatch"), true);
            return;
        }
        if (anchorEntity.beltPartner() != null || thisEntity.beltPartner() != null) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_already_linked"), true);
            return;
        }
        anchorEntity.setBeltLink(pos.immutable(), true);
        thisEntity.setBeltLink(anchor.immutable(), false);
        beltStack.remove(KineticsProperties.BELT_ANCHOR.get());
        if (!player.isCreative()) beltStack.shrink(1);
        KineticNetworkManager.get(level).markTopologyDirty(anchor);
        KineticNetworkManager.get(level).markTopologyDirty(pos);
        KineticNetworkManager.get(level).flushNow();
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.belt_linked"), true);
    }

    private static boolean consumeBoard(ServerPlayer player) {
        var board = KineticsContent.item("timber_board");
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(board)) {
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

    /** AXISのみを持つ標準伝動ブロック用。 */
    public static final class AxisBlock extends KineticBlock {
        public AxisBlock(KineticPartType partType, Properties properties) {
            super(partType, properties);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(AXIS);
        }
    }

    /** FACINGを持つ人力クランク用。 */
    public static final class HandCrankBlock extends KineticBlock {
        public HandCrankBlock(Properties properties) {
            super(KineticPartType.HAND_CRANK, properties);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }
    }

    /** ENGAGED・PIN_INTACTを持つ木製クラッチ・安全継手用。 */
    public static final class ClutchBlock extends KineticBlock {
        public ClutchBlock(Properties properties) {
            super(KineticPartType.WOODEN_CLUTCH, properties);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(AXIS, ENGAGED, PIN_INTACT);
        }
    }

    /** LARGE_PULLEYを持つ木製プーリー用。 */
    public static final class PulleyBlock extends KineticBlock {
        public PulleyBlock(Properties properties) {
            super(KineticPartType.WOODEN_PULLEY, properties);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(AXIS, LARGE_PULLEY);
        }
    }
}
