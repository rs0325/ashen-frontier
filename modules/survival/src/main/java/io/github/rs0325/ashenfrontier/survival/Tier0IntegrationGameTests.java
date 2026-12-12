package io.github.rs0325.ashenfrontier.survival;

import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.climate.EnvironmentPerformanceGameTests;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropEntity;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.food.FoodEvidence;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodUse;
import io.github.rs0325.ashenfrontier.core.food.NutritionData;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.research.ResearchGameTests;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.shelter.Shelter;
import io.github.rs0325.ashenfrontier.core.shelter.StarterLedger;
import io.github.rs0325.ashenfrontier.core.shelter.StarterPackage;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * #113（Tier 0生活循環・初期配布・研究接続・負荷）の本番M2/M3/M4統合GameTest。
 * #131（M3生存統合検証）からも再利用できるよう主要ヘルパーを公開する。
 */
@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Tier0IntegrationGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Shelter.Location TEST_SHELTER = new Shelter.Location(
            "earth_002", "tier0-integration", BlockPos.ZERO, BlockPos.ZERO, BlockPos.ZERO);

    public static final List<String> ALL_T0_RESEARCH_IDS = List.of(
            "ashen_frontier:t0/stoneworking",
            "ashen_frontier:t0/fiberworking",
            "ashen_frontier:t0/fire",
            "ashen_frontier:t0/pottery",
            "ashen_frontier:t0/drinking_water",
            "ashen_frontier:t0/cultivation",
            "ashen_frontier:t0/water_supply",
            "ashen_frontier:t0/cooking_storage",
            "ashen_frontier:t0/self_support"
    );

    /** #131からも再利用可能: 調理済み6品目の確認済みFoodStackを生成する。 */
    public static ItemStack confirmedCookedFood(String itemPath, long now) {
        var item = BuiltInRegistries.ITEM.get(AshenFrontierCore.id(itemPath));
        var stack = new ItemStack(item, 1);
        String originProfile = (itemPath.equals("oyster_mushroom") || itemPath.equals("dried_mushrooms"))
                ? "heated_oyster_substrate" : "shelter_food_soil";
        var origin = new FoodOrigin("earth_002", "tier0-integration", originProfile, UUID.randomUUID(), FoodOrigin.State.CONFIRMED);
        stack.set(FoodProperties.ORIGIN, origin);
        stack.set(FoodProperties.EVIDENCE, new FoodEvidence(origin, "ashen_frontier:" + itemPath, itemPath, true, "t0_integration", 1));
        stack.set(ItemProperties.ROT, new ItemProperties.Rot(now, now, 0));
        return stack;
    }

    /** #131からも再利用可能: 全t0/*研究・CommonRecipe研究参照・バニラ迂回停止を検証する。 */
    public static void assertTier0ResearchAndRecipeConsistency(GameTestHelper h, ServerLevel level) {
        ResearchGameTests.assertLoadedResearchDisplayMetadataValid(h, ALL_T0_RESEARCH_IDS);
        var loadedResearch = ResearchManager.tree().definitions();
        for (var holder : level.getRecipeManager().getRecipes()) {
            if (holder.value() instanceof CommonRecipe common && common.conditions().research().isPresent()) {
                ResourceLocation req = common.conditions().research().get();
                h.assertTrue(loadedResearch.containsKey(req.toString()),
                        "CommonRecipeが存在しない研究を参照している: " + holder.id() + " -> " + req);
            }
        }
        // バニラかまど・焚き火・パンの迂回レシピが停止されていること
        for (var banned : List.of(Items.FURNACE, Items.CAMPFIRE, Items.SMOKER, Items.BLAST_FURNACE, Items.BREAD)) {
            boolean craftable = level.getRecipeManager().getRecipes().stream()
                    .anyMatch(r -> r.value().getResultItem(level.registryAccess()).is(banned));
            h.assertTrue(!craftable, "バニラ迂回レシピが残存している: " + BuiltInRegistries.ITEM.getKey(banned));
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "tier0_integration_113", timeoutTicks = 400)
    public static void starterToSelfSupportAndRealIntakePath(GameTestHelper h) {
        var level = h.getLevel();
        long now = level.getGameTime();
        var inputs = new SurvivalGameTests.Inputs(now);
        SurvivalRuntime.INPUTS.put(level, inputs);
        try (var person = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(0, 2, 0)), "t0_player_1")) {
            assertTier0ResearchAndRecipeConsistency(h, level);

            // 1. #60 初期配布（水15kg・50.8MJ・食用3種＋亜麻4・ヤナギ6・ヒラタケ1）の受領と検証
            int expectedTotal = StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
            int claimed = Shelter.claim(person.player, TEST_SHELTER, -1);
            h.assertTrue(claimed == expectedTotal, "初期配布の受領総数が不一致: " + claimed + "/" + expectedTotal);
            h.assertTrue(countSpecies(person.player, "preserved_seed", "flax") == 4, "亜麻の初期種子が不足");
            h.assertTrue(countSpecies(person.player, "preserved_seed", "coppice_willow") == 6, "萌芽ヤナギの初期繁殖材料が不足");
            h.assertTrue(countSpecies(person.player, "preserved_fungus", "oyster_mushroom") == 1, "ヒラタケの初期菌種が不足");

            // 2. 実プレイ操作経路（Item.use / finishUsingItem）で調理済み3品＋乾物2品・飲水を摂取し、未調理品は拒否されること
            var body = person.runtime.data.body;
            body.energy = 8_000_000.0;
            body.water = 39.5;
            body.vitaminC = 10_000.0;
            body.vitaminFat = 10_000.0;
            person.player.getFoodData().setFoodLevel(10);

            for (String cookedId : List.of("cooked_staple", "cooked_soy", "vegetable_soup", "dried_vegetables", "dried_mushrooms")) {
                ItemStack meal = confirmedCookedFood(cookedId, now);
                h.assertTrue(NutritionData.get(meal).isPresent(), "調理食品の栄養データが欠落: " + cookedId);
                h.assertTrue(IntakeService.check(person.player, meal, false).accepted(), "調理食品が摂取不可: " + cookedId);
                person.player.setItemInHand(InteractionHand.MAIN_HAND, meal);
                var useResult = meal.getItem().use(level, person.player, InteractionHand.MAIN_HAND);
                h.assertTrue(useResult.getResult().consumesAction(), "実操作useが開始できない: " + cookedId);
                meal.getItem().finishUsingItem(meal, level, person.player);
                person.player.stopUsingItem();
            }
            h.assertTrue(person.player.getFoodData().getFoodLevel() == 10, "旧バニラ満腹度へ直接加算された");
            SurvivalGameTests.drain(h, person.runtime);
            h.assertTrue(body.energy > 14_000_000.0, "調理食品のエネルギーが反映されない: " + body.energy);
            h.assertTrue(body.vitaminC == 0 && body.vitaminFat == 0, "野菜汁・煮大豆・乾物で両ビタミン区分が回復しない");

            // 未調理品（穀粉・麦粒・大豆・葉菜・ヒラタケ）は直接摂取拒否（raw_food）
            for (String rawId : List.of("grain_meal", "barley_grain", "soybean", "leafy_greens", "oyster_mushroom")) {
                ItemStack raw = confirmedCookedFood(rawId, now);
                var res = IntakeService.check(person.player, raw, false);
                h.assertTrue(!res.accepted() && "raw_food".equals(res.reason()),
                        "未調理品がraw_foodで拒否されない: " + rawId + " -> " + res.reason());
            }

            // 満腹・体水分上限付近での挙動（不足分0.10kgのみ飲水し、空容器も同IDで残る）
            body.water = 41.90;
            ItemStack water = IntakeGameTests.water(1);
            person.player.setItemInHand(InteractionHand.MAIN_HAND, water);
            h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)
                    && FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH),
                    "体水分不足分のみの飲水ができない");
            SurvivalGameTests.drain(h, person.runtime);
            h.assertTrue(Math.abs(body.water - 42.0) < 1e-6, "体水分が上限42kgへ揃わない: " + body.water);
            h.assertTrue(Math.abs(person.player.getItemInHand(InteractionHand.MAIN_HAND).get(RelicProperties.CONTENT_MASS) - 0.90) < 1e-6,
                    "部分飲用後の容器残量が0.90kgでない");

            // 3. t0/self_support 研究が24日待機なしで全製造・採種・菌種実績から解放されること
            var selfSupport = AshenFrontierCore.id("t0/self_support");
            h.assertTrue(!ResearchManager.isUnlocked(person.player, selfSupport), "未達成でself_supportが解放されている");
            Shelter.read(person.player);
            ResearchManager.report(person.player, AshenFrontierCore.id("agriculture_event"), "sowed_crop");
            ResearchManager.report(person.player, AshenFrontierCore.id("primitive_event"), "friction_ignition");
            ResearchManager.report(person.player, AshenFrontierCore.id("primitive_event"), "ceramic_pot");
            person.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NatureContent.item("plant_fiber")));
            ResearchManager.report(person.player, AshenFrontierCore.id("primitive_observation"), "fiber");
            person.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            ResearchManager.report(person.player, AshenFrontierCore.id("primitive_crafting"), "cordage");
            ResearchManager.report(person.player, AshenFrontierCore.id("water_event"), "filtered_water");
            ResearchManager.report(person.player, AshenFrontierCore.id("water_event"), "boiled_water");
            ResearchManager.report(person.player, AshenFrontierCore.id("water_event"), "water_source_observed");
            ResearchManager.report(person.player, AshenFrontierCore.id("agriculture_event"), "cooked_staple");
            ResearchManager.report(person.player, AshenFrontierCore.id("agriculture_event"), "cooked_soy");
            ResearchManager.report(person.player, AshenFrontierCore.id("agriculture_event"), "vegetable_soup");
            ResearchManager.report(person.player, AshenFrontierCore.id("agriculture_event"), "reseeded_crop");
            ResearchManager.report(person.player, AshenFrontierCore.id("agriculture_event"), "mushroom_spawn");
            h.assertTrue(ResearchManager.isUnlocked(person.player, selfSupport),
                    "自製水・調理3品・再播種・菌種継代でt0/self_supportが解放されない");
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "tier0_integration_113", timeoutTicks = 400)
    public static void lateArrivalDeathTeamTransferAndRestartPreservesRecovery(GameTestHelper h) {
        var level = h.getLevel();
        var inputs = new SurvivalGameTests.Inputs(level.getGameTime());
        SurvivalRuntime.INPUTS.put(level, inputs);
        int expectedTotal = StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
        try (var first = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(0, 2, 0)), "t0_first");
             var late = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(2, 2, 0)), "t0_late");
             var otherTeam = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(4, 2, 0)), "t0_other")) {
            h.assertTrue(Shelter.claim(first.player, TEST_SHELTER, -1) == expectedTotal, "1人目の配布失敗");
            h.assertTrue(Shelter.claim(late.player, TEST_SHELTER, -1) == expectedTotal, "後入りプレイヤーの配布失敗");

            // 死亡(Clone)・資料紛失・別チーム移籍でも二重配布せず、固定点再閲覧で知識を回復できること
            first.player.getInventory().clearContent();
            NeoForge.EVENT_BUS.post(new PlayerEvent.Clone(first.player, first.player, true));
            h.assertTrue(Shelter.claim(first.player, TEST_SHELTER, -1) == 0, "死亡後に初期配布が二重発行された");

            var teams = TeamData.get(level.getServer());
            teams.ensurePersonalTeam(first.player);
            teams.ensurePersonalTeam(otherTeam.player);
            teams.invite(otherTeam.player.getUUID(), first.player.getUUID());
            h.assertTrue(ResearchManager.acceptTeam(level.getServer(), first.player.getUUID()), "別チーム移籍に失敗");
            Shelter.read(first.player);
            var team = teams.ensurePersonalTeam(first.player);
            var knowledge = ResearchProgress.get(level.getServer()).knowledge(team.id());
            h.assertTrue(knowledge.contains("ashen_frontier:field_manual")
                    && knowledge.contains("ashen_frontier:shelter_operations"), "移籍後に初期資料を再閲覧できない");

            // StarterLedger・PhysiologyDataの保存復元往復
            var ledgerTag = StarterLedger.get(level.getServer()).save(new CompoundTag(), level.registryAccess());
            var restoredLedger = StarterLedger.load(ledgerTag, level.registryAccess());
            h.assertTrue(restoredLedger.received(first.player.getUUID(), StarterPackage.data().version(), "flax") == 4
                    && restoredLedger.received(first.player.getUUID(), StarterPackage.data().version(), "willow") == 6,
                    "StarterLedger保存復元後にflax/willow受領記録が消えた");

            var savedBody = first.runtime.data.save();
            first.logout();
            first.player.setData(AshenFrontierSurvival.DATA, PhysiologyData.CODEC.parse(NbtOps.INSTANCE, savedBody).getOrThrow());
            first.login();
            h.assertTrue(first.runtime.data.body.water > 35.0, "保存復元後に生理状態が破損した");
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    /**
     * #113 & #131 共通統合負荷測定:
     * 4人 + 64室 + 40稼働設備（炉24・乾燥棚16） + 128栽培面（食料64: 大麦32・大豆16・葉菜16 + 補助64: 亜麻16・ヤナギ24・菌床24）
     * + 実環境(Weather/RoomAir) + 4人生理(装備・実摂取・work)を warmup + 3回中央値（ThreadCpuClock）で計測する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, timeoutTicks = 400, batch = "performance_113")
    public static void fourPlayer128PlotsAndFortyStationsIntegratedPerformance(GameTestHelper h) throws Exception {
        var people = new ArrayList<SurvivalGameTests.Person>();
        var plotPositions = new ArrayList<BlockPos>();
        long[] due = new long[4];
        int[] intakes = {0}, passIntakes = {0}, plotUpdates = {0}, passPlotUpdates = {0};
        String measurement = "t0_4p_128plots_40stations_physiology";

        try {
            EnvironmentPerformanceGameTests.runWorkload(h, (level, players) -> {
                if (people.isEmpty()) {
                    for (int n = 0; n < 4; n++) {
                        var person = new SurvivalGameTests.Person(level, players.get(n).blockPosition(), "load113_" + n);
                        person.player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_hood"))));
                        person.player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_work_coat"))));
                        person.player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_trousers"))));
                        person.player.setItemSlot(EquipmentSlot.FEET, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("work_boots"))));
                        HandEquipment.set(person.player, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("protective_gloves"))));
                        person.runtime.onEquipmentChanged();
                        people.add(person);
                    }
                    // 128栽培面（食料64: 大麦32・大豆16・葉菜16 ＋ 補助64: 亜麻16・ヤナギ24・菌床24）を64室・煙突外の別区画へ配置
                    BlockPos base = players.getFirst().blockPosition().offset(0, 0, -24);
                    Block fertile = NatureContent.block("fertile_soil");
                    String[] layout = build128PlotLayout();
                    for (int i = 0; i < 128; i++) {
                        BlockPos soilPos = base.offset(i % 16, 0, i / 16);
                        BlockPos cropPos = soilPos.above();
                        level.setBlock(soilPos, fertile.defaultBlockState(), 3);
                        Block cropBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id(layout[i]));
                        level.setBlock(cropPos, cropBlock.defaultBlockState(), 3);
                        if (level.getBlockEntity(cropPos) instanceof CultivatedCropEntity cropEntity) {
                            var data = cropEntity.domainData();
                            data.putString("species", speciesForBlock(layout[i]));
                            data.putDouble("water_kg", 1.0);
                            data.putLong("last_tick", level.getGameTime());
                            cropEntity.setChanged();
                        }
                        plotPositions.add(cropPos);
                    }
                }

                long workStart = System.nanoTime();
                long tick = level.getGameTime();

                // 128栽培面を実ゲームと同じ200tick間隔で分散評価（1tickあたり0〜1面）
                int slot = (int) (tick % 200);
                if (slot < plotPositions.size()) {
                    BlockPos pos = plotPositions.get(slot);
                    BlockState state = level.getBlockState(pos);
                    state.tick(level, pos, level.random);
                    plotUpdates[0]++;
                    passPlotUpdates[0]++;
                }

                // 4人の生理更新・実調理食品摂取（脱水・栄養不足・低体温・CO蓄積が起きないこと）
                long deadline = workStart + Math.min(100_000, EnvironmentBudget.remaining(level));
                int start = (int) (tick % 4);
                for (int k = 0; k < 4; k++) {
                    int n = (start + k) % 4;
                    var person = people.get(n);
                    if (tick % 200 == 100 && person.runtime.data.body.energy < 20e6) {
                        person.player.setItemInHand(InteractionHand.MAIN_HAND, confirmedCookedFood("cooked_staple", tick));
                        if (IntakeGameTests.action(person, FoodUse.Action.START)
                                && IntakeGameTests.action(person, FoodUse.Action.FINISH)) {
                            intakes[0]++;
                            passIntakes[0]++;
                        }
                    }
                    if (tick >= due[n]) {
                        person.runtime.work(deadline, 8);
                        due[n] = tick + (person.runtime.pending ? 1 : 20);
                    }
                }
                EnvironmentBudget.charge(level, System.nanoTime() - workStart);

                if (tick == 2500) {
                    for (var person : people) {
                        var b = person.runtime.data.body;
                        h.assertTrue(b.water > 35.0 && b.energy > 5_000_000.0 && b.core > 308.15,
                                "統合負荷運転中に脱水/栄養不足/低体温が進行: water=" + b.water + " energy=" + b.energy + " core=" + b.core);
                        var air = RoomAir.get(level).sample(person.player.blockPosition().above(), person.runtime.data.cursor);
                        h.assertTrue(air.confirmed(), "室内空気が確定していない");
                    }
                }
            }, measurement, () -> {
                try {
                    for (var person : people) {
                        h.assertTrue(person.runtime.data.cursor >= 1900,
                                "128栽培面＋40設備統合環境で生理が継続前進する cursor=" + person.runtime.data.cursor);
                    }
                    h.assertTrue(passIntakes[0] >= 1, "各passに確定摂取が含まれる count=" + passIntakes[0]);
                    h.assertTrue(passPlotUpdates[0] >= 1000, "各passで128栽培面が200tick周期で評価される count=" + passPlotUpdates[0]);
                } finally {
                    people.forEach(SurvivalGameTests.Person::close);
                    people.clear();
                    plotPositions.clear();
                    Arrays.fill(due, 0);
                    passIntakes[0] = 0;
                    passPlotUpdates[0] = 0;
                }
            });

            h.assertTrue(intakes[0] >= 4 && plotUpdates[0] >= 4000,
                    "全passで実摂取・栽培面評価が実行された intakes=" + intakes[0] + " plotUpdates=" + plotUpdates[0]);
            LOGGER.info("M4-113 integrated performance passed: plots=128 stations=40 rooms=64 players=4 intakes={} plot_updates={}",
                    intakes[0], plotUpdates[0]);
        } finally {
            people.forEach(SurvivalGameTests.Person::close);
        }
        h.succeed();
    }

    private static String[] build128PlotLayout() {
        String[] layout = new String[128];
        int idx = 0;
        for (int i = 0; i < 32; i++) layout[idx++] = "barley_crop";
        for (int i = 0; i < 16; i++) layout[idx++] = "soybean_crop";
        for (int i = 0; i < 16; i++) layout[idx++] = "leafy_crop";
        for (int i = 0; i < 16; i++) layout[idx++] = "flax_crop";
        for (int i = 0; i < 24; i++) layout[idx++] = "coppice_willow";
        for (int i = 0; i < 24; i++) layout[idx++] = "mushroom_bed";
        return layout;
    }

    private static String speciesForBlock(String blockId) {
        return switch (blockId) {
            case "barley_crop" -> "barley";
            case "soybean_crop" -> "soybean";
            case "leafy_crop" -> "leafy_greens";
            case "flax_crop" -> "flax";
            case "coppice_willow" -> "coppice_willow";
            default -> "oyster_mushroom";
        };
    }

    private static int countSpecies(net.minecraft.server.level.ServerPlayer player, String itemPath, String speciesPath) {
        var targetItem = NatureContent.item(itemPath);
        var targetSpecies = AshenFrontierCore.id(speciesPath);
        int sum = 0;
        for (var stack : player.getInventory().items) {
            if (!stack.isEmpty() && stack.is(targetItem) && targetSpecies.equals(stack.get(FoodProperties.CROP_SPECIES.get()))) {
                sum += stack.getCount();
            }
        }
        return sum;
    }
}
