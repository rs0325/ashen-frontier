package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** 固定表示だけの旧設備。機能Modが同IDで修復・稼働を接続する最小フックだけを持つ。 */
public final class RelicEquipmentBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<RelicEquipmentBlock> CODEC = simpleCodec(RelicEquipmentBlock::new);
    private static final Map<Block, Consumer<RelicEquipmentEntity>> TICK_HANDLERS = new IdentityHashMap<>();
    private static final Map<Block, BiConsumer<ServerLevel, RelicEquipmentEntity>> REMOVE_HANDLERS = new IdentityHashMap<>();

    RelicEquipmentBlock(Properties properties) { super(properties); }

    /** 機能Modが同IDの遺物設備へscheduled tick処理を接続する。 */
    public static void registerTickHandler(Block block, Consumer<RelicEquipmentEntity> handler) {
        TICK_HANDLERS.put(block, handler);
    }

    /** 機能Modが同IDの遺物設備の破壊・爆発・撤去前処理（据置内容物のドロップ等）を接続する。 */
    public static void registerRemoveHandler(Block block, BiConsumer<ServerLevel, RelicEquipmentEntity> handler) {
        REMOVE_HANDLERS.put(block, handler);
    }

    @Override protected MapCodec<RelicEquipmentBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) { return state.rotate(mirror.getRotation(state.getValue(FACING))); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new RelicEquipmentEntity(pos, state); }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        var handler = TICK_HANDLERS.get(state.getBlock());
        if (handler != null && level.getBlockEntity(pos) instanceof RelicEquipmentEntity entity) handler.accept(entity);
    }

    @Override
    protected void onRemove(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof RelicEquipmentEntity entity) {
            var handler = REMOVE_HANDLERS.get(state.getBlock());
            if (handler != null) handler.accept(serverLevel, entity);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof RelicEquipmentEntity entity) {
            var handler = REMOVE_HANDLERS.get(state.getBlock());
            if (handler != null) {
                handler.accept(builder.getLevel(), entity);
            }
            if (entity.preserveOnBreak()
                    && builder.getOptionalParameter(LootContextParams.EXPLOSION_RADIUS) == null) {
                var stack = new ItemStack(this);
                entity.saveToItem(stack, builder.getLevel().registryAccess());
                return List.of(stack);
            }
        }
        return super.getDrops(state, builder);
    }
}
