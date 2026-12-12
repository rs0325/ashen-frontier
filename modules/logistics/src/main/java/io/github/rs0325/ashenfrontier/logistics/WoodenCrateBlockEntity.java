package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.primitive.StationFoodAging;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 木製運搬箱のBlockEntity。9枠・32.0 kg上限・入れ子禁止・LogisticsEndpoint対応。 */
public final class WoodenCrateBlockEntity extends BlockEntity implements LogisticsEndpoint, MenuProvider {
    private final CrateInventory inventory;

    public WoodenCrateBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.WOODEN_CRATE_ENTITY.get(), pos, state);
        this.inventory = new CrateInventory(
                LogisticsMath.WOODEN_CRATE_SLOTS,
                LogisticsMath.WOODEN_CRATE_MAX_MASS_KG,
                this::onInventoryChanged,
                () -> !isRemoved() && level != null && level.getBlockEntity(worldPosition) == this
        );
    }

    public CrateInventory inventory() {
        return inventory;
    }

    void loadFromContainerComponent(ItemContainerContents contents) {
        contents.copyInto(inventory.rawItems());
        // 万一不正な入れ子・超過が含まれていても整合性を保つ
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (CrateInventory.isNestedCrate(inventory.getItem(i))) {
                inventory.rawItems().set(i, ItemStack.EMPTY);
            }
        }
        onInventoryChanged();
    }

    private void onInventoryChanged() {
        setChanged();
        if (level instanceof ServerLevel serverLevel) {
            LogisticsWakeup.wakeAdjacent(serverLevel, worldPosition);
        }
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        return inventory.insert(stack, simulate);
    }

    @Override
    public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
        ItemStack preview = inventory.extract(maxCount, true);
        if (preview.isEmpty()) return ItemStack.EMPTY;
        if (!preview.has(ItemProperties.ROT)) {
            return simulate ? preview : inventory.extract(maxCount, false);
        }
        var finalized = StationFoodAging.finalizeTransferStack(level, worldPosition, preview, level.getGameTime());
        if (finalized.isEmpty()) return ItemStack.EMPTY;
        if (simulate) return finalized.get();
        ItemStack actual = inventory.extract(maxCount, false);
        if (actual.isEmpty()) return ItemStack.EMPTY;
        var out = StationFoodAging.finalizeTransferStack(level, worldPosition, actual, level.getGameTime());
        return out.orElse(actual);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.ashen_frontier.wooden_crate");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new CrateInventory.CrateMenu(id, playerInventory, inventory);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, inventory.rawItems(), registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        for (int i = 0; i < inventory.rawItems().size(); i++) {
            inventory.rawItems().set(i, ItemStack.EMPTY);
        }
        ContainerHelper.loadAllItems(tag, inventory.rawItems(), registries);
    }
}
