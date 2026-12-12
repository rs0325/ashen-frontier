package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.food.CultivationQuery;
import io.github.rs0325.ashenfrontier.core.food.FoodAging;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;
import java.util.UUID;

/**
 * ヒラタケ菌床の状態。
 * 基質加熱(炉)→冷却(<=303.15 K)→接種(CultivationQuery照合)→3 GAME日生育→収穫(子実体＋継代菌種)→基質交換。
 * C06 EnvironmentRetentionは上空の空気セル(worldPosition.above())へ接種時刻から登録し、進行ごとにCOMMITする。
 * 保全区の母菌床(motherBed=true)は破壊保護され、2 GAME日再生＋水/栄養予算で菌種を再取得できる。
 */
public final class MushroomBedEntity extends BlockEntity {
    public enum Phase { EMPTY, COOLING, READY_FOR_SPAWN, GROWING, MATURE, SPENT }

    private static final int TICK_INTERVAL = 200;
    private static final double SUBSTRATE_HEAT_CAPACITY_J_K = 4180.0;
    private static final Set<String> VALID_FUNGUS_PROFILES = Set.of(
            "preserved_fungus", "heated_oyster_substrate", "shelter_food_soil", "expansion_food_soil"
    );

    private Phase phase = Phase.EMPTY;
    private double substrateTempK = 293.15;
    private FoodOrigin substrateOrigin;
    private FoodOrigin waterOrigin;
    private String waterQuality = "clean_water";
    private double progressSeconds;
    private long lastTick = Long.MIN_VALUE;
    private String stopReason = "";

    // C06 EnvironmentRetention（空気セル worldPosition.above() を接種時から保持）＋成熟後 FoodAging
    private FoodAging aging;
    private UUID retentionOwner = UUID.randomUUID();
    private long retentionGeneration;
    private long retentionFrom = -1;
    private long retentionCommitted = -1;

    // 繁殖保全区の母菌床モード
    private boolean motherBed;
    private double sanctuaryRegenSeconds;
    private double sanctuaryWaterBudgetKg;
    private double sanctuaryNutrientBudget;

    public MushroomBedEntity(BlockPos pos, BlockState state) {
        super(AgricultureContent.MUSHROOM_BED_ENTITY.get(), pos, state);
    }

    public Phase phase() { return phase; }
    public double substrateTempK() { return substrateTempK; }
    public double progressSeconds() { return progressSeconds; }
    public String stopReason() { return stopReason; }
    public boolean isMotherBed() { return motherBed; }

    /** GameTest fixtureや保全区配置用に母菌床を初期化する。 */
    public void configureMotherBed(FoodOrigin confirmedOrigin, double regenSeconds, double waterBudgetKg, double nutrientBudget) {
        this.motherBed = true;
        this.substrateOrigin = confirmedOrigin;
        this.sanctuaryRegenSeconds = regenSeconds;
        this.sanctuaryWaterBudgetKg = waterBudgetKg;
        this.sanctuaryNutrientBudget = nutrientBudget;
        this.phase = Phase.EMPTY;
        if (level instanceof ServerLevel server) {
            this.lastTick = server.getGameTime();
            server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
        }
        setChanged();
    }

    public SanctuaryModel.State sanctuaryState() {
        return new SanctuaryModel.State(sanctuaryRegenSeconds, sanctuaryWaterBudgetKg, sanctuaryNutrientBudget);
    }

    /** 破壊時に設備状態を単一アイテムへ保存してドロップする。 */
    public void dropStored() {
        if (!(level instanceof ServerLevel server)) return;
        var stack = new ItemStack(AgricultureContent.item("mushroom_bed"));
        saveToItem(stack, server.registryAccess());
        Containers.dropItemStack(server, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) {
            // アンロード中の受動生育は進めない（再読込時に現在時刻へ同期。腐敗履歴はFoodAging.throughから継続）
            lastTick = server.getGameTime();
            if (shouldTick()) server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
        }
    }

    private boolean shouldTick() {
        return motherBed || phase == Phase.COOLING || phase == Phase.GROWING || phase == Phase.MATURE;
    }

    private BlockPos retentionAirPos() {
        return worldPosition.above();
    }

    private void startRetention(ServerLevel server, long fromTick) {
        retentionGeneration++;
        retentionFrom = fromTick;
        retentionCommitted = fromTick;
        EnvironmentRetention.request(server, retentionOwner, retentionGeneration, retentionAirPos(),
                retentionFrom, fromTick, 0, EnvironmentRetention.Action.RETAIN);
    }

    private void commitRetention(ServerLevel server, long committedTick) {
        if (retentionGeneration > 0 && retentionFrom >= 0 && committedTick > retentionCommitted) {
            retentionCommitted = committedTick;
            EnvironmentRetention.request(server, retentionOwner, retentionGeneration, retentionAirPos(),
                    retentionFrom, committedTick, 0, EnvironmentRetention.Action.COMMIT);
        }
    }

    public void releaseRetention(ServerLevel server) {
        if (retentionGeneration > 0 && retentionFrom >= 0) {
            long commitTick = Math.max(retentionCommitted, aging != null ? aging.through() : server.getGameTime());
            EnvironmentRetention.request(server, retentionOwner, retentionGeneration, retentionAirPos(),
                    retentionFrom, commitTick, 0, EnvironmentRetention.Action.COMMIT);
            EnvironmentRetention.request(server, retentionOwner, retentionGeneration, retentionAirPos(),
                    retentionFrom, commitTick, 0, EnvironmentRetention.Action.END);
            EnvironmentRetention.request(server, retentionOwner, retentionGeneration, retentionAirPos(),
                    retentionFrom, commitTick, 0, EnvironmentRetention.Action.RELEASE);
            retentionFrom = -1;
            retentionCommitted = -1;
        }
    }

    public void work() {
        if (!(level instanceof ServerLevel server)) return;
        long now = server.getGameTime();
        if (lastTick == Long.MIN_VALUE) lastTick = now;

        if (motherBed) {
            if (now > lastTick) {
                var response = EnvironmentQuery.query(server, worldPosition, lastTick, now);
                if (response.values().isEmpty()) {
                    stopReason = "environment_unavailable";
                    server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
                    return;
                }
                var state = sanctuaryState();
                for (var sample : response.values().get()) {
                    double gameSec = GameTime.gameSeconds(sample.endTick() - sample.startTick(), sample.ticksPerDay());
                    state = SanctuaryModel.advance(state, gameSec, sample.temperatureK(), CropSpecies.OYSTER_MUSHROOM);
                    lastTick = sample.endTick();
                }
                sanctuaryRegenSeconds = state.regenSeconds();
                stopReason = state.blockReason();
                setChanged();
            }
            if (sanctuaryRegenSeconds < SanctuaryModel.REGEN_GAME_SECONDS - 1e-9) {
                server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
            }
            return;
        }

        if (phase == Phase.MATURE && aging != null) {
            var pending = aging.work(server, worldPosition, now);
            commitRetention(server, aging.through());
            stopReason = pending.orElse("");
            lastTick = now;
            setChanged();
            if (pending.isPresent()) {
                int delay = "intake.ashen_frontier.history_pending".equals(pending.get()) ? 20 : TICK_INTERVAL;
                server.scheduleTick(worldPosition, getBlockState().getBlock(), delay);
            }
            return;
        }

        if ((phase == Phase.COOLING || phase == Phase.GROWING) && now > lastTick) {
            var response = EnvironmentQuery.query(server, worldPosition, lastTick, now);
            if (response.values().isEmpty()) {
                stopReason = "environment_unavailable";
                server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
                return;
            }
            for (var sample : response.values().get()) {
                double gameSec = GameTime.gameSeconds(sample.endTick() - sample.startTick(), sample.ticksPerDay());
                if (phase == Phase.COOLING) {
                    substrateTempK = ItemPropertyMath.cool(substrateTempK, sample.temperatureK(),
                            gameSec, SUBSTRATE_HEAT_CAPACITY_J_K);
                    lastTick = sample.endTick();
                    if (substrateTempK <= CultivationModel.MUSHROOM_MAX_INOCULATION_TEMP_K) {
                        phase = Phase.READY_FOR_SPAWN;
                        stopReason = "";
                        break;
                    } else {
                        stopReason = "too_hot";
                    }
                } else if (phase == Phase.GROWING) {
                    var step = CultivationModel.advanceMushroom(progressSeconds, gameSec,
                            sample.temperatureK(), sample.relativeHumidity());
                    progressSeconds = step.progressSeconds();
                    stopReason = step.stopReason();
                    lastTick = sample.endTick();
                    if (progressSeconds >= CropSpecies.OYSTER_MUSHROOM.cycleGameSeconds() - 1e-9) {
                        enterMature(server, sample.endTick());
                        break;
                    }
                }
            }
            if (phase == Phase.GROWING) {
                commitRetention(server, lastTick);
            }
            setChanged();
        }
        if (shouldTick()) {
            server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
        }
    }

    private void enterMature(ServerLevel server, long matureTick) {
        phase = Phase.MATURE;
        progressSeconds = CropSpecies.OYSTER_MUSHROOM.cycleGameSeconds();
        stopReason = "";
        aging = new FoodAging(new ItemProperties.Rot(matureTick, matureTick, 0.0));
        if (retentionFrom < 0) {
            // 既に接種時RETAIN済みであることが通常だが、万一未保持なら現在時刻で開始（過去登録はしない）
            startRetention(server, server.getGameTime());
        } else {
            commitRetention(server, matureTick);
        }
        setChanged();
    }

    public void interact(ServerPlayer player, InteractionHand hand) {
        work();
        var server = player.serverLevel();
        var held = player.getItemInHand(hand);

        if (motherBed) {
            interactMotherBed(player, hand);
            return;
        }

        if (!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cultivation"))) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.research_required"), true);
            return;
        }

        // 1. 消耗済み基質の交換（Shift右クリック）
        if (phase == Phase.SPENT && player.isShiftKeyDown() && held.isEmpty()) {
            phase = Phase.EMPTY;
            substrateOrigin = null;
            waterOrigin = null;
            progressSeconds = 0.0;
            stopReason = "";
            setChanged();
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_bed_cleared"), true);
            return;
        }

        // 2. 加熱済み基質の投入（実水由来 FoodProperties.WATER_ORIGIN を検証し捏造しない）
        if (phase == Phase.EMPTY && held.is(AgricultureContent.item("crop_residue"))) {
            String subState = held.get(AgricultureContent.SUBSTRATE_STATE.get());
            if (!"heated".equals(subState)) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_unheated"), true);
                return;
            }
            var origin = held.get(FoodProperties.ORIGIN);
            if (origin == null || origin.state() != FoodOrigin.State.CONFIRMED
                    || !AgricultureOriginHelper.path(origin.profile()).equals("certified_crop_residue")) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_substrate_unconfirmed"), true);
                return;
            }
            var realWaterOrigin = held.get(FoodProperties.WATER_ORIGIN);
            if (!AgricultureOriginHelper.isConfirmedCleanWater(
                    realWaterOrigin != null ? realWaterOrigin.profile() : "", realWaterOrigin, origin)) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_substrate_unconfirmed"), true);
                return;
            }
            var temp = held.get(ItemProperties.TEMPERATURE.get());
            double currentTemp = temp != null ? temp.kelvin() : 353.15;
            substrateOrigin = AgricultureOriginHelper.deriveHeatedOysterSubstrate(origin);
            waterOrigin = realWaterOrigin;
            waterQuality = AgricultureOriginHelper.path(realWaterOrigin.profile());
            substrateTempK = currentTemp;
            progressSeconds = 0.0;
            lastTick = server.getGameTime();
            held.shrink(1);
            if (substrateTempK > CultivationModel.MUSHROOM_MAX_INOCULATION_TEMP_K) {
                phase = Phase.COOLING;
                stopReason = "too_hot";
                server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_cooling"), true);
            } else {
                phase = Phase.READY_FOR_SPAWN;
                stopReason = "";
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_ready_for_spawn"), true);
            }
            setChanged();
            return;
        }

        // 3. 菌種接種（preserved_fungus[oyster_mushroom] + 確認済み菌種由来 + CultivationQuery）
        if ((phase == Phase.EMPTY || phase == Phase.COOLING || phase == Phase.READY_FOR_SPAWN || phase == Phase.SPENT)
                && held.is(NatureContent.item("preserved_fungus"))) {
            String blockReason = CultivationModel.inoculationBlockReason(
                    phase != Phase.EMPTY, phase == Phase.SPENT, substrateTempK);
            if (!blockReason.isEmpty()) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_" + blockReason), true);
                return;
            }
            var speciesId = held.get(FoodProperties.CROP_SPECIES.get());
            if (speciesId == null || !CropSpecies.fromId(speciesId.getPath()).map(s -> s == CropSpecies.OYSTER_MUSHROOM).orElse(false)) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.wrong_fungus_species"), true);
                return;
            }
            var fungusOrigin = held.get(FoodProperties.ORIGIN);
            if (fungusOrigin == null || fungusOrigin.state() != FoodOrigin.State.CONFIRMED
                    || substrateOrigin == null
                    || !fungusOrigin.mapVersion().equals(substrateOrigin.mapVersion())
                    || !fungusOrigin.manifest().equals(substrateOrigin.manifest())
                    || !VALID_FUNGUS_PROFILES.contains(AgricultureOriginHelper.path(fungusOrigin.profile()))) {
                player.displayClientMessage(Component.translatable("intake.ashen_frontier.origin_unconfirmed"), true);
                return;
            }
            var queryResult = CultivationQuery.query(substrateOrigin, CropSpecies.OYSTER_MUSHROOM.id,
                    "heated_oyster_substrate", waterQuality, SoilContamination.Stages.CLEAN, waterOrigin);
            if (!queryResult.accepted()) {
                player.displayClientMessage(Component.translatable("intake.ashen_frontier." + queryResult.reason()), true);
                return;
            }
            long now = server.getGameTime();
            held.shrink(1);
            phase = Phase.GROWING;
            progressSeconds = 0.0;
            lastTick = now;
            stopReason = "";
            // 接種時点で現在時刻の空気セルへC06保持を開始し、途中成熟時の過去RETAINを構造的に防ぐ
            startRetention(server, now);
            setChanged();
            server.scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_inoculated"), true);
            return;
        }

        // 4. 成熟収穫（FoodAging確定→子実体＋継代菌種2個→SPENT化）
        if (phase == Phase.MATURE && held.isEmpty()) {
            long now = server.getGameTime();
            if (aging == null) {
                player.displayClientMessage(Component.translatable("intake.ashen_frontier.rot_history"), true);
                return;
            }
            var pending = aging.work(server, worldPosition, now);
            commitRetention(server, aging.through());
            if (pending.isPresent()) {
                player.displayClientMessage(Component.translatable(pending.get()), true);
                return;
            }
            var finalRot = aging.finish(now);
            releaseRetention(server);

            var harvest = new ItemStack(NatureContent.item("oyster_mushroom"), CropSpecies.OYSTER_MUSHROOM.yieldCount);
            AgricultureOriginHelper.attachHarvestEvidence(harvest, substrateOrigin, CropSpecies.OYSTER_MUSHROOM, finalRot);
            if (harvest.has(ItemProperties.ROT) && harvest.has(FoodProperties.EVIDENCE)) {
                FoodStorage.observe(server, player.getUUID(), player.blockPosition(), harvest);
            }
            giveOrDrop(player, harvest);

            // 継代用菌種（接種1消費に対し2個回収し、増殖・継代を成立させる）
            var spawn = new ItemStack(NatureContent.item("preserved_fungus"), CropSpecies.MUSHROOM_SPAWN_YIELD);
            spawn.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(CropSpecies.OYSTER_MUSHROOM.id));
            if (substrateOrigin != null) spawn.set(FoodProperties.ORIGIN, substrateOrigin);
            giveOrDrop(player, spawn);
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "mushroom_spawn");

            aging = null;
            phase = Phase.SPENT;
            progressSeconds = 0.0;
            stopReason = "spent";
            setChanged();
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_harvested"), true);
            return;
        }

        // 5. 状態案内
        switch (phase) {
            case EMPTY -> player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_empty"), true);
            case COOLING -> player.displayClientMessage(Component.translatable(
                    stopReason.isEmpty() ? "agriculture.ashen_frontier.mushroom_cooling" : "agriculture.ashen_frontier.stop." + stopReason), true);
            case READY_FOR_SPAWN -> player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_ready_for_spawn"), true);
            case GROWING -> {
                if (!stopReason.isEmpty()) {
                    player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.stop." + stopReason), true);
                } else {
                    int pct = (int) Math.round(100.0 * progressSeconds / CropSpecies.OYSTER_MUSHROOM.cycleGameSeconds());
                    player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_growing", pct), true);
                }
            }
            case MATURE -> player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_mature_empty_hand"), true);
            case SPENT -> player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.mushroom_spent"), true);
        }
    }

    private void interactMotherBed(ServerPlayer player, InteractionHand hand) {
        var current = sanctuaryState();
        var refilled = WaterHelper.tryRefillSanctuary(player, hand, current);
        if (refilled.isPresent()) {
            sanctuaryWaterBudgetKg = refilled.get().waterBudgetKg();
            sanctuaryNutrientBudget = refilled.get().nutrientBudget();
            setChanged();
            return;
        }
        if (!current.ready()) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.sanctuary." + current.blockReason()), true);
            return;
        }
        var next = SanctuaryModel.extract(current);
        sanctuaryRegenSeconds = next.regenSeconds();
        sanctuaryWaterBudgetKg = next.waterBudgetKg();
        sanctuaryNutrientBudget = next.nutrientBudget();
        lastTick = player.serverLevel().getGameTime();
        setChanged();
        player.serverLevel().scheduleTick(worldPosition, getBlockState().getBlock(), TICK_INTERVAL);

        var spawn = new ItemStack(NatureContent.item("preserved_fungus"), 1);
        spawn.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(CropSpecies.OYSTER_MUSHROOM.id));
        if (substrateOrigin != null) spawn.set(FoodProperties.ORIGIN, substrateOrigin);
        giveOrDrop(player, spawn);
        player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.sanctuary_extracted"), true);
    }

    private static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("phase", phase.name());
        tag.putDouble("substrate_temp_k", substrateTempK);
        AgricultureOriginHelper.saveOrigin(tag, "substrate_origin", substrateOrigin);
        AgricultureOriginHelper.saveOrigin(tag, "water_origin", waterOrigin);
        tag.putString("water_quality", waterQuality);
        tag.putDouble("progress", progressSeconds);
        tag.putLong("last_tick", lastTick);
        tag.putString("stop_reason", stopReason);
        if (aging != null) tag.put("aging", aging.save());
        tag.putUUID("retention_owner", retentionOwner);
        tag.putLong("retention_generation", retentionGeneration);
        tag.putLong("retention_from", retentionFrom);
        tag.putLong("retention_committed", retentionCommitted);
        tag.putBoolean("mother_bed", motherBed);
        tag.putDouble("sanctuary_regen", sanctuaryRegenSeconds);
        tag.putDouble("sanctuary_water", sanctuaryWaterBudgetKg);
        tag.putDouble("sanctuary_nutrient", sanctuaryNutrientBudget);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        phase = tag.contains("phase") ? Phase.valueOf(tag.getString("phase")) : Phase.EMPTY;
        substrateTempK = tag.contains("substrate_temp_k") ? tag.getDouble("substrate_temp_k") : 293.15;
        substrateOrigin = AgricultureOriginHelper.loadOrigin(tag, "substrate_origin");
        waterOrigin = AgricultureOriginHelper.loadOrigin(tag, "water_origin");
        waterQuality = tag.contains("water_quality") ? tag.getString("water_quality") : "clean_water";
        progressSeconds = tag.getDouble("progress");
        lastTick = tag.contains("last_tick") ? tag.getLong("last_tick") : Long.MIN_VALUE;
        stopReason = tag.getString("stop_reason");
        aging = tag.contains("aging") ? FoodAging.load(tag.getCompound("aging")) : null;
        retentionOwner = tag.hasUUID("retention_owner") ? tag.getUUID("retention_owner") : UUID.randomUUID();
        retentionGeneration = tag.getLong("retention_generation");
        retentionFrom = tag.contains("retention_from") ? tag.getLong("retention_from") : -1;
        retentionCommitted = tag.contains("retention_committed") ? tag.getLong("retention_committed") : retentionFrom;
        motherBed = tag.getBoolean("mother_bed");
        sanctuaryRegenSeconds = tag.getDouble("sanctuary_regen");
        sanctuaryWaterBudgetKg = tag.getDouble("sanctuary_water");
        sanctuaryNutrientBudget = tag.getDouble("sanctuary_nutrient");
    }
}
