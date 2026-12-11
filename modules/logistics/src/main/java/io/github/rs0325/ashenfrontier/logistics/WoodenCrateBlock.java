package io.github.rs0325.ashenfrontier.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.List;

/**
 * 木製運搬箱（9枠・合計32.0 kg上限・入れ子禁止・中身保持のまま回収/運搬/再設置可能）。
 */
public final class WoodenCrateBlock extends Block implements EntityBlock {
    public WoodenCrateBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WoodenCrateBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof WoodenCrateBlockEntity crate) {
            serverPlayer.openMenu(crate);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof WoodenCrateBlockEntity crate) {
            ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
            if (contents != null) {
                crate.loadFromContainerComponent(contents);
            }
        }
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof WoodenCrateBlockEntity crate) {
            if (builder.getOptionalParameter(LootContextParams.EXPLOSION_RADIUS) == null) {
                ItemStack drop = new ItemStack(this);
                if (!crate.inventory().isEmpty()) {
                    drop.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(crate.inventory().rawItems()));
                }
                return List.of(drop);
            }
            // 爆発破壊時は中身が消失しないよう内容物をすべてドロップする
            List<ItemStack> drops = new ArrayList<>(super.getDrops(state, builder));
            drops.addAll(crate.inventory().nonEmptyCopies());
            return drops;
        }
        return super.getDrops(state, builder);
    }
}
