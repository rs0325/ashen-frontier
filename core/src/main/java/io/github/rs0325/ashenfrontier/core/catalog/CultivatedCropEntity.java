package io.github.rs0325.ashenfrontier.core.catalog;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** core登録の作物ブロックに紐づく最小状態コンテナ。生育・水分・採種・由来はagricultureがdomainDataで管理する。 */
public final class CultivatedCropEntity extends BlockEntity {
    private CompoundTag domainData = new CompoundTag();

    public CultivatedCropEntity(BlockPos pos, BlockState state) {
        super(NatureContent.CROP_ENTITY.get(), pos, state);
    }

    public CompoundTag domainData() {
        return domainData;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel) {
            CultivatedCropBlock.onEntityLoad(this);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!domainData.isEmpty()) tag.put("domain_data", domainData.copy());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        domainData = tag.contains("domain_data") ? tag.getCompound("domain_data").copy() : new CompoundTag();
    }
}
