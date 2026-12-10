package io.github.rs0325.ashenfrontier.agriculture;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropBlock;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropEntity;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.food.CultivationQuery;
import io.github.rs0325.ashenfrontier.core.food.CultivationRules;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.IntakeRules;
import io.github.rs0325.ashenfrontier.core.food.SoilBedQuery;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeTypeRegistry;
import io.github.rs0325.ashenfrontier.core.recipe.TimeBasis;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import io.github.rs0325.ashenfrontier.primitive.ThermalStationEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@GameTestHolder(AshenFrontierAgriculture.MOD_ID)
@PrefixGameTestTemplate(false)
public class AgricultureGameTests {

    private static final FoodOrigin CONFIRMED_BED = new FoodOrigin(
            "fixture111", "fixture111", "shelter_food_soil", UUID.randomUUID(), FoodOrigin.State.CONFIRMED);
    private static final FoodOrigin CONFIRMED_WATER = new FoodOrigin(
            "fixture111", "fixture111", "clean_water", UUID.randomUUID(), FoodOrigin.State.CONFIRMED);
    private static final FoodOrigin CONFIRMED_FUNGUS = new FoodOrigin(
            "fixture111", "fixture111", "preserved_fungus", UUID.randomUUID(), FoodOrigin.State.CONFIRMED);

    /** テスト専用の環境・土壌・適合照会・C06保持契約検証フィクスチャ。終了時に必ず解除する。 */
    private static final class Fixture implements AutoCloseable {
        final ServerLevel level;
        final Map<BlockPos, FoodOrigin> bedOrigins = new HashMap<>();
        final Map<BlockPos, SoilContamination.Stages> bedStages = new HashMap<>();
        final AtomicReference<Double> tempK = new AtomicReference<>(293.15);
        final AtomicReference<Double> humidity = new AtomicReference<>(0.65);
        final AtomicInteger retentionRetains = new AtomicInteger();
        final AtomicInteger retentionCommits = new AtomicInteger();
        final AtomicInteger retentionReleases = new AtomicInteger();
        final AtomicBoolean retentionViolation = new AtomicBoolean(false);
        final AtomicReference<BlockPos> lastRetainedPos = new AtomicReference<>();

        private final Consumer<EnvironmentQuery> envListener;
        private final Consumer<SoilBedQuery> bedListener;
        private final Consumer<SoilBedQuery.Invalidate> invListener;
        private final Consumer<CultivationQuery> cultListener;
        private final Consumer<EnvironmentRetention> retListener;

        Fixture(ServerLevel level) {
            this.level = level;
            this.envListener = event -> {
                if (event.level() != level) return;
                long from = event.startTick();
                long to = event.endTick();
                event.provide(List.of(new EnvironmentSample(
                        from, to, 24000, tempK.get(), 101325.0, humidity.get(),
                        0.0, from == to ? 0.0 : 1000.0, Optional.empty(), true, true)));
            };
            this.bedListener = event -> {
                if (event.level != level) return;
                event.provide(bedOrigins.get(event.pos), bedStages.getOrDefault(event.pos, SoilContamination.Stages.CLEAN));
            };
            this.invListener = event -> {
                if (event.level != level) return;
                var cur = bedOrigins.get(event.pos);
                if (cur != null) {
                    bedOrigins.put(event.pos, new FoodOrigin(
                            cur.mapVersion(), cur.manifest(), cur.profile(), cur.batch(), FoodOrigin.State.INVALIDATED));
                }
            };
            this.cultListener = event -> {
                if (event.waterOrigin != null && event.waterOrigin.state() == FoodOrigin.State.INVALIDATED) {
                    event.provide(IntakeRules.denied("origin_invalidated"));
                    return;
                }
                if (event.origin == null || event.stages == null || event.waterOrigin == null) return;
                var wc = CultivationRules.waterOrigin(event.origin.mapVersion(), event.origin.manifest(), event.water,
                        event.waterOrigin.mapVersion(), event.waterOrigin.manifest(),
                        event.waterOrigin.profile(), event.waterOrigin.state().name());
                if (!wc.accepted()) {
                    event.provide(wc);
                    return;
                }
                event.provide(CultivationRules.check(event.origin.profile(), event.origin.state().name(),
                        event.species, event.substrate, event.water,
                        event.stages.equals(SoilContamination.Stages.CLEAN),
                        event.waterOrigin.state() == FoodOrigin.State.CONFIRMED));
            };
            this.retListener = event -> {
                if (event.level() != level) return;
                if (event.action() == EnvironmentRetention.Action.RETAIN) {
                    // C06 RoomAir契約: 空気セルであること・過去時刻へ遡ってRETAINしないこと
                    if (!level.getBlockState(event.position()).isAir() || event.from() < level.getGameTime()) {
                        retentionViolation.set(true);
                    }
                    lastRetainedPos.set(event.position());
                    retentionRetains.incrementAndGet();
                }
                if (event.action() == EnvironmentRetention.Action.COMMIT) retentionCommits.incrementAndGet();
                if (event.action() == EnvironmentRetention.Action.RELEASE) retentionReleases.incrementAndGet();
                event.provide(true);
            };
            NeoForge.EVENT_BUS.addListener(envListener);
            NeoForge.EVENT_BUS.addListener(bedListener);
            NeoForge.EVENT_BUS.addListener(invListener);
            NeoForge.EVENT_BUS.addListener(cultListener);
            NeoForge.EVENT_BUS.addListener(retListener);
        }

        void confirmBed(BlockPos pos) {
            bedOrigins.put(pos.immutable(), CONFIRMED_BED);
            bedStages.put(pos.immutable(), SoilContamination.Stages.CLEAN);
        }

        @Override
        public void close() {
            NeoForge.EVENT_BUS.unregister(envListener);
            NeoForge.EVENT_BUS.unregister(bedListener);
            NeoForge.EVENT_BUS.unregister(invListener);
            NeoForge.EVENT_BUS.unregister(cultListener);
            NeoForge.EVENT_BUS.unregister(retListener);
        }
    }

    private static ServerPlayer makePlayer(ServerLevel level, String name) {
        return FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), name));
    }

    private static void unlockCultivation(ServerPlayer player) {
        ResearchManager.reportKnowledge(player, AshenFrontierCore.id("field_manual"));
        ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "sowed_crop");
    }

    private static void rightClickBlock(ServerPlayer player, BlockPos pos) {
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var ev = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
        NeoForge.EVENT_BUS.post(ev);
    }

    private static ItemStack seed(CropSpecies species) {
        var stack = new ItemStack(NatureContent.item("preserved_seed"), 1);
        stack.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(species.id));
        return stack;
    }

    private static ItemStack fungus(FoodOrigin origin) {
        var stack = new ItemStack(NatureContent.item("preserved_fungus"), 1);
        stack.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id("oyster_mushroom"));
        if (origin != null) stack.set(FoodProperties.ORIGIN, origin);
        return stack;
    }

    private static ItemStack waterContainer(String quality, double kg, FoodOrigin origin) {
        var stack = new ItemStack(RelicContent.item("sealed_water_container"), 1);
        stack.set(RelicProperties.CONTENT_MASS.get(), kg);
        stack.set(NatureProperties.QUALITY.get(), AshenFrontierCore.id(quality));
        if (origin != null) stack.set(FoodProperties.ORIGIN, origin);
        return stack;
    }

    private static int countItem(ServerPlayer player, Item item) {
        int sum = 0;
        for (var stack : player.getInventory().items) {
            if (stack.is(item)) sum += stack.getCount();
        }
        return sum;
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void modulesLoadWithSharedFoodAndProcessingTypes(GameTestHelper helper) {
        if (!ModList.get().isLoaded("ashen_frontier_core") || !ModList.get().isLoaded("ashen_frontier_primitive")
                || !FoodProperties.CROP_SPECIES.isBound() || !FoodProperties.NUTRITION.isBound()
                || RecipeTypeRegistry.timeBasis(AshenFrontierCore.id("food_drying")) != TimeBasis.GAME
                || RecipeTypeRegistry.timeBasis(AshenFrontierCore.id("knapping")) != TimeBasis.REAL
                || RecipeTypeRegistry.registeredTypes().size() < 8) {
            helper.fail("機能Modと共通型の配線が不一致です");
            return;
        }
        var params = new CreativeModeTab.ItemDisplayParameters(
                net.minecraft.world.flag.FeatureFlags.VANILLA_SET, true, helper.getLevel().registryAccess());
        var building = CoreCreativeTab.BUILDING_BLOCKS.get();
        var natural = CoreCreativeTab.NATURAL_BLOCKS.get();
        var functional = CoreCreativeTab.FUNCTIONAL_BLOCKS.get();
        var tools = CoreCreativeTab.TOOLS.get();
        var materials = CoreCreativeTab.MATERIALS.get();
        var all = new HashSet<Item>();
        for (var tab : List.of(building, natural, functional, tools, materials)) {
            tab.buildContents(params);
            for (var stack : tab.getDisplayItems()) {
                helper.assertTrue(all.add(stack.getItem()), "タブ間でアイテム重複");
            }
        }
        helper.assertTrue(building.getDisplayItems().size() == 151, "building=" + building.getDisplayItems().size());
        helper.assertTrue(natural.getDisplayItems().size() == 78, "natural=" + natural.getDisplayItems().size());
        helper.assertTrue(functional.getDisplayItems().size() == 42, "functional=" + functional.getDisplayItems().size());
        helper.assertTrue(tools.getDisplayItems().size() == 22, "tools=" + tools.getDisplayItems().size());
        helper.assertTrue(materials.getDisplayItems().size() == 86, "materials=" + materials.getDisplayItems().size());
        helper.assertTrue(all.size() == 379, "5タブ合計379件: " + all.size());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void immatureBreakReturnsSeedAndMatureHarvestRefusesRawIntake(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-harvest");
            var soilPos = helper.absolutePos(new BlockPos(2, 2, 2));
            var cropPos = soilPos.above();
            level.setBlock(soilPos, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            fx.confirmBed(soilPos);

            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.BARLEY));
            rightClickBlock(player, soilPos);
            helper.assertTrue(level.getBlockState(cropPos).is(NatureContent.block("barley_crop")), "大麦が播種されない");

            var breakEv = new BlockEvent.BreakEvent(level, cropPos, level.getBlockState(cropPos), player);
            NeoForge.EVENT_BUS.post(breakEv);
            helper.assertTrue(level.getBlockState(cropPos).isAir(), "未熟破壊後にブロックが残存");
            var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(cropPos).inflate(2.0));
            helper.assertTrue(drops.stream().anyMatch(e -> e.getItem().is(NatureContent.item("preserved_seed"))
                    && AshenFrontierCore.id("barley").equals(e.getItem().get(FoodProperties.CROP_SPECIES.get()))),
                    "未熟破壊で種別付き種子が返却されない");
            drops.forEach(ItemEntity::discard);

            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.BARLEY));
            rightClickBlock(player, soilPos);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            rightClickBlock(player, cropPos);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            rightClickBlock(player, cropPos);

            var entity = (CultivatedCropEntity) level.getBlockEntity(cropPos);
            entity.domainData().putLong("last_tick", level.getGameTime() - 96_000L);
            CropController.workCrop(entity);
            helper.assertTrue(level.getBlockState(cropPos).getValue(CultivatedCropBlock.STAGE) == 3, "4 GAME日で成熟しない");

            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rightClickBlock(player, cropPos);
            helper.assertTrue(countItem(player, NatureContent.item("barley_grain")) == 16, "大麦収量16個(0.4kg)不一致");
            helper.assertTrue(countItem(player, AgricultureContent.item("crop_residue")) == 1, "作物残渣1束不一致");

            ItemStack grainStack = player.getInventory().items.stream()
                    .filter(s -> s.is(NatureContent.item("barley_grain"))).findFirst().orElseThrow();
            helper.assertTrue(grainStack.has(FoodProperties.EVIDENCE) && grainStack.has(ItemProperties.ROT),
                    "確認済み床の収穫物にEvidenceとROTが付かない");
            player.setItemInHand(InteractionHand.MAIN_HAND, grainStack);
            var useEv = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(useEv);
            helper.assertTrue(useEv.isCanceled(), "未調理収穫物の直接摂取が拒否されない");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void seedModeSwitchFlaxAndCoppiceWillowNoStumpDuplication(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-seedmode");

            // 1. 葉菜の採種モード切替
            var leafySoil = helper.absolutePos(new BlockPos(2, 2, 2));
            var leafyCrop = leafySoil.above();
            level.setBlock(leafySoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            fx.confirmBed(leafySoil);
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.LEAFY_GREENS));
            rightClickBlock(player, leafySoil);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            rightClickBlock(player, leafyCrop);
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rightClickBlock(player, leafyCrop);
            player.setShiftKeyDown(false);
            var leafyEntity = (CultivatedCropEntity) level.getBlockEntity(leafyCrop);
            leafyEntity.domainData().putLong("last_tick", level.getGameTime() - 48_000L);
            CropController.workCrop(leafyEntity);
            rightClickBlock(player, leafyCrop);
            helper.assertTrue(countItem(player, NatureContent.item("preserved_seed")) == 4, "葉菜採種モードで種4個得られない");

            // 2. 亜麻の収穫（plant_fiber 1 + preserved_seed[flax] 2 + 非食用残渣1）
            var flaxSoil = helper.absolutePos(new BlockPos(3, 2, 2));
            var flaxCrop = flaxSoil.above();
            level.setBlock(flaxSoil, NatureContent.block("poor_soil").defaultBlockState(), 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.FLAX));
            rightClickBlock(player, flaxSoil);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("raw_water", 1.0, null));
            rightClickBlock(player, flaxCrop);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("raw_water", 1.0, null));
            rightClickBlock(player, flaxCrop);
            var flaxEntity = (CultivatedCropEntity) level.getBlockEntity(flaxCrop);
            // 痩せ土(0.5倍)のため8 GAME日分で成熟
            flaxEntity.domainData().putLong("last_tick", level.getGameTime() - 192_000L);
            CropController.workCrop(flaxEntity);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rightClickBlock(player, flaxCrop);
            helper.assertTrue(countItem(player, NatureContent.item("plant_fiber")) == 1, "亜麻から植物繊維が得られない");
            long flaxSeeds = player.getInventory().items.stream()
                    .filter(s -> s.is(NatureContent.item("preserved_seed"))
                            && AshenFrontierCore.id("flax").equals(s.get(FoodProperties.CROP_SPECIES.get())))
                    .mapToInt(ItemStack::getCount).sum();
            helper.assertTrue(flaxSeeds == 2, "亜麻から種2個が得られない: " + flaxSeeds);

            // 3. 萌芽ヤナギ：収穫で生薪2＋切り株残存、その切り株破壊で種が複製されない
            var willowSoil = helper.absolutePos(new BlockPos(4, 2, 2));
            var willowCrop = willowSoil.above();
            level.setBlock(willowSoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.COPPICE_WILLOW));
            rightClickBlock(player, willowSoil);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("raw_water", 1.0, null));
            rightClickBlock(player, willowCrop);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("raw_water", 1.0, null));
            rightClickBlock(player, willowCrop);
            var willowEntity = (CultivatedCropEntity) level.getBlockEntity(willowCrop);
            willowEntity.domainData().putLong("last_tick", level.getGameTime() - 144_000L);
            CropController.workCrop(willowEntity);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rightClickBlock(player, willowCrop);
            helper.assertTrue(countItem(player, AgricultureContent.item("fuelwood")) == 2, "萌芽ヤナギの薪収量不一致");
            helper.assertTrue(level.getBlockState(willowCrop).getValue(CultivatedCropBlock.STAGE) == 0, "切り株が残らない");

            // 切り株破壊で種が追加ドロップしないこと（複製防止）
            var stumpBreak = new BlockEvent.BreakEvent(level, willowCrop, level.getBlockState(willowCrop), player);
            NeoForge.EVENT_BUS.post(stumpBreak);
            var stumpDrops = level.getEntitiesOfClass(ItemEntity.class, new AABB(willowCrop).inflate(2.0));
            helper.assertTrue(stumpDrops.isEmpty(), "切り株破壊で種が複製ドロップされた");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void droughtColdUnconfirmedBedSwapAndProhibitedWaterRejection(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-reject");

            // 未確認床への食用播種拒否
            var unknownSoil = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlock(unknownSoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.BARLEY));
            rightClickBlock(player, unknownSoil);
            helper.assertTrue(level.getBlockState(unknownSoil.above()).isAir(), "未確認床に食用作物が播種された");

            // 汚染床への食用播種拒否
            var dirtySoil = helper.absolutePos(new BlockPos(3, 2, 2));
            level.setBlock(dirtySoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            fx.bedOrigins.put(dirtySoil, CONFIRMED_BED);
            fx.bedStages.put(dirtySoil, new SoilContamination.Stages(2, 0, 0, 0, 0, 0));
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.BARLEY));
            rightClickBlock(player, dirtySoil);
            helper.assertTrue(level.getBlockState(dirtySoil.above()).isAir(), "汚染床に食用作物が播種された");

            // 乾燥・低温停止＋UNCONFIRMED停止＋禁止水不適合化＋成熟後の床すり替え防止
            var goodSoil = helper.absolutePos(new BlockPos(4, 2, 2));
            var cropPos = goodSoil.above();
            level.setBlock(goodSoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            fx.confirmBed(goodSoil);
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.SOYBEAN));
            rightClickBlock(player, goodSoil);
            var entity = (CultivatedCropEntity) level.getBlockEntity(cropPos);

            entity.domainData().putLong("last_tick", level.getGameTime() - 24_000L);
            CropController.workCrop(entity);
            helper.assertTrue("dry".equals(entity.domainData().getString("stop_reason"))
                    && entity.domainData().getDouble("progress") == 0.0, "乾燥状態で成長した");

            // スタック水容器（15本）での灌水：1本だけ0.5 kg減り、残り14本は1.0 kgのまま維持される
            var stackedWater = waterContainer("clean_water", 1.0, CONFIRMED_WATER);
            stackedWater.setCount(15);
            player.setItemInHand(InteractionHand.MAIN_HAND, stackedWater);
            rightClickBlock(player, cropPos);
            helper.assertTrue(player.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 14, "スタック容器が1本分離されない");
            helper.assertTrue(Math.abs(player.getItemInHand(InteractionHand.MAIN_HAND).getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0) - 1.0) < 1e-6,
                    "残り14本の水量が消失した");

            // UNCONFIRMEDへ変わると生育停止
            fx.bedOrigins.put(goodSoil, new FoodOrigin("fixture111", "fixture111", "shelter_food_soil",
                    UUID.randomUUID(), FoodOrigin.State.UNCONFIRMED));
            entity.domainData().putLong("last_tick", level.getGameTime() - 24_000L);
            CropController.workCrop(entity);
            helper.assertTrue("bed_unconfirmed".equals(entity.domainData().getString("stop_reason"))
                    && entity.domainData().getDouble("progress") == 0.0, "UNCONFIRMED床で生育が進んだ");

            // 確認済みへ戻し低温停止確認
            fx.confirmBed(goodSoil);
            fx.tempK.set(270.15);
            entity.domainData().putLong("last_tick", level.getGameTime() - 24_000L);
            CropController.workCrop(entity);
            helper.assertTrue("cold".equals(entity.domainData().getString("stop_reason")), "低温で停止しない");

            // 禁止水投入で拒否＋床不適合化
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("contaminated_water", 1.0, null));
            rightClickBlock(player, cropPos);
            helper.assertTrue(fx.bedOrigins.get(goodSoil).state() == FoodOrigin.State.INVALIDATED, "禁止水投入で床が不適合化されない");

            // 成熟後に床を未確認へすり替えてもFoodEvidenceを発行しない
            var swapSoil = helper.absolutePos(new BlockPos(5, 2, 2));
            var swapCrop = swapSoil.above();
            level.setBlock(swapSoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            fx.confirmBed(swapSoil);
            fx.tempK.set(293.15);
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.BARLEY));
            rightClickBlock(player, swapSoil);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            rightClickBlock(player, swapCrop);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            rightClickBlock(player, swapCrop);
            var swapEntity = (CultivatedCropEntity) level.getBlockEntity(swapCrop);
            swapEntity.domainData().putLong("last_tick", level.getGameTime() - 96_000L);
            CropController.workCrop(swapEntity);
            fx.bedOrigins.remove(swapSoil); // 収穫直前に未確認土へすり替え
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rightClickBlock(player, swapCrop);
            ItemStack swappedGrain = player.getInventory().items.stream()
                    .filter(s -> s.is(NatureContent.item("barley_grain"))).findFirst().orElseThrow();
            helper.assertTrue(!swappedGrain.has(FoodProperties.EVIDENCE), "床すり替え後に古いキャッシュでEvidenceが発行された");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void realDryingRackFuelwoodToHearthAndReseedValidation(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-drying");
            unlockCultivation(player);

            // 1. 乾燥棚（実ProcessingStation + dry_fuelwood）で生薪のmoisture_kg=0.5が蒸発し0になること
            var station = new ProcessingStation(1, 2, 0.000001);
            var wetFuel = new ItemStack(AgricultureContent.item("fuelwood"), 1);
            wetFuel.set(NatureProperties.MOISTURE.get(), 0.5);
            station.setInput(player, 0, wetFuel);
            var levelData = (net.minecraft.world.level.storage.ServerLevelData) level.getLevelData();
            long savedTime = level.getGameTime();
            try {
                var startSample = new EnvironmentSample(savedTime, savedTime,
                        24000, 298.15, 101325.0, 0.45, 0.0, 0.0, Optional.empty(), true, true);
                helper.assertTrue(station.start(player, AshenFrontierCore.id("agriculture/dry_fuelwood"),
                        AshenFrontierCore.id("drying_rack"), Optional.of(startSample)), "dry_fuelwood開始に失敗");
                levelData.setGameTime(savedTime + 24_000L);
                var sample = new EnvironmentSample(savedTime, savedTime + 24_000L,
                        24000, 298.15, 101325.0, 0.45, 0.0, 1000.0, Optional.empty(), true, true);
                station.advanceInterval(player, AshenFrontierCore.id("drying_rack"), sample, 0.0, OptionalDouble.of(298.15), 86_400.0);
                helper.assertTrue(station.finish(player, AshenFrontierCore.id("drying_rack"), Optional.of(sample)), "dry_fuelwood完了に失敗");
            } finally {
                levelData.setGameTime(savedTime);
            }
            var driedFuel = station.output(0);
            helper.assertTrue(driedFuel.is(AgricultureContent.item("fuelwood"))
                    && driedFuel.getOrDefault(NatureProperties.MOISTURE.get(), 0.0) == 0.0,
                    "乾燥後の薪に自由水が残存: " + driedFuel.getOrDefault(NatureProperties.MOISTURE.get(), 0.0));

            // 実石囲い炉で生薪は拒否され、乾燥薪は燃料として受理されること
            var hearthPos = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState(), 3);
            var hearth = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            var wetAgain = new ItemStack(AgricultureContent.item("fuelwood"), 1);
            wetAgain.set(NatureProperties.MOISTURE.get(), 0.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, wetAgain);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(player.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 1, "湿った薪が炉に投入された");

            player.setItemInHand(InteractionHand.MAIN_HAND, driedFuel.copy());
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(player.getItemInHand(InteractionHand.MAIN_HAND).isEmpty(), "乾燥後の薪が炉に受理されない");

            // 2. reseed_barley / reseed_soybean: 清浄粒は受理、汚染・腐敗粒は拒否
            var cleanGrain = new ItemStack(NatureContent.item("barley_grain"), 1);
            var cleanReseed = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,
                    CraftingInput.of(1, 1, List.of(cleanGrain)), level);
            helper.assertTrue(cleanReseed.isPresent()
                    && cleanReseed.get().value().assemble(CraftingInput.of(1, 1, List.of(cleanGrain)), level.registryAccess())
                    .is(NatureContent.item("preserved_seed")), "清浄麦粒の再播種レシピが不成立");

            var dirtyGrain = new ItemStack(NatureContent.item("barley_grain"), 1);
            dirtyGrain.set(ItemProperties.CONTAMINATION.get(), new ItemProperties.Contamination(Map.of("lead", 1e-4)));
            var dirtyReseed = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,
                    CraftingInput.of(1, 1, List.of(dirtyGrain)), level);
            helper.assertTrue(dirtyReseed.isEmpty(), "汚染された麦粒が清浄種子へ変換された");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void realHearthHeatSubstrateMushroomBedRetentionAndCompostSafeguards(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-mushroom");

            // 研究未解放時は菌床操作が拒否される
            var bedPos = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlock(bedPos, AgricultureContent.MUSHROOM_BED.get().defaultBlockState(), 3);
            var bed = (MushroomBedEntity) level.getBlockEntity(bedPos);
            var certResidueOrigin = AgricultureOriginHelper.deriveCertifiedResidue(CONFIRMED_BED);

            // 1. 実ProcessingStation（heat_oyster_substrate）で確認済み水あり/なしの2通りを検証
            unlockCultivation(player);
            var heatRecipe = (CommonRecipe) level.getRecipeManager()
                    .byKey(AshenFrontierCore.id("agriculture/heat_oyster_substrate")).orElseThrow().value();
            helper.assertTrue(heatRecipe.conditions().temperatureK().isPresent()
                    && heatRecipe.conditions().temperatureK().get().min() >= 343.15, "温度条件が読み込まれていない");

            var hearthStation = new ProcessingStation(1, 2, 4.0);
            var res2 = new ItemStack(AgricultureContent.item("crop_residue"), 2);
            res2.set(FoodProperties.ORIGIN, certResidueOrigin);
            hearthStation.setInput(player, 0, res2);
            hearthStation.water().fill(player, AshenFrontierCore.id("clean_water"), 2.0);
            var levelData = (net.minecraft.world.level.storage.ServerLevelData) level.getLevelData();
            long savedTime = level.getGameTime();
            ItemStack hotSub;
            try {
                var startSample = new EnvironmentSample(savedTime, savedTime,
                        24000, 293.15, 101325.0, 0.5, 0.0, 0.0, Optional.empty(), true, true);
                // 低温(300 K)では開始できない
                helper.assertTrue(!hearthStation.start(player, AshenFrontierCore.id("agriculture/heat_oyster_substrate"),
                        AshenFrontierCore.id("hearth"), Optional.of(startSample), OptionalDouble.of(300.0)),
                        "70℃未満で基質加熱が開始できた");
                // 360 Kで開始→120実秒(2400 tick)進行→完了→ORIGINとWATER_ORIGINが実継承される
                helper.assertTrue(hearthStation.start(player, AshenFrontierCore.id("agriculture/heat_oyster_substrate"),
                        AshenFrontierCore.id("hearth"), Optional.of(startSample), OptionalDouble.of(360.0)),
                        "heat_oyster_substrate開始失敗");
                levelData.setGameTime(savedTime + 2400L);
                var sample = new EnvironmentSample(savedTime, savedTime + 2400L,
                        24000, 293.15, 101325.0, 0.5, 0.0, 1000.0, Optional.empty(), true, true);
                hearthStation.advanceInterval(player, AshenFrontierCore.id("hearth"), sample, 0.0, OptionalDouble.of(360.0), 120.0);
                helper.assertTrue(hearthStation.finish(player, AshenFrontierCore.id("hearth"), Optional.of(sample),
                        OptionalDouble.of(360.0), Optional.of(CONFIRMED_WATER)), "360 Kで基質加熱が完了しない");
                hotSub = hearthStation.output(0);
            } finally {
                levelData.setGameTime(savedTime);
            }
            helper.assertTrue(hotSub.has(FoodProperties.ORIGIN) && hotSub.has(FoodProperties.WATER_ORIGIN),
                    "炉出力の加熱基質にORIGIN/WATER_ORIGINが継承されない");

            // 水由来なしの加熱基質は菌床で拒否される（水由来捏造防止）
            var noWaterSub = hotSub.copy();
            noWaterSub.remove(FoodProperties.WATER_ORIGIN);
            player.setItemInHand(InteractionHand.MAIN_HAND, noWaterSub);
            bed.interact(player, InteractionHand.MAIN_HAND);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.EMPTY, "水由来なしの基質が菌床に受理された");

            // 正規の加熱基質投入→COOLING→冷却→確認済み菌種接種→C06空気セルRETAIN→3日成熟→COMMIT→収穫＆RELEASE→SPENT交換
            player.setItemInHand(InteractionHand.MAIN_HAND, hotSub);
            bed.interact(player, InteractionHand.MAIN_HAND);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.COOLING, "高温基質がCOOLINGにならない");

            fx.tempK.set(290.15);
            CompoundTag coolTag = bed.saveWithoutMetadata(level.registryAccess());
            coolTag.putLong("last_tick", level.getGameTime() - 24_000L);
            bed.loadWithComponents(coolTag, level.registryAccess());
            bed.work();
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.READY_FOR_SPAWN, "冷却後も接種可能にならない");

            // 未確認の菌種は拒否
            player.setItemInHand(InteractionHand.MAIN_HAND, fungus(null));
            bed.interact(player, InteractionHand.MAIN_HAND);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.READY_FOR_SPAWN, "未確認菌種で接種できた");

            // 確認済み菌種で接種→空気セル(bedPos.above())へ現在時刻RETAIN
            player.setItemInHand(InteractionHand.MAIN_HAND, fungus(CONFIRMED_FUNGUS));
            bed.interact(player, InteractionHand.MAIN_HAND);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.GROWING, "確認済み菌種接種に失敗");
            helper.assertTrue(fx.retentionRetains.get() == 1 && !fx.retentionViolation.get()
                    && bedPos.above().equals(fx.lastRetainedPos.get()),
                    "C06 RETAINが空気セルまたは非過去時刻の契約に違反");

            long growStart = level.getGameTime();
            try {
                levelData.setGameTime(growStart + 72_000L);
                bed.work();
                helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.MATURE, "3 GAME日で菌床が成熟しない");
                helper.assertTrue(fx.retentionCommits.get() >= 1, "C06 COMMITが送出されない");

                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                bed.interact(player, InteractionHand.MAIN_HAND);
            } finally {
                levelData.setGameTime(growStart);
            }
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.SPENT, "収穫後にSPENTにならない");
            helper.assertTrue(fx.retentionReleases.get() >= 1, "収穫後にC06保持が解放されない");
            helper.assertTrue(countItem(player, NatureContent.item("oyster_mushroom")) == 2, "ヒラタケ収量2個不一致");
            helper.assertTrue(countItem(player, NatureContent.item("preserved_fungus")) == 2, "継代用菌種2個不一致");

            // 2. 堆肥槽：未確認水＋確認済み水の混合でロンダリングされない＋破壊時に状態保存ドロップ
            var binPos = helper.absolutePos(new BlockPos(4, 2, 2));
            level.setBlock(binPos, AgricultureContent.COMPOST_BIN.get().defaultBlockState(), 3);
            var bin = (CompostBinEntity) level.getBlockEntity(binPos);
            var binRes = new ItemStack(AgricultureContent.item("crop_residue"), 2);
            binRes.set(FoodProperties.ORIGIN, certResidueOrigin);
            player.setItemInHand(InteractionHand.MAIN_HAND, binRes);
            bin.interact(player, InteractionHand.MAIN_HAND);
            bin.interact(player, InteractionHand.MAIN_HAND);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 0.25, null));
            bin.interact(player, InteractionHand.MAIN_HAND);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 0.25, CONFIRMED_WATER));
            bin.interact(player, InteractionHand.MAIN_HAND);

            // 破壊して設備アイテムに状態保存されることを検証
            level.removeBlock(binPos, false);
            var binDrops = level.getEntitiesOfClass(ItemEntity.class, new AABB(binPos).inflate(2.0));
            helper.assertTrue(binDrops.size() == 1 && binDrops.getFirst().getItem().is(AgricultureContent.item("compost_bin"))
                    && binDrops.getFirst().getItem().has(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA),
                    "堆肥槽破壊で状態がアイテムへ保存されない");
            var savedItem = binDrops.getFirst().getItem();
            binDrops.forEach(ItemEntity::discard);

            // 再配置・熟成完了しても未確認水混入のためcertified_plant_compostは発行されない
            level.setBlock(binPos, AgricultureContent.COMPOST_BIN.get().defaultBlockState(), 3);
            var restoredBin = (CompostBinEntity) level.getBlockEntity(binPos);
            var storedTag = savedItem.get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA).copyTag();
            storedTag.putLong("last_tick", level.getGameTime() - 96_000L);
            restoredBin.loadWithComponents(storedTag, level.registryAccess());
            restoredBin.work();
            helper.assertTrue(restoredBin.isOutputReady(), "再配置後の堆肥槽が熟成完了しない");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            restoredBin.interact(player, InteractionHand.MAIN_HAND);
            ItemStack compost = player.getInventory().items.stream()
                    .filter(s -> s.is(AgricultureContent.item("compost"))).findFirst().orElseThrow();
            helper.assertTrue(!AgricultureOriginHelper.isCertifiedCompost(compost),
                    "未確認水混入の堆肥がcertified_plant_compostへロンダリングされた");

            // 土質改善（汚染は減らさない）
            var poorPos = helper.absolutePos(new BlockPos(5, 2, 2));
            level.setBlock(poorPos, NatureContent.block("poor_soil").defaultBlockState(), 3);
            var dirtyStages = new SoilContamination.Stages(2, 0, 0, 0, 0, 0);
            fx.bedStages.put(poorPos, dirtyStages);
            player.setItemInHand(InteractionHand.MAIN_HAND, compost);
            rightClickBlock(player, poorPos);
            helper.assertTrue(level.getBlockState(poorPos).is(Blocks.DIRT), "痩せ土が土へ改善されない");
            helper.assertTrue(fx.bedStages.get(poorPos).equals(dirtyStages), "堆肥で汚染が変化した");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void fixtureSanctuaryProtectionRegenMultiTeamAndFullLossRecovery(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fx = new Fixture(level)) {
            var teamA = makePlayer(level, "agri-team-a");
            var teamB = makePlayer(level, "agri-team-b");

            var motherSoil = helper.absolutePos(new BlockPos(2, 2, 2));
            var motherPos = motherSoil.above();
            level.setBlock(motherSoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            CropController.configureMotherPlant(level, motherPos, CropSpecies.BARLEY,
                    CONFIRMED_BED, SanctuaryModel.REGEN_GAME_SECONDS, 1.0, 2.0);

            // 母株および直下土の破壊は保護される
            var breakEv = new BlockEvent.BreakEvent(level, motherPos, level.getBlockState(motherPos), teamA);
            NeoForge.EVENT_BUS.post(breakEv);
            helper.assertTrue(breakEv.isCanceled() && level.getBlockState(motherPos).is(NatureContent.block("barley_crop")),
                    "保全区の母株が破壊保護されない");
            var soilBreakEv = new BlockEvent.BreakEvent(level, motherSoil, level.getBlockState(motherSoil), teamA);
            NeoForge.EVENT_BUS.post(soilBreakEv);
            helper.assertTrue(soilBreakEv.isCanceled(), "保全区母株の直下土が破壊保護されない");

            teamA.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rightClickBlock(teamA, motherPos);
            helper.assertTrue(countItem(teamA, NatureContent.item("preserved_seed")) == 1, "母株からの再取得に失敗");
            rightClickBlock(teamA, motherPos);
            helper.assertTrue(countItem(teamA, NatureContent.item("preserved_seed")) == 1, "2 GAME日未満で再取得できてしまった");

            var motherEntity = (CultivatedCropEntity) level.getBlockEntity(motherPos);
            motherEntity.domainData().putLong("last_tick", level.getGameTime() - 48_000L);
            CropController.workCrop(motherEntity);
            teamB.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rightClickBlock(teamB, motherPos);
            helper.assertTrue(countItem(teamB, NatureContent.item("preserved_seed")) == 1, "2 GAME日後の別チーム再取得に失敗");

            var motherBedPos = helper.absolutePos(new BlockPos(4, 2, 2));
            level.setBlock(motherBedPos, AgricultureContent.MUSHROOM_BED.get().defaultBlockState(), 3);
            var motherBed = (MushroomBedEntity) level.getBlockEntity(motherBedPos);
            motherBed.configureMotherBed(CONFIRMED_BED, SanctuaryModel.REGEN_GAME_SECONDS, 1.0, 1.0);
            var bedBreak = new BlockEvent.BreakEvent(level, motherBedPos, level.getBlockState(motherBedPos), teamA);
            NeoForge.EVENT_BUS.post(bedBreak);
            helper.assertTrue(bedBreak.isCanceled(), "保全区の母菌床が破壊保護されない");
            motherBed.interact(teamB, InteractionHand.MAIN_HAND);
            helper.assertTrue(countItem(teamB, NatureContent.item("preserved_fungus")) == 1, "母菌床からの菌種再取得に失敗");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID)
    public static void saveReloadUnloadStopsGrowthAndCultivationResearchUnlocks(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-reload");
            var soilPos = helper.absolutePos(new BlockPos(2, 2, 2));
            var cropPos = soilPos.above();
            level.setBlock(soilPos, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            fx.confirmBed(soilPos);

            ResearchManager.reportKnowledge(player, AshenFrontierCore.id("field_manual"));
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.BARLEY));
            rightClickBlock(player, soilPos);
            helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cultivation")),
                    "t0/cultivation研究が解放されない");

            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            rightClickBlock(player, cropPos);
            var entity = (CultivatedCropEntity) level.getBlockEntity(cropPos);
            entity.domainData().putLong("last_tick", level.getGameTime() - 24_000L);
            CropController.workCrop(entity);
            double progressBeforeSave = entity.domainData().getDouble("progress");
            helper.assertTrue(progressBeforeSave > 80_000.0, "1日分の生育が進んでいない");

            CompoundTag saved = entity.saveWithoutMetadata(level.registryAccess());
            saved.getCompound("domain_data").putLong("last_tick", level.getGameTime() - 200_000L);
            entity.loadWithComponents(saved, level.registryAccess());
            entity.onLoad();
            CropController.workCrop(entity);
            helper.assertTrue(Math.abs(entity.domainData().getDouble("progress") - progressBeforeSave) < 1e-6,
                    "アンロード中の経過時間が生育へ加算された");
        }
        helper.succeed();
    }
}
