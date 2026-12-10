package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 木製手動ポンプの設備状態。槽容量4 kg、未ロード中に揚水は進めない。 */
public final class HandPumpEntity extends BlockEntity implements WaterTankOwner {
    private WaterTank waterTank = new WaterTank(4.0);
    private double pumpingSeconds;

    public HandPumpEntity(BlockPos pos, BlockState state) { super(PrimitiveContent.HAND_PUMP_ENTITY.get(), pos, state); }

    @Override
    public WaterTank waterTank() { return waterTank; }

    double pumpingSeconds() { return pumpingSeconds; }
    void setPumpingSeconds(double seconds) { this.pumpingSeconds = seconds; }

    public void interact(ServerPlayer player, InteractionHand hand) { HandPumpLogic.interact(this, player, hand); }

    public void work() { HandPumpLogic.work(this); }

    public void dropStored() {
        if (level.isClientSide) return;
        HandPumpLogic.clearSession(this);
        var stack = new ItemStack(getBlockState().getBlock());
        saveToItem(stack, level.registryAccess());
        Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack);
    }

    @Override
    public void setRemoved() {
        HandPumpLogic.clearSession(this);
        super.setRemoved();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("water", WaterTank.Contents.CODEC.encodeStart(NbtOps.INSTANCE, waterTank.contents()).getOrThrow());
        tag.putDouble("pumping_seconds", pumpingSeconds);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("water")) {
            waterTank = new WaterTank(WaterTank.Contents.CODEC.parse(NbtOps.INSTANCE, tag.get("water")).getOrThrow());
        }
        pumpingSeconds = tag.getDouble("pumping_seconds");
        HandPumpLogic.clearSession(this);
    }
}
