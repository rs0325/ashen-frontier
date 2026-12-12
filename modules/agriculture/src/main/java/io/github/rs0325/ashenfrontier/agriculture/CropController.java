package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropBlock;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropEntity;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.food.CultivationQuery;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.food.SoilBedQuery;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** 作物5種の播種・灌水・生育・収穫・採種切替・堆肥施用・保全区母株・未調理摂取拒否を統括する。 */
public final class CropController {
    private static final int TICK_INTERVAL = 200;
    private static final Set<String> NONFOOD_ALLOWED_WATER = Set.of(
            "clean_water", "pure_water", "ultrapure_water", "raw_water", "turbid_water"
    );

    private CropController() {}

    public static void registerCropHooks() {
        for (var species : CropSpecies.values()) {
            if (!species.isPlantCrop()) continue;
            Block block = NatureContent.block(species.blockId);
            CultivatedCropBlock.registerTickHandler(block, CropController::workCrop);
            CultivatedCropBlock.registerLoadHandler(block, CropController::onCropLoad);
        }
    }

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(CropController::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(CropController::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(CropController::onBreakBlock);
        NeoForge.EVENT_BUS.addListener(CropController::onTooltip);
        NeoForge.EVENT_BUS.addListener(CropController::onItemCrafted);
    }

    private static void onItemCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack crafted = event.getCrafting();
        if (crafted.is(NatureContent.item("preserved_seed")) && crafted.has(FoodProperties.CROP_SPECIES.get())) {
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "reseeded_crop");
        }
    }

    /** GameTest fixtureや保全区配置用に母株を初期化する。 */
    public static void configureMotherPlant(ServerLevel level, BlockPos cropPos, CropSpecies species,
                                            FoodOrigin confirmedOrigin, double regenSeconds,
                                            double waterBudgetKg, double nutrientBudget) {
        if (!species.isPlantCrop()) throw new IllegalArgumentException("植物種のみ母株にできます: " + species);
        Block block = NatureContent.block(species.blockId);
        level.setBlock(cropPos, block.defaultBlockState().setValue(CultivatedCropBlock.STAGE, 3), 3);
        if (level.getBlockEntity(cropPos) instanceof CultivatedCropEntity entity) {
            var data = entity.domainData();
            data.putString("species", species.id);
            data.putBoolean("mother_plant", true);
            data.putDouble("sanctuary_regen", regenSeconds);
            data.putDouble("sanctuary_water", waterBudgetKg);
            data.putDouble("sanctuary_nutrient", nutrientBudget);
            data.putLong("last_tick", level.getGameTime());
            data.putString("stop_reason", "");
            AgricultureOriginHelper.saveOrigin(data, "soil_origin", confirmedOrigin);
            entity.setChanged();
            level.scheduleTick(cropPos, block, TICK_INTERVAL);
        }
    }

    private static void onCropLoad(CultivatedCropEntity entity) {
        if (!(entity.getLevel() instanceof ServerLevel server)) return;
        var data = entity.domainData();
        // アンロード中の受動生育は進めない（再読込時の現在時刻へ同期。無条件setChangedでチャンクを汚損しない）
        data.putLong("last_tick", server.getGameTime());
        if (data.getBoolean("mother_plant")) {
            if (data.getDouble("sanctuary_regen") < SanctuaryModel.REGEN_GAME_SECONDS - 1e-9) {
                server.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
            }
            return;
        }
        if (entity.getBlockState().getValue(CultivatedCropBlock.STAGE) < 3
                && !data.getBoolean("invalidated")
                && data.getDouble("water_kg") > 1e-9) {
            server.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
        }
    }

    public static void workCrop(CultivatedCropEntity entity) {
        if (!(entity.getLevel() instanceof ServerLevel server)) return;
        var data = entity.domainData();
        var speciesOpt = resolveSpecies(entity);
        if (speciesOpt.isEmpty()) return;
        var species = speciesOpt.get();
        long now = server.getGameTime();
        long lastTick = data.contains("last_tick") ? data.getLong("last_tick") : now;

        if (data.getBoolean("mother_plant")) {
            if (now > lastTick) {
                var response = EnvironmentQuery.query(server, entity.getBlockPos(), lastTick, now);
                if (response.values().isEmpty()) {
                    data.putString("stop_reason", "environment_unavailable");
                    server.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
                    return;
                }
                var state = new SanctuaryModel.State(
                        data.getDouble("sanctuary_regen"),
                        data.getDouble("sanctuary_water"),
                        data.getDouble("sanctuary_nutrient"));
                for (var sample : response.values().get()) {
                    double gameSec = GameTime.gameSeconds(sample.endTick() - sample.startTick(), sample.ticksPerDay());
                    state = SanctuaryModel.advance(state, gameSec, sample.temperatureK(), species);
                    lastTick = sample.endTick();
                }
                data.putDouble("sanctuary_regen", state.regenSeconds());
                data.putLong("last_tick", lastTick);
                data.putString("stop_reason", state.blockReason());
                entity.setChanged();
            }
            if (data.getDouble("sanctuary_regen") < SanctuaryModel.REGEN_GAME_SECONDS - 1e-9) {
                server.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
            }
            return;
        }

        if (data.getBoolean("invalidated")) {
            data.putString("stop_reason", "origin_invalidated");
            data.putLong("last_tick", now);
            entity.setChanged();
            return;
        }

        BlockPos soilPos = entity.getBlockPos().below();
        var soilQuality = soilQualityAt(server, soilPos);
        if (soilQuality == null) {
            data.putString("stop_reason", "soil");
            data.putLong("last_tick", now);
            entity.setChanged();
            return;
        }
        if (species.edible) {
            var bed = SoilBedQuery.query(server, soilPos);
            if (!bed.provided() || bed.origin() == null || bed.origin().state() != FoodOrigin.State.CONFIRMED
                    || bed.stages() == null || !bed.stages().equals(SoilContamination.Stages.CLEAN)
                    || soilQuality != CultivationModel.SoilQuality.FERTILE) {
                String reason = bed.origin() != null && bed.origin().state() == FoodOrigin.State.INVALIDATED
                        ? "origin_invalidated" : "bed_unconfirmed";
                data.putString("stop_reason", reason);
                data.putLong("last_tick", now);
                entity.setChanged();
                return;
            }
        }

        double progress = data.getDouble("progress");
        double water = data.getDouble("water_kg");
        if (progress >= species.cycleGameSeconds() - 1e-9) {
            updateStage(server, entity.getBlockPos(), entity.getBlockState(), 3);
            data.putLong("last_tick", now);
            entity.setChanged();
            return;
        }

        if (species.waterKgPerGameDay > 0 && water <= 1e-9) {
            // 乾燥停止中は再スケジュールせず、灌水操作で再開させる
            data.putString("stop_reason", "dry");
            data.putLong("last_tick", now);
            entity.setChanged();
            return;
        }

        String stopReason = "";
        if (now > lastTick) {
            var response = EnvironmentQuery.query(server, entity.getBlockPos(), lastTick, now);
            if (response.values().isEmpty()) {
                data.putString("stop_reason", "environment_unavailable");
                server.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
                return;
            }
            for (var sample : response.values().get()) {
                double gameSec = GameTime.gameSeconds(sample.endTick() - sample.startTick(), sample.ticksPerDay());
                var step = CultivationModel.advanceCrop(species, progress, water, soilQuality.growthFactor, gameSec, sample.temperatureK());
                progress = step.progressSeconds();
                water = step.waterReserveKg();
                stopReason = step.stopReason();
                lastTick = sample.endTick();
            }
            data.putDouble("progress", progress);
            data.putDouble("water_kg", water);
            data.putLong("last_tick", lastTick);
            data.putString("stop_reason", stopReason);
            entity.setChanged();
            updateStage(server, entity.getBlockPos(), entity.getBlockState(), CultivationModel.stage(species, progress));
        }

        if (progress < species.cycleGameSeconds() - 1e-9 && !"dry".equals(stopReason)) {
            server.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
        }
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        var level = event.getLevel();
        var pos = event.getPos();
        var state = level.getBlockState(pos);
        var held = event.getEntity().getItemInHand(event.getHand());

        if (level.isClientSide) {
            if (state.getBlock() instanceof CultivatedCropBlock) {
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }
            if ((held.is(AgricultureContent.item("compost")) || (held.is(NatureContent.item("preserved_seed")) && level.getBlockState(pos.above()).isAir()))
                    && soilQualityAt(level, pos) != null) {
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var serverLevel = player.serverLevel();

        // 1. 既存作物ブロックへの操作（灌水・採種切替・収穫・母株再取得・状態確認）
        if (state.getBlock() instanceof CultivatedCropBlock
                && serverLevel.getBlockEntity(pos) instanceof CultivatedCropEntity entity) {
            interactCrop(entity, player, event.getHand());
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }

        // 2. 土ブロックへの堆肥施用
        if (held.is(AgricultureContent.item("compost"))) {
            var soil = soilQualityAt(serverLevel, pos);
            if (soil != null) {
                applyCompost(serverLevel, pos, soil, player, held);
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }
        }

        // 3. 土ブロックへの播種（preserved_seed）
        if (held.is(NatureContent.item("preserved_seed"))) {
            var soil = soilQualityAt(serverLevel, pos);
            if (soil != null && serverLevel.getBlockState(pos.above()).isAir()) {
                sowSeed(serverLevel, pos, soil, player, held);
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
        }
    }

    private static void sowSeed(ServerLevel level, BlockPos soilPos, CultivationModel.SoilQuality soil,
                                ServerPlayer player, ItemStack held) {
        var speciesLoc = held.get(FoodProperties.CROP_SPECIES.get());
        var speciesOpt = speciesLoc != null ? CropSpecies.fromId(speciesLoc.getPath()) : Optional.<CropSpecies>empty();
        if (speciesOpt.isEmpty() || !speciesOpt.get().isPlantCrop()) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.unknown_seed_species"), true);
            return;
        }
        var species = speciesOpt.get();
        FoodOrigin soilOrigin = null;

        if (species.edible) {
            if (soil != CultivationModel.SoilQuality.FERTILE) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.edible_requires_fertile"), true);
                return;
            }
            var bed = SoilBedQuery.query(level, soilPos);
            if (!bed.provided() || bed.origin() == null || bed.stages() == null) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.bed_unconfirmed"), true);
                return;
            }
            soilOrigin = bed.origin();
            var probeWater = new FoodOrigin(soilOrigin.mapVersion(), soilOrigin.manifest(),
                    "clean_water", soilOrigin.batch(), FoodOrigin.State.CONFIRMED);
            var queryResult = CultivationQuery.query(soilOrigin, species.id, soil.id, "clean_water", bed.stages(), probeWater);
            if (!queryResult.accepted()) {
                player.displayClientMessage(Component.translatable("intake.ashen_frontier." + queryResult.reason()), true);
                return;
            }
        }

        Block cropBlock = NatureContent.block(species.blockId);
        BlockPos cropPos = soilPos.above();
        level.setBlock(cropPos, cropBlock.defaultBlockState().setValue(CultivatedCropBlock.STAGE, 0), 3);
        if (level.getBlockEntity(cropPos) instanceof CultivatedCropEntity entity) {
            var data = entity.domainData();
            data.putString("species", species.id);
            data.putDouble("progress", 0.0);
            data.putDouble("water_kg", 0.0);
            data.putLong("last_tick", level.getGameTime());
            data.putBoolean("seed_mode", false);
            data.putBoolean("mother_plant", false);
            data.putBoolean("coppice_stump", false);
            data.putString("stop_reason", "dry");
            if (soilOrigin != null) AgricultureOriginHelper.saveOrigin(data, "soil_origin", soilOrigin);
            entity.setChanged();
        }
        held.shrink(1);
        ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "sowed_crop");
        player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.sowed",
                Component.translatable("block.ashen_frontier." + species.blockId)), true);
    }

    private static void applyCompost(ServerLevel level, BlockPos soilPos, CultivationModel.SoilQuality soil,
                                     ServerPlayer player, ItemStack held) {
        if (!soil.canImprove()) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.soil_already_fertile"), true);
            return;
        }
        var bed = SoilBedQuery.query(level, soilPos);
        if (bed.provided() && bed.origin() != null && bed.origin().state() == FoodOrigin.State.CONFIRMED) {
            var compostOrigin = held.get(FoodProperties.ORIGIN);
            if (!AgricultureOriginHelper.isCertifiedCompost(held)
                    || compostOrigin == null
                    || !compostOrigin.mapVersion().equals(bed.origin().mapVersion())
                    || !compostOrigin.manifest().equals(bed.origin().manifest())) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.compost_unconfirmed"), true);
                return;
            }
        }
        Block nextBlock = soil.improvedId.equals("dirt") ? Blocks.DIRT : NatureContent.block(soil.improvedId);
        // 土質ブロックのみ更新し、土壌汚染値と根由来は変更・浄化しない
        level.setBlock(soilPos, nextBlock.defaultBlockState(), 3);
        held.shrink(1);
        player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.soil_improved"), true);
    }

    private static void interactCrop(CultivatedCropEntity entity, ServerPlayer player, InteractionHand hand) {
        workCrop(entity);
        var data = entity.domainData();
        var speciesOpt = resolveSpecies(entity);
        if (speciesOpt.isEmpty()) return;
        var species = speciesOpt.get();
        var held = player.getItemInHand(hand);

        // 母株（繁殖保全区）
        if (data.getBoolean("mother_plant")) {
            interactMotherPlant(entity, species, player, hand);
            return;
        }

        // 1. 容器からの灌水
        if (WaterHelper.isWaterContainer(held)) {
            waterCrop(entity, species, player, hand);
            return;
        }

        // 2. 採種モード切替（Shift右クリック：空手または掘り棒）
        if (player.isShiftKeyDown() && species.supportsSeedMode
                && (held.isEmpty() || held.is(PrimitiveContent.item("digging_stick")))) {
            boolean next = !data.getBoolean("seed_mode");
            data.putBoolean("seed_mode", next);
            entity.setChanged();
            player.displayClientMessage(Component.translatable(next
                    ? "agriculture.ashen_frontier.seed_mode_on"
                    : "agriculture.ashen_frontier.seed_mode_off"), true);
            return;
        }

        // 3. 成熟収穫（不適合化された作物は拒否）
        int stage = entity.getBlockState().getValue(CultivatedCropBlock.STAGE);
        if (stage >= 3 && held.isEmpty()) {
            if (data.getBoolean("invalidated")) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.stop.origin_invalidated"), true);
                return;
            }
            harvestMature(entity, species, player);
            return;
        }

        // 4. 状態表示
        int pct = (int) Math.round(100.0 * data.getDouble("progress") / species.cycleGameSeconds());
        String stop = data.getString("stop_reason");
        if (!stop.isEmpty()) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.stop." + stop), true);
        } else {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.crop_status",
                    pct, String.format(Locale.ROOT, "%.2f", data.getDouble("water_kg"))), true);
        }
    }

    private static void waterCrop(CultivatedCropEntity entity, CropSpecies species, ServerPlayer player, InteractionHand hand) {
        var level = player.serverLevel();
        var data = entity.domainData();
        var held = player.getItemInHand(hand);
        double mass = held.getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0);
        var qualityId = held.get(NatureProperties.QUALITY.get());
        var waterOrigin = held.get(FoodProperties.ORIGIN);
        if (qualityId == null || mass <= 0) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.water_empty"), true);
            return;
        }
        String qualityPath = qualityId.getPath();
        BlockPos soilPos = entity.getBlockPos().below();
        var soil = soilQualityAt(level, soilPos);
        if (soil == null) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.stop.soil"), true);
            return;
        }

        if (WaterHelper.isProhibitedContainer(held)) {
            if (species.edible) {
                SoilBedQuery.Invalidate.post(level, soilPos);
                data.putBoolean("invalidated", true);
                data.putString("stop_reason", "origin_invalidated");
                entity.setChanged();
            }
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.water_prohibited"), true);
            return;
        }

        if (species.edible) {
            var bed = SoilBedQuery.query(level, soilPos);
            if (!bed.provided() || bed.origin() == null || bed.stages() == null) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.bed_unconfirmed"), true);
                return;
            }
            var queryResult = CultivationQuery.query(bed.origin(), species.id, soil.id, qualityPath, bed.stages(), waterOrigin);
            if (!queryResult.accepted()) {
                player.displayClientMessage(Component.translatable("intake.ashen_frontier." + queryResult.reason()), true);
                return;
            }
            AgricultureOriginHelper.saveOrigin(data, "soil_origin", bed.origin());
        } else if (!NONFOOD_ALLOWED_WATER.contains(qualityPath)) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.water_prohibited"), true);
            return;
        }

        double currentWater = data.getDouble("water_kg");
        double room = Math.max(0.0, CultivationModel.MAX_PLOT_WATER_KG - currentWater);
        if (WaterMass.fromKg(room) <= 0) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.plot_water_full"), true);
            return;
        }
        double moved = WaterHelper.takeFromContainer(player, hand, Math.min(0.5, room));
        if (moved <= 0) return;

        long nextWaterMg = WaterMass.fromKg(currentWater) + WaterMass.fromKg(moved);
        data.putDouble("water_kg", WaterMass.toKg(nextWaterMg));
        data.putLong("last_tick", level.getGameTime());
        if ("dry".equals(data.getString("stop_reason"))) data.putString("stop_reason", "");
        entity.setChanged();
        level.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
        player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.watered"), true);
    }

    private static void harvestMature(CultivatedCropEntity entity, CropSpecies species, ServerPlayer player) {
        var level = player.serverLevel();
        var data = entity.domainData();
        boolean seedMode = data.getBoolean("seed_mode");
        long now = level.getGameTime();

        // 食用作物は収穫時点の実床を必ず再照会し、すり替え・不適合化時に古いキャッシュへフォールバックしない
        FoodOrigin liveConfirmedOrigin = null;
        if (species.edible) {
            BlockPos soilPos = entity.getBlockPos().below();
            var soil = soilQualityAt(level, soilPos);
            var bed = SoilBedQuery.query(level, soilPos);
            if (!data.getBoolean("invalidated")
                    && soil == CultivationModel.SoilQuality.FERTILE
                    && bed.provided() && bed.origin() != null
                    && bed.origin().state() == FoodOrigin.State.CONFIRMED
                    && bed.stages() != null && bed.stages().equals(SoilContamination.Stages.CLEAN)) {
                liveConfirmedOrigin = bed.origin();
            }
        }
        var freshRot = new ItemProperties.Rot(now, now, 0.0);

        if (species == CropSpecies.LEAFY_GREENS && seedMode) {
            var seeds = new ItemStack(NatureContent.item("preserved_seed"), CropSpecies.LEAFY_SEED_MODE_YIELD);
            seeds.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(species.id));
            giveOrDrop(player, seeds);
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "reseeded_crop");
        } else if (species == CropSpecies.COPPICE_WILLOW && seedMode) {
            var cuttings = new ItemStack(NatureContent.item("preserved_seed"), CropSpecies.WILLOW_CUTTING_YIELD);
            cuttings.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(species.id));
            giveOrDrop(player, cuttings);
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "reseeded_crop");
        } else if (species == CropSpecies.COPPICE_WILLOW) {
            var wood = new ItemStack(AgricultureContent.item("fuelwood"), species.yieldCount);
            wood.set(NatureProperties.MOISTURE.get(), 0.5);
            giveOrDrop(player, wood);
        } else if (species == CropSpecies.FLAX) {
            giveOrDrop(player, new ItemStack(NatureContent.item("plant_fiber"), species.yieldCount));
            var seeds = new ItemStack(NatureContent.item("preserved_seed"), CropSpecies.FLAX_SEED_YIELD);
            seeds.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(species.id));
            giveOrDrop(player, seeds);
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "reseeded_crop");
        } else {
            var harvest = new ItemStack(NatureContent.item(species.harvestItemId), species.yieldCount);
            AgricultureOriginHelper.attachHarvestEvidence(harvest, liveConfirmedOrigin, species, freshRot);
            if (harvest.has(ItemProperties.ROT) && harvest.has(FoodProperties.EVIDENCE)) {
                FoodStorage.observe(level, player.getUUID(), player.blockPosition(), harvest);
            }
            giveOrDrop(player, harvest);
        }

        if (species.residueBundles > 0) {
            var residue = new ItemStack(AgricultureContent.item("crop_residue"), species.residueBundles);
            if (species.edible) {
                var cert = AgricultureOriginHelper.deriveCertifiedResidue(liveConfirmedOrigin);
                if (cert != null) residue.set(FoodProperties.ORIGIN, cert);
            }
            giveOrDrop(player, residue);
        }

        if (species.coppice) {
            // 萌芽ヤナギは切り株を残して再成長させる（切り株破壊での種複製を防ぐためフラグを記録）
            data.putDouble("progress", 0.0);
            data.putLong("last_tick", now);
            data.putBoolean("coppice_stump", true);
            data.putString("stop_reason", data.getDouble("water_kg") > 1e-9 ? "" : "dry");
            entity.setChanged();
            updateStage(level, entity.getBlockPos(), entity.getBlockState(), 0);
            if (data.getDouble("water_kg") > 1e-9) {
                level.scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);
            }
        } else {
            level.removeBlock(entity.getBlockPos(), false);
        }
        player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.harvested"), true);
    }

    private static void interactMotherPlant(CultivatedCropEntity entity, CropSpecies species,
                                            ServerPlayer player, InteractionHand hand) {
        var data = entity.domainData();
        var state = new SanctuaryModel.State(
                data.getDouble("sanctuary_regen"),
                data.getDouble("sanctuary_water"),
                data.getDouble("sanctuary_nutrient"));

        var refilled = WaterHelper.tryRefillSanctuary(player, hand, state);
        if (refilled.isPresent()) {
            data.putDouble("sanctuary_water", refilled.get().waterBudgetKg());
            data.putDouble("sanctuary_nutrient", refilled.get().nutrientBudget());
            entity.setChanged();
            return;
        }
        if (!state.ready()) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.sanctuary." + state.blockReason()), true);
            return;
        }
        var next = SanctuaryModel.extract(state);
        data.putDouble("sanctuary_regen", next.regenSeconds());
        data.putDouble("sanctuary_water", next.waterBudgetKg());
        data.putDouble("sanctuary_nutrient", next.nutrientBudget());
        data.putLong("last_tick", player.serverLevel().getGameTime());
        entity.setChanged();
        player.serverLevel().scheduleTick(entity.getBlockPos(), entity.getBlockState().getBlock(), TICK_INTERVAL);

        var seed = new ItemStack(NatureContent.item("preserved_seed"), 1);
        seed.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(species.id));
        giveOrDrop(player, seed);
        player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.sanctuary_extracted"), true);
    }

    private static void onBreakBlock(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var pos = event.getPos();
        var state = event.getState();

        // 保全区母株・母菌床の直下ブロック破壊も保護する
        if (!event.getPlayer().isCreative()) {
            var abovePos = pos.above();
            if (level.getBlockEntity(abovePos) instanceof CultivatedCropEntity cropAbove
                    && cropAbove.domainData().getBoolean("mother_plant")) {
                event.setCanceled(true);
                event.getPlayer().displayClientMessage(Component.translatable("agriculture.ashen_frontier.mother_plant_protected"), true);
                return;
            }
            if (level.getBlockEntity(abovePos) instanceof MushroomBedEntity bedAbove && bedAbove.isMotherBed()) {
                event.setCanceled(true);
                event.getPlayer().displayClientMessage(Component.translatable("agriculture.ashen_frontier.mother_plant_protected"), true);
                return;
            }
        }

        // 保全区母菌床の保護
        if (state.getBlock() instanceof MushroomBedBlock
                && level.getBlockEntity(pos) instanceof MushroomBedEntity bed
                && bed.isMotherBed() && !event.getPlayer().isCreative()) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.translatable("agriculture.ashen_frontier.mother_plant_protected"), true);
            return;
        }

        if (!(state.getBlock() instanceof CultivatedCropBlock)) return;
        if (!(level.getBlockEntity(pos) instanceof CultivatedCropEntity entity)) return;

        // 保全区母株の保護
        if (entity.domainData().getBoolean("mother_plant") && !event.getPlayer().isCreative()) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.translatable("agriculture.ashen_frontier.mother_plant_protected"), true);
            return;
        }

        if (event.getPlayer().isCreative()) return;

        var speciesOpt = resolveSpecies(entity);
        if (speciesOpt.isEmpty()) return;
        var species = speciesOpt.get();
        int stage = state.getValue(CultivatedCropBlock.STAGE);

        // 未熟破壊は種を返却する（ただし萌芽ヤナギの収穫後切り株は種複製を防ぐため返却しない）
        if (stage < 3) {
            event.setCanceled(true);
            level.removeBlock(pos, false);
            if (!(species.coppice && entity.domainData().getBoolean("coppice_stump"))) {
                var seed = new ItemStack(NatureContent.item("preserved_seed"), 1);
                seed.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(species.id));
                Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, seed);
            }
        } else if (event.getPlayer() instanceof ServerPlayer serverPlayer) {
            event.setCanceled(true);
            if (!entity.domainData().getBoolean("invalidated")) {
                harvestMature(entity, species, serverPlayer);
            } else {
                level.removeBlock(pos, false);
                serverPlayer.displayClientMessage(Component.translatable("agriculture.ashen_frontier.stop.origin_invalidated"), true);
            }
        }
    }

    private static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        var stack = event.getItemStack();
        var itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!AshenFrontierCore.NAMESPACE.equals(itemId.getNamespace())) return;
        var key = itemId.getPath();
        if (key.equals("barley_grain") || key.equals("soybean") || key.equals("leafy_greens")
                || key.equals("oyster_mushroom") || key.equals("grain_meal")) {
            if (event.getEntity() instanceof ServerPlayer player) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.raw_refused." + key), true);
            }
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    private static void onTooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!AshenFrontierCore.NAMESPACE.equals(itemId.getNamespace())) return;
        var key = itemId.getPath();
        switch (key) {
            case "barley_grain", "leafy_greens", "oyster_mushroom", "grain_meal" ->
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.raw_refused." + key));
            case "soybean" -> {
                if ("soaked".equals(stack.get(AgricultureContent.FOOD_PREP.get()))) {
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.soaked_soybean"));
                } else {
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.raw_refused.soybean"));
                }
            }
            case "crop_residue" -> {
                if ("heated".equals(stack.get(AgricultureContent.SUBSTRATE_STATE.get()))) {
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.heated_substrate"));
                } else {
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.crop_residue"));
                }
            }
            case "preserved_seed" -> {
                var speciesLoc = stack.get(FoodProperties.CROP_SPECIES.get());
                var speciesOpt = speciesLoc != null ? CropSpecies.fromId(speciesLoc.getPath()) : Optional.<CropSpecies>empty();
                if (speciesOpt.isPresent() && speciesOpt.get().isPlantCrop()) {
                    event.getToolTip().add(Component.translatable(speciesOpt.get().edible
                            ? "agriculture.ashen_frontier.tooltip.seed_edible"
                            : "agriculture.ashen_frontier.tooltip.seed_nonfood"));
                } else {
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.seed_unspecified"));
                }
            }
            case "preserved_fungus" ->
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.fungus_spawn"));
            case "barley_crop", "soybean_crop", "leafy_crop", "flax_crop", "coppice_willow" ->
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.crop_block"));
            case "compost_bin" ->
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.compost_bin"));
            case "mushroom_bed" ->
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.mushroom_bed"));
            case "fuelwood" -> {
                if (stack.getOrDefault(NatureProperties.MOISTURE.get(), 0.0) > 0) {
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.wet_fuelwood"));
                }
            }
            case "compost" -> event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.tooltip.compost"));
            case "archive_document" -> {
                if (AshenFrontierCore.id("field_manual").equals(stack.get(RelicProperties.DOCUMENT.get()))) {
                    event.getToolTip().add(Component.translatable("agriculture.ashen_frontier.document.field_manual_cultivation"));
                }
            }
            default -> {}
        }
    }

    private static Optional<CropSpecies> resolveSpecies(CultivatedCropEntity entity) {
        String id = entity.domainData().getString("species");
        if (!id.isEmpty()) return CropSpecies.fromId(id);
        var blockPath = BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).getPath();
        return CropSpecies.fromBlockId(blockPath);
    }

    private static CultivationModel.SoilQuality soilQualityAt(Level level, BlockPos pos) {
        var path = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getPath();
        return CultivationModel.SoilQuality.fromBlockPath(path);
    }

    private static void updateStage(ServerLevel level, BlockPos pos, BlockState state, int stage) {
        if (state.getValue(CultivatedCropBlock.STAGE) != stage) {
            level.setBlock(pos, state.setValue(CultivatedCropBlock.STAGE, stage), 3);
        }
    }

    private static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }
}
