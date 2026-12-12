package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.logistics.StationPortRules;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Locale;
import java.util.Optional;

/** 堆肥槽の状態。清浄残渣2束＋水0.5 kgで4 GAME日熟成し、堆肥1個を生成する。未確認水の混入時は由来を昇格させない。 */
public final class CompostBinEntity extends BlockEntity implements WaterTankOwner, LogisticsEndpoint {
    private static final int TICK_INTERVAL = 200;

    private WaterTank tank = new WaterTank(2.0);
    private int residueCount;
    private boolean certifiedResidue = true;
    private FoodOrigin residueOrigin;
    private boolean waterConfirmed;
    private FoodOrigin waterOrigin;
    private double progressSeconds;
    private boolean outputReady;
    private FoodOrigin outputOrigin;
    private long lastTick = Long.MIN_VALUE;
    private String stopReason = "";

    public CompostBinEntity(BlockPos pos, BlockState state) {
        super(AgricultureContent.COMPOST_BIN_ENTITY.get(), pos, state);
    }

    @Override
    public WaterTank waterTank() { return tank; }

    public boolean isOutputReady() { return outputReady; }
    public String stopReason() { return stopReason; }
    public double progressSeconds() { return progressSeconds; }
    public int residueCount() { return residueCount; }

    /** 破壊時に設備状態を単一アイテムへ保存してドロップする。 */
    public void dropStored() {
        if (!(level instanceof ServerLevel server)) return;
        var stack = new ItemStack(AgricultureContent.item("compost_bin"));
        saveToItem(stack, server.registryAccess());
        Containers.dropItemStack(server, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) {
            // アンロード中の受動熟成は進めない
            lastTick = server.getGameTime();
            if (isActive()) server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
        }
    }

    private boolean isActive() {
        return !outputReady && residueCount >= CultivationModel.COMPOST_REQUIRED_RESIDUE
                && tank.contents().massKg() >= CultivationModel.COMPOST_REQUIRED_WATER_KG - 1e-9;
    }

    public void work() {
        if (!(level instanceof ServerLevel server)) return;
        long now = server.getGameTime();
        if (lastTick == Long.MIN_VALUE) lastTick = now;
        if (outputReady) return;
        if (residueCount < CultivationModel.COMPOST_REQUIRED_RESIDUE) {
            stopReason = "need_residue";
            lastTick = now;
            return;
        }
        if (tank.contents().massKg() < CultivationModel.COMPOST_REQUIRED_WATER_KG - 1e-9) {
            stopReason = "dry";
            lastTick = now;
            return;
        }
        if (now > lastTick) {
            var response = EnvironmentQuery.query(server, worldPosition, lastTick, now);
            if (response.values().isEmpty()) {
                stopReason = "environment_unavailable";
                server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
                return;
            }
            for (var sample : response.values().get()) {
                double gameSec = GameTime.gameSeconds(sample.endTick() - sample.startTick(), sample.ticksPerDay());
                var step = CultivationModel.advanceCompost(progressSeconds, tank.contents().massKg(), gameSec, sample.temperatureK());
                progressSeconds = step.progressSeconds();
                stopReason = step.stopReason();
                lastTick = sample.endTick();
                if (progressSeconds >= CultivationModel.COMPOST_CYCLE_GAME_SECONDS - 1e-9) {
                    completeCompost();
                    break;
                }
            }
            setChanged();
        }
        if (isActive()) {
            server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
        }
    }

    private void completeCompost() {
        String waterQuality = tank.contents().quality().map(q -> q.getPath()).orElse("");
        boolean waterOk = waterConfirmed
                && AgricultureOriginHelper.isConfirmedCleanWater(waterQuality, waterOrigin, residueOrigin);
        outputOrigin = (certifiedResidue && waterOk)
                ? AgricultureOriginHelper.deriveCertifiedCompost(residueOrigin)
                : null;
        long remainMg = Math.max(0, WaterMass.fromKg(tank.contents().massKg()) - WaterMass.fromKg(CultivationModel.COMPOST_REQUIRED_WATER_KG));
        tank = new WaterTank(new WaterTank.Contents(2.0, WaterMass.toKg(remainMg),
                remainMg == 0 ? Optional.empty() : tank.contents().quality()));
        if (remainMg == 0) {
            waterOrigin = null;
            waterConfirmed = false;
        }
        residueCount = 0;
        certifiedResidue = true;
        residueOrigin = null;
        progressSeconds = CultivationModel.COMPOST_CYCLE_GAME_SECONDS;
        outputReady = true;
        stopReason = "";
        setChanged();
        if (level instanceof ServerLevel server) {
            LogisticsEndpoint.Registry.notifyChanged(server, worldPosition);
        }
    }

    public void interact(ServerPlayer player, InteractionHand hand) {
        work();
        if (!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cultivation"))) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.research_required"), true);
            return;
        }
        var held = player.getItemInHand(hand);

        // 1. 完成した堆肥の回収
        if (outputReady && held.isEmpty()) {
            var out = new ItemStack(AgricultureContent.item("compost"));
            if (outputOrigin != null) out.set(FoodProperties.ORIGIN, outputOrigin);
            if (!player.getInventory().add(out)) {
                player.drop(out, false);
            }
            outputReady = false;
            outputOrigin = null;
            progressSeconds = 0.0;
            stopReason = "need_residue";
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(player.serverLevel(), worldPosition);
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_collected"), true);
            return;
        }

        // 2. 作物残渣の投入（消費して二重利用を防ぐ）
        if (!outputReady && held.is(AgricultureContent.item("crop_residue"))) {
            if (residueCount >= CultivationModel.COMPOST_REQUIRED_RESIDUE) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_full"), true);
                return;
            }
            recordResidueOrigin(held);
            held.shrink(1);
            residueCount++;
            lastTick = player.serverLevel().getGameTime();
            if (isActive()) {
                stopReason = "";
                player.serverLevel().scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
            } else if (residueCount >= CultivationModel.COMPOST_REQUIRED_RESIDUE) {
                stopReason = "dry";
            }
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(player.serverLevel(), worldPosition);
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_residue_added",
                    residueCount, CultivationModel.COMPOST_REQUIRED_RESIDUE), true);
            return;
        }

        // 3. 容器からの注水（スタック安全・未確認水ロンダリング防止）
        if (!outputReady && WaterHelper.isWaterContainer(held)) {
            var qualityId = held.get(NatureProperties.QUALITY.get());
            var wOrigin = held.get(FoodProperties.ORIGIN);
            if (qualityId == null) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.water_empty"), true);
                return;
            }
            if (WaterHelper.isProhibitedContainer(held)) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.water_prohibited"), true);
                return;
            }
            long currentMg = WaterMass.fromKg(tank.contents().massKg());
            long needMg = Math.max(0, WaterMass.fromKg(CultivationModel.COMPOST_REQUIRED_WATER_KG) - currentMg);
            if (needMg == 0) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_water_full"), true);
                return;
            }
            if (currentMg > 0 && !tank.contents().quality().map(qualityId::equals).orElse(false)) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.water_mismatch"), true);
                return;
            }
            double moved = WaterHelper.takeFromContainer(player, hand, WaterMass.toKg(needMg));
            if (moved <= 0) return;
            double filled = tank.fill(player, qualityId, moved);
            if (filled <= 0) return;

            boolean incomingOk = wOrigin != null && wOrigin.state() == FoodOrigin.State.CONFIRMED;
            if (currentMg == 0) {
                waterConfirmed = incomingOk;
                waterOrigin = incomingOk ? wOrigin : null;
            } else if (!waterConfirmed || !incomingOk || waterOrigin == null
                    || !waterOrigin.mapVersion().equals(wOrigin.mapVersion())
                    || !waterOrigin.manifest().equals(wOrigin.manifest())
                    || !waterOrigin.profile().equals(wOrigin.profile())) {
                // 未確認水や異由来との混合は確認状態を落とす（上書き昇格しない）
                waterConfirmed = false;
                waterOrigin = null;
            }
            lastTick = player.serverLevel().getGameTime();
            if (isActive()) {
                stopReason = "";
                player.serverLevel().scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
            }
            setChanged();
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_watered"), true);
            return;
        }

        // 4. 状態案内
        if (outputReady) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_ready_empty_hand"), true);
            return;
        }
        String waterText = String.format(Locale.ROOT, "%.2f", tank.contents().massKg());
        if (residueCount < CultivationModel.COMPOST_REQUIRED_RESIDUE) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_need_residue",
                    residueCount, CultivationModel.COMPOST_REQUIRED_RESIDUE, waterText), true);
        } else if (tank.contents().massKg() < CultivationModel.COMPOST_REQUIRED_WATER_KG - 1e-9) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_need_water",
                    residueCount, CultivationModel.COMPOST_REQUIRED_RESIDUE, waterText), true);
        } else if (!stopReason.isEmpty()) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.stop." + stopReason), true);
        } else {
            int pct = (int) Math.round(100.0 * progressSeconds / CultivationModel.COMPOST_CYCLE_GAME_SECONDS);
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_status",
                    pct, residueCount, CultivationModel.COMPOST_REQUIRED_RESIDUE, waterText), true);
        }
    }

    private void recordResidueOrigin(ItemStack stack) {
        var origin = stack.get(FoodProperties.ORIGIN);
        boolean validCertified = origin != null && origin.state() == FoodOrigin.State.CONFIRMED
                && AgricultureOriginHelper.path(origin.profile()).equals("certified_crop_residue");
        if (residueCount == 0) {
            certifiedResidue = validCertified;
            residueOrigin = validCertified ? origin : null;
        } else if (!validCertified || residueOrigin == null
                || !residueOrigin.mapVersion().equals(origin.mapVersion())
                || !residueOrigin.manifest().equals(origin.manifest())) {
            certifiedResidue = false;
            residueOrigin = null;
        }
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || LogisticsEndpoint.stationInsertSlot(false, side) != StationPortRules.InsertSlot.INPUT || outputReady) {
            return stack.copy();
        }
        if (!stack.is(AgricultureContent.item("crop_residue"))) return stack.copy();
        int space = CultivationModel.COMPOST_REQUIRED_RESIDUE - residueCount;
        if (space <= 0) return stack.copy();
        int accept = Math.min(space, stack.getCount());
        if (!simulate) {
            recordResidueOrigin(stack);
            residueCount += accept;
            lastTick = level.getGameTime();
            if (isActive()) {
                stopReason = "";
                level.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
            } else if (residueCount >= CultivationModel.COMPOST_REQUIRED_RESIDUE) {
                stopReason = "dry";
            }
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
        }
        return accept >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - accept);
    }

    @Override
    public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
        if (maxCount <= 0 || !LogisticsEndpoint.stationAllowsExtract(side) || !outputReady) return ItemStack.EMPTY;
        var out = new ItemStack(AgricultureContent.item("compost"));
        if (outputOrigin != null) out.set(FoodProperties.ORIGIN, outputOrigin);
        if (!simulate) {
            outputReady = false;
            outputOrigin = null;
            progressSeconds = 0.0;
            stopReason = "need_residue";
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
        }
        return out;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("water", WaterTank.Contents.CODEC.encodeStart(NbtOps.INSTANCE, tank.contents()).getOrThrow());
        tag.putInt("residue", residueCount);
        tag.putBoolean("certified", certifiedResidue);
        AgricultureOriginHelper.saveOrigin(tag, "residue_origin", residueOrigin);
        tag.putBoolean("water_confirmed", waterConfirmed);
        AgricultureOriginHelper.saveOrigin(tag, "water_origin", waterOrigin);
        tag.putDouble("progress", progressSeconds);
        tag.putBoolean("output_ready", outputReady);
        AgricultureOriginHelper.saveOrigin(tag, "output_origin", outputOrigin);
        tag.putLong("last_tick", lastTick);
        tag.putString("stop_reason", stopReason);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("water")) {
            var contents = WaterTank.Contents.CODEC.parse(NbtOps.INSTANCE, tag.get("water")).getOrThrow();
            tank = new WaterTank(contents);
        }
        residueCount = tag.getInt("residue");
        certifiedResidue = !tag.contains("certified") || tag.getBoolean("certified");
        residueOrigin = AgricultureOriginHelper.loadOrigin(tag, "residue_origin");
        waterConfirmed = tag.getBoolean("water_confirmed");
        waterOrigin = AgricultureOriginHelper.loadOrigin(tag, "water_origin");
        progressSeconds = tag.getDouble("progress");
        outputReady = tag.getBoolean("output_ready");
        outputOrigin = AgricultureOriginHelper.loadOrigin(tag, "output_origin");
        lastTick = tag.contains("last_tick") ? tag.getLong("last_tick") : Long.MIN_VALUE;
        stopReason = tag.getString("stop_reason");
    }
}
