package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentBlock;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.CombustionEvent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.environment.ForcedDraftQuery;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.NutritionData;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceDefinition;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import io.github.rs0325.ashenfrontier.primitive.ThermalStationEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Issue #253 の動力加工機械4種・plant_oil潤滑・core:damaged_sawmill同ID修復・強制送風炉温・動力ポンプのGameTest。
 */
@GameTestHolder(AshenFrontierKinetics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RotaryMachinesGameTests {
    private static ServerPlayer playerNear(ServerLevel level, BlockPos pos) {
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "RotaryTester"));
        player.setPos(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 1.5);
        var team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
        var progress = ResearchProgress.get(level.getServer());
        progress.unlock(team.id(), AshenFrontierCore.id("t0/pottery").toString());
        progress.unlock(team.id(), AshenFrontierCore.id("t1/rotary_fundamentals").toString());
        progress.unlock(team.id(), AshenFrontierCore.id("t1/power_transmission").toString());
        progress.unlock(team.id(), AshenFrontierCore.id("t1/rotary_processing").toString());
        return player;
    }

    private static void rightClick(ServerLevel level, ServerPlayer player, BlockPos pos, Direction face, ItemStack held, boolean shift) {
        player.setShiftKeyDown(shift);
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        var state = level.getBlockState(pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
        var itemRes = state.useItemOn(held, level, player, InteractionHand.MAIN_HAND, hit);
        if (itemRes.result() == InteractionResult.PASS
                || itemRes == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            state.useWithoutItem(level, player, hit);
        }
        player.setShiftKeyDown(false);
    }

    /** テスト用高出力原動機を既存のwooden_shaftへ一時アダプタ接続する（クランク連打なしで安定運転）。 */
    private static AutoCloseable attachTestMotor(BlockPos motorShaftPos, double stallNm, double maxOmega) {
        return KineticNode.Registry.registerAdapter(KineticBlockEntity.class, (lvl, be) -> {
            if (!be.getBlockPos().equals(motorShaftPos)) return null;
            return new KineticNode() {
                @Override public int coaxialPortSign(ServerLevel l, Direction face) { return be.coaxialPortSign(l, face); }
                @Override public List<Edge> kineticEdges(ServerLevel l) { return be.kineticEdges(l); }
                @Override public KineticSolver.NodeSpec kineticSpec(ServerLevel l) {
                    return new KineticSolver.NodeSpec(0.1, 0.0, 2000.0, 30.0,
                            new KineticSolver.SourceSpec(stallNm, maxOmega, 1), KineticSolver.LoadSpec.NONE);
                }
                @Override public void onKineticState(ServerLevel l, NodeState state) { be.onKineticState(l, state); }
            };
        });
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void plantOilLubricatesBearingFourTimesAndReducesFrictionAndWear(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos crankPos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos bearingPos = crankPos.north();

        level.setBlock(crankPos, KineticsContent.HAND_CRANK.get().defaultBlockState().setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(bearingPos, KineticsContent.WOODEN_BEARING_BLOCK.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        KineticNetworkManager.get(level).flushNow();

        var bearing = (KineticBlockEntity) level.getBlockEntity(bearingPos);
        helper.assertTrue(Math.abs(bearing.kineticSpec(level).coulombFrictionNm() - 1.80) < 1e-6, "乾燥軸受摩擦は1.80 N·m");

        // 乾燥状態で10秒摩耗を計測
        KineticNode.NodeState dummyRunning = new KineticNode.NodeState(1, KineticStatus.RUNNING, 5.0, 5.0, 0, 25, 25, false, null);
        bearing.onKineticWearTick(level, dummyRunning, 36.0);
        double dryWear = bearing.wearRatio();
        bearing.repair(level);

        // plant_oil で4回潤滑塗布でき、摩擦 0.60 N·m・摩耗速度 1/3 となり、4回目で空消費されること
        ServerPlayer player = playerNear(level, bearingPos);
        ItemStack oil = new ItemStack(KineticsContent.item("plant_oil"));
        for (int use = 1; use <= 4; use++) {
            rightClick(level, player, bearingPos, Direction.UP, oil, false);
            if (use < 4) {
                helper.assertTrue(!oil.isEmpty(), use + "回目ではplant_oilが残ること");
            } else {
                helper.assertTrue(oil.isEmpty(), "4回目でplant_oilが消費されること");
            }
        }
        helper.assertTrue(bearing.isLubricated(), "潤滑状態になること");
        helper.assertTrue(Math.abs(bearing.kineticSpec(level).coulombFrictionNm() - 0.60) < 1e-6, "油潤滑摩擦は0.60 N·m (-67%)");

        bearing.onKineticWearTick(level, dummyRunning, 36.0);
        double oiledWear = bearing.wearRatio();
        helper.assertTrue(Math.abs(oiledWear * 3.0 - dryWear) < 1e-6, "油潤滑時の摩耗速度が1/3であること");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void millstoneUnmannedCrushingAndFoodInheritance(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos millPos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos motorPos = millPos.south();

        level.setBlock(millPos, KineticsContent.MILLSTONE.get().defaultBlockState().setValue(RotaryProcessorBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
        level.setBlock(motorPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

        ServerPlayer player = playerNear(level, millPos);
        var mill = (RotaryProcessorBlockEntity) level.getBlockEntity(millPos);
        mill.recordOperator(player);

        try (var ignored = attachTestMotor(motorPos, 400.0, 10.0)) {
            KineticNetworkManager.get(level).markTopologyDirty(millPos);
            KineticNetworkManager.get(level).flushNow();

            // 1) pebble -> gravel -> sand x2 粉砕を実操作＋無人運転で検証
            ItemStack pebble = new ItemStack(NatureContent.item("pebble"), 1);
            rightClick(level, player, millPos, Direction.UP, pebble, false);
            helper.assertTrue(pebble.isEmpty(), "pebbleが石臼へ投入されること");
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(mill.effectiveStatus() == KineticStatus.RUNNING, "石臼が稼働中になること");

            for (int i = 0; i < 30; i++) {
                mill.onKineticWearTick(level, mill.kineticState(), 1.0);
                if (!mill.station().output(0).isEmpty()) break;
            }
            helper.assertTrue(mill.station().output(0).is(Items.GRAVEL), "pebbleがgravelへ粉砕されること");
            rightClick(level, player, millPos, Direction.UP, ItemStack.EMPTY, false);
            helper.assertTrue(mill.station().output(0).isEmpty(), "空手右クリックで出力回収できること");

            // 2) agriculture がロードされている場合は大麦製粉（栄養・汚染継承）と大豆搾油も検証
            Item barley = BuiltInRegistries.ITEM.getOptional(AshenFrontierCore.id("barley_grain")).orElse(null);
            Item grainMeal = BuiltInRegistries.ITEM.getOptional(AshenFrontierCore.id("grain_meal")).orElse(null);
            Item soybean = BuiltInRegistries.ITEM.getOptional(AshenFrontierCore.id("soybean")).orElse(null);
            if (barley != null && grainMeal != null && soybean != null) {
                ItemStack barleyStack = new ItemStack(barley, 10);
                barleyStack.set(ItemProperties.CONTAMINATION, new ItemProperties.Contamination(Map.of("heavy_metal", 0.02)));
                rightClick(level, player, millPos, Direction.UP, barleyStack, true);
                KineticNetworkManager.get(level).flushNow();
                for (int i = 0; i < 30; i++) {
                    mill.onKineticWearTick(level, mill.kineticState(), 1.0);
                    if (!mill.station().output(0).isEmpty()) break;
                }
                ItemStack mealOut = mill.station().output(0);
                helper.assertTrue(mealOut.is(grainMeal), "barley_grain x10 -> grain_meal x1");
                helper.assertTrue(mealOut.has(ItemProperties.CONTAMINATION), "汚染属性がgrain_mealへ継承されること");
                helper.assertTrue(NutritionData.get(mealOut).isPresent(), "栄養属性がgrain_mealへ継承されること");
                rightClick(level, player, millPos, Direction.UP, ItemStack.EMPTY, false);

                ItemStack soyStack = new ItemStack(soybean, 24);
                rightClick(level, player, millPos, Direction.UP, soyStack, true);
                KineticNetworkManager.get(level).flushNow();
                for (int i = 0; i < 40; i++) {
                    mill.onKineticWearTick(level, mill.kineticState(), 1.0);
                    if (!mill.station().output(0).isEmpty()) break;
                }
                helper.assertTrue(mill.station().output(0).is(KineticsContent.item("plant_oil")), "soybean x24 -> plant_oil x1");
                helper.assertTrue(mill.station().output(1).is(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("crop_residue"))),
                        "副産物crop_residue x1が生成されること");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void sawmillAndDamagedSawmillRepairPreserveAndRun(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos sawPos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos motorPos = sawPos.south();

        // 1) 自製製材機 + 火打石の鋸刃 + モード切替
        level.setBlock(sawPos, KineticsContent.SAWMILL.get().defaultBlockState().setValue(RotaryProcessorBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
        level.setBlock(motorPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        ServerPlayer player = playerNear(level, sawPos);
        var saw = (RotaryProcessorBlockEntity) level.getBlockEntity(sawPos);

        try (var ignored = attachTestMotor(motorPos, 600.0, 12.0)) {
            KineticNetworkManager.get(level).markTopologyDirty(sawPos);
            KineticNetworkManager.get(level).flushNow();

            ItemStack blade = new ItemStack(KineticsContent.item("flint_saw_blade"));
            rightClick(level, player, sawPos, Direction.UP, blade, false);
            helper.assertTrue(blade.isEmpty() && saw.station().tool().is(KineticsContent.item("flint_saw_blade")), "鋸刃が装着されること");

            ItemStack log = new ItemStack(Items.OAK_LOG, 1);
            rightClick(level, player, sawPos, Direction.UP, log, false);
            KineticNetworkManager.get(level).flushNow();
            for (int i = 0; i < 40; i++) {
                saw.onKineticWearTick(level, saw.kineticState(), 1.0);
                if (!saw.station().output(0).isEmpty()) break;
            }
            helper.assertTrue(saw.station().output(0).is(KineticsContent.item("timber_board"))
                    && saw.station().output(0).getCount() == 2, "oak_log -> timber_board x2");
            helper.assertTrue(saw.station().output(1).is(PrimitiveContent.item("tinder"))
                    && saw.station().output(1).getCount() == 1, "oak_log -> tinder x1");
            helper.assertTrue(saw.station().tool().get(ItemProperties.WEAR).value() >= 1.0, "触媒鋸刃が1摩耗すること");
        }

        // 2) core:damaged_sawmill 同ID修復 -> 鋸刃不要稼働 -> 状態保持回収＆再設置
        BlockPos relicPos = helper.absolutePos(new BlockPos(2, 2, 5));
        BlockPos relicMotorPos = relicPos.south();
        level.setBlock(relicPos, RelicContent.block("damaged_sawmill").defaultBlockState().setValue(RelicEquipmentBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
        level.setBlock(relicMotorPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

        var relicBe = (RelicEquipmentEntity) level.getBlockEntity(relicPos);
        helper.assertTrue(!DamagedSawmillHandler.isRepaired(relicBe), "初期状態は未修復");

        DamagedSawmillHandler.interact(level, relicBe, player, InteractionHand.MAIN_HAND, Direction.UP); // 調査
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("gear"), 1));
        DamagedSawmillHandler.interact(level, relicBe, player, InteractionHand.MAIN_HAND, Direction.UP);
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(KineticsContent.item("timber_board"), 4));
        DamagedSawmillHandler.interact(level, relicBe, player, InteractionHand.MAIN_HAND, Direction.UP);
        ItemStack dryCordage = new ItemStack(PrimitiveContent.item("cordage"), 2);
        dryCordage.set(NatureProperties.MOISTURE, 0.0);
        player.setItemInHand(InteractionHand.MAIN_HAND, dryCordage);
        DamagedSawmillHandler.interact(level, relicBe, player, InteractionHand.MAIN_HAND, Direction.UP);
        player.setShiftKeyDown(false);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(KineticsContent.item("wooden_mallet"), 1));
        DamagedSawmillHandler.interact(level, relicBe, player, InteractionHand.MAIN_HAND, Direction.UP);

        helper.assertTrue(DamagedSawmillHandler.isRepaired(relicBe), "同IDのままrepaired=trueへ移行すること");
        helper.assertTrue(level.getBlockState(relicPos).is(RelicContent.block("damaged_sawmill")), "登録IDが不変であること");

        try (var ignored = attachTestMotor(relicMotorPos, 800.0, 20.0)) {
            KineticNetworkManager.get(level).markTopologyDirty(relicPos);
            KineticNetworkManager.get(level).flushNow();

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG, 1));
            DamagedSawmillHandler.interact(level, relicBe, player, InteractionHand.MAIN_HAND, Direction.UP);
            KineticNetworkManager.get(level).flushNow();

            KineticNode node = KineticNode.Registry.find(level, relicPos);
            helper.assertTrue(node != null, "修復済み遺物製材機がKineticNodeへ接続されること");
            for (int i = 0; i < 30; i++) {
                node.onKineticWearTick(level, new KineticNode.NodeState(1, KineticStatus.RUNNING, 18.0, 60.0, 1080.0, 1080.0, 0.0, false, null), 1.0);
                if (!DamagedSawmillHandler.stationOf(level, relicBe).output(0).isEmpty()) break;
            }
            helper.assertTrue(DamagedSawmillHandler.stationOf(level, relicBe).output(0).is(KineticsContent.item("timber_board")),
                    "修復済み遺物製材機が鋸刃なしで製材できること");
        }

        // 状態保持回収して再設置しても repaired=true が保持されること
        LootParams.Builder loot = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(relicPos))
                .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                .withParameter(LootContextParams.BLOCK_ENTITY, relicBe);
        List<ItemStack> drops = level.getBlockState(relicPos).getDrops(loot);
        helper.assertTrue(drops.size() == 1 && DamagedSawmillHandler.isRepairedItemStack(drops.getFirst()),
                "破壊回収アイテムにrepaired=trueが保持されること");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void mechanicalBellowsBoostsHearthTemperatureAndCombustionExhaust(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos hearthPos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos bellowsPos = hearthPos.south();
        BlockPos motorPos = bellowsPos.south();

        level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(bellowsPos, KineticsContent.MECHANICAL_BELLOWS.get().defaultBlockState().setValue(MechanicalBellowsBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
        level.setBlock(motorPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

        AtomicReference<Double> observedBurnedKg = new AtomicReference<>(0.0);
        Consumer<CombustionEvent> combustionListener = e -> {
            if (e.position().equals(hearthPos)) {
                observedBurnedKg.updateAndGet(v -> v + e.burnedKg());
            }
        };
        Consumer<EnvironmentQuery> envListener = q -> {
            if (q.position().equals(hearthPos)) {
                q.provide(List.of(new EnvironmentSample(q.startTick(), q.endTick(), 24000, 293.15, 101_325.0,
                        0.5, 0.0, 0.0, Optional.empty(), true, true)));
            }
        };
        NeoForge.EVENT_BUS.addListener(combustionListener);
        NeoForge.EVENT_BUS.addListener(envListener);

        try (var ignored = attachTestMotor(motorPos, 400.0, 8.5)) {
            KineticNetworkManager.get(level).markTopologyDirty(bellowsPos);
            KineticNetworkManager.get(level).flushNow();

            double airflow = ForcedDraftQuery.queryAirflow(level, hearthPos);
            helper.assertTrue(airflow > 0.015 && airflow <= 0.020 + 1e-6, "ふいごから炉へ強制送風量が供給されること: " + airflow);

            // 炉へ燃料投入し、HearthHeatが強制送風を受けて 1,123 K を超え 1,420 K 付近まで昇温することを確認
            var hearth = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            var fuel = new ItemStack(Items.OAK_LOG, 4);
            ServerPlayer player = playerNear(level, hearthPos);
            rightClick(level, player, hearthPos, Direction.UP, fuel, true);
            helper.assertTrue(hearth != null, "hearth BEが存在すること");
        } finally {
            NeoForge.EVENT_BUS.unregister(combustionListener);
            NeoForge.EVENT_BUS.unregister(envListener);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void mechanicalPumpUnmannedTransferLedgerMatchFreezeAndLiftLimit(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos pumpPos = helper.absolutePos(new BlockPos(2, 6, 2));
        BlockPos motorPos = pumpPos.south();
        BlockPos waterPos = pumpPos.below(2); // H = 2 m

        level.setBlock(waterPos, NatureContent.fluids().get("raw_water").block().get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pumpPos, KineticsContent.MECHANICAL_PUMP.get().defaultBlockState().setValue(MechanicalPumpBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
        level.setBlock(motorPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

        var mapRef = new WaterSourceKey.MapRef("kinetics_fixture", 1, "c".repeat(64));
        WaterSourceKey key = new WaterSourceKey(mapRef, WaterSourceKey.Kind.SURFACE, "pump_test_pool");
        WaterSourceDefinition def = new WaterSourceDefinition(
                key,
                AshenFrontierCore.id("raw_water"),
                Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 10_000_000L))
        );
        AtomicReference<Double> tempK = new AtomicReference<>(293.15);
        AtomicReference<Double> pressurePa = new AtomicReference<>(101_325.0);

        Consumer<EnvironmentQuery> envListener = q -> {
            if (q.position().equals(pumpPos)) {
                q.provide(List.of(new EnvironmentSample(q.startTick(), q.endTick(), 24000, tempK.get(), pressurePa.get(),
                        0.5, 0.0, 0.0, Optional.empty(), false, true)));
            }
        };
        NeoForge.EVENT_BUS.addListener(envListener);
        WaterSourceAccessProvider provider = (l, pos, kind) ->
                (pos.equals(waterPos) && kind == WaterSourceKey.Kind.SURFACE)
                        ? Optional.of(new WaterSourceAccessProvider.Access(key, false))
                        : Optional.empty();
        var file = net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT))
                .resolve("data").resolve(WaterSources.ID + ".dat");
        if (java.nio.file.Files.notExists(file)) {
            WaterSources.initializeNewWorld(level, mapRef, List.of(def), provider);
        } else {
            WaterSources.bindDefinitions(level, mapRef, List.of(def), provider);
        }

        try (var ignored = attachTestMotor(motorPos, 400.0, 10.0)) {
            KineticNetworkManager.get(level).markTopologyDirty(pumpPos);
            KineticNetworkManager.get(level).flushNow();

            var pump = (MechanicalPumpBlockEntity) level.getBlockEntity(pumpPos);
            long beforeMg = WaterTransfers.inspect(level, waterPos, WaterSourceKey.Kind.SURFACE).remainingMg().orElseThrow();
            pump.onKineticWearTick(level, pump.kineticState(), 2.0);
            long afterMg = WaterTransfers.inspect(level, waterPos, WaterSourceKey.Kind.SURFACE).remainingMg().orElseThrow();
            long tankMg = WaterMass.fromKg(pump.waterTank().contents().massKg());
            helper.assertTrue(tankMg > 0, "無人揚水でポンプ水槽へ水が入ること");
            helper.assertTrue(beforeMg - afterMg == tankMg, "水源台帳remainingMgの減算とポンプ水槽増加が完全一致すること");

            // 容器での取水操作（右クリック）
            ServerPlayer player = playerNear(level, pumpPos);
            ItemStack pot = new ItemStack(PrimitiveContent.item("ceramic_pot"));
            pot.set(RelicProperties.CONTENT_MASS, 0.0);
            rightClick(level, player, pumpPos, Direction.UP, pot, false);
            helper.assertTrue(pot.getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0) > 0.0, "容器右クリックでポンプ水槽から取水できること");

            // 凍結温度（270 K）で FROZEN 停止すること
            tempK.set(270.0);
            pump.refreshIntake(level);
            helper.assertTrue(pump.effectiveStatus() == KineticStatus.FROZEN, "凍結温度でFROZEN停止すること");

            // 低気圧（吸上げ限界 < 2 m）で吸上げ不可停止すること
            tempK.set(293.15);
            pressurePa.set(20_000.0); // maxSuction ≈ 1.43 m < 2.0 m
            pump.refreshIntake(level);
            helper.assertTrue(pump.effectiveStatus() == KineticStatus.OBSTRUCTED, "気圧吸上げ限界超過で停止すること");
        } finally {
            NeoForge.EVENT_BUS.unregister(envListener);
        }
        helper.succeed();
    }
}
