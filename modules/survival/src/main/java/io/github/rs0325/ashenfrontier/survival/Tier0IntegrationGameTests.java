package io.github.rs0325.ashenfrontier.survival;

import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.climate.EnvironmentConnectionGameTests;
import io.github.rs0325.ashenfrontier.climate.EnvironmentPerformanceGameTests;
import io.github.rs0325.ashenfrontier.climate.EnvironmentProvider;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropBlock;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropEntity;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.CombustionEvent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.food.FoodEvidence;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.food.FoodUse;
import io.github.rs0325.ashenfrontier.core.food.NutritionData;
import io.github.rs0325.ashenfrontier.core.food.SoilBedQuery;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.research.ResearchGameTests;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.shelter.Shelter;
import io.github.rs0325.ashenfrontier.core.shelter.StarterLedger;
import io.github.rs0325.ashenfrontier.core.shelter.StarterPackage;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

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

            // 2. 実プレイ操作経路（Item.use / finishUsingItem / stopUsingItem）で調理済み5品を摂取し、未調理品は拒否されること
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
                consumeByRealUse(h, level, person.player, meal, cookedId);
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
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    /**
     * #113 指摘5 / #131 共通:
     * 3 GAME日（72,000 tick）の同一経過時間で、標準食（粥2＋煮大豆2＋野菜汁1）＋清浄水の実操作摂取により
     * 脱水・栄養不足・ビタミン欠乏・低体温・CO/CO2蓄積・感染症が発生しないことを検証する（対照の無飲食と比較）。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "tier0_multiday_113", timeoutTicks = 400)
    public static void multiDayLivingPathPreventsDehydrationMalnutritionHypothermiaCoAndInfection(GameTestHelper h) {
        var level = h.getLevel();
        long originalTime = level.getGameTime();
        var inputs = new SurvivalGameTests.Inputs(originalTime);
        SurvivalRuntime.INPUTS.put(level, inputs);
        try (var fed = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(0, 2, 0)), "t0_fed_3d");
             var unfed = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(2, 2, 0)), "t0_unfed_3d")) {
            equipStandardClothing(fed);
            equipStandardClothing(unfed);
            // 満腹上限(20 MJ)未満の通常運転状態から3 GAME日を開始
            fed.runtime.data.body.energy = 12_000_000.0;
            unfed.runtime.data.body.energy = 12_000_000.0;

            long cursor = originalTime;
            for (int day = 0; day < 3; day++) {
                // 1日を4区画（各6 GAME時間 = 6,000 tick）で進め、標準食と清浄水を実操作で摂取する
                for (int slot = 0; slot < 4; slot++) {
                    cursor += 6_000L;
                    SurvivalGameTests.time(level, cursor);
                    fed.runtime.capture();
                    unfed.runtime.capture();
                    SurvivalGameTests.drain(h, fed.runtime);
                    SurvivalGameTests.drain(h, unfed.runtime);

                    if (slot == 0) {
                        consumeByRealUse(h, level, fed.player, confirmedCookedFood("cooked_staple", cursor), "cooked_staple");
                        consumeByRealUse(h, level, fed.player, confirmedCookedFood("cooked_soy", cursor), "cooked_soy");
                    } else if (slot == 1) {
                        consumeByRealUse(h, level, fed.player, confirmedCookedFood("vegetable_soup", cursor), "vegetable_soup");
                        drinkCleanWater(h, level, fed, 0.50);
                    } else if (slot == 2) {
                        consumeByRealUse(h, level, fed.player, confirmedCookedFood("cooked_staple", cursor), "cooked_staple");
                        drinkCleanWater(h, level, fed, 0.50);
                    } else {
                        consumeByRealUse(h, level, fed.player, confirmedCookedFood("cooked_soy", cursor), "cooked_soy");
                        drinkCleanWater(h, level, fed, 0.50);
                    }
                    SurvivalGameTests.drain(h, fed.runtime);
                }
            }

            var fb = fed.runtime.data.body;
            var ub = unfed.runtime.data.body;
            // 対照群（無飲食3日）は実際に脱水・エネルギー枯渇が進行することを確認（緩い閾値でない証明）
            h.assertTrue(ub.energy < 2_000_000.0 && ub.water < 36.0,
                    "対照の無飲食3日で飢餓/脱水が進行していない: energy=" + ub.energy + " water=" + ub.water);

            // 標準食＋清浄水経路の3日後: 脱水・栄養不足・ビタミン欠乏・低体温・CO/CO2曝露・感染症いずれも発生しない
            h.assertTrue(fb.water >= 40.0, "3日運用で脱水が進行: water=" + fb.water);
            h.assertTrue(fb.energy >= 12_000_000.0, "3日運用でエネルギー不足が進行: energy=" + fb.energy);
            h.assertTrue(fb.protein > 0.05 && fb.fat > 0.03, "たんぱく/脂質不足: p=" + fb.protein + " f=" + fb.fat);
            h.assertTrue(fb.vitaminC < 86_400.0 && fb.vitaminFat < 86_400.0,
                    "ビタミン欠乏が進行: c=" + fb.vitaminC + " fat=" + fb.vitaminFat);
            h.assertTrue(fb.core >= 309.5, "低体温が進行: core=" + fb.core);
            h.assertTrue(fed.runtime.data.exposure.severity() == 0,
                    "換気環境でCO/CO2等の曝露段階が上昇した: " + Arrays.toString(fed.runtime.data.exposure.stages));
            h.assertTrue(fed.runtime.data.infection.severity() == 0 && !fed.runtime.data.infection.hasActiveInfection(),
                    "清浄水・加熱調理経路から感染症が発生した");
            for (var type : Infection.Type.values()) {
                h.assertTrue(fed.runtime.data.infection.track(type).phase == Infection.Phase.NONE,
                        "潜伏感染が発生した: " + type);
            }
        } finally {
            SurvivalGameTests.time(level, originalTime);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    /**
     * #113 再反証指摘3:
     * モック固定Airに頼らず、実石囲い炉（弱火調理16 kWモード）× 実RoomAir × 実SurvivalRuntime で、
     * 換気付き屋内厨房ではCO急性損傷・症状が発生せず、換気を絞った対照ではCO濃度が有意に上昇することを検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "tier0_ventilation_113", timeoutTicks = 400)
    public static void realHearthSimmerCookingUnderVentilationPreventsCoInjury(GameTestHelper h) throws Exception {
        try (var fixture = new EnvironmentConnectionGameTests.Fixture(h)) {
            for (int x = -8; x <= 8; x++) {
                for (int z = -8; z <= 8; z++) {
                    if (x * x + z * z <= 64) {
                        fixture.level.setBlock(fixture.pos.offset(x, -1, z), Blocks.DIRT.defaultBlockState(), 3);
                    }
                }
            }
            var rooms = RoomAir.get(fixture.level);
            // 1. 換気付き屋根下厨房（4面の壁を開放した有限室）に実炉を配置し、弱火調理モード(16 kW)で60実秒燃焼
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                        for (int y = 0; y <= 2; y++) {
                            var p = fixture.pos.offset(x, y, z);
                            fixture.level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                            rooms.changed(p);
                        }
                    }
                }
            }
            var hearthBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("hearth"));
            fixture.level.setBlock(fixture.pos, hearthBlock.defaultBlockState(), 3);
            rooms.changed(fixture.pos);
            var actor = fixture.level.getBlockEntity(fixture.pos);
            actor.onLoad();
            var placed = actor.getClass().getDeclaredMethod("placed");
            placed.setAccessible(true);
            placed.invoke(actor);
            var tag = actor.saveWithFullMetadata(fixture.level.registryAccess());
            tag.putString("selected", "ashen_frontier:agriculture/cooked_staple");
            tag.putDouble("temperature_k", 400.0);
            tag.putDouble("fuel_j", 16_000_000.0);
            tag.putString("fuel_profile", "ashen_frontier:dry_wood");
            tag.putDouble("heating_value", 16_000_000.0);
            tag.putLong("last_tick", 0L);
            actor.loadWithComponents(tag, fixture.level.registryAccess());
            var setLit = actor.getClass().getDeclaredMethod("setLit", boolean.class);
            setLit.setAccessible(true);
            setLit.invoke(actor, true);

            try (var person = new SurvivalGameTests.Person(fixture.level, fixture.pos.offset(1, 0, 0), "t0_vent_113")) {
                fixture.level.addNewPlayer(person.player);
                fixture.ready(h, 0, 0);
                person.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                actor.getClass().getMethod("interact", ServerPlayer.class, InteractionHand.class, Direction.class)
                        .invoke(actor, person.player, InteractionHand.MAIN_HAND, Direction.UP);
                var work = actor.getClass().getMethod("work");

                // 換気付き厨房で60実秒(1200 tick)燃焼＋実SurvivalRuntime評価
                for (int sec = 1; sec <= 60; sec++) {
                    long tick = sec * 20L;
                    SurvivalGameTests.time(fixture.level, tick);
                    for (int attempt = 0; attempt < 1000; attempt++) {
                        work.invoke(actor);
                        EnvironmentProvider.get(fixture.level).work(Long.MAX_VALUE, 8192);
                        rooms.work();
                        if (actor.saveWithFullMetadata(fixture.level.registryAccess()).getLong("last_tick") == tick) break;
                        h.assertTrue(attempt < 999, "換気付き厨房の実炉評価が完了しない tick=" + tick);
                    }
                    ExposureGameTests.settle(h, fixture, List.of(person), tick);
                }
                fixture.ready(h, 1200, 1200);
                double goodVentCo = rooms.sample(fixture.pos.above(), 1200).state().orElseThrow().co();
                double fuelAfterGood = actor.saveWithFullMetadata(fixture.level.registryAccess()).getDouble("fuel_j");
                // 弱火16 kW × 60 s = 0.96 MJ（120 kWなら7.2 MJ消費する）
                h.assertTrue(16_000_000.0 - fuelAfterGood < 1_200_000.0,
                        "弱火調理モードの燃料消費が過大（120 kWへ跳ね上がり）: usedJ=" + (16_000_000.0 - fuelAfterGood));
                h.assertTrue(goodVentCo < 205e-6, "換気付き厨房の弱火調理でCOが急性損傷域(205 ppm)を超えた: co=" + goodVentCo);
                h.assertTrue(person.runtime.data.exposure.damage == 0.0 && person.runtime.data.exposure.severity() == 0,
                        "換気付き厨房の弱火調理でCO急性損傷・症状が発生した: dmg=" + person.runtime.data.exposure.damage
                                + " stages=" + Arrays.toString(person.runtime.data.exposure.stages));

                // 2. 対照: 壁と煙突をすべて石で閉じて換気なし密閉室(flowM3S==0)にすると、
                //    実炉は換気不足で安全停止し、同じ弱火16 kW燃焼(30実秒=0.030 kg)の排煙が入ればCOが急上昇する
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                            for (int y = 0; y <= 2; y++) {
                                var p = fixture.pos.offset(x, y, z);
                                fixture.level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
                                rooms.changed(p);
                            }
                        }
                    }
                }
                var chimney = fixture.pos.offset(1, 3, 1);
                fixture.level.setBlock(chimney, Blocks.STONE.defaultBlockState(), 3);
                rooms.changed(chimney);
                fixture.ready(h, 1200, 1200);
                var sealedSample = rooms.sample(fixture.pos.above(), 1200);
                h.assertTrue(!sealedSample.ventilated() && sealedSample.flowM3S() == 0.0,
                        "対照の密閉室が換気なしになっていない: " + sealedSample);

                // 換気なし密閉室へ弱火16 kW × 30実秒(0.030 kg, 480 kJ)の燃焼排煙を実CombustionEventで通知
                UUID unventSource = UUID.randomUUID();
                long seq = 0;
                for (int sec = 61; sec <= 90; sec++) {
                    long from = (sec - 1) * 20L;
                    long to = sec * 20L;
                    SurvivalGameTests.time(fixture.level, to);
                    NeoForge.EVENT_BUS.post(new CombustionEvent(
                            fixture.level, fixture.pos, from, to, AshenFrontierCore.id("dry_wood"),
                            0.001, 16_000.0, 800.0, unventSource, ++seq));
                    EnvironmentProvider.get(fixture.level).work(Long.MAX_VALUE, 8192);
                    rooms.work();
                    ExposureGameTests.settle(h, fixture, List.of(person), to);
                }
                fixture.ready(h, 1800, 1800);
                double poorVentCo = rooms.sample(fixture.pos.above(), 1800).state().orElseThrow().co();
                h.assertTrue(poorVentCo > goodVentCo * 2.0,
                        "換気なし対照で実CO濃度が上昇していない: good=" + goodVentCo + " poor=" + poorVentCo);
                LogUtils.getLogger().info("T0_VENTILATION_CO good_vent_co_ppm={} poor_vent_co_ppm={} simmer_used_J={}",
                        goodVentCo * 1e6, poorVentCo * 1e6, 16_000_000.0 - fuelAfterGood);
            }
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

            // 1. 死亡(Clone)・資料/種/菌全喪失・別チーム移籍でも二重配布せず、固定点再閲覧で知識を回復できること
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

            // 2. 種/菌全喪失からの再開: 繁殖保全区の母株・母菌床から空手右クリックで種子と菌種を再取得できること
            var motherSoilPos = h.absolutePos(new BlockPos(6, 1, 0));
            var motherCropPos = motherSoilPos.above();
            level.setBlock(motherSoilPos, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            level.setBlock(motherCropPos, NatureContent.block("barley_crop").defaultBlockState()
                    .setValue(CultivatedCropBlock.STAGE, 3), 3);
            var cropEntity = (CultivatedCropEntity) level.getBlockEntity(motherCropPos);
            var cropData = cropEntity.domainData();
            cropData.putString("species", "barley");
            cropData.putBoolean("mother_plant", true);
            cropData.putDouble("sanctuary_regen", 172_800.0);
            cropData.putDouble("sanctuary_water", 1.0);
            cropData.putDouble("sanctuary_nutrient", 2.0);
            cropData.putLong("last_tick", level.getGameTime());
            cropEntity.setChanged();

            first.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var cropHit = new BlockHitResult(Vec3.atCenterOf(motherCropPos), Direction.UP, motherCropPos, false);
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(
                    first.player, InteractionHand.MAIN_HAND, motherCropPos, cropHit));
            h.assertTrue(countSpecies(first.player, "preserved_seed", "barley") >= 1,
                    "種全喪失後に繁殖保全区の母株から大麦種子を再取得できない");

            var motherBedPos = h.absolutePos(new BlockPos(7, 2, 0));
            Block mushroomBedBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("mushroom_bed"));
            level.setBlock(motherBedPos, mushroomBedBlock.defaultBlockState(), 3);
            var bedEntity = level.getBlockEntity(motherBedPos);
            CompoundTag bedTag = bedEntity.saveWithoutMetadata(level.registryAccess());
            bedTag.putBoolean("mother_bed", true);
            bedTag.putDouble("sanctuary_regen", 172_800.0);
            bedTag.putDouble("sanctuary_water", 1.0);
            bedTag.putDouble("sanctuary_nutrient", 2.0);
            bedTag.putLong("last_tick", level.getGameTime());
            bedEntity.loadWithComponents(bedTag, level.registryAccess());
            var bedHit = new BlockHitResult(Vec3.atCenterOf(motherBedPos), Direction.UP, motherBedPos, false);
            level.getBlockState(motherBedPos).useWithoutItem(level, first.player, bedHit);
            h.assertTrue(countSpecies(first.player, "preserved_fungus", "oyster_mushroom") >= 1,
                    "菌種全喪失後に繁殖保全区の母菌床からヒラタケ菌種を再取得できない");

            // 3. StarterLedger・PhysiologyDataの保存復元往復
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
     * #113 指摘2 & #131 共通統合負荷測定:
     * 4人 + 64室 + 40稼働設備（炉24・乾燥棚16） + 128栽培面（食用64はSoilBedQuery確認済み登録、菌床24は正規useItemOn接種）
     * + 実環境(Weather/RoomAir) + 4人生理(装備・実摂取・work)を warmup + 3回中央値（ThreadCpuClock）で計測する。
     * 全128栽培面が実際に生育前進し stop_reason が空であることを検査する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, timeoutTicks = 400, batch = "tier0_performance_113")
    public static void fourPlayer128PlotsAndFortyStationsIntegratedPerformance(GameTestHelper h) throws Exception {
        var people = new ArrayList<SurvivalGameTests.Person>();
        var plantPositions = new ArrayList<BlockPos>();
        var mushroomPositions = new ArrayList<BlockPos>();
        var plotPositions = new ArrayList<BlockPos>();
        var confirmedEdibleSoils = new HashSet<BlockPos>();
        var mushroomSet = new HashSet<BlockPos>();
        var bedOrigin = new FoodOrigin("earth_002", "tier0-perf", "shelter_food_soil",
                UUID.nameUUIDFromBytes("tier0-perf-bed".getBytes(StandardCharsets.UTF_8)),
                FoodOrigin.State.CONFIRMED);
        Consumer<SoilBedQuery> bedListener = event -> {
            if (confirmedEdibleSoils.contains(event.pos)) {
                event.provide(bedOrigin, SoilContamination.Stages.CLEAN);
            }
        };
        // 実M3気象・RoomAir計算を経た後に菌床室24面の湿度だけ栽培適湿(0.65)へ補正する（負荷計算自体はバイパスしない）
        Consumer<EnvironmentQuery> mushroomHumidityListener = event -> {
            if (!mushroomSet.contains(event.position()) || event.values().isEmpty()) return;
            var adjusted = new ArrayList<EnvironmentSample>();
            for (var s : event.values().get()) {
                double rh = Math.max(s.relativeHumidity(), 0.65);
                adjusted.add(new EnvironmentSample(s.startTick(), s.endTick(), s.ticksPerDay(),
                        s.temperatureK(), s.pressurePa(), rh, s.precipitationKgM2(), s.solarJoulesM2(),
                        s.rainQuality(), s.covered(), s.ventilated()));
            }
            event.provide(adjusted);
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, bedListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, mushroomHumidityListener);

        long[] due = new long[4];
        int[] intakes = {0}, measuredIntakes = {0}, plotUpdates = {0}, passPlotUpdates = {0};
        boolean[] cropsInitialized = {false};
        ServerLevel[] activeLevel = {null};
        String measurement = "t0_4p_128plots_40stations_physiology";

        try {
            EnvironmentPerformanceGameTests.runWorkload(h, (level, players) -> {
                activeLevel[0] = level;
                long tick = level.getGameTime();
                if (people.isEmpty()) {
                    for (int n = 0; n < 4; n++) {
                        var person = new SurvivalGameTests.Person(level, players.get(n).blockPosition(), "load113_" + n);
                        equipStandardClothing(person);
                        // 保管期間を置いた複数区間評価(FoodStorageData.work)の負荷を計測に乗せるため初期所持食品を登録
                        var storedMeals = confirmedCookedFood("cooked_staple", tick);
                        storedMeals.setCount(16);
                        person.player.setItemInHand(InteractionHand.MAIN_HAND, storedMeals);
                        FoodStorageService.remember(person.player);
                        FoodStorage.observe(level, person.player.getUUID(), person.player.blockPosition(), storedMeals);
                        people.add(person);
                    }
                    // 128栽培面（食料64: 大麦32・大豆16・葉菜16 ＋ 補助64: 亜麻16・ヤナギ24・菌床24）を
                    // 空き24室(n=40..63)の床へ配置（煙突 dx=+1,dz=+1 を避けて各室6面）
                    BlockPos originPos = players.getFirst().blockPosition().below();
                    Block fertile = NatureContent.block("fertile_soil");
                    String[] layout = build128PlotLayout();
                    for (int i = 0; i < 128; i++) {
                        int roomIdx = 40 + (i / 6);
                        int localIdx = i % 6;
                        int dx = (localIdx % 3) - 1;
                        int dz = (localIdx / 3) - 1;
                        BlockPos roomCenter = originPos.offset((roomIdx % 8) * 8, 0, (roomIdx / 8) * 8);
                        BlockPos soilPos = roomCenter.offset(dx, -1, dz);
                        BlockPos cropPos = soilPos.above();
                        level.setBlock(soilPos, fertile.defaultBlockState(), 3);
                        Block cropBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id(layout[i]));
                        level.setBlock(cropPos, cropBlock.defaultBlockState(), 3);
                        if (layout[i].equals("mushroom_bed")) {
                            mushroomPositions.add(cropPos);
                            mushroomSet.add(cropPos);
                        } else {
                            if (i < 64) confirmedEdibleSoils.add(soilPos);
                            plantPositions.add(cropPos);
                        }
                        plotPositions.add(cropPos);
                    }
                    // 配置に伴うRoomAir再探索をセットアップ段階(tick=1、測定窓外)で完了させる
                    var rooms = RoomAir.get(level);
                    for (int roomIdx = 40; roomIdx < 64; roomIdx++) {
                        BlockPos roomCenter = originPos.offset((roomIdx % 8) * 8, 0, (roomIdx / 8) * 8);
                        rooms.sample(roomCenter.above(), tick);
                    }
                    for (int n = 0; n < 64; n++) {
                        rooms.work();
                        EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                    }
                }

                // setBlockによるRoomAir再探索が完了したtick=100時点で全128面の生育・菌床接種を開始
                if (!cropsInitialized[0] && tick >= 100) {
                    var planter = players.getFirst();
                    ResearchManager.reportKnowledge(planter, AshenFrontierCore.id("field_manual"));
                    ResearchManager.report(planter, AshenFrontierCore.id("agriculture_event"), "sowed_crop");
                    @SuppressWarnings("unchecked")
                    var substrateStateComp = (DataComponentType<String>) BuiltInRegistries.DATA_COMPONENT_TYPE
                            .get(AshenFrontierCore.id("substrate_state"));
                    var certResOrigin = new FoodOrigin("earth_002", "tier0-perf", "certified_crop_residue",
                            UUID.nameUUIDFromBytes("tier0-perf-res".getBytes(StandardCharsets.UTF_8)),
                            FoodOrigin.State.CONFIRMED);
                    var waterOrigin = new FoodOrigin("earth_002", "tier0-perf", "clean_water",
                            UUID.nameUUIDFromBytes("tier0-perf-water".getBytes(StandardCharsets.UTF_8)),
                            FoodOrigin.State.CONFIRMED);
                    var fungusOrigin = new FoodOrigin("earth_002", "tier0-perf", "preserved_fungus",
                            UUID.nameUUIDFromBytes("tier0-perf-fungus".getBytes(StandardCharsets.UTF_8)),
                            FoodOrigin.State.CONFIRMED);
                    String[] layout = build128PlotLayout();
                    for (int i = 0; i < 128; i++) {
                        BlockPos cropPos = plotPositions.get(i);
                        if (layout[i].equals("mushroom_bed")) {
                            var bedHit = new BlockHitResult(Vec3.atCenterOf(cropPos), Direction.UP, cropPos, false);
                            var heatedSub = new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("crop_residue")), 1);
                            heatedSub.set(substrateStateComp, "heated");
                            heatedSub.set(FoodProperties.ORIGIN, certResOrigin);
                            heatedSub.set(FoodProperties.WATER_ORIGIN, waterOrigin);
                            heatedSub.set(ItemProperties.TEMPERATURE.get(), new ItemProperties.Temperature(295.0, tick));
                            planter.setItemInHand(InteractionHand.MAIN_HAND, heatedSub);
                            level.getBlockState(cropPos).useItemOn(planter.getMainHandItem(), level, planter, InteractionHand.MAIN_HAND, bedHit);

                            var fungus = new ItemStack(NatureContent.item("preserved_fungus"), 1);
                            fungus.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id("oyster_mushroom"));
                            fungus.set(FoodProperties.ORIGIN, fungusOrigin);
                            planter.setItemInHand(InteractionHand.MAIN_HAND, fungus);
                            level.getBlockState(cropPos).useItemOn(planter.getMainHandItem(), level, planter, InteractionHand.MAIN_HAND, bedHit);
                        } else if (level.getBlockEntity(cropPos) instanceof CultivatedCropEntity cropEntity) {
                            var data = cropEntity.domainData();
                            data.putString("species", speciesForBlock(layout[i]));
                            data.putDouble("water_kg", 1.0);
                            data.putLong("last_tick", tick);
                            data.putString("stop_reason", "");
                            cropEntity.setChanged();
                        }
                    }
                    planter.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    cropsInitialized[0] = true;
                }

                // 128栽培面を実ゲームと同じ200tick間隔で分散評価（1tickあたり0〜1面；全体CPU/壁時計に計測される）
                int slot = (int) (tick % 200);
                if (cropsInitialized[0] && slot < plotPositions.size()) {
                    BlockPos pos = plotPositions.get(slot);
                    BlockState state = level.getBlockState(pos);
                    state.tick(level, pos, level.random);
                    plotUpdates[0]++;
                    passPlotUpdates[0]++;
                }

                // 4人の生理更新・保管経過済みの実調理食品摂取（520〜640 tick保管後のFoodStorageData複数区間評価を含む）
                long workStart = System.nanoTime();
                long deadline = workStart + Math.min(100_000, EnvironmentBudget.remaining(level));
                int start = (int) (tick % 4);
                boolean foodTick = false;
                for (int k = 0; k < 4; k++) {
                    int n = (start + k) % 4;
                    var person = people.get(n);
                    int countBefore = person.player.getMainHandItem().getCount();
                    if (tick == 520 + n * 40 && countBefore > 0 && person.runtime.data.body.energy < 20e6) {
                        FoodStorageService.player(new PlayerTickEvent.Post(person.player));
                        foodTick = true;
                        if (IntakeGameTests.action(person, FoodUse.Action.START)) {
                            IntakeGameTests.action(person, FoodUse.Action.FINISH);
                        }
                    }
                    if (tick >= due[n]) {
                        person.runtime.work(deadline, 8);
                        due[n] = tick + (person.runtime.pending ? 1 : 20);
                    }
                    if (person.player.getMainHandItem().getCount() < countBefore) {
                        intakes[0]++;
                        if (tick > 500) measuredIntakes[0]++;
                    }
                }
                long runtimeNanos = System.nanoTime() - workStart;
                if (foodTick || (tick >= 520 && tick <= 680 && tick % 20 <= 2)) {
                    FoodStorageData.get(level).work();
                    int[] beforeRetry = {
                            people.get(0).player.getMainHandItem().getCount(),
                            people.get(1).player.getMainHandItem().getCount(),
                            people.get(2).player.getMainHandItem().getCount(),
                            people.get(3).player.getMainHandItem().getCount()
                    };
                    IntakeService.retry();
                    for (int n = 0; n < 4; n++) {
                        if (people.get(n).player.getMainHandItem().getCount() < beforeRetry[n]) {
                            intakes[0]++;
                            if (tick > 500) measuredIntakes[0]++;
                        }
                    }
                }
                if (tick > 100) {
                    EnvironmentBudget.charge(level, runtimeNanos);
                }
            }, measurement, () -> {
                try {
                    ServerLevel level = activeLevel[0];
                    for (var person : people) {
                        h.assertTrue(person.runtime.data.cursor >= 1900,
                                "128栽培面＋40設備統合環境で生理が継続前進する cursor=" + person.runtime.data.cursor);
                    }
                    h.assertTrue(measuredIntakes[0] >= 1, "測定窓(tick>500)に確定摂取が含まれる count=" + measuredIntakes[0]);
                    h.assertTrue(passPlotUpdates[0] >= 1000, "各passで128栽培面が200tick周期で評価される count=" + passPlotUpdates[0]);

                    // 1. 測定窓外の一括ドレイン前に、測定窓内の実稼働だけで全128面が生育前進していることを直接検査
                    for (var pos : plantPositions) {
                        var entity = (CultivatedCropEntity) level.getBlockEntity(pos);
                        var data = entity.domainData();
                        h.assertTrue(data.getDouble("progress") > 0.0,
                                "植物面が測定窓内で生育前進していない: " + pos + " stop=" + data.getString("stop_reason")
                                        + " room=" + RoomAir.get(level).sample(pos.above(), level.getGameTime()).status());
                    }
                    for (var pos : mushroomPositions) {
                        var be = level.getBlockEntity(pos);
                        var tag = be.saveWithoutMetadata(level.registryAccess());
                        String phase = tag.getString("phase");
                        h.assertTrue("GROWING".equals(phase) || "MATURE".equals(phase),
                                "菌床が正規生育状態になっていない: " + pos + " phase=" + phase);
                        h.assertTrue(tag.getDouble("progress") > 0.0,
                                "菌床が測定窓内で生育前進していない: " + pos + " stop=" + tag.getString("stop_reason")
                                        + " room=" + RoomAir.get(level).sample(pos.above(), level.getGameTime()).status());
                    }

                    // 2. 最終tick(2500)時点の保留中環境ジョブを確定し、恒常的な停止理由が残っていないことを検査
                    for (int round = 0; round < 2; round++) {
                        for (int n = 0; n < 32; n++) {
                            RoomAir.get(level).work();
                            EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                        }
                        for (var pos : plotPositions) {
                            level.getBlockState(pos).tick(level, pos, level.random);
                        }
                    }
                    for (var pos : plantPositions) {
                        var data = ((CultivatedCropEntity) level.getBlockEntity(pos)).domainData();
                        h.assertTrue(data.getString("stop_reason").isEmpty(),
                                "植物面に停止理由が残っている: " + pos + " stop=" + data.getString("stop_reason"));
                    }
                    for (var pos : mushroomPositions) {
                        var tag = level.getBlockEntity(pos).saveWithoutMetadata(level.registryAccess());
                        h.assertTrue(tag.getString("stop_reason").isEmpty(),
                                "菌床に停止理由が残っている: " + pos + " stop=" + tag.getString("stop_reason"));
                    }
                } finally {
                    people.forEach(SurvivalGameTests.Person::close);
                    people.clear();
                    plantPositions.clear();
                    mushroomPositions.clear();
                    mushroomSet.clear();
                    plotPositions.clear();
                    confirmedEdibleSoils.clear();
                    Arrays.fill(due, 0);
                    measuredIntakes[0] = 0;
                    passPlotUpdates[0] = 0;
                    cropsInitialized[0] = false;
                }
            });

            h.assertTrue(intakes[0] >= 4 && plotUpdates[0] >= 4000,
                    "全passで実摂取・栽培面評価が実行された intakes=" + intakes[0] + " plotUpdates=" + plotUpdates[0]);
            LOGGER.info("M4-113 integrated performance passed: plots=128 (all growing) stations=40 rooms=64 players=4 intakes={} plot_updates={}",
                    intakes[0], plotUpdates[0]);
        } finally {
            NeoForge.EVENT_BUS.unregister(bedListener);
            NeoForge.EVENT_BUS.unregister(mushroomHumidityListener);
            people.forEach(SurvivalGameTests.Person::close);
        }
        h.succeed();
    }

    private static void equipStandardClothing(SurvivalGameTests.Person person) {
        person.player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_hood"))));
        person.player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_work_coat"))));
        person.player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_trousers"))));
        person.player.setItemSlot(EquipmentSlot.FEET, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("work_boots"))));
        HandEquipment.set(person.player, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("protective_gloves"))));
        person.runtime.onEquipmentChanged();
    }

    private static void consumeByRealUse(GameTestHelper h, ServerLevel level, ServerPlayer player, ItemStack meal, String label) {
        player.setItemInHand(InteractionHand.MAIN_HAND, meal);
        var useResult = meal.getItem().use(level, player, InteractionHand.MAIN_HAND);
        h.assertTrue(useResult.getResult().consumesAction(), "実操作useが開始できない: " + label);
        meal.getItem().finishUsingItem(meal, level, player);
        player.stopUsingItem();
    }

    private static void drinkCleanWater(GameTestHelper h, ServerLevel level, SurvivalGameTests.Person person, double targetKg) {
        int sips = (int) Math.ceil(targetKg / 0.25);
        ItemStack water = IntakeGameTests.water(1);
        person.player.setItemInHand(InteractionHand.MAIN_HAND, water);
        for (int i = 0; i < sips; i++) {
            if (!FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) break;
            h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "清浄水の飲水確定失敗");
        }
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

    private static int countSpecies(ServerPlayer player, String itemPath, String speciesPath) {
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
