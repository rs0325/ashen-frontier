package io.github.rs0325.ashenfrontier.logistics;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentBlock;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.CombustionEvent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceDefinition;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.kinetics.DamagedSawmillHandler;
import io.github.rs0325.ashenfrontier.kinetics.KineticBlock;
import io.github.rs0325.ashenfrontier.kinetics.KineticsContent;
import io.github.rs0325.ashenfrontier.kinetics.MechanicalPumpBlock;
import io.github.rs0325.ashenfrontier.kinetics.MechanicalPumpBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.RotaryProcessorBlock;
import io.github.rs0325.ashenfrontier.kinetics.RotaryProcessorBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.WaterwheelBlock;
import io.github.rs0325.ashenfrontier.kinetics.WaterwheelBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.WindmillBlock;
import io.github.rs0325.ashenfrontier.kinetics.WindmillBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.primitive.FuelStillEntity;
import io.github.rs0325.ashenfrontier.primitive.PotteryProperties;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import io.github.rs0325.ashenfrontier.primitive.ThermalStationEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Issue #255: Tier 0〜1加工設備7種の自動搬入出接続・食品腐敗整合・一貫無人加工ライン・保存復元の統合GameTest。
 */
@GameTestHolder(AshenFrontierLogistics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class M5IntegrationGameTests {
    static final WaterSourceKey.MapRef WATER_MAP = new WaterSourceKey.MapRef("m5_integration", 1, "d".repeat(64));
    static final WaterSourceKey RIVER = new WaterSourceKey(WATER_MAP, WaterSourceKey.Kind.SURFACE, "m5_river");
    private static final Map<BlockPos, WaterSourceKey> SURFACE_ACCESS = new HashMap<>();
    private static boolean waterInitialized;

    static void bindSurfaceWater(ServerLevel level) {
        List<WaterSourceDefinition> defs = List.of(
                new WaterSourceDefinition(RIVER, AshenFrontierCore.id("raw_water"),
                        Optional.of(new WaterSourceDefinition.Stock(50_000_000L, 50_000_000L)))
        );
        WaterSourceAccessProvider provider = (lvl, pos, kind) -> kind == WaterSourceKey.Kind.SURFACE
                ? Optional.ofNullable(SURFACE_ACCESS.get(pos)).map(k -> new WaterSourceAccessProvider.Access(
                        k, false, Integer.MAX_VALUE, Double.POSITIVE_INFINITY, true))
                : Optional.empty();
        var file = DimensionType.getStorageFolder(level.dimension(),
                        level.getServer().getWorldPath(LevelResource.ROOT))
                .resolve("data").resolve(WaterSources.ID + ".dat");
        if (!waterInitialized && Files.notExists(file)) {
            WaterSources.initializeNewWorld(level, WATER_MAP, defs, provider);
        } else {
            WaterSources.bindDefinitions(level, WATER_MAP, defs, provider);
        }
        waterInitialized = true;
    }

    static void clearWaterAccess() { SURFACE_ACCESS.clear(); }
    static void putWaterAccess(BlockPos pos) { SURFACE_ACCESS.put(pos.immutable(), RIVER); }

    static ServerPlayer unlockedPlayer(ServerLevel level, BlockPos pos) {
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "M5Tester"));
        player.setPos(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 1.5);
        var team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
        var progress = ResearchProgress.get(level.getServer());
        for (String id : List.of(
                "t0/stoneworking", "t0/fiberworking", "t0/fire", "t0/pottery", "t0/water_supply", "t0/water_treatment", "t0/cultivation",
                "t1/rotary_fundamentals", "t1/power_transmission", "t1/rotary_processing",
                "t1/natural_prime_movers", "t1/automated_logistics")) {
            progress.unlock(team.id(), AshenFrontierCore.id(id).toString());
        }
        return player;
    }

    static void rightClick(ServerLevel level, ServerPlayer player, BlockPos pos, Direction face, ItemStack held, boolean shift) {
        player.setShiftKeyDown(shift);
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        BlockState state = level.getBlockState(pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
        var res = state.useItemOn(held, level, player, InteractionHand.MAIN_HAND, hit);
        if (res.result() == InteractionResult.PASS || res == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            state.useWithoutItem(level, player, hit);
        }
        player.setShiftKeyDown(false);
    }

    static void advanceGameTime(ServerLevel level, long ticks) {
        var data = level.getServer().getWorldData().overworldData();
        data.setGameTime(data.getGameTime() + ticks);
    }

    static Item coreItem(String path) {
        return BuiltInRegistries.ITEM.get(AshenFrontierCore.id(path));
    }

    static Block coreBlock(String path) {
        return BuiltInRegistries.BLOCK.get(AshenFrontierCore.id(path));
    }

    private static int countItemInCrate(WoodenCrateBlockEntity crate, Item item) {
        int total = 0;
        for (ItemStack s : crate.inventory().rawItems()) {
            if (!s.isEmpty() && s.is(item)) total += s.getCount();
        }
        return total;
    }

    private static double itemMassKg(ItemStack stack) {
        if (stack.isEmpty()) return 0.0;
        return MaterialData.get(stack.getItem()).map(MaterialData::massKg).orElse(0.0) * stack.getCount();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierLogistics.MOD_ID, batch = "m5_stations")
    public static void allSevenStationsRespectSideRoutingAndProtectUnprocessedItems(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(2, 2, 2));
        ServerPlayer player = unlockedPlayer(level, base);

        Consumer<EnvironmentQuery> env = q -> {
            if (q.level() == level) {
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, 298.15,
                        101_325.0, 0.45, 0.0, 0.0, Optional.empty(), true, true));
            }
        };
        NeoForge.EVENT_BUS.addListener(env);
        try {
            BlockPos hearthPos = base;
            BlockPos rackPos = base.east(2);
            BlockPos stillPos = base.east(4);
            BlockPos compostPos = base.east(6);
            BlockPos millPos = base.offset(0, 8, 8);
            BlockPos sawPos = base.offset(7, 8, 8);
            BlockPos relicSawPos = base.offset(14, 8, 8);

            level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(rackPos, PrimitiveContent.DRYING_RACK.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(stillPos, PrimitiveContent.FUEL_STILL.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(compostPos, coreBlock("compost_bin").defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(millPos, KineticsContent.MILLSTONE.get().defaultBlockState()
                    .setValue(RotaryProcessorBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            level.setBlock(sawPos, KineticsContent.SAWMILL.get().defaultBlockState()
                    .setValue(RotaryProcessorBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            level.setBlock(relicSawPos, RelicContent.block("damaged_sawmill").defaultBlockState()
                    .setValue(RelicEquipmentBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);

            // 1. 7設備すべてで NeoForge 外部 IItemHandler Capability が非公開であること
            for (BlockPos p : List.of(hearthPos, rackPos, stillPos, compostPos, millPos, sawPos, relicSawPos)) {
                for (Direction d : Direction.values()) {
                    helper.assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, p, d) == null,
                            "外部 ItemHandler Capability は非公開であること: " + p + " " + d);
                }
            }

            // 2. hearth: 側面=乾燥燃料、上面=原料、下面=完成品抽出のみ（未加工原料・燃料・火口は抜き取らない）
            var hearthEp = LogisticsEndpoint.Registry.find(level, hearthPos, Direction.NORTH).orElseThrow();
            ItemStack wetFuel = new ItemStack(NatureContent.item("dry_branch"), 2);
            wetFuel.set(NatureProperties.MOISTURE.get(), 0.2);
            helper.assertTrue(hearthEp.insert(level, Direction.NORTH, wetFuel, false).getCount() == 2,
                    "hearth 側面は湿った燃料を拒否すること");
            helper.assertTrue(hearthEp.insert(level, Direction.NORTH, new ItemStack(PrimitiveContent.item("tinder"), 3), false).isEmpty(),
                    "hearth 側面は乾燥した tinder を燃料スロットへ受け入れること");
            ItemStack driedPot = new ItemStack(PrimitiveContent.item("dried_pot"), 1);
            driedPot.set(PotteryProperties.FORM.get(), "pot");
            helper.assertTrue(hearthEp.insert(level, Direction.UP, driedPot, false).isEmpty(),
                    "hearth 上面は加工原料を受け入れること");
            helper.assertTrue(hearthEp.insert(level, Direction.DOWN, new ItemStack(PrimitiveContent.item("dried_pot"), 1), false).getCount() == 1,
                    "hearth 下面からの搬入は拒否されること");
            helper.assertTrue(hearthEp.extract(level, Direction.DOWN, 64, false).isEmpty(),
                    "hearth 下面は未加工原料・燃焼待ち燃料を抜き取らないこと");

            // 3. fuel_still: 側面=乾燥燃料、上面=空の素焼き壺のみ、下面=完成品抽出のみ
            var stillEp = LogisticsEndpoint.Registry.find(level, stillPos, Direction.EAST).orElseThrow();
            helper.assertTrue(stillEp.insert(level, Direction.EAST, new ItemStack(PrimitiveContent.item("tinder"), 2), false).isEmpty(),
                    "fuel_still 側面は乾燥燃料を受け入れること");
            ItemStack filledPot = new ItemStack(PrimitiveContent.item("ceramic_pot"), 1);
            filledPot.set(RelicProperties.CONTENT_MASS.get(), 1.0);
            helper.assertTrue(stillEp.insert(level, Direction.UP, filledPot, false).getCount() == 1,
                    "fuel_still 上面は水入り壺を拒否すること");
            ItemStack emptyPot = new ItemStack(PrimitiveContent.item("ceramic_pot"), 1);
            emptyPot.set(RelicProperties.CONTENT_MASS.get(), 0.0);
            helper.assertTrue(stillEp.insert(level, Direction.UP, emptyPot, false).isEmpty(),
                    "fuel_still 上面は空の素焼き壺を受け入れること");
            helper.assertTrue(stillEp.extract(level, Direction.DOWN, 64, false).isEmpty(),
                    "fuel_still 下面は未加工の空壺・燃料を抜き取らないこと");

            // 4. drying_rack: 上面/側面=原料、下面=完成品抽出のみ
            var rackEp = LogisticsEndpoint.Registry.find(level, rackPos, Direction.UP).orElseThrow();
            ItemStack greenPot = new ItemStack(PrimitiveContent.item("green_pot"), 1);
            greenPot.set(PotteryProperties.FORM.get(), "pot");
            helper.assertTrue(rackEp.insert(level, Direction.WEST, greenPot, false).isEmpty(),
                    "drying_rack 側面は原料を受け入れること");
            helper.assertTrue(rackEp.insert(level, Direction.DOWN, new ItemStack(PrimitiveContent.item("green_pot"), 1), false).getCount() == 1,
                    "drying_rack 下面からの搬入は拒否されること");
            helper.assertTrue(rackEp.extract(level, Direction.DOWN, 64, false).isEmpty(),
                    "drying_rack 下面は未乾燥原料を抜き取らないこと");

            // 5. compost_bin: 残渣2個投入＋給水→熟成→完成堆肥のextract(UP)拒否＆extract(DOWN)成功
            var compostEp = LogisticsEndpoint.Registry.find(level, compostPos, Direction.UP).orElseThrow();
            helper.assertTrue(compostEp.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 1), false).getCount() == 1,
                    "compost_bin は作物残渣以外を拒否すること");
            ItemStack residueLeft = compostEp.insert(level, Direction.NORTH, new ItemStack(coreItem("crop_residue"), 3), false);
            helper.assertTrue(residueLeft.getCount() == 1, "compost_bin は2束まで受け入れ3束目を残余として返すこと");
            helper.assertTrue(compostEp.extract(level, Direction.DOWN, 64, false).isEmpty(),
                    "compost_bin は未熟成の残渣を抜き取らないこと");
            var compostBe = (WaterTankOwner) level.getBlockEntity(compostPos);
            compostBe.waterTank().fill(player, AshenFrontierCore.id("clean_water"), 0.5);
            advanceGameTime(level, 24000L * 5);
            compostBe.getClass().getMethod("work").invoke(compostBe);
            helper.assertTrue(compostEp.extract(level, Direction.UP, 64, false).isEmpty(),
                    "compost_bin 完成品があっても上面 extract は拒否されること");
            ItemStack compostOut = compostEp.extract(level, Direction.DOWN, 64, false);
            helper.assertTrue(compostOut.is(coreItem("compost")) && compostOut.getCount() == 1,
                    "compost_bin 熟成完了後に下面から完成堆肥を抽出できること");

            // 5b. hearth / drying_rack / fuel_still で完成品があるときの extract(UP) 拒否＆extract(DOWN) 成功
            var hearthBe = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            var hearthTag = hearthBe.saveWithFullMetadata(level.registryAccess());
            hearthTag.putBoolean("lit", true);
            hearthTag.putDouble("temperature_k", 1050.0);
            hearthTag.putDouble("fuel_j", 120_000_000.0);
            hearthTag.putString("fuel_profile", "ashen_frontier:dry_wood");
            hearthTag.putDouble("heating_value", 16_000_000.0);
            hearthTag.putLong("last_tick", level.getGameTime());
            hearthBe.loadWithComponents(hearthTag, level.registryAccess());
            level.addNewPlayer(player);
            rightClick(level, player, hearthPos, Direction.UP, ItemStack.EMPTY, false);
            rightClick(level, player, rackPos, Direction.UP, ItemStack.EMPTY, false);
            var stillBe = (FuelStillEntity) level.getBlockEntity(stillPos);
            stillBe.waterTank().fill(player, AshenFrontierCore.id("contaminated_water"), 4.0);
            var stillTag = stillBe.saveWithFullMetadata(level.registryAccess());
            stillTag.putBoolean("lit", true);
            stillTag.putDouble("fuel_j", 120_000_000.0);
            stillTag.putString("fuel_profile", "ashen_frontier:dry_wood");
            stillTag.putDouble("heating_value", 16_000_000.0);
            stillTag.putLong("last_tick", level.getGameTime());
            stillBe.loadWithComponents(stillTag, level.registryAccess());
            rightClick(level, player, stillPos, Direction.UP, ItemStack.EMPTY, false);

            for (int step = 0; step < 45; step++) {
                advanceGameTime(level, 600);
                hearthBe.work();
                ((ThermalStationEntity) level.getBlockEntity(rackPos)).work();
                stillBe.work();
            }
            // fuel_still は約9,753実秒（195,060 tick）を要するため追加で蒸留完了まで進める
            for (int step = 0; step < 32; step++) {
                advanceGameTime(level, 6000);
                stillBe.work();
            }
            helper.assertTrue(hearthEp.extract(level, Direction.UP, 64, false).isEmpty(),
                    "hearth 完成品があっても上面 extract は拒否されること");
            helper.assertTrue(hearthEp.extract(level, Direction.DOWN, 64, false).is(PrimitiveContent.item("ceramic_pot")),
                    "hearth 焼成完了後に下面から完成品 ceramic_pot を抽出できること");
            helper.assertTrue(rackEp.extract(level, Direction.UP, 64, false).isEmpty(),
                    "drying_rack 完成品があっても上面 extract は拒否されること");
            helper.assertTrue(rackEp.extract(level, Direction.DOWN, 64, false).is(PrimitiveContent.item("dried_pot")),
                    "drying_rack 乾燥完了後に下面から完成品 dried_pot を抽出できること");
            helper.assertTrue(stillEp.extract(level, Direction.UP, 64, false).isEmpty(),
                    "fuel_still 完成品があっても上面 extract は拒否されること");
            helper.assertTrue(stillEp.extract(level, Direction.DOWN, 64, false).is(PrimitiveContent.item("ceramic_pot")),
                    "fuel_still 蒸留完了後に下面から完成品 ceramic_pot を抽出できること");

            // 6. millstone / sawmill: 触媒鋸刃の誤搬入・誤抜取り防止、実右クリック装着、完成品抽出＆UP拒否
            var millBe = (RotaryProcessorBlockEntity) level.getBlockEntity(millPos);
            millBe.recordOperator(player);
            var millEp = LogisticsEndpoint.Registry.find(level, millPos, Direction.UP).orElseThrow();
            helper.assertTrue(millEp.insert(level, Direction.UP, new ItemStack(coreItem("barley_grain"), 10), false).isEmpty(),
                    "millstone 上面は原料を受け入れること");
            helper.assertTrue(millEp.extract(level, Direction.DOWN, 64, false).isEmpty(),
                    "millstone 下面は未加工大麦を抜き取らないこと");

            ItemStack blade = new ItemStack(KineticsContent.item("flint_saw_blade"), 1);
            blade.set(ItemProperties.WEAR, ItemProperties.Wear.of(0, 128));
            rightClick(level, player, sawPos, Direction.UP, blade, false);
            var sawBe = (RotaryProcessorBlockEntity) level.getBlockEntity(sawPos);
            helper.assertTrue(sawBe.station().tool().is(KineticsContent.item("flint_saw_blade")),
                    "実右クリックで sawmill へ火打石の鋸刃を装着できること");
            var sawEp = LogisticsEndpoint.Registry.find(level, sawPos, Direction.UP).orElseThrow();
            helper.assertTrue(sawEp.insert(level, Direction.UP, new ItemStack(KineticsContent.item("flint_saw_blade"), 1), false).getCount() == 1,
                    "sawmill 自動搬入は触媒鋸刃を原料スロットへ入れないこと");
            helper.assertTrue(sawEp.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 1), false).isEmpty(),
                    "sawmill 上面は原木を受け入れること");
            helper.assertTrue(sawEp.extract(level, Direction.DOWN, 64, false).isEmpty(),
                    "sawmill 下面は未加工原木も触媒鋸刃も抜き取らないこと");

            // 7. damaged_sawmill: 実右クリック修復、Shift+右クリック隣接設置素通し、非プレイヤー撤去後始末
            helper.assertTrue(LogisticsEndpoint.Registry.find(level, relicSawPos, Direction.UP).isEmpty(),
                    "未修復 damaged_sawmill には搬送窓口が開かないこと");
            var relicEntity = (RelicEquipmentEntity) level.getBlockEntity(relicSawPos);
            DamagedSawmillHandler.interact(level, relicEntity, player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("gear"), 1));
            DamagedSawmillHandler.interact(level, relicEntity, player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(KineticsContent.item("timber_board"), 4));
            DamagedSawmillHandler.interact(level, relicEntity, player, InteractionHand.MAIN_HAND, Direction.UP);
            ItemStack dryCord = new ItemStack(PrimitiveContent.item("cordage"), 2);
            dryCord.set(NatureProperties.MOISTURE.get(), 0.0);
            player.setItemInHand(InteractionHand.MAIN_HAND, dryCord);
            DamagedSawmillHandler.interact(level, relicEntity, player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(false);
            ItemStack mallet = new ItemStack(KineticsContent.item("wooden_mallet"), 1);
            mallet.set(ItemProperties.WEAR, ItemProperties.Wear.of(0, 96));
            player.setItemInHand(InteractionHand.MAIN_HAND, mallet);
            DamagedSawmillHandler.interact(level, relicEntity, player, InteractionHand.MAIN_HAND, Direction.UP);
            helper.assertTrue(DamagedSawmillHandler.isRepaired(relicEntity), "damaged_sawmill の修復が完了すること");

            // Shift+右クリックでブロックアイテム（軸等）を隣接設置できること（イベントをキャンセルしない）
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(KineticsContent.item("wooden_shaft"), 1));
            var placeEvent = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, relicSawPos,
                    new BlockHitResult(Vec3.atCenterOf(relicSawPos), Direction.NORTH, relicSawPos, false));
            NeoForge.EVENT_BUS.post(placeEvent);
            player.setShiftKeyDown(false);
            helper.assertTrue(!placeEvent.isCanceled(),
                    "damaged_sawmill への Shift+右クリックで軸などのブロック隣接設置が阻害されないこと");

            var relicEp = LogisticsEndpoint.Registry.find(level, relicSawPos, Direction.UP).orElseThrow();
            helper.assertTrue(relicEp.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 1), false).isEmpty(),
                    "修復済み damaged_sawmill 上面は原木を受け入れること");
            helper.assertTrue(relicEp.insert(level, Direction.DOWN, new ItemStack(Items.OAK_LOG, 1), false).getCount() == 1,
                    "修復済み damaged_sawmill 下面からの搬入は拒否されること");
            helper.assertTrue(relicEp.extract(level, Direction.DOWN, 64, false).isEmpty(),
                    "修復済み damaged_sawmill 下面は未加工原木を抜き取らないこと");

            // millstone / sawmill / damaged_sawmill に風車で実加工させて完成品の extract(UP) 拒否＆extract(DOWN) 成功を確認
            for (BlockPos mPos : List.of(millPos, sawPos, relicSawPos)) {
                BlockPos windPos = mPos.north(2);
                BlockPos sPos = mPos.north();
                level.setBlock(sPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                        .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
                level.setBlock(windPos, KineticsContent.WINDMILL.get().defaultBlockState()
                        .setValue(WindmillBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            }
            // 風あり環境で一括駆動
            Consumer<EnvironmentQuery> windEnv = q -> {
                if (q.level() == level) {
                    q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, 298.15,
                            101_325.0, 0.45, 0.0, 0.0, Optional.empty(), false, true, 0.0, 7.0));
                }
            };
            NeoForge.EVENT_BUS.unregister(env);
            NeoForge.EVENT_BUS.addListener(windEnv);
            try {
                for (BlockPos mPos : List.of(millPos, sawPos, relicSawPos)) {
                    ((WindmillBlockEntity) level.getBlockEntity(mPos.north(2))).evaluateNow(level);
                }
                KineticNetworkManager.get(level).flushNow();
                for (int t = 1; t <= 1600; t++) {
                    advanceGameTime(level, 1);
                    NeoForge.EVENT_BUS.post(new LevelTickEvent.Post(() -> true, level));
                }
                helper.assertTrue(millEp.extract(level, Direction.UP, 64, false).isEmpty(),
                        "millstone 完成品があっても上面 extract は拒否されること");
                helper.assertTrue(millEp.extract(level, Direction.DOWN, 64, false).is(coreItem("grain_meal")),
                        "millstone 製粉完了後に下面から grain_meal を抽出できること");
                helper.assertTrue(sawEp.extract(level, Direction.UP, 64, false).isEmpty(),
                        "sawmill 完成品があっても上面 extract は拒否されること");
                helper.assertTrue(sawEp.extract(level, Direction.DOWN, 64, false).is(KineticsContent.item("timber_board")),
                        "sawmill 製材完了後に下面から timber_board を抽出できること");
                helper.assertTrue(relicEp.extract(level, Direction.UP, 64, false).isEmpty(),
                        "damaged_sawmill 完成品があっても上面 extract は拒否されること");
                helper.assertTrue(relicEp.extract(level, Direction.DOWN, 64, false).is(KineticsContent.item("timber_board")),
                        "damaged_sawmill 製材完了後に下面から timber_board を抽出できること");

                // 非プレイヤー撤去（爆発・setBlock相当）で残存収納物がドロップし動力網負荷も後始末されること
                relicEp.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 1), false);
                level.setBlock(relicSawPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                var dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(relicSawPos).inflate(1.5));
                helper.assertTrue(dropped.stream().anyMatch(e -> e.getItem().is(Items.OAK_LOG)),
                        "修復済み damaged_sawmill の非プレイヤー撤去時に収納原木がドロップすること");
            } finally {
                NeoForge.EVENT_BUS.unregister(windEnv);
            }

            helper.succeed();
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        } finally {
            NeoForge.EVENT_BUS.unregister(env);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierLogistics.MOD_ID, batch = "m5_integration", timeoutTicks = 200)
    public static void sawmillToSorterToHearthFuelEndToEndLine(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        bindSurfaceWater(level);
        clearWaterAccess();

        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos wheelPos = origin.offset(1, 3, 1);
        BlockPos lowerWater = wheelPos.below();
        BlockPos dropWater = wheelPos.east();
        BlockPos largeGearPos = wheelPos.south();
        BlockPos smallGearTop = largeGearPos.east();
        BlockPos smallGearMid = smallGearTop.below();
        BlockPos smallGearBot = smallGearMid.below();
        BlockPos sawShaft = smallGearTop.south();
        BlockPos sawPos = sawShaft.south();
        BlockPos inputChutePos = sawPos.above();
        BlockPos inputCratePos = inputChutePos.above();
        BlockPos outChutePos = sawPos.below();
        BlockPos belt0Pos = outChutePos.below();
        BlockPos belt1Pos = belt0Pos.east();
        BlockPos beltShaftPos = belt0Pos.north();
        BlockPos sorterPos = belt1Pos.east();
        BlockPos hearthPos = sorterPos.north();
        BlockPos boardCratePos = sorterPos.east();

        ServerPlayer player = unlockedPlayer(level, hearthPos);
        level.addNewPlayer(player);

        double[] combustionEnergyJ = {0.0};
        Consumer<CombustionEvent> combustionListener = e -> {
            if (e.level() == level && e.position().equals(hearthPos)) {
                combustionEnergyJ[0] += e.energyJoules();
            }
        };
        Consumer<EnvironmentQuery> env = q -> {
            if (q.level() == level) {
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, 293.15,
                        101_325.0, 0.5, 0.0, 0.0, Optional.empty(), true, true));
            }
        };
        NeoForge.EVENT_BUS.addListener(env);
        NeoForge.EVENT_BUS.addListener(combustionListener);

        try {
            // 水車（段差モード）＋ 1:2増速歯車列 ＋ 製材機 ＋ ベルト駆動分岐
            BlockState rawWater = NatureContent.fluids().get("raw_water").block().get().defaultBlockState();
            level.setBlock(lowerWater, rawWater, Block.UPDATE_ALL);
            level.setBlock(dropWater, rawWater, Block.UPDATE_ALL);
            putWaterAccess(lowerWater);
            putWaterAccess(dropWater);

            level.setBlock(wheelPos, KineticsContent.WATERWHEEL.get().defaultBlockState()
                    .setValue(WaterwheelBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            level.setBlock(largeGearPos, KineticsContent.LARGE_WOODEN_GEAR.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(smallGearTop, KineticsContent.SMALL_WOODEN_GEAR.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(smallGearMid, KineticsContent.SMALL_WOODEN_GEAR.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(smallGearBot, KineticsContent.SMALL_WOODEN_GEAR.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(sawShaft, KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(beltShaftPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

            // 製材機・原料箱・シュート・コンベア・仕分け器・炉・製品箱
            level.setBlock(sawPos, KineticsContent.SAWMILL.get().defaultBlockState()
                    .setValue(RotaryProcessorBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            level.setBlock(inputChutePos, LogisticsContent.WOODEN_CHUTE.get().defaultBlockState()
                    .setValue(WoodenChuteBlock.OUTLET, Direction.DOWN), Block.UPDATE_ALL);
            level.setBlock(inputCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(outChutePos, LogisticsContent.WOODEN_CHUTE.get().defaultBlockState()
                    .setValue(WoodenChuteBlock.OUTLET, Direction.DOWN), Block.UPDATE_ALL);
            level.setBlock(belt0Pos, LogisticsContent.BELT_CONVEYOR.get().defaultBlockState()
                    .setValue(BeltConveyorBlock.FACING, Direction.EAST)
                    .setValue(BeltConveyorBlock.SLOPE, BeltSlope.FLAT), Block.UPDATE_ALL);
            level.setBlock(belt1Pos, LogisticsContent.BELT_CONVEYOR.get().defaultBlockState()
                    .setValue(BeltConveyorBlock.FACING, Direction.EAST)
                    .setValue(BeltConveyorBlock.SLOPE, BeltSlope.FLAT), Block.UPDATE_ALL);
            level.setBlock(sorterPos, LogisticsContent.MECHANICAL_SORTER.get().defaultBlockState()
                    .setValue(MechanicalSorterBlock.FACING, Direction.EAST)
                    .setValue(MechanicalSorterBlock.BRANCH_LEFT, true), Block.UPDATE_ALL);
            level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(boardCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);

            // 製材機へ実右クリックで鋸刃装着・運転者記録
            ItemStack blade = new ItemStack(KineticsContent.item("flint_saw_blade"), 1);
            blade.set(ItemProperties.WEAR, ItemProperties.Wear.of(0, 128));
            rightClick(level, player, sawPos, Direction.UP, blade, false);

            // 仕分け器へ実右クリックで tinder を見本登録（分岐出口 NORTH → hearth 側面、本線 EAST → boardCrate）
            rightClick(level, player, sorterPos, Direction.UP, new ItemStack(PrimitiveContent.item("tinder"), 1), false);
            var sorterBe = (MechanicalSorterBlockEntity) level.getBlockEntity(sorterPos);
            helper.assertTrue(sorterBe.sample().is(PrimitiveContent.item("tinder")),
                    "仕分け器の見本が tinder に設定されること");

            // 炉を着火状態にして運転開始（初期燃料 10 MJ = 約83秒分を入れ、製材1個目から届く tinder を継続燃焼させる）
            var hearthBe = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            CompoundTag hearthTag = hearthBe.saveWithFullMetadata(level.registryAccess());
            hearthTag.putBoolean("lit", true);
            hearthTag.putDouble("temperature_k", 1000.0);
            hearthTag.putDouble("fuel_j", 10_000_000.0);
            hearthTag.putString("fuel_profile", "ashen_frontier:dry_wood");
            hearthTag.putDouble("heating_value", 16_000_000.0);
            hearthTag.putLong("last_tick", level.getGameTime());
            hearthBe.loadWithComponents(hearthTag, level.registryAccess());
            rightClick(level, player, hearthPos, Direction.UP, ItemStack.EMPTY, false);

            // 原料箱へ原木2個を投入
            var inputCrate = (WoodenCrateBlockEntity) level.getBlockEntity(inputCratePos);
            inputCrate.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 2), false);

            // 水車評価・動力網確定
            var wheelBe = (WaterwheelBlockEntity) level.getBlockEntity(wheelPos);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();

            var sawBe = (RotaryProcessorBlockEntity) level.getBlockEntity(sawPos);
            helper.assertTrue(Math.abs(sawBe.omegaRadS()) >= 2.0,
                    "1:2増速水車で製材機が稼働角速度へ達すること: omega=" + sawBe.omegaRadS());

            // 3200 tick（160 REAL秒）シミュレーション：投入→製材2回（16,000 J）→コンベア→仕分け→hearth燃料供給＆燃焼＋timber_board収納
            var inputChute = (WoodenChuteBlockEntity) level.getBlockEntity(inputChutePos);
            var outChute = (WoodenChuteBlockEntity) level.getBlockEntity(outChutePos);
            var belt0 = (BeltConveyorBlockEntity) level.getBlockEntity(belt0Pos);

            for (int t = 1; t <= 3200; t++) {
                advanceGameTime(level, 1);
                NeoForge.EVENT_BUS.post(new LevelTickEvent.Post(() -> true, level));
                if (t % 20 == 0) {
                    inputChute.onScheduledTick(level);
                    outChute.onScheduledTick(level);
                    sorterBe.onScheduledTick(level);
                    hearthBe.work();
                }
                if (t % 10 == 0) {
                    belt0.onScheduledTick(level);
                }
            }

            var boardCrate = (WoodenCrateBlockEntity) level.getBlockEntity(boardCratePos);
            int boards = countItemInCrate(boardCrate, KineticsContent.item("timber_board"));
            helper.assertTrue(boards == 4, "原木2個から整材板4枚が本線箱へ自動収納されること: actual=" + boards);
            helper.assertTrue(countItemInCrate(boardCrate, PrimitiveContent.item("tinder")) == 0,
                    "副産物 tinder が本線箱へ混入しないこと");
            helper.assertTrue(combustionEnergyJ[0] > 10_000_000.0,
                    "分岐供給された tinder が hearth 燃料スロットで実際に燃焼消費されること: J=" + combustionEnergyJ[0]);

            // ItemEntity が一切このライン上から吐き出されていないこと
            AABB lineBox = new AABB(
                    belt0Pos.getX() - 1, belt0Pos.getY() - 1, hearthPos.getZ() - 1,
                    boardCratePos.getX() + 2, inputCratePos.getY() + 2, boardCratePos.getZ() + 2);
            var entities = level.getEntitiesOfClass(ItemEntity.class, lineBox);
            helper.assertTrue(entities.isEmpty(), "一貫ライン稼働中に ItemEntity が生成されないこと: " + entities);

            helper.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(env);
            NeoForge.EVENT_BUS.unregister(combustionListener);
            clearWaterAccess();
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierLogistics.MOD_ID, batch = "m5_integration", timeoutTicks = 200)
    public static void millstoneFoodAgingAndSoybeanToCompostEndToEndLine(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(4, 12, 4));
        BlockPos windmillPos = origin;
        BlockPos shaftPos = windmillPos.south();
        BlockPos millPos = shaftPos.south();
        BlockPos outChutePos = millPos.below();
        BlockPos sorterPos = outChutePos.below();
        BlockPos compostPos = sorterPos.east(); // FACING=SOUTH, BRANCH_RIGHT=false -> branch=EAST, main=SOUTH
        BlockPos productCratePos = sorterPos.south();
        BlockPos compostOutChutePos = compostPos.below();
        BlockPos compostCratePos = compostOutChutePos.below();
        BlockPos rackPos = origin.east(4);

        ServerPlayer player = unlockedPlayer(level, millPos);
        Consumer<EnvironmentQuery> env = q -> {
            if (q.level() == level) {
                boolean covered = !q.position().equals(windmillPos);
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, 298.15,
                        101_325.0, 0.45, 0.0, 0.0, Optional.empty(), covered, true, 0.0, 6.0));
            }
        };
        NeoForge.EVENT_BUS.addListener(env);

        try {
            level.setBlock(windmillPos, KineticsContent.WINDMILL.get().defaultBlockState()
                    .setValue(WindmillBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            level.setBlock(shaftPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(millPos, KineticsContent.MILLSTONE.get().defaultBlockState()
                    .setValue(RotaryProcessorBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            level.setBlock(outChutePos, LogisticsContent.WOODEN_CHUTE.get().defaultBlockState()
                    .setValue(WoodenChuteBlock.OUTLET, Direction.DOWN), Block.UPDATE_ALL);
            level.setBlock(sorterPos, LogisticsContent.MECHANICAL_SORTER.get().defaultBlockState()
                    .setValue(MechanicalSorterBlock.FACING, Direction.SOUTH)
                    .setValue(MechanicalSorterBlock.BRANCH_LEFT, true), Block.UPDATE_ALL);
            level.setBlock(compostPos, coreBlock("compost_bin").defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(productCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(compostOutChutePos, LogisticsContent.WOODEN_CHUTE.get().defaultBlockState()
                    .setValue(WoodenChuteBlock.OUTLET, Direction.DOWN), Block.UPDATE_ALL);
            level.setBlock(compostCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(rackPos, PrimitiveContent.DRYING_RACK.get().defaultBlockState(), Block.UPDATE_ALL);

            var millBe = (RotaryProcessorBlockEntity) level.getBlockEntity(millPos);
            millBe.recordOperator(player);

            // 仕分け器の見本を crop_residue に設定（分岐 EAST → compost_bin、本線 SOUTH → productCrate）
            rightClick(level, player, sorterPos, Direction.UP, new ItemStack(coreItem("crop_residue"), 1), false);

            // 堆肥槽へ清浄水 0.5 kg を供給
            var compostBe = (WaterTankOwner) level.getBlockEntity(compostPos);
            compostBe.waterTank().fill(player, AshenFrontierCore.id("clean_water"), 0.5);

            // 風車評価・動力網構築
            var windBe = (WindmillBlockEntity) level.getBlockEntity(windmillPos);
            windBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(Math.abs(millBe.omegaRadS()) >= 1.0,
                    "帆布風車で石臼が稼働角速度へ達すること: omega=" + millBe.omegaRadS());

            var outChute = (WoodenChuteBlockEntity) level.getBlockEntity(outChutePos);
            var sorterBe = (MechanicalSorterBlockEntity) level.getBlockEntity(sorterPos);
            var compostOutChute = (WoodenChuteBlockEntity) level.getBlockEntity(compostOutChutePos);
            var productCrate = (WoodenCrateBlockEntity) level.getBlockEntity(productCratePos);

            // --- Part A: 大麦 → 石臼製粉 → grain_meal 自動搬出時の StationFoodAging 整合 & simulate一致検証 ---
            long t0 = level.getGameTime();
            ItemStack staleBarley = new ItemStack(coreItem("barley_grain"), 1);
            staleBarley.set(ItemProperties.ROT, new ItemProperties.Rot(Math.max(0L, t0 - 200), Math.max(0L, t0 - 100), 0.0));
            if (t0 >= 100) {
                helper.assertTrue(millBe.insert(level, Direction.UP, staleBarley, true).getCount() == 1
                                && millBe.insert(level, Direction.UP, staleBarley, false).getCount() == 1,
                        "未確定の古い ROT 食品は simulate=true/false の両方で拒否されること");
            }
            ItemStack barley = new ItemStack(coreItem("barley_grain"), 10);
            barley.set(ItemProperties.ROT, new ItemProperties.Rot(t0, t0, 0.0));
            helper.assertTrue(millBe.insert(level, Direction.UP, barley, true).isEmpty(),
                    "現在時刻確定済み大麦は simulate=true で受入可と判定されること");
            helper.assertTrue(millBe.insert(level, Direction.UP, barley, false).isEmpty(),
                    "ROT付き大麦を石臼へ自動搬入できること");

            for (int t = 1; t <= 1600; t++) {
                advanceGameTime(level, 1);
                NeoForge.EVENT_BUS.post(new LevelTickEvent.Post(() -> true, level));
                if (t % 20 == 0) {
                    outChute.onScheduledTick(level);
                    sorterBe.onScheduledTick(level);
                }
            }

            ItemStack meal = productCrate.extract(level, Direction.DOWN, 1, false);
            helper.assertTrue(meal.is(coreItem("grain_meal")),
                    "大麦から製粉された grain_meal が本線箱へ自動搬出されること: actual=" + meal);
            var rot1 = meal.get(ItemProperties.ROT);
            helper.assertTrue(rot1 != null && rot1.referenceSeconds() > 0.0 && rot1.lastCalculatedAt() == level.getGameTime(),
                    "搬出された grain_meal の腐敗進行が巻き戻らず現在時刻で確定していること: rot=" + rot1);

            // さらに別設備（drying_rack）へ搬入→時間経過→実回収で非減少・二重加算なしを確認
            var rackBe = (ThermalStationEntity) level.getBlockEntity(rackPos);
            helper.assertTrue(rackBe.insert(level, Direction.UP, meal, true).isEmpty(),
                    "grain_meal の乾燥棚 simulate=true 搬入判定が通ること");
            helper.assertTrue(rackBe.insert(level, Direction.UP, meal, false).isEmpty(),
                    "grain_meal を乾燥棚へ搬入できること");
            advanceGameTime(level, 400);
            helper.assertTrue(rackBe.extract(level, Direction.DOWN, 1, false).isEmpty(),
                    "乾燥棚の未完了入力スロットは extract で抜き取られないこと");
            // プレイヤーが Shift+側面右クリックで回収したとき、腐敗進行が rot1 より非減少で現在時刻に確定すること
            player.getInventory().clearContent();
            rightClick(level, player, rackPos, Direction.NORTH, ItemStack.EMPTY, true);
            ItemStack recoveredMeal = ItemStack.EMPTY;
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack s = player.getInventory().getItem(i);
                if (s.is(coreItem("grain_meal"))) { recoveredMeal = s; break; }
            }
            helper.assertTrue(!recoveredMeal.isEmpty(), "乾燥棚から grain_meal を回収できること");
            var rot2 = recoveredMeal.get(ItemProperties.ROT);
            helper.assertTrue(rot2 != null && rot2.referenceSeconds() >= rot1.referenceSeconds()
                            && rot2.lastCalculatedAt() == level.getGameTime(),
                    "乾燥棚滞在後の腐敗進行 ρ が非減少かつ現在時刻に確定していること: rot1=" + rot1 + " rot2=" + rot2);

            // --- Part B: 大豆48個（2バッチ） → 石臼搾油 → plant_oil と crop_residue 自動分離 → compost_bin 投入＆熟成＆搬出 ---
            helper.assertTrue(millBe.insert(level, Direction.UP, new ItemStack(coreItem("soybean"), 48), false).isEmpty(),
                    "大豆48個を石臼へ自動搬入できること");

            for (int t = 1; t <= 6000; t++) {
                advanceGameTime(level, 1);
                NeoForge.EVENT_BUS.post(new LevelTickEvent.Post(() -> true, level));
                if (t % 20 == 0) {
                    outChute.onScheduledTick(level);
                    sorterBe.onScheduledTick(level);
                }
            }

            int oilCount = countItemInCrate(productCrate, KineticsContent.item("plant_oil"));
            helper.assertTrue(oilCount == 2, "大豆48個から植物潤滑油2個が本線箱へ分離収納されること: actual=" + oilCount);
            helper.assertTrue(countItemInCrate(productCrate, coreItem("crop_residue")) == 0,
                    "作物残渣が本線箱へ混入せず堆肥槽へ分岐されること");

            // 堆肥槽が自動で熟成を完了し、完成堆肥が直下シュート経由で堆肥回収箱へ届くこと
            advanceGameTime(level, 24000L * 5);
            compostBe.getClass().getMethod("work").invoke(compostBe);
            compostOutChute.onScheduledTick(level);
            compostOutChute.onScheduledTick(level);
            var compostCrate = (WoodenCrateBlockEntity) level.getBlockEntity(compostCratePos);
            int compostCount = countItemInCrate(compostCrate, coreItem("compost"));
            helper.assertTrue(compostCount == 1, "堆肥槽で完成した堆肥1個が下流箱へ自動搬出されること: actual=" + compostCount);

            helper.succeed();
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        } finally {
            NeoForge.EVENT_BUS.unregister(env);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierLogistics.MOD_ID, batch = "m5_integration")
    public static void chunkUnloadAndSaveReloadPreservesMassWaterAndKinetics(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        bindSurfaceWater(level);
        clearWaterAccess();

        BlockPos origin = helper.absolutePos(new BlockPos(3, 4, 3));
        BlockPos wheelPos = origin;
        BlockPos waterPos = wheelPos.below();
        BlockPos shaftPos = wheelPos.south();
        BlockPos pumpPos = shaftPos.south();
        BlockPos pumpWaterPos = pumpPos.below();
        BlockPos cratePos = origin.east(2);
        BlockPos beltPos = cratePos.east();
        BlockPos hearthPos = beltPos.east();

        ServerPlayer player = unlockedPlayer(level, origin);
        Consumer<EnvironmentQuery> env = q -> {
            if (q.level() == level) {
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, 293.15,
                        101_325.0, 0.5, 0.0, 0.0, Optional.empty(), true, true));
            }
        };
        NeoForge.EVENT_BUS.addListener(env);

        try {
            BlockState rawWater = NatureContent.fluids().get("raw_water").block().get().defaultBlockState();
            level.setBlock(waterPos, rawWater, Block.UPDATE_ALL);
            level.setBlock(pumpWaterPos, rawWater, Block.UPDATE_ALL);
            putWaterAccess(waterPos);
            putWaterAccess(pumpWaterPos);

            level.setBlock(wheelPos, KineticsContent.WATERWHEEL.get().defaultBlockState()
                    .setValue(WaterwheelBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            level.setBlock(shaftPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                    .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(pumpPos, KineticsContent.MECHANICAL_PUMP.get().defaultBlockState()
                    .setValue(MechanicalPumpBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            level.setBlock(cratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(beltPos, LogisticsContent.BELT_CONVEYOR.get().defaultBlockState()
                    .setValue(BeltConveyorBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
            level.setBlock(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState(), Block.UPDATE_ALL);

            var wheelBe = (WaterwheelBlockEntity) level.getBlockEntity(wheelPos);
            var pumpBe = (MechanicalPumpBlockEntity) level.getBlockEntity(pumpPos);
            var crateBe = (WoodenCrateBlockEntity) level.getBlockEntity(cratePos);
            var beltBe = (BeltConveyorBlockEntity) level.getBlockEntity(beltPos);
            var hearthBe = (ThermalStationEntity) level.getBlockEntity(hearthPos);

            crateBe.insert(level, Direction.UP, new ItemStack(KineticsContent.item("timber_board"), 10), false);
            beltBe.insert(level, Direction.UP, new ItemStack(PrimitiveContent.item("tinder"), 4), false);
            hearthBe.insert(level, Direction.NORTH, new ItemStack(PrimitiveContent.item("tinder"), 5), false);
            hearthBe.waterTank().fill(player, AshenFrontierCore.id("clean_water"), 2.0);

            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            // 動力ポンプを実際に稼働させて WaterSources 台帳から採水する
            long riverBeforePump = WaterSources.remainingMg(level, RIVER).orElseThrow();
            for (int t = 1; t <= 120; t++) {
                advanceGameTime(level, 1);
                NeoForge.EVENT_BUS.post(new LevelTickEvent.Post(() -> true, level));
            }
            long pumpedMg = WaterMass.fromKg(pumpBe.waterTank().contents().massKg());
            long riverAfterPump = WaterSources.remainingMg(level, RIVER).orElseThrow();
            helper.assertTrue(pumpedMg > 0 && riverAfterPump == riverBeforePump - pumpedMg,
                    "動力ポンプが WaterSources 台帳から原子的に採水していること: pumped=" + pumpedMg);

            double omegaBefore = wheelBe.omegaRadS();
            helper.assertTrue(Math.abs(omegaBefore) > 0.5, "保存前に水車動力網が回転していること");

            double massBefore = crateBe.inventory().totalMassKg()
                    + itemMassKg(beltBe.item())
                    + itemMassKg(hearthBe.fuel());
            long waterMgBefore = WaterMass.fromKg(hearthBe.waterTank().contents().massKg())
                    + WaterMass.fromKg(pumpBe.waterTank().contents().massKg())
                    + riverAfterPump;

            // NBT 保存 + チャンクアンロード/リロード相当の実BE復元（水車含む全BEを新規loadStaticで復元）
            var reg = level.registryAccess();
            CompoundTag wheelTag = wheelBe.saveWithFullMetadata(reg);
            CompoundTag crateTag = crateBe.saveWithFullMetadata(reg);
            CompoundTag beltTag = beltBe.saveWithFullMetadata(reg);
            CompoundTag hearthTag = hearthBe.saveWithFullMetadata(reg);
            CompoundTag pumpTag = pumpBe.saveWithFullMetadata(reg);

            ChunkPos chunkPos = new ChunkPos(wheelPos);
            var chunk = level.getChunk(chunkPos.x, chunkPos.z);
            NeoForge.EVENT_BUS.post(new ChunkEvent.Unload(chunk));

            var wheelLoaded = (WaterwheelBlockEntity) BlockEntity.loadStatic(wheelPos, wheelBe.getBlockState(), wheelTag, reg);
            var crateLoaded = (WoodenCrateBlockEntity) BlockEntity.loadStatic(cratePos, crateBe.getBlockState(), crateTag, reg);
            var beltLoaded = (BeltConveyorBlockEntity) BlockEntity.loadStatic(beltPos, beltBe.getBlockState(), beltTag, reg);
            var hearthLoaded = (ThermalStationEntity) BlockEntity.loadStatic(hearthPos, hearthBe.getBlockState(), hearthTag, reg);
            var pumpLoaded = (MechanicalPumpBlockEntity) BlockEntity.loadStatic(pumpPos, pumpBe.getBlockState(), pumpTag, reg);
            level.setBlockEntity(wheelLoaded);
            level.setBlockEntity(crateLoaded);
            level.setBlockEntity(beltLoaded);
            level.setBlockEntity(hearthLoaded);
            level.setBlockEntity(pumpLoaded);
            wheelLoaded.onLoad();
            crateLoaded.onLoad();
            beltLoaded.onLoad();
            hearthLoaded.onLoad();
            pumpLoaded.onLoad();

            NeoForge.EVENT_BUS.post(new ChunkEvent.Load(chunk, false));
            wheelLoaded.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();

            double massAfter = crateLoaded.inventory().totalMassKg()
                    + itemMassKg(beltLoaded.item())
                    + itemMassKg(hearthLoaded.fuel());
            long riverAfterReload = WaterSources.remainingMg(level, RIVER).orElseThrow();
            long waterMgAfter = WaterMass.fromKg(hearthLoaded.waterTank().contents().massKg())
                    + WaterMass.fromKg(pumpLoaded.waterTank().contents().massKg())
                    + riverAfterReload;

            helper.assertTrue(Math.abs(massBefore - massAfter) < 1e-9,
                    "保存・再読込前後で総質量（炉燃料実スタック含む）が完全一致すること: before=" + massBefore + " after=" + massAfter);
            helper.assertTrue(waterMgBefore == waterMgAfter,
                    "保存・再読込前後で水槽＋水源台帳の総水量が完全一致すること: before=" + waterMgBefore + " after=" + waterMgAfter);
            helper.assertTrue(Math.abs(wheelLoaded.omegaRadS() - omegaBefore) < 1e-6,
                    "チャンク再読込・BE復元後に動力網の角速度が完全復元されること: before=" + omegaBefore + " after=" + wheelLoaded.omegaRadS());

            helper.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(env);
            clearWaterAccess();
        }
    }
}
