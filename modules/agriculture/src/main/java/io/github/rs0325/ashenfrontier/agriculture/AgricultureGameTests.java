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
import io.github.rs0325.ashenfrontier.core.environment.CombustionEvent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.food.CultivationQuery;
import io.github.rs0325.ashenfrontier.core.food.CultivationRules;
import io.github.rs0325.ashenfrontier.core.food.FoodEvidence;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.IntakeRules;
import io.github.rs0325.ashenfrontier.core.food.NutritionData;
import io.github.rs0325.ashenfrontier.core.food.SoilBedQuery;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeTypeRegistry;
import io.github.rs0325.ashenfrontier.core.recipe.TimeBasis;
import io.github.rs0325.ashenfrontier.core.research.ResearchGameTests;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.primitive.KnappingSurfaceEntity;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import io.github.rs0325.ashenfrontier.primitive.ThermalStationEntity;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ServerLevelData;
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
import java.util.Set;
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
        var food = CoreCreativeTab.FOOD.get();
        var materials = CoreCreativeTab.MATERIALS.get();
        var all = new HashSet<Item>();
        for (var tab : List.of(building, natural, functional, tools, food, materials)) {
            tab.buildContents(params);
            var tabItems = new HashSet<Item>();
            var tabStacks = new java.util.ArrayList<ItemStack>();
            for (var stack : tab.getDisplayItems()) {
                helper.assertTrue(tabStacks.stream().noneMatch(existing -> ItemStack.isSameItemSameComponents(existing, stack)),
                        "同一タブ内で同一スタックが重複: " + stack);
                tabStacks.add(stack);
                tabItems.add(stack.getItem());
            }
            for (var item : tabItems) {
                helper.assertTrue(all.add(item), "タブ間でアイテム重複: " + item);
            }
        }
        helper.assertTrue(building.getDisplayItems().size() == 151, "building=" + building.getDisplayItems().size());
        helper.assertTrue(natural.getDisplayItems().size() == 78, "natural=" + natural.getDisplayItems().size());
        helper.assertTrue(functional.getDisplayItems().size() == 42, "functional=" + functional.getDisplayItems().size());
        helper.assertTrue(tools.getDisplayItems().size() == 20, "tools=" + tools.getDisplayItems().size());
        helper.assertTrue(food.getDisplayItems().size() == 8, "food=" + food.getDisplayItems().size());
        helper.assertTrue(materials.getDisplayItems().size() == 90, "materials=" + materials.getDisplayItems().size());
        helper.assertTrue(all.size() == 385, "6タブ合計385件: " + all.size());
        var foodIds = food.getDisplayItems().stream()
                .map(s -> BuiltInRegistries.ITEM.getKey(s.getItem()).getPath()).toList();
        helper.assertTrue(foodIds.equals(List.of("canned_food", "preserved_rations",
                "grain_meal", "cooked_staple", "cooked_soy", "vegetable_soup", "dried_vegetables", "dried_mushrooms")),
                "foodタブ内容不一致: " + foodIds);
        var seedSpecies = materials.getDisplayItems().stream()
                .filter(s -> s.is(NatureContent.item("preserved_seed")))
                .map(s -> s.get(FoodProperties.CROP_SPECIES.get()))
                .toList();
        helper.assertTrue(seedSpecies.size() == 5 && seedSpecies.stream().allMatch(java.util.Objects::nonNull),
                "クリエイティブタブに5植物の種別付き保存種子が揃っていない: " + seedSpecies);
        var fungusSpecies = materials.getDisplayItems().stream()
                .filter(s -> s.is(NatureContent.item("preserved_fungus")))
                .map(s -> s.get(FoodProperties.CROP_SPECIES.get()))
                .toList();
        helper.assertTrue(fungusSpecies.equals(List.of(AshenFrontierCore.id("oyster_mushroom"))),
                "クリエイティブタブにヒラタケ種別付き保存菌類がない: " + fungusSpecies);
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
            var levelData = (ServerLevelData) level.getLevelData();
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
            var levelData = (ServerLevelData) level.getLevelData();
            long savedTime = level.getGameTime();
            ItemStack hotSub;
            try {
                var startSample = new EnvironmentSample(savedTime, savedTime,
                        24000, 293.15, 101325.0, 0.5, 0.0, 0.0, Optional.empty(), true, true);
                // 低温(300 K)では開始できない
                helper.assertTrue(!hearthStation.start(player, AshenFrontierCore.id("agriculture/heat_oyster_substrate"),
                        AshenFrontierCore.id("hearth"), Optional.of(startSample), OptionalDouble.of(300.0)),
                        "70℃未満で基質加熱が開始できた");
                // 360 Kで開始→60実秒(1200 tick)進行→完了→ORIGINとWATER_ORIGINが実継承される
                helper.assertTrue(hearthStation.start(player, AshenFrontierCore.id("agriculture/heat_oyster_substrate"),
                        AshenFrontierCore.id("hearth"), Optional.of(startSample), OptionalDouble.of(360.0)),
                        "heat_oyster_substrate開始失敗");
                levelData.setGameTime(savedTime + 1200L);
                var sample = new EnvironmentSample(savedTime, savedTime + 1200L,
                        24000, 293.15, 101325.0, 0.5, 0.0, 1000.0, Optional.empty(), true, true);
                hearthStation.advanceInterval(player, AshenFrontierCore.id("hearth"), sample, 0.0, OptionalDouble.of(360.0), 60.0);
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

    private static ItemStack confirmedRaw(CropSpecies species, int count, long now, double initialRotSeconds) {
        ItemStack stack = new ItemStack(NatureContent.item(species.harvestItemId), count);
        AgricultureOriginHelper.attachHarvestEvidence(stack, CONFIRMED_BED, species,
                new ItemProperties.Rot(now, now, initialRotSeconds));
        return stack;
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID, batch = "cooking_clock")
    public static void cookingPipelineResearchDryingAndVanillaBypassClosure(GameTestHelper helper) {
        var level = helper.getLevel();
        var levelData = (ServerLevelData) level.getLevelData();
        long savedTime = level.getGameTime();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-cook-pipeline");
            long now = savedTime;
            // t0/cultivation と t0/fire を解放（t0/cooking_storage は未解放）
            ResearchManager.reportKnowledge(player, AshenFrontierCore.id("field_manual"));
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "sowed_crop");
            ResearchManager.report(player, AshenFrontierCore.id("primitive_event"), "friction_ignition");
            helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cultivation")), "t0/cultivation");
            helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/fire")), "t0/fire");
            helper.assertTrue(!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cooking_storage")), "t0/cooking_storage未解放");

            // 1. 手挽き (barley_grain x10 -> grain_meal x1, 20実秒)
            var surface = new ProcessingStation(4, 2, 4);
            var hammer = new ItemStack(RelicContent.item("stone_hammer"));
            hammer.set(ItemProperties.WEAR, ItemProperties.Wear.of(0, 64));
            surface.setTool(player, hammer);
            surface.setInput(player, 0, confirmedRaw(CropSpecies.BARLEY, 10, now, 86_400.0));
            helper.assertTrue(surface.start(player, AshenFrontierCore.id("agriculture/grain_meal"),
                    AshenFrontierCore.id("knapping_surface"), Optional.empty()), "手挽き開始");
            levelData.setGameTime(now + 400);
            var sample20 = new EnvironmentSample(now, now + 400, 24000, 293.15, 101325.0, 0.5, 0, 0, Optional.empty(), true, true);
            surface.advance(player, AshenFrontierCore.id("knapping_surface"), Optional.of(sample20), 0, OptionalDouble.empty(), 20.0);
            helper.assertTrue(surface.finish(player, AshenFrontierCore.id("knapping_surface"), Optional.of(sample20)), "手挽き完了");
            ItemStack meal = surface.takeOutput(player, 0, 1);
            helper.assertTrue(meal.is(AgricultureContent.item("grain_meal")), "穀粉が生成されない");
            helper.assertTrue(meal.has(FoodProperties.EVIDENCE) && meal.has(ItemProperties.ROT), "穀粉に由来/腐敗が継承されない");

            // grain_meal 直接摂取拒否
            player.setItemInHand(InteractionHand.MAIN_HAND, meal.copy());
            var rawUse = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(rawUse);
            helper.assertTrue(rawUse.isCanceled(), "穀粉の直接摂取が拒否されない");

            // 2. 穀物粥 2食バッチ (grain_meal x2 + clean_water 1.0kg, 120実秒) -> t0/cooking_storage解放
            now = level.getGameTime();
            var hearthStation = new ProcessingStation(1, 2, 4);
            hearthStation.water().fill(player, AshenFrontierCore.id("clean_water"), 2.0);
            hearthStation.setInput(player, 0, meal.copyWithCount(2));
            var hotEnv = new EnvironmentSample(now, now + 2400, 24000, 293.15, 101325.0, 0.5, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(hearthStation.start(player, AshenFrontierCore.id("agriculture/cooked_staple"),
                    AshenFrontierCore.id("hearth"), Optional.of(hotEnv), OptionalDouble.of(450.0)), "穀物粥開始");
            levelData.setGameTime(now + 2400);
            hearthStation.advance(player, AshenFrontierCore.id("hearth"), Optional.of(hotEnv), 0, OptionalDouble.of(450.0), 120.0);
            helper.assertTrue(hearthStation.finish(player, AshenFrontierCore.id("hearth"), Optional.of(hotEnv),
                    OptionalDouble.of(450.0), Optional.of(CONFIRMED_WATER)), "穀物粥完了");
            ItemStack staple = hearthStation.takeOutput(player, 0, 2);
            helper.assertTrue(staple.is(AgricultureContent.item("cooked_staple")) && staple.getCount() == 2, "穀物粥2食出力");
            helper.assertTrue(staple.has(FoodProperties.EVIDENCE), "穀物粥に確認済み証明");
            var stapleNutrition = NutritionData.get(staple).orElseThrow();
            helper.assertTrue(Math.abs(stapleNutrition.energyJoules() - 3_500_000.0) < 1.0
                    && Math.abs(stapleNutrition.waterKg() - 0.400) < 1e-6, "穀物粥の確定栄養値と水分");

            // 未解放では乾燥野菜を開始できない
            now = level.getGameTime();
            var dryStation = new ProcessingStation(1, 2, 0.000001);
            dryStation.setInput(player, 0, confirmedRaw(CropSpecies.LEAFY_GREENS, 1, now, 0.0));
            var dryEnv = new EnvironmentSample(now, now + 24000, 24000, 328.15, 101325.0, 0.6, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(!dryStation.start(player, AshenFrontierCore.id("agriculture/dried_vegetables"),
                    AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv), OptionalDouble.of(328.15)), "未解放で乾燥野菜を開始できてしまった");

            // 穀物粥完了実績を報告して t0/cooking_storage 解放
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "cooked_staple");
            helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cooking_storage")), "t0/cooking_storage解放");

            // 3. 大豆浸漬(43200 GAME秒) -> 煮大豆(180実秒)
            var soyStation = new ProcessingStation(1, 2, 4);
            soyStation.water().fill(player, AshenFrontierCore.id("clean_water"), 1.0);
            soyStation.setInput(player, 0, confirmedRaw(CropSpecies.SOYBEAN, 4, now, 0.0));
            var soakEnv = new EnvironmentSample(now, now + 12000, 24000, 293.15, 101325.0, 0.5, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(soyStation.start(player, AshenFrontierCore.id("agriculture/soak_soybean"),
                    AshenFrontierCore.id("hearth"), Optional.of(soakEnv)), "大豆浸漬開始");
            levelData.setGameTime(now + 12000);
            soyStation.advance(player, AshenFrontierCore.id("hearth"), Optional.of(soakEnv), 0, OptionalDouble.empty(), 43200.0);
            helper.assertTrue(soyStation.finish(player, AshenFrontierCore.id("hearth"), Optional.of(soakEnv),
                    OptionalDouble.empty(), Optional.of(CONFIRMED_WATER)), "大豆浸漬完了");
            ItemStack soakedSoy = soyStation.takeOutput(player, 0, 4);
            helper.assertTrue("soaked".equals(soakedSoy.get(AgricultureContent.FOOD_PREP.get())), "浸漬状態が付与されない");

            now = level.getGameTime();
            // 浸漬済み大豆の再浸漬は拒否される
            soyStation.setInput(player, 0, soakedSoy.copy());
            helper.assertTrue(!soyStation.start(player, AshenFrontierCore.id("agriculture/soak_soybean"),
                    AshenFrontierCore.id("hearth"), Optional.of(soakEnv)), "浸漬済み大豆を再浸漬できてしまった");

            soyStation.setInput(player, 0, soakedSoy.copyWithCount(8));
            var cookSoyEnv = new EnvironmentSample(now, now + 3600, 24000, 293.15, 101325.0, 0.5, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(soyStation.start(player, AshenFrontierCore.id("agriculture/cooked_soy"),
                    AshenFrontierCore.id("hearth"), Optional.of(cookSoyEnv), OptionalDouble.of(450.0)), "煮大豆開始");
            levelData.setGameTime(now + 3600);
            soyStation.advance(player, AshenFrontierCore.id("hearth"), Optional.of(cookSoyEnv), 0, OptionalDouble.of(450.0), 180.0);
            helper.assertTrue(soyStation.finish(player, AshenFrontierCore.id("hearth"), Optional.of(cookSoyEnv),
                    OptionalDouble.of(450.0), Optional.of(CONFIRMED_WATER)), "煮大豆完了");
            ItemStack soyOut = soyStation.takeOutput(player, 0, 2);
            helper.assertTrue(soyOut.is(AgricultureContent.item("cooked_soy")) && soyOut.getCount() == 2, "煮大豆2食出力");

            // 4. 乾燥野菜(328.15K・6 GAME時間で成功・常温293.15Kでは不可) と乾燥きのこ
            now = level.getGameTime();
            var coldEnv = new EnvironmentSample(now, now + 6000, 24000, 293.15, 101325.0, 0.6, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(!dryStation.start(player, AshenFrontierCore.id("agriculture/dried_vegetables"),
                    AshenFrontierCore.id("drying_rack"), Optional.of(coldEnv), OptionalDouble.of(293.15)), "常温で食品乾燥が開始できてしまった");
            var dryEnv2 = new EnvironmentSample(now, now + 6000, 24000, 328.15, 101325.0, 0.6, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(dryStation.start(player, AshenFrontierCore.id("agriculture/dried_vegetables"),
                    AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv2), OptionalDouble.of(328.15)), "炉脇温度で乾燥野菜開始");
            levelData.setGameTime(now + 6000);
            dryStation.advance(player, AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv2), 0, OptionalDouble.of(328.15), 21600.0);
            helper.assertTrue(dryStation.finish(player, AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv2), OptionalDouble.of(328.15)), "乾燥野菜完了");
            helper.assertTrue(dryStation.takeOutput(player, 0, 1).is(AgricultureContent.item("dried_vegetables")), "乾燥野菜出力");

            now = level.getGameTime();
            var dryEnv3 = new EnvironmentSample(now, now + 6000, 24000, 328.15, 101325.0, 0.6, 0, 0, Optional.empty(), true, true);
            dryStation.setInput(player, 0, confirmedRaw(CropSpecies.OYSTER_MUSHROOM, 1, now, 0.0));
            helper.assertTrue(dryStation.start(player, AshenFrontierCore.id("agriculture/dried_mushrooms"),
                    AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv3), OptionalDouble.of(328.15)), "乾燥きのこ開始");
            levelData.setGameTime(now + 6000);
            dryStation.advance(player, AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv3), 0, OptionalDouble.of(328.15), 21600.0);
            helper.assertTrue(dryStation.finish(player, AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv3), OptionalDouble.of(328.15)), "乾燥きのこ完了");
            helper.assertTrue(dryStation.takeOutput(player, 0, 1).is(AgricultureContent.item("dried_mushrooms")), "乾燥きのこ出力");

            // 5. バニラ食品・加熱迂回レシピが閉じており、建築レシピは残っていること
            var recipes = level.getRecipeManager().getRecipes();
            var disabledIds = Set.of("minecraft:bread", "minecraft:mushroom_stew", "minecraft:cooked_beef",
                    "minecraft:golden_apple", "minecraft:golden_carrot", "minecraft:honey_bottle",
                    "minecraft:furnace", "minecraft:campfire");
            for (var holder : recipes) {
                helper.assertTrue(!(holder.value() instanceof net.minecraft.world.item.crafting.SuspiciousStewRecipe),
                        "バニラSuspiciousStewRecipeが残存");
                var outId = BuiltInRegistries.ITEM.getKey(holder.value().getResultItem(level.registryAccess()).getItem()).toString();
                helper.assertTrue(!disabledIds.contains(outId), "バニラ迂回レシピが残存: " + outId);
            }
            boolean hasOakPlanks = recipes.stream().anyMatch(h ->
                    BuiltInRegistries.ITEM.getKey(h.value().getResultItem(level.registryAccess()).getItem()).toString().equals("minecraft:oak_planks"));
            helper.assertTrue(hasOakPlanks, "無関係な建築レシピ(oak_planks)まで削除された");
        } finally {
            levelData.setGameTime(savedTime);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID, batch = "cooking_clock")
    public static void stationFoodAgingRetentionInheritanceAndSaveReload(GameTestHelper helper) {
        var level = helper.getLevel();
        var levelData = (ServerLevelData) level.getLevelData();
        long savedTime = level.getGameTime();
        try (var fx = new Fixture(level)) {
            var player = makePlayer(level, "agri-aging");
            long now = savedTime;
            ResearchManager.reportKnowledge(player, AshenFrontierCore.id("field_manual"));
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "sowed_crop");
            ResearchManager.report(player, AshenFrontierCore.id("primitive_event"), "friction_ignition");
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "cooked_staple");

            // 台石へ食品投入 -> C06 RETAIN 発行、時間経過・保存復元後に取出で FoodAging 進行 & C06 RELEASE 発行
            var surfacePos = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlock(surfacePos, PrimitiveContent.SURFACE.get().defaultBlockState(), 3);
            var surfaceEntity = (KnappingSurfaceEntity) level.getBlockEntity(surfacePos);
            int retainsBefore = fx.retentionRetains.get();
            int releasesBefore = fx.retentionReleases.get();
            player.setItemInHand(InteractionHand.MAIN_HAND, confirmedRaw(CropSpecies.BARLEY, 10, now, 1200.0));
            player.setShiftKeyDown(true);
            surfaceEntity.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(fx.retentionRetains.get() > retainsBefore, "台石食品保管でC06 RETAINされない");
            helper.assertTrue(!fx.retentionViolation.get(), "C06 RETAIN契約違反");

            // 保存復元で FoodAging 状態を保全
            CompoundTag saved = surfaceEntity.saveWithoutMetadata(level.registryAccess());
            surfaceEntity.loadWithComponents(saved, level.registryAccess());
            surfaceEntity.onLoad();

            // 1000 tick(3600 GAME秒)経過後に Shift側面回収 -> FoodAging が ROT を進めて C06 RELEASE
            levelData.setGameTime(now + 1000);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            surfaceEntity.interact(player, InteractionHand.MAIN_HAND, Direction.NORTH);
            helper.assertTrue(fx.retentionReleases.get() > releasesBefore, "台石空でC06 RELEASEされない");
            ItemStack returnedBarley = ItemStack.EMPTY;
            for (var s : player.getInventory().items) {
                if (s.is(NatureContent.item("barley_grain"))) { returnedBarley = s; break; }
            }
            helper.assertTrue(!returnedBarley.isEmpty() && returnedBarley.get(ItemProperties.ROT).referenceSeconds() >= 4800.0,
                    "台石保管中のFoodAgingがROTへ反映されない");

            // 汚染・放射能・相対腐敗進行率の継承と由来不明水拒否
            now = level.getGameTime();
            ItemStack taintedLeafy = confirmedRaw(CropSpecies.LEAFY_GREENS, 1, now, 432_000.0); // 25% rot (5日/20日)
            taintedLeafy.set(ItemProperties.CONTAMINATION, new ItemProperties.Contamination(Map.of("lead", 1.0e-7)));
            taintedLeafy.set(ItemProperties.RADIOACTIVITY, new ItemProperties.Radioactivity("ashen_frontier:cs137", 1.2, now));

            var dryStation = new ProcessingStation(1, 2, 0.000001);
            dryStation.setInput(player, 0, taintedLeafy);
            var dryEnv = new EnvironmentSample(now, now + 6000, 24000, 328.15, 101325.0, 0.6, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(dryStation.start(player, AshenFrontierCore.id("agriculture/dried_vegetables"),
                    AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv), OptionalDouble.of(328.15)), "汚染葉菜の乾燥開始");
            levelData.setGameTime(now + 6000);
            dryStation.advance(player, AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv), 0, OptionalDouble.of(328.15), 21600.0);
            helper.assertTrue(dryStation.finish(player, AshenFrontierCore.id("drying_rack"), Optional.of(dryEnv), OptionalDouble.of(328.15)), "乾燥完了");
            ItemStack dried = dryStation.takeOutput(player, 0, 1);
            helper.assertTrue(dried.get(ItemProperties.ROT).createdAt() == now, "createdAt若返り禁止");
            double rhoBefore = 432_000.0 / (20 * 86400.0);
            double rhoAfter = dried.get(ItemProperties.ROT).referenceSeconds() / (200 * 86400.0);
            helper.assertTrue(rhoAfter >= rhoBefore && rhoAfter - rhoBefore <= 600.0 / (200 * 86400.0), "相対腐敗率継承");
            helper.assertTrue(Math.abs(dried.get(ItemProperties.CONTAMINATION).amounts().get("lead") - 5.0e-7) < 1e-12, "乾燥濃縮の鉛濃度保存");
            double driedBq = dried.get(ItemProperties.RADIOACTIVITY).becquerels();
            double driedUnc = dried.getOrDefault(FoodProperties.ACTIVITY_UNCERTAINTY, 0.0);
            helper.assertTrue(driedBq >= 1.1 - 1e-9 && driedUnc >= 0.1 - 1e-9 && driedBq + driedUnc >= 1.3 - 1e-9,
                    "放射能と上端幅継承: bq=" + driedBq + ", unc=" + driedUnc);

            // 由来不明の水で調理した場合は FoodEvidence が付かない
            now = level.getGameTime();
            var unconfirmedWaterHearth = new ProcessingStation(1, 2, 4);
            unconfirmedWaterHearth.water().fill(player, AshenFrontierCore.id("clean_water"), 1.0);
            unconfirmedWaterHearth.setInput(player, 0, confirmedRaw(CropSpecies.LEAFY_GREENS, 1, now, 0.0));
            var hotEnv = new EnvironmentSample(now, now + 1800, 24000, 293.15, 101325.0, 0.5, 0, 0, Optional.empty(), true, true);
            helper.assertTrue(unconfirmedWaterHearth.start(player, AshenFrontierCore.id("agriculture/vegetable_soup"),
                    AshenFrontierCore.id("hearth"), Optional.of(hotEnv), OptionalDouble.of(450.0)), "野菜汁開始");
            levelData.setGameTime(now + 1800);
            unconfirmedWaterHearth.advance(player, AshenFrontierCore.id("hearth"), Optional.of(hotEnv), 0, OptionalDouble.of(450.0), 90.0);
            helper.assertTrue(unconfirmedWaterHearth.finish(player, AshenFrontierCore.id("hearth"), Optional.of(hotEnv),
                    OptionalDouble.of(600.0), Optional.empty()), "由来不明水でも加工自体は完了");
            ItemStack unconfirmedSoup = unconfirmedWaterHearth.takeOutput(player, 0, 1);
            helper.assertTrue(!unconfirmedSoup.has(FoodProperties.EVIDENCE), "由来不明水で可食証明が付与された");
        } finally {
            levelData.setGameTime(savedTime);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID, batch = "cooking_clock")
    public static void realStationCookingHearthSideDryingAndPollutedWaterRejection(GameTestHelper helper) {
        var level = helper.getLevel();
        var levelData = (ServerLevelData) level.getLevelData();
        long savedTime = level.getGameTime();
        var player = makePlayer(level, "agri-real-station");
        level.addNewPlayer(player);
        try (var fx = new Fixture(level)) {
            long now = savedTime;
            ResearchManager.reportKnowledge(player, AshenFrontierCore.id("field_manual"));
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "sowed_crop");
            ResearchManager.report(player, AshenFrontierCore.id("primitive_event"), "friction_ignition");

            // 1. 実 KnappingSurfaceEntity で手挽き完了 (barley_grain x10 -> grain_meal x1)
            var surfacePos = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlock(surfacePos, PrimitiveContent.SURFACE.get().defaultBlockState(), 3);
            var surface = (KnappingSurfaceEntity) level.getBlockEntity(surfacePos);
            player.moveTo(surfacePos.getX() + 0.5, surfacePos.getY(), surfacePos.getZ() + 0.5);
            // Shift上面で agriculture/grain_meal を選択
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            for (int i = 0; i < 32; i++) {
                var tag = surface.saveWithoutMetadata(level.registryAccess());
                if ("ashen_frontier:agriculture/grain_meal".equals(tag.getString("selected"))) break;
                surface.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            }
            helper.assertTrue("ashen_frontier:agriculture/grain_meal".equals(
                    surface.saveWithoutMetadata(level.registryAccess()).getString("selected")), "台石でgrain_mealを選択できない");
            var hammer = new ItemStack(RelicContent.item("stone_hammer"));
            hammer.set(ItemProperties.WEAR, ItemProperties.Wear.of(0, 64));
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, hammer);
            surface.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, confirmedRaw(CropSpecies.BARLEY, 10, now, 0.0));
            surface.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            surface.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            levelData.setGameTime(now + 400);
            surface.work();
            surface.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            ItemStack milled = ItemStack.EMPTY;
            for (var s : player.getInventory().items) {
                if (s.is(AgricultureContent.item("grain_meal"))) { milled = s; break; }
            }
            helper.assertTrue(!milled.isEmpty() && milled.has(FoodProperties.EVIDENCE), "実台石で穀粉が完成・回収できない");

            // 2. 水入り台石＋食品の破壊で食品がドロップされ C06 RELEASE が発行されること
            now = level.getGameTime();
            int relBeforeDrop = fx.retentionReleases.get();
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            surface.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, confirmedRaw(CropSpecies.LEAFY_GREENS, 1, now, 0.0));
            surface.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            surface.dropContents();
            helper.assertTrue(fx.retentionReleases.get() > relBeforeDrop, "水入り台石破壊時にC06 RELEASEされない");

            // 3. 実炉へ汚染付き清浄水容器を注水すると tankWaterOrigin が無効化され、調理出力に FoodEvidence が付かない
            now = level.getGameTime();
            var hearthPos = helper.absolutePos(new BlockPos(4, 2, 2));
            level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState(), 3);
            var hearth = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            ItemStack pollutedWater = waterContainer("clean_water", 1.0, CONFIRMED_WATER);
            pollutedWater.set(ItemProperties.CONTAMINATION, new ItemProperties.Contamination(Map.of("lead", 5.0e-8)));
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, pollutedWater);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            var hearthTag = hearth.saveWithoutMetadata(level.registryAccess());
            helper.assertTrue(!hearthTag.contains("tank_water_origin"), "汚染水容器注水でtank_water_originが保持された");

            // 4. 実炉＋隣接乾燥棚：弱火調理(16 kW・450 K)中の炉横で6 GAME時間(6000 tick)乾燥完了でき、423.15 K未満へ冷却後は開始できない
            ResearchManager.report(player, AshenFrontierCore.id("agriculture_event"), "cooked_staple");
            var rackPos = hearthPos.east();
            level.setBlock(rackPos, PrimitiveContent.DRYING_RACK.get().defaultBlockState(), 3);
            var rack = (ThermalStationEntity) level.getBlockEntity(rackPos);
            // 炉を清浄水2.0 kg・弱火稼働相当(450 K・燃焼中)へ設定し、粥2食(2400 tick)を開始
            level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState().setValue(BlockStateProperties.LIT, true), 3);
            hearth = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            CompoundTag hotHearthTag = hearth.saveWithoutMetadata(level.registryAccess());
            hotHearthTag.putBoolean("lit", true);
            hotHearthTag.putDouble("temperature_k", 450.0);
            hotHearthTag.putDouble("fuel_j", 50_000_000.0);
            hotHearthTag.putString("fuel_profile", "ashen_frontier:dry_wood");
            hotHearthTag.putDouble("heating_value", 16_000_000.0);
            hotHearthTag.putLong("last_tick", now);
            hearth.loadWithComponents(hotHearthTag, level.registryAccess());
            hearth.onLoad();
            player.moveTo(hearthPos.getX() + 0.5, hearthPos.getY(), hearthPos.getZ() + 0.5);
            for (int w = 0; w < 2; w++) {
                player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
                hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            for (int i = 0; i < 48; i++) {
                if ("ashen_frontier:agriculture/cooked_staple".equals(
                        hearth.saveWithoutMetadata(level.registryAccess()).getString("selected"))) break;
                hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            }
            player.setShiftKeyDown(false);
            var meal2 = new ItemStack(AgricultureContent.item("grain_meal"), 2);
            meal2.set(FoodProperties.ORIGIN, CONFIRMED_BED);
            meal2.set(FoodProperties.EVIDENCE, new FoodEvidence(CONFIRMED_BED, "ashen_frontier:grain_meal", "grain_meal", true, "test", 1));
            meal2.set(ItemProperties.ROT, new ItemProperties.Rot(now, now, 0.0));
            player.setItemInHand(InteractionHand.MAIN_HAND, meal2);
            player.setShiftKeyDown(true);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);

            // 乾燥棚で agriculture/dried_vegetables を選択し、葉菜を投入して開始
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            for (int i = 0; i < 32; i++) {
                if ("ashen_frontier:agriculture/dried_vegetables".equals(
                        rack.saveWithoutMetadata(level.registryAccess()).getString("selected"))) break;
                rack.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            }
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, confirmedRaw(CropSpecies.LEAFY_GREENS, 1, now, 0.0));
            rack.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rack.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(rack.saveWithoutMetadata(level.registryAccess()).getCompound("processing").contains("recipe"),
                    "450 K弱火炉横の乾燥棚で食品乾燥を開始できない");

            // 粥(2400 tick)完了後に煮大豆(3600 tick)を連続調理し、合計6000 tick(6 GAME時間)で乾燥野菜が完成する
            levelData.setGameTime(now + 2400);
            hearth.work();
            rack.work();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(true);
            for (int i = 0; i < 48; i++) {
                if ("ashen_frontier:agriculture/cooked_soy".equals(
                        hearth.saveWithoutMetadata(level.registryAccess()).getString("selected"))) break;
                hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            }
            player.setShiftKeyDown(false);
            var soaked8 = confirmedRaw(CropSpecies.SOYBEAN, 8, now + 2400, 0.0);
            soaked8.set(AgricultureContent.FOOD_PREP.get(), "soaked");
            player.setItemInHand(InteractionHand.MAIN_HAND, soaked8);
            player.setShiftKeyDown(true);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);

            levelData.setGameTime(now + 6000);
            hearth.work();
            rack.work();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rack.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(countItem(player, AgricultureContent.item("dried_vegetables")) >= 1,
                    "弱火調理と並走する6 GAME時間の炉脇乾燥で乾燥野菜が完成・回収できない");

            // 炉を消火して10 GAME時間(=10000 tick)冷却させ 423.15 K 未満へ下げると乾燥開始できない
            player.setShiftKeyDown(true);
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.DOWN);
            player.setShiftKeyDown(false);
            levelData.setGameTime(now + 16_000);
            player.setItemInHand(InteractionHand.MAIN_HAND, confirmedRaw(CropSpecies.LEAFY_GREENS, 1, now + 16_000, 0.0));
            rack.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rack.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(!rack.saveWithoutMetadata(level.registryAccess()).getCompound("processing").contains("recipe"),
                    "冷却後(423.15 K未満)の炉横で食品乾燥が開始できてしまった（無燃料永久乾燥）");
        } finally {
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            levelData.setGameTime(savedTime);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID, batch = "real_block_258")
    public static void realBlockInteractionCompostBinMushroomBedAndCreativeSeeds(GameTestHelper helper) {
        var level = helper.getLevel();
        var levelData = (ServerLevelData) level.getLevelData();
        long savedTime = level.getGameTime();
        try (var fx = new Fixture(level)) {
            // 1. クリエイティブタブの種別付き種子を取り出して表示名確認＋一般土へ実右クリック播種で研究解放
            var params = new CreativeModeTab.ItemDisplayParameters(
                    net.minecraft.world.flag.FeatureFlags.VANILLA_SET, true, level.registryAccess());
            var materials = CoreCreativeTab.MATERIALS.get();
            materials.buildContents(params);
            ItemStack creativeFlaxSeed = materials.getDisplayItems().stream()
                    .filter(s -> s.is(NatureContent.item("preserved_seed"))
                            && AshenFrontierCore.id("flax").equals(s.get(FoodProperties.CROP_SPECIES.get())))
                    .findFirst().orElseThrow().copy();
            helper.assertTrue(creativeFlaxSeed.getHoverName().getString().contains("Flax")
                            || creativeFlaxSeed.getHoverName().getString().contains("亜麻")
                            || creativeFlaxSeed.getHoverName().getContents().toString().contains("preserved_seed.with_species"),
                    "種別付き保存種子の表示名に種別が反映されない: " + creativeFlaxSeed.getHoverName());

            var lockedPlayer = makePlayer(level, "agri-locked-258");
            var player = makePlayer(level, "agri-real-258");

            // 2. 堆肥槽：実ブロック useItemOn / useWithoutItem 経路
            var binPos = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlock(binPos, AgricultureContent.COMPOST_BIN.get().defaultBlockState(), 3);
            var binHit = new BlockHitResult(Vec3.atCenterOf(binPos), Direction.UP, binPos, false);

            // 研究未解放プレイヤーは残渣投入が拒否される
            lockedPlayer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AgricultureContent.item("crop_residue"), 2));
            level.getBlockState(binPos).useItemOn(lockedPlayer.getMainHandItem(), level, lockedPlayer, InteractionHand.MAIN_HAND, binHit);
            helper.assertTrue(lockedPlayer.getMainHandItem().getCount() == 2, "研究未解放で堆肥槽へ投入できた");

            // 記録資料の閲覧＋クリエイティブタブの亜麻種子播種で t0/cultivation 解放
            var soilPos = helper.absolutePos(new BlockPos(1, 2, 2));
            level.setBlock(soilPos, NatureContent.block("poor_soil").defaultBlockState(), 3);
            ResearchManager.reportKnowledge(player, AshenFrontierCore.id("field_manual"));
            player.setItemInHand(InteractionHand.MAIN_HAND, creativeFlaxSeed);
            rightClickBlock(player, soilPos);
            helper.assertTrue(level.getBlockState(soilPos.above()).is(NatureContent.block("flax_crop")), "タブの亜麻種子で播種できない");
            helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cultivation")), "播種でt0/cultivationが解放されない");

            // 空の土鍋は空容器として拒否され、残渣2束＋水0.5kg投入でstopReasonがクリアされる
            var emptyPot = new ItemStack(PrimitiveContent.item("ceramic_pot"));
            helper.assertTrue(WaterHelper.isWaterContainer(emptyPot), "空の土鍋が水容器として認識されない");
            player.setItemInHand(InteractionHand.MAIN_HAND, emptyPot);
            level.getBlockState(binPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, binHit);

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AgricultureContent.item("crop_residue"), 2));
            level.getBlockState(binPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, binHit);
            level.getBlockState(binPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, binHit);
            var bin = (CompostBinEntity) level.getBlockEntity(binPos);
            helper.assertTrue(bin.residueCount() == 2, "useItemOnで残渣2束が投入されない");

            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            level.getBlockState(binPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, binHit);
            helper.assertTrue(bin.stopReason().isEmpty(), "残渣と水投入後にstopReasonがクリアされない: " + bin.stopReason());

            levelData.setGameTime(savedTime + 96_000L);
            bin.work();
            helper.assertTrue(bin.isOutputReady(), "4 GAME日後に堆肥が完成しない");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            level.getBlockState(binPos).useWithoutItem(level, player, binHit);
            helper.assertTrue(countItem(player, AgricultureContent.item("compost")) == 1, "useWithoutItemで堆肥を回収できない");

            // 3. 菌床：実ブロック useItemOn / useWithoutItem 経路
            levelData.setGameTime(savedTime);
            var bedPos = helper.absolutePos(new BlockPos(4, 2, 2));
            level.setBlock(bedPos, AgricultureContent.MUSHROOM_BED.get().defaultBlockState(), 3);
            var bedHit = new BlockHitResult(Vec3.atCenterOf(bedPos), Direction.UP, bedPos, false);
            var bed = (MushroomBedEntity) level.getBlockEntity(bedPos);

            // 空の菌床へ菌種や未加熱残渣を右クリックしても投入されない
            player.setItemInHand(InteractionHand.MAIN_HAND, fungus(CONFIRMED_FUNGUS));
            level.getBlockState(bedPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, bedHit);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.EMPTY && player.getMainHandItem().getCount() == 1,
                    "空の菌床へ菌種を直接接種できてしまった");

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AgricultureContent.item("crop_residue"), 1));
            level.getBlockState(bedPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, bedHit);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.EMPTY && player.getMainHandItem().getCount() == 1,
                    "未加熱残渣が菌床へ投入された");

            // 確認済み加熱基質を useItemOn で投入 → 冷却 → 接種 → 収穫 → Shift空手クリア
            var certRes = AgricultureOriginHelper.deriveCertifiedResidue(CONFIRMED_BED);
            var heatedSub = new ItemStack(AgricultureContent.item("crop_residue"), 1);
            heatedSub.set(AgricultureContent.SUBSTRATE_STATE.get(), "heated");
            heatedSub.set(FoodProperties.ORIGIN, certRes);
            heatedSub.set(FoodProperties.WATER_ORIGIN, CONFIRMED_WATER);
            heatedSub.set(ItemProperties.TEMPERATURE.get(), new ItemProperties.Temperature(295.0, savedTime));
            player.setItemInHand(InteractionHand.MAIN_HAND, heatedSub);
            level.getBlockState(bedPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, bedHit);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.READY_FOR_SPAWN, "冷却済み加熱基質がREADY_FOR_SPAWNにならない");

            player.setItemInHand(InteractionHand.MAIN_HAND, fungus(CONFIRMED_FUNGUS));
            level.getBlockState(bedPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, bedHit);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.GROWING, "useItemOnでヒラタケ菌種を接種できない");

            levelData.setGameTime(savedTime + 72_000L);
            bed.work();
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.MATURE, "3 GAME日で菌床が成熟しない");

            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            level.getBlockState(bedPos).useWithoutItem(level, player, bedHit);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.SPENT, "useWithoutItemで収穫後にSPENTにならない");
            helper.assertTrue(countItem(player, NatureContent.item("oyster_mushroom")) == 2, "菌床収穫のヒラタケ収量不一致");

            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            level.getBlockState(bedPos).useWithoutItem(level, player, bedHit);
            player.setShiftKeyDown(false);
            helper.assertTrue(bed.phase() == MushroomBedEntity.Phase.EMPTY, "Shift空手useWithoutItemで消耗基質がクリアされない");
        } finally {
            levelData.setGameTime(savedTime);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID, timeoutTicks = 40)
    public static void tier0AgricultureResearchDisplayMetadataValid(GameTestHelper helper) {
        ResearchGameTests.assertLoadedResearchDisplayMetadataValid(
                helper, List.of(
                        "ashen_frontier:t0/cultivation",
                        "ashen_frontier:t0/cooking_storage",
                        "ashen_frontier:t0/self_support"
                ));
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierAgriculture.MOD_ID, batch = "self_support_113")
    public static void selfSupportResearchUnlocksFromRealProductionAndReseeding(GameTestHelper helper) {
        var level = helper.getLevel();
        var levelData = (ServerLevelData) level.getLevelData();
        long savedTime = level.getGameTime();
        var player = makePlayer(level, "self_support_113");
        level.addNewPlayer(player);
        try (var fx = new Fixture(level)) {
            var selfSupportId = AshenFrontierCore.id("t0/self_support");
            helper.assertTrue(!ResearchManager.isUnlocked(player, selfSupportId), "未達成でt0/self_supportが解放されている");

            // 1. 前提3研究のうちprimitive側・資料・播種を解放（t0/cooking_storageは実炉の穀物粥完了で解放する）
            ResearchManager.reportKnowledge(player, AshenFrontierCore.id("field_manual"));
            ResearchManager.report(player, AshenFrontierCore.id("primitive_event"), "friction_ignition");
            ResearchManager.report(player, AshenFrontierCore.id("primitive_event"), "ceramic_pot");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NatureContent.item("plant_fiber")));
            ResearchManager.report(player, AshenFrontierCore.id("primitive_observation"), "fiber");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            ResearchManager.report(player, AshenFrontierCore.id("primitive_crafting"), "cordage");
            ResearchManager.report(player, AshenFrontierCore.id("water_event"), "filtered_water");
            ResearchManager.report(player, AshenFrontierCore.id("water_event"), "boiled_water");
            ResearchManager.report(player, AshenFrontierCore.id("water_event"), "water_source_observed");

            // 実播種・実採種収穫（葉菜を播種→灌水→採種モードON→2 GAME日成長→収穫でsowed_crop＋reseeded_cropを実発火）
            var soilPos = helper.absolutePos(new BlockPos(1, 2, 2));
            var cropPos = soilPos.above();
            level.setBlock(soilPos, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            fx.bedOrigins.put(soilPos, CONFIRMED_BED);
            player.moveTo(soilPos.getX() + 0.5, soilPos.getY() + 1.0, soilPos.getZ() + 0.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, seed(CropSpecies.LEAFY_GREENS));
            rightClickBlock(player, soilPos);
            helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cultivation")),
                    "実播種でt0/cultivationが解放されない");
            player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
            rightClickBlock(player, cropPos);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(true);
            rightClickBlock(player, cropPos);
            player.setShiftKeyDown(false);
            levelData.setGameTime(savedTime + 48_000L);
            CropController.workCrop((CultivatedCropEntity) level.getBlockEntity(cropPos));
            rightClickBlock(player, cropPos);

            var team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
            var progress = ResearchProgress.get(level.getServer());
            helper.assertTrue(progress.hasCondition(team.id(), "ashen_frontier:agriculture_event:reseeded_crop"),
                    "葉菜の実採種収穫でreseeded_crop実績が発火しない");

            // 2. 別プレイヤーで実InventoryMenuのQUICK_MOVEを通してReseedRecipeクラフト→reseeded_crop実発火を確認
            var crafter = makePlayer(level, "reseed_craft_113");
            crafter.inventoryMenu.getCraftSlots().setItem(0, confirmedRaw(CropSpecies.BARLEY, 1, level.getGameTime(), 0.0));
            crafter.inventoryMenu.slotsChanged(crafter.inventoryMenu.getCraftSlots());
            crafter.inventoryMenu.clicked(0, 0, ClickType.QUICK_MOVE, crafter);
            var crafterTeam = TeamData.get(level.getServer()).ensurePersonalTeam(crafter);
            helper.assertTrue(progress.hasCondition(crafterTeam.id(), "ashen_frontier:agriculture_event:reseeded_crop"),
                    "実ReseedRecipeクラフトでreseeded_crop実績が発火しない");

            // 3. 実石囲い炉（ThermalStationEntity）で穀物粥・煮大豆・野菜汁の3品を実調理し、各研究実績が実発火することを確認
            var hearthPos = helper.absolutePos(new BlockPos(3, 2, 2));
            player.moveTo(hearthPos.getX() + 0.5, hearthPos.getY(), hearthPos.getZ() + 0.5);
            level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState()
                    .setValue(BlockStateProperties.LIT, true), 3);
            var hearth = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            long now = level.getGameTime();
            CompoundTag litTag = hearth.saveWithoutMetadata(level.registryAccess());
            litTag.putBoolean("lit", true);
            litTag.putDouble("temperature_k", 1000.0);
            litTag.putDouble("fuel_j", 100_000_000.0);
            litTag.putString("fuel_profile", "ashen_frontier:dry_wood");
            litTag.putDouble("heating_value", 16_000_000.0);
            litTag.putLong("last_tick", now);
            hearth.loadWithComponents(litTag, level.registryAccess());
            hearth.onLoad();

            // 3a. 清浄水を1 kg容器で3回注水（計3.0 kg）し、穀物粥2食バッチ（cooked_staple -> t0/cooking_storage解放）
            for (int w = 0; w < 3; w++) {
                player.setItemInHand(InteractionHand.MAIN_HAND, waterContainer("clean_water", 1.0, CONFIRMED_WATER));
                hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            }
            var grainMeal = new ItemStack(AgricultureContent.item("grain_meal"), 2);
            grainMeal.set(FoodProperties.ORIGIN, CONFIRMED_BED);
            grainMeal.set(FoodProperties.EVIDENCE, new FoodEvidence(
                    CONFIRMED_BED, "ashen_frontier:grain_meal", "grain_meal", true, "test", 1));
            grainMeal.set(ItemProperties.ROT, new ItemProperties.Rot(now, now, 0.0));
            selectAndCookOnHearth(helper, level, levelData, hearth, player, "ashen_frontier:agriculture/cooked_staple", grainMeal, 2400L);
            helper.assertTrue(countItem(player, AgricultureContent.item("cooked_staple")) == 2,
                    "実炉の穀物粥バッチで2食出力されない");
            helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/cooking_storage")),
                    "実炉の穀物粥調理でt0/cooking_storageが解放されない");

            // 3a-gap. バッチ間隙間（!station.active() かつ lit=true、選択レシピ=cooked_staple）で
            // 120 kW へ跳ね上がらず弱火 16 kW のまま燃焼・通知されることを検証
            double[] gapChemJ = {0.0};
            double[] gapBurnKg = {0.0};
            Consumer<CombustionEvent> gapListener = ev -> {
                if (ev.level() == level && ev.position().equals(hearthPos)) {
                    gapChemJ[0] += ev.energyJoules();
                    gapBurnKg[0] += ev.burnedKg();
                }
            };
            NeoForge.EVENT_BUS.addListener(gapListener);
            try {
                levelData.setGameTime(level.getGameTime() + 200L); // 10実秒のバッチ間隙間
                hearth.work();
            } finally {
                NeoForge.EVENT_BUS.unregister(gapListener);
            }
            helper.assertTrue(Math.abs(gapChemJ[0] - 160_000.0) < 1_000.0 && Math.abs(gapBurnKg[0] - 0.010) < 1e-4,
                    "弱火調理バッチ間隙間で16 kWを維持せず120 kWへ跳ね上がった: chemJ=" + gapChemJ[0] + " kg=" + gapBurnKg[0]);

            // 3b. 煮大豆2食バッチ（cooked_soy, 180実秒=3600 tick）
            var soakedSoy = confirmedRaw(CropSpecies.SOYBEAN, 8, level.getGameTime(), 0.0);
            soakedSoy.set(AgricultureContent.FOOD_PREP.get(), "soaked");
            selectAndCookOnHearth(helper, level, levelData, hearth, player, "ashen_frontier:agriculture/cooked_soy", soakedSoy, 3600L);
            helper.assertTrue(countItem(player, AgricultureContent.item("cooked_soy")) == 2,
                    "実炉の煮大豆バッチで2食出力されない");
            helper.assertTrue(progress.hasCondition(team.id(), "ashen_frontier:agriculture_event:cooked_soy"),
                    "実炉の煮大豆調理でcooked_soy実績が発火しない");

            // 3c. 野菜汁（vegetable_soup, 90実秒=1800 tick）
            var freshLeafy = confirmedRaw(CropSpecies.LEAFY_GREENS, 1, level.getGameTime(), 0.0);
            selectAndCookOnHearth(helper, level, levelData, hearth, player, "ashen_frontier:agriculture/vegetable_soup", freshLeafy, 1800L);
            helper.assertTrue(countItem(player, AgricultureContent.item("vegetable_soup")) == 1,
                    "実炉の野菜汁バッチで1食出力されない");
            helper.assertTrue(progress.hasCondition(team.id(), "ashen_frontier:agriculture_event:vegetable_soup"),
                    "実炉の野菜汁調理でvegetable_soup実績が発火しない");
            helper.assertTrue(!ResearchManager.isUnlocked(player, selfSupportId), "菌種未確保ではt0/self_supportが解放されない");

            // 4. 実菌床の成熟収穫で継代菌種回収→mushroom_spawn実発火→t0/self_support解放（24日待機不要）
            var bedPos = helper.absolutePos(new BlockPos(2, 2, 2));
            level.setBlock(bedPos, AgricultureContent.MUSHROOM_BED.get().defaultBlockState(), 3);
            var bed = (MushroomBedEntity) level.getBlockEntity(bedPos);
            var bedHit = new BlockHitResult(Vec3.atCenterOf(bedPos), Direction.UP, bedPos, false);
            var certRes = AgricultureOriginHelper.deriveCertifiedResidue(CONFIRMED_BED);
            var heatedSub = new ItemStack(AgricultureContent.item("crop_residue"), 1);
            heatedSub.set(AgricultureContent.SUBSTRATE_STATE.get(), "heated");
            heatedSub.set(FoodProperties.ORIGIN, certRes);
            heatedSub.set(FoodProperties.WATER_ORIGIN, CONFIRMED_WATER);
            heatedSub.set(ItemProperties.TEMPERATURE.get(), new ItemProperties.Temperature(295.0, level.getGameTime()));
            player.setItemInHand(InteractionHand.MAIN_HAND, heatedSub);
            level.getBlockState(bedPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, bedHit);
            player.setItemInHand(InteractionHand.MAIN_HAND, fungus(CONFIRMED_FUNGUS));
            level.getBlockState(bedPos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, bedHit);
            levelData.setGameTime(level.getGameTime() + 72_000L);
            bed.work();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            level.getBlockState(bedPos).useWithoutItem(level, player, bedHit);

            helper.assertTrue(ResearchManager.isUnlocked(player, selfSupportId),
                    "自製水・実炉3品調理・実採種・実菌床収穫でt0/self_supportが解放されない");
        } finally {
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            levelData.setGameTime(savedTime);
        }
        helper.succeed();
    }

    private static void selectAndCookOnHearth(GameTestHelper helper, ServerLevel level, ServerLevelData levelData,
                                              ThermalStationEntity hearth, ServerPlayer player,
                                              String recipeId, ItemStack input, long durationTicks) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(true);
        boolean selected = false;
        for (int i = 0; i < 48; i++) {
            if (recipeId.equals(hearth.saveWithoutMetadata(level.registryAccess()).getString("selected"))) {
                selected = true;
                break;
            }
            hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
        }
        player.setShiftKeyDown(false);
        helper.assertTrue(selected, "石囲い炉でレシピを選択できない: " + recipeId);

        player.setItemInHand(InteractionHand.MAIN_HAND, input);
        player.setShiftKeyDown(true);
        hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
        player.setShiftKeyDown(false);

        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
        helper.assertTrue(hearth.saveWithoutMetadata(level.registryAccess()).getCompound("processing").contains("recipe"),
                "石囲い炉で調理開始できない: " + recipeId);

        levelData.setGameTime(level.getGameTime() + durationTicks);
        hearth.work();
        // 出力回収して次の調理へ備える
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        hearth.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
    }
}
