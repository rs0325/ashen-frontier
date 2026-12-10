package io.github.rs0325.ashenfrontier.core.catalog;

import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 後続機能Modが同じブロックIDへ機能を追加するためのcore所有の非tick型設備。 */
public final class RelicEquipmentEntity extends BlockEntity implements WaterTankOwner {
    private CompoundTag domainData = new CompoundTag();
    private WaterTank waterTank;

    public RelicEquipmentEntity(BlockPos pos, BlockState state) { super(RelicContent.EQUIPMENT.get(), pos, state); }

    /** 機能Modが修復状態などを保存するための領域。未修復の遺物では空のまま。 */
    public CompoundTag domainData() { return domainData; }

    /** 修復済み設備を破壊時に同IDアイテムへ状態保存して回収するか。 */
    public boolean preserveOnBreak() { return domainData.getBoolean("repaired"); }

    @Override
    public WaterTank waterTank() {
        if (waterTank == null) waterTank = new WaterTank(4.0);
        return waterTank;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!domainData.isEmpty()) tag.put("domain_data", domainData.copy());
        if (waterTank != null && waterTank.contents().massKg() > 0) {
            tag.put("water", WaterTank.Contents.CODEC.encodeStart(NbtOps.INSTANCE, waterTank.contents()).getOrThrow());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        domainData = tag.contains("domain_data") ? tag.getCompound("domain_data").copy() : new CompoundTag();
        waterTank = tag.contains("water")
                ? new WaterTank(WaterTank.Contents.CODEC.parse(NbtOps.INSTANCE, tag.get("water")).getOrThrow())
                : null;
    }
}
