package io.github.rs0325.ashenfrontier.primitive;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.CombustionEvent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder(AshenFrontierPrimitive.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WaterSupplyGameTests {
    private record Site(ServerLevel level, BlockPos position) {}
    private record Env(long day, double tempK, double pressurePa, double rainKgM2, double solarJM2,
                       Optional<ResourceLocation> rainQuality, boolean covered, boolean ventilated) {}

    private static final Map<Site, Env> CLIMATE = new HashMap<>();
    private static final Map<Site, List<CombustionEvent>> EMISSIONS = new HashMap<>();
    private static boolean registered;

    @GameTest(template = "pottery_empty", templateNamespace = AshenFrontierPrimitive.MOD_ID, batch = "water_supply")
    public static void twoPumpsShareSingleAquiferBudgetAndRecoverAfterRecharge(GameTestHelper h) {
        var p1 = player(h, "pump_a");
        var p2 = player(h, "pump_b");
        long before = h.getLevel().getGameTime();
        try {
            unlockWaterSupply(p1);
            unlockWaterSupply(p2);
            BlockPos pumpA = h.absolutePos(new BlockPos(2, 3, 2));
            BlockPos pumpB = h.absolutePos(new BlockPos(4, 3, 2));
            BlockPos aqA = pumpA.below();
            BlockPos aqB = pumpB.below();
            h.getLevel().setBlockAndUpdate(pumpA, PrimitiveContent.HAND_PUMP.get().defaultBlockState());
            h.getLevel().setBlockAndUpdate(pumpB, PrimitiveContent.HAND_PUMP.get().defaultBlockState());
            h.getLevel().setBlockAndUpdate(aqA, Blocks.GRAVEL.defaultBlockState());
            h.getLevel().setBlockAndUpdate(aqB, Blocks.GRAVEL.defaultBlockState());
            var key = WaterTransferGameTests.aquiferFixture(h.getLevel(), "shared",
                    Map.of(aqA, aqA.getY(), aqB, aqB.getY()));
            setEnv(h.getLevel(), pumpA, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), false, true));
            setEnv(h.getLevel(), pumpB, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), false, true));
            var beA = (HandPumpEntity) h.getLevel().getBlockEntity(pumpA);
            var beB = (HandPumpEntity) h.getLevel().getBlockEntity(pumpB);
            move(p1, pumpA);
            move(p2, pumpB);
            beA.interact(p1, InteractionHand.MAIN_HAND);
            beB.interact(p2, InteractionHand.MAIN_HAND);
            advance(h, 200);
            beA.work();
            beB.work();
            long total = WaterMass.fromKg(beA.waterTank().contents().massKg())
                    + WaterMass.fromKg(beB.waterTank().contents().massKg());
            check(total == 1_500_000L, "同一帯水層2ポンプ同時採水で残量1.5 kgを超過しない: " + total);
            check(WaterTransfers.inspect(h.getLevel(), aqA, WaterSourceKey.Kind.AQUIFER).remainingMg().orElseThrow() == 0,
                    "帯水層が枯渇する");

            // 枯渇時は停止する
            beA.interact(p1, InteractionHand.MAIN_HAND);
            advance(h, 200);
            beA.work();
            check(WaterMass.fromKg(beA.waterTank().contents().massKg()) == 1_000_000L, "枯渇中は追加採水しない");

            // M3涵養（WaterSources.applyRecharge）後に回復して採水可能になる
            long fromTick = WaterSources.rechargeThroughTick(h.getLevel(), key);
            long now = h.getLevel().getGameTime();
            var recharge = WaterSources.applyRecharge(h.getLevel(), key, id("raw_water"), fromTick, now, 1_000_000L);
            check(recharge.acceptedMg() == 1_000_000L, "涵養で1 kg回復");
            beA.interact(p1, InteractionHand.MAIN_HAND);
            advance(h, 200);
            beA.work();
            check(WaterMass.fromKg(beA.waterTank().contents().massKg()) == 2_000_000L, "涵養後に1 kg採水");

            // 初期サンプラー（sealed_water_container）への再補給を拒否
            var sampler = RelicProperties.container("sealed_water_container", id("clean_water"), 0.0);
            p1.setItemInHand(InteractionHand.MAIN_HAND, sampler);
            beA.interact(p1, InteractionHand.MAIN_HAND);
            check(sampler.get(RelicProperties.CONTENT_MASS) == 0.0, "初期サンプラー再補給を拒否");

            // 凍結および高吸上げ（気圧低下）で停止
            p1.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            setEnv(h.getLevel(), pumpA, new Env(24000, 273.15, 101325, 0, 0, Optional.empty(), false, true));
            beA.interact(p1, InteractionHand.MAIN_HAND);
            advance(h, 200);
            beA.work();
            check(WaterMass.fromKg(beA.waterTank().contents().massKg()) == 2_000_000L, "凍結時は揚水停止");

            // 水頭を10 m下へ設定（101325 Paの限界7.23 m超）
            WaterTransferGameTests.aquiferFixture(h.getLevel(), "deep", Map.of(aqA, pumpA.getY() - 10));
            setEnv(h.getLevel(), pumpA, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), false, true));
            beA.interact(p1, InteractionHand.MAIN_HAND);
            advance(h, 200);
            beA.work();
            check(WaterMass.fromKg(beA.waterTank().contents().massKg()) == 2_000_000L, "吸上げ限界超過時は揚水停止");
            h.succeed();
        } finally {
            WaterTransferGameTests.clearAquiferFixture(List.of(
                    h.absolutePos(new BlockPos(2, 3, 2)).below(), h.absolutePos(new BlockPos(4, 3, 2)).below()));
            cleanup(h, List.of(p1, p2), before);
        }
    }

    @GameTest(template = "pottery_empty", templateNamespace = AshenFrontierPrimitive.MOD_ID, batch = "water_supply")
    public static void damagedHandPumpRepairAndBreakPreservesStateAndWater(GameTestHelper h) {
        var player = player(h, "relic_pump");
        long before = h.getLevel().getGameTime();
        try {
            unlockWaterSupply(player);
            BlockPos pos = h.absolutePos(new BlockPos(3, 3, 3));
            BlockPos aq = pos.below();
            h.getLevel().setBlockAndUpdate(pos, RelicContent.block("damaged_hand_pump").defaultBlockState());
            h.getLevel().setBlockAndUpdate(aq, Blocks.GRAVEL.defaultBlockState());
            WaterTransferGameTests.aquiferFixture(h.getLevel(), "relic", Map.of(aq, aq.getY()));
            setEnv(h.getLevel(), pos, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), false, true));
            var relic = (RelicEquipmentEntity) h.getLevel().getBlockEntity(pos);
            move(player, pos);

            // 未修復では揚水できない
            WaterSupplyActions.interactDamagedPump(relic, player, InteractionHand.MAIN_HAND);
            check(!relic.preserveOnBreak(), "未修復状態");

            // 紐1＋繊維布1で同ID修復
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("cordage")));
            WaterSupplyActions.interactDamagedPump(relic, player, InteractionHand.MAIN_HAND);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("fiber_cloth")));
            WaterSupplyActions.interactDamagedPump(relic, player, InteractionHand.MAIN_HAND);
            check(relic.preserveOnBreak(), "同IDのまま修復完了");
            check(h.getLevel().getBlockState(pos).is(RelicContent.block("damaged_hand_pump")), "ブロックIDは変わらない");

            // 修復後に揚水できる
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            WaterSupplyActions.interactDamagedPump(relic, player, InteractionHand.MAIN_HAND);
            advance(h, 200);
            HandPumpLogic.work(relic);
            check(WaterMass.fromKg(relic.waterTank().contents().massKg()) == 1_000_000L, "修復済み遺物ポンプで1 kg揚水");

            // 破壊回収で修復状態と水を保持した同IDアイテムを落とし、再配置で復元する
            var drops = h.getLevel().getBlockState(pos).getDrops(new LootParams.Builder(h.getLevel())
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                    .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                    .withOptionalParameter(LootContextParams.BLOCK_ENTITY, relic));
            check(drops.size() == 1 && drops.getFirst().is(RelicContent.item("damaged_hand_pump")), "修復済みは同IDアイテムを1個回収");
            h.getLevel().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            var stack = drops.getFirst();
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            player.gameMode.useItemOn(player, h.getLevel(), stack, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(aq).add(0, 0.5, 0), Direction.UP, aq, false));
            var placed = (RelicEquipmentEntity) h.getLevel().getBlockEntity(pos);
            check(placed != null && placed.preserveOnBreak()
                    && WaterMass.fromKg(placed.waterTank().contents().massKg()) == 1_000_000L,
                    "再配置後も修復状態と1 kgの水を保持");
            h.succeed();
        } finally {
            WaterTransferGameTests.clearAquiferFixture(List.of(h.absolutePos(new BlockPos(3, 3, 3)).below()));
            cleanup(h, List.of(player), before);
        }
    }

    @GameTest(template = "pottery_empty", templateNamespace = AshenFrontierPrimitive.MOD_ID, batch = "water_supply")
    public static void rainCollectorHandlesWeatherFreezingCoverAndUnloadStop(GameTestHelper h) {
        var player = player(h, "rain_test");
        long before = h.getLevel().getGameTime();
        try {
            unlockWaterSupply(player);
            BlockPos pos = h.absolutePos(new BlockPos(3, 2, 3));
            h.getLevel().setBlockAndUpdate(pos, PrimitiveContent.RAIN_COLLECTOR.get().defaultBlockState());
            var collector = (RainCollectorEntity) h.getLevel().getBlockEntity(pos);
            move(player, pos);

            // 2 mmの通常雨 -> 1.4 kg raw_water
            setEnv(h.getLevel(), pos, new Env(24000, 290.0, 101325, 2.0, 0, Optional.of(id("raw_water")), false, true));
            collector.interact(player, InteractionHand.MAIN_HAND);
            advance(h, 200);
            collector.work();
            check(WaterMass.fromKg(collector.waterTank().contents().massKg()) == 1_400_000L
                    && collector.waterTank().contents().quality().orElseThrow().equals(id("raw_water")),
                    "2 mm降水でraw_water 1.4 kg回収");

            // 汚染雨へ切り替わると異品質混合を拒否して停止理由を保持
            setEnv(h.getLevel(), pos, new Env(24000, 290.0, 101325, 1.0, 0, Optional.of(id("contaminated_water")), false, true));
            advance(h, 200);
            collector.work();
            check(WaterMass.fromKg(collector.waterTank().contents().massKg()) == 1_400_000L
                    && collector.lastStopReason().equals("primitive.ashen_frontier.quality_mismatch"),
                    "異品質の汚染雨は混合しない");

            // 凍結・遮蔽・無雨で停止
            setEnv(h.getLevel(), pos, new Env(24000, 273.15, 101325, 2.0, 0, Optional.of(id("raw_water")), false, true));
            advance(h, 200);
            collector.work();
            check(WaterMass.fromKg(collector.waterTank().contents().massKg()) == 1_400_000L
                    && collector.lastStopReason().equals("primitive.ashen_frontier.frozen"), "凍結時停止");

            setEnv(h.getLevel(), pos, new Env(24000, 290.0, 101325, 2.0, 0, Optional.of(id("raw_water")), true, true));
            advance(h, 200);
            collector.work();
            check(WaterMass.fromKg(collector.waterTank().contents().massKg()) == 1_400_000L
                    && collector.lastStopReason().equals("primitive.ashen_frontier.rain_covered"), "遮蔽時停止");

            // アンロード（保存→再読込）中は受動集水を進めない
            CompoundTag saved = collector.saveWithFullMetadata(h.getLevel().registryAccess());
            advance(h, 1000);
            var reloaded = (RainCollectorEntity) BlockEntity.loadStatic(pos, collector.getBlockState(), saved, h.getLevel().registryAccess());
            reloaded.setLevel(h.getLevel());
            reloaded.onLoad();
            reloaded.work();
            check(!reloaded.active() && WaterMass.fromKg(reloaded.waterTank().contents().massKg()) == 1_400_000L,
                    "アンロード・再起動で過去天候を積算しない");
            h.succeed();
        } finally {
            cleanup(h, List.of(player), before);
        }
    }

    @GameTest(template = "pottery_empty", templateNamespace = AshenFrontierPrimitive.MOD_ID, batch = "water_supply")
    public static void solarAndFuelStillsRejectInvalidQualitiesAndEnforceConcentratedResidue(GameTestHelper h) {
        var player = player(h, "still_test");
        long before = h.getLevel().getGameTime();
        try {
            unlockWaterSupply(player);
            BlockPos solarPos = h.absolutePos(new BlockPos(2, 2, 2));
            BlockPos fuelPos = h.absolutePos(new BlockPos(5, 2, 2));
            h.getLevel().setBlockAndUpdate(solarPos.below(), Blocks.STONE.defaultBlockState());
            h.getLevel().setBlockAndUpdate(fuelPos.below(), Blocks.STONE.defaultBlockState());
            h.getLevel().setBlockAndUpdate(solarPos, PrimitiveContent.SOLAR_STILL.get().defaultBlockState());
            h.getLevel().setBlockAndUpdate(fuelPos, PrimitiveContent.FUEL_STILL.get().defaultBlockState());
            var solar = (SolarStillEntity) h.getLevel().getBlockEntity(solarPos);
            var fuel = (FuelStillEntity) h.getLevel().getBlockEntity(fuelPos);
            setEnv(h.getLevel(), solarPos, new Env(24000, 293.15, 101325, 0, 20_000_000.0, Optional.empty(), false, true));
            setEnv(h.getLevel(), fuelPos, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), true, true));
            move(player, solarPos);

            // 有毒水・汚染海水は蒸留を拒否
            for (String bad : new String[]{"toxic_water", "polluted_seawater", "raw_water"}) {
                var badPot = potWith(bad, 4.0);
                player.setItemInHand(InteractionHand.MAIN_HAND, badPot);
                solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("ceramic_pot")));
                solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                check(!solar.station().active(), "非対象水質を拒否: " + bad);
                // 槽を空に戻す
                player.setShiftKeyDown(true);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("ceramic_pot")));
                solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                solar.interact(player, InteractionHand.MAIN_HAND, Direction.NORTH);
                player.setShiftKeyDown(false);
            }

            // 太陽熱蒸留：遮光中は進まず、晴天20 MJ/m²で2 kg清浄水＋2 kg濃縮残水
            player.setItemInHand(InteractionHand.MAIN_HAND, potWith("contaminated_water", 4.0));
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("ceramic_pot")));
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            check(solar.station().active(), "汚染水4 kgで太陽熱蒸留開始");

            // 遮光中は0進捗
            setEnv(h.getLevel(), solarPos, new Env(24000, 293.15, 101325, 0, 20_000_000.0, Optional.empty(), true, true));
            advance(h, 200);
            solar.work();
            check(solar.accumulatedSolarJ() == 0 && solar.lastStopReason().equals("primitive.ashen_frontier.shaded"), "遮光中は進まない");

            // 晴天20 MJ/m²で完了
            setEnv(h.getLevel(), solarPos, new Env(24000, 293.15, 101325, 0, 20_000_000.0, Optional.empty(), false, true));
            advance(h, 200);
            solar.work();
            check(WaterMass.fromKg(solar.station().output(0).get(RelicProperties.CONTENT_MASS)) == 2_000_000L
                    && solar.station().output(0).get(NatureProperties.QUALITY).equals(id("clean_water")),
                    "清浄水2 kgを出力");
            check(solar.residueMg() == 2_000_000L, "濃縮残水2 kgを保持");

            // 破壊・再配置後も濃縮残水制限を維持
            h.getLevel().destroyBlock(solarPos, true);
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(solarPos).inflate(2)).stream()
                    .filter(e -> e.getItem().is(PrimitiveContent.item("solar_still"))).toList();
            check(drops.size() == 1, "太陽熱蒸留器を1個回収");
            var stillItem = drops.getFirst().getItem().copy();
            drops.getFirst().discard();
            player.setItemInHand(InteractionHand.MAIN_HAND, stillItem);
            player.gameMode.useItemOn(player, h.getLevel(), stillItem, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(solarPos.below()).add(0, 0.5, 0), Direction.UP, solarPos.below(), false));
            solar = (SolarStillEntity) h.getLevel().getBlockEntity(solarPos);
            check(solar != null && solar.residueMg() == 2_000_000L, "破壊・再配置後も濃縮残水2 kgを維持");

            // 容器へ持ち出しても濃縮残水フラグを維持し、他設備への再投入を拒否
            var residuePot = new ItemStack(PrimitiveContent.item("ceramic_pot"));
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, residuePot);
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(false);
            check(solar.residueMg() == 0
                    && WaterMass.fromKg(residuePot.get(RelicProperties.CONTENT_MASS)) == 2_000_000L
                    && Boolean.TRUE.equals(residuePot.get(NatureProperties.CONCENTRATED_RESIDUE)),
                    "容器持出し後も濃縮残水状態を維持");
            check(WaterTransfers.containerToTank(player, InteractionHand.MAIN_HAND, solar, 4).status()
                    == WaterTransfers.Status.INVALID_CONTAINER, "濃縮残水の再投入を拒否");

            // 燃料蒸留器：3 kW・20%効率で4 kg汚染水→2 kg清浄水＋2 kg濃縮残水、CombustionEvent発火
            move(player, fuelPos);
            player.setItemInHand(InteractionHand.MAIN_HAND, potWith("contaminated_water", 4.0));
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("ceramic_pot")));
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("tinder")));
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NatureContent.item("dry_branch"), 2));
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setShiftKeyDown(false);
            var drill = new ItemStack(PrimitiveContent.item("fire_drill"));
            player.setItemInHand(InteractionHand.MAIN_HAND, drill);
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            advance(h, 600);
            fuel.work();
            check(fuel.lit(), "弓錐30実秒で燃料蒸留器が着火");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            check(fuel.station().active(), "燃料蒸留開始");
            advance(h, 195_100); // 9755実秒
            fuel.work();
            check(WaterMass.fromKg(fuel.station().output(0).get(RelicProperties.CONTENT_MASS)) == 2_000_000L
                    && fuel.station().output(0).get(NatureProperties.QUALITY).equals(id("clean_water"))
                    && fuel.residueMg() == 2_000_000L, "燃料蒸留で2 kg清浄水＋2 kg濃縮残水");
            var events = EMISSIONS.getOrDefault(new Site(h.getLevel(), fuelPos), List.of());
            check(!events.isEmpty() && events.getFirst().sequence() == 1, "CombustionEventが単調番号付きで発火");

            // 下面Shift空手で安全廃棄（世界に水源ブロックを作らない）
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.DOWN); // 消火
            fuel.interact(player, InteractionHand.MAIN_HAND, Direction.DOWN); // 残水廃棄
            player.setShiftKeyDown(false);
            check(fuel.residueMg() == 0 && h.getLevel().getFluidState(fuelPos.below()).isEmpty(), "安全廃棄で水源を作らない");
            h.succeed();
        } finally {
            cleanup(h, List.of(player), before);
        }
    }

    @GameTest(template = "pottery_empty", templateNamespace = AshenFrontierPrimitive.MOD_ID)
    public static void relicFreeCraftPathWorksWithoutSalvagedItems(GameTestHelper h) {
        var player = player(h, "craft_test");
        try {
            // 木製手動ポンプ：oak_log + cordage + ceramic_tube + ceramic_lid（遺物なし）
            craft2x2(player, new ItemStack(Items.OAK_LOG), new ItemStack(PrimitiveContent.item("cordage")),
                    new ItemStack(PrimitiveContent.item("ceramic_tube")), new ItemStack(PrimitiveContent.item("ceramic_lid")));
            check(player.getInventory().items.stream().anyMatch(s -> s.is(PrimitiveContent.item("hand_pump"))),
                    "遺物なしで木製手動ポンプを組立");

            // 雨水回収器：fiber_cloth + dry_branch + cordage + 空ceramic_pot
            craft2x2(player, new ItemStack(PrimitiveContent.item("fiber_cloth")), new ItemStack(NatureContent.item("dry_branch")),
                    new ItemStack(PrimitiveContent.item("cordage")), new ItemStack(PrimitiveContent.item("ceramic_pot")));
            check(player.getInventory().items.stream().anyMatch(s -> s.is(PrimitiveContent.item("rain_collector"))),
                    "遺物なしで雨水回収器を組立");

            // 燃料式蒸留器：空ceramic_pot + ceramic_lid + ceramic_tube + 新品hearth
            craft2x2(player, new ItemStack(PrimitiveContent.item("ceramic_pot")), new ItemStack(PrimitiveContent.item("ceramic_lid")),
                    new ItemStack(PrimitiveContent.item("ceramic_tube")), new ItemStack(PrimitiveContent.item("hearth")));
            check(player.getInventory().items.stream().anyMatch(s -> s.is(PrimitiveContent.item("fuel_still"))),
                    "遺物・ガラスなしで燃料式蒸留器を組立");

            // 使用済みhearth（BLOCK_ENTITY_DATA付き）での燃料蒸留器組立を拒否
            var usedHearth = new ItemStack(PrimitiveContent.item("hearth"));
            var dummyTag = new CompoundTag();
            dummyTag.putString("id", "ashen_frontier:primitive_processing");
            usedHearth.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(dummyTag));
            player.getInventory().clearContent();
            craft2x2(player, new ItemStack(PrimitiveContent.item("ceramic_pot")), new ItemStack(PrimitiveContent.item("ceramic_lid")),
                    new ItemStack(PrimitiveContent.item("ceramic_tube")), usedHearth);
            check(player.getInventory().items.stream().noneMatch(s -> s.is(PrimitiveContent.item("fuel_still"))),
                    "状態保存済み炉の消費を拒否");
            h.succeed();
        } finally {
            player.discard();
        }
    }

    @GameTest(template = "pottery_empty", templateNamespace = AshenFrontierPrimitive.MOD_ID, batch = "water_supply")
    public static void residueSafeDisposalOverWaterAndFuelStillEdgeCases(GameTestHelper h) {
        var player = player(h, "rebuttal_still");
        long before = h.getLevel().getGameTime();
        var retentionEvents = new ArrayList<EnvironmentRetention.Action>();
        Consumer<EnvironmentRetention> listener = e -> {
            if (e.level() == h.getLevel()) {
                retentionEvents.add(e.action());
                e.provide(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            unlockWaterSupply(player);
            BlockPos fuelPos = h.absolutePos(new BlockPos(2, 2, 2));
            BlockPos solarPos = h.absolutePos(new BlockPos(5, 2, 2));
            h.getLevel().setBlockAndUpdate(fuelPos.below(), Blocks.STONE.defaultBlockState());
            h.getLevel().setBlockAndUpdate(solarPos.below(), Blocks.STONE.defaultBlockState());
            h.getLevel().setBlockAndUpdate(fuelPos, PrimitiveContent.FUEL_STILL.get().defaultBlockState());
            h.getLevel().setBlockAndUpdate(solarPos, PrimitiveContent.SOLAR_STILL.get().defaultBlockState());
            var fuel = (FuelStillEntity) h.getLevel().getBlockEntity(fuelPos);
            var solar = (SolarStillEntity) h.getLevel().getBlockEntity(solarPos);
            setEnv(h.getLevel(), fuelPos, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), true, true));
            setEnv(h.getLevel(), solarPos, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), false, true));
            move(player, fuelPos);

            // FuelStillEntityはtoxic_water/polluted_seawaterを拒否する
            for (String bad : new String[]{"toxic_water", "polluted_seawater"}) {
                player.setItemInHand(InteractionHand.MAIN_HAND, potWith(bad, 4.0));
                fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("ceramic_pot")));
                fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                check(!fuel.station().active(), "燃料蒸留器が非対象水質を拒否: " + bad);
                player.setShiftKeyDown(true);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("ceramic_pot")));
                fuel.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                fuel.interact(player, InteractionHand.MAIN_HAND, Direction.NORTH);
                player.setShiftKeyDown(false);
            }

            // FuelStillEntity：600 tick超の未ロード冷却がcoolToループで完了する
            fuel.heat().restore(0, 0, 370.0, 0, 4 * 4180 * (370.0 - 293.15));
            advance(h, 2400);
            fuel.work();
            check(fuel.heat().temperatureK() < 370.0, "600 tick超の冷却が停滞せず進行");

            // SolarStill：夜間(solar=0)・凍結・アンロード停止
            move(player, solarPos);
            player.setItemInHand(InteractionHand.MAIN_HAND, potWith("contaminated_water", 4.0));
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("ceramic_pot")));
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            advance(h, 200);
            solar.work();
            check(solar.accumulatedSolarJ() == 0 && solar.lastStopReason().equals("primitive.ashen_frontier.no_sunlight"),
                    "夜間は無日照で停止");
            // 同一tick再操作で停止理由を誤上書きしない
            solar.interact(player, InteractionHand.MAIN_HAND, Direction.UP);
            check(solar.lastStopReason().equals("primitive.ashen_frontier.no_sunlight"), "同一tick操作で停止理由を壊さない");

            setEnv(h.getLevel(), solarPos, new Env(24000, 273.15, 101325, 0, 20_000_000.0, Optional.empty(), false, true));
            advance(h, 200);
            solar.work();
            check(solar.accumulatedSolarJ() == 0 && solar.lastStopReason().equals("primitive.ashen_frontier.frozen"),
                    "凍結時は停止");

            // 濃縮残水ポットへの水追記拒否 & 水辺越しRightClickItem安全廃棄
            var residuePot = potWith("contaminated_water", 2.0);
            residuePot.set(NatureProperties.CONCENTRATED_RESIDUE, true);
            var source = WaterTransferGameTests.sourceFixture(h, player, "raw_water", 4_000_000L);
            player.setItemInHand(InteractionHand.MAIN_HAND, residuePot);
            check(WaterTransfers.sourceToContainer(player, source, InteractionHand.MAIN_HAND, 1).status()
                    == WaterTransfers.Status.INVALID_CONTAINER, "濃縮残水ポットへの水源追記を拒否");
            // Shift右クリックで水辺越しでも安全廃棄が優先発火する
            player.setShiftKeyDown(true);
            var rightClick = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(rightClick);
            player.setShiftKeyDown(false);
            check(rightClick.isCanceled() && residuePot.get(RelicProperties.CONTENT_MASS) == 0.0
                    && !residuePot.has(NatureProperties.CONCENTRATED_RESIDUE),
                    "水辺越しでもShift右クリックで濃縮残水を安全廃棄");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            cleanup(h, List.of(player), before);
        }
    }

    @GameTest(template = "pottery_empty", templateNamespace = AshenFrontierPrimitive.MOD_ID, batch = "water_supply")
    public static void relicRepairRejectsWetOrWornClothAndPumpRetainsEnvironment(GameTestHelper h) {
        var player = player(h, "rebuttal_pump");
        long before = h.getLevel().getGameTime();
        try {
            unlockWaterSupply(player);
            BlockPos pos = h.absolutePos(new BlockPos(3, 3, 3));
            BlockPos aq = pos.below();
            h.getLevel().setBlockAndUpdate(pos, RelicContent.block("damaged_hand_pump").defaultBlockState());
            h.getLevel().setBlockAndUpdate(aq, Blocks.GRAVEL.defaultBlockState());
            WaterTransferGameTests.aquiferFixture(h.getLevel(), "relic", Map.of(aq, aq.getY()));
            setEnv(h.getLevel(), pos, new Env(24000, 293.15, 101325, 0, 0, Optional.empty(), false, true));
            var relic = (RelicEquipmentEntity) h.getLevel().getBlockEntity(pos);
            move(player, pos);

            // 湿った繊維布と摩耗上限の繊維布は修復を拒否し自由水を失わない
            var wetCloth = new ItemStack(PrimitiveContent.item("fiber_cloth"));
            wetCloth.set(NatureProperties.MOISTURE, 0.4);
            player.setItemInHand(InteractionHand.MAIN_HAND, wetCloth);
            WaterSupplyActions.interactDamagedPump(relic, player, InteractionHand.MAIN_HAND);
            check(wetCloth.getCount() == 1 && wetCloth.get(NatureProperties.MOISTURE) == 0.4
                    && !relic.domainData().getBoolean("repair_cloth"), "湿った布での修復を拒否");

            var wornCloth = new ItemStack(PrimitiveContent.item("fiber_cloth"));
            wornCloth.set(ItemProperties.WEAR, ItemProperties.Wear.of(10, 10));
            player.setItemInHand(InteractionHand.MAIN_HAND, wornCloth);
            WaterSupplyActions.interactDamagedPump(relic, player, InteractionHand.MAIN_HAND);
            check(wornCloth.getCount() == 1 && !relic.domainData().getBoolean("repair_cloth"), "摩耗上限の布での修復を拒否");

            // 雨水回収器の無雨停止と同一tick操作保持
            BlockPos rainPos = h.absolutePos(new BlockPos(5, 2, 3));
            h.getLevel().setBlockAndUpdate(rainPos, PrimitiveContent.RAIN_COLLECTOR.get().defaultBlockState());
            var collector = (RainCollectorEntity) h.getLevel().getBlockEntity(rainPos);
            setEnv(h.getLevel(), rainPos, new Env(24000, 290.0, 101325, 0, 0, Optional.empty(), false, true));
            move(player, rainPos);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            collector.interact(player, InteractionHand.MAIN_HAND);
            advance(h, 200);
            collector.work();
            check(collector.lastStopReason().equals("primitive.ashen_frontier.no_rain"), "無雨時に停止理由を記録");
            h.succeed();
        } finally {
            WaterTransferGameTests.clearAquiferFixture(List.of(h.absolutePos(new BlockPos(3, 3, 3)).below()));
            cleanup(h, List.of(player), before);
        }
    }

    private static void craft2x2(ServerPlayer player, ItemStack a, ItemStack b, ItemStack c, ItemStack d) {
        player.inventoryMenu.getSlot(1).set(a);
        player.inventoryMenu.getSlot(2).set(b);
        player.inventoryMenu.getSlot(3).set(c);
        player.inventoryMenu.getSlot(4).set(d);
        player.inventoryMenu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        for (int i = 1; i <= 4; i++) player.inventoryMenu.getSlot(i).set(ItemStack.EMPTY);
    }

    private static ItemStack potWith(String quality, double kg) {
        var pot = new ItemStack(PrimitiveContent.item("ceramic_pot"));
        pot.set(RelicProperties.CONTENT_MASS, kg);
        pot.set(NatureProperties.QUALITY, id(quality));
        return pot;
    }

    private static void unlockWaterSupply(ServerPlayer player) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NatureContent.item("plant_fiber")));
        ResearchManager.report(player, id("primitive_observation"), "fiber");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        ResearchManager.report(player, id("primitive_crafting"), "cordage");
        ResearchManager.report(player, id("primitive_event"), "friction_ignition");
        ResearchManager.report(player, id("primitive_event"), "ceramic_pot");
        ResearchManager.report(player, id("water_event"), "water_source_observed");
        check(ResearchManager.isUnlocked(player, id("t0/water_supply")), "t0/water_supply解放");
    }

    private static void setEnv(ServerLevel level, BlockPos pos, Env env) {
        ensureListener();
        CLIMATE.put(new Site(level, pos.immutable()), env);
    }

    private static void ensureListener() {
        if (registered) return;
        registered = true;
        NeoForge.EVENT_BUS.addListener((EnvironmentQuery event) -> {
            var env = CLIMATE.get(new Site(event.level(), event.position()));
            if (env == null) return;
            boolean instant = event.startTick() == event.endTick();
            event.provide(new EnvironmentSample(event.startTick(), event.endTick(), env.day(), env.tempK(),
                    env.pressurePa(), 0.5, instant ? 0 : env.rainKgM2(), instant ? 0 : env.solarJM2(),
                    instant ? Optional.empty() : env.rainQuality(), env.covered(), env.ventilated()));
        });
        NeoForge.EVENT_BUS.addListener((CombustionEvent event) -> {
            var site = new Site(event.level(), event.position());
            if (CLIMATE.containsKey(site)) EMISSIONS.computeIfAbsent(site, k -> new ArrayList<>()).add(event);
        });
    }

    private static ServerPlayer player(GameTestHelper h, String name) {
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), name));
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        h.getLevel().addNewPlayer(player);
        return player;
    }

    private static void move(ServerPlayer player, BlockPos pos) {
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
    }

    private static void advance(GameTestHelper h, long ticks) {
        var data = (ServerLevelData) h.getLevel().getLevelData();
        data.setGameTime(h.getLevel().getGameTime() + ticks);
    }

    private static void cleanup(GameTestHelper h, List<ServerPlayer> players, long before) {
        CLIMATE.entrySet().removeIf(e -> e.getKey().level() == h.getLevel());
        EMISSIONS.entrySet().removeIf(e -> e.getKey().level() == h.getLevel());
        var data = (ServerLevelData) h.getLevel().getLevelData();
        data.setGameTime(before);
        for (var p : players) p.discard();
    }

    private static ResourceLocation id(String path) { return AshenFrontierCore.id(path); }

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }
}
