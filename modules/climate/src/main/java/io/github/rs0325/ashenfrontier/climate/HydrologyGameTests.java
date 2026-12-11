package io.github.rs0325.ashenfrontier.climate;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Lifecycle;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.testing.ThreadCpuClock;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceDefinition;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import io.github.rs0325.ashenfrontier.world.DynamicWaterSources;
import io.github.rs0325.ashenfrontier.world.FixedMapChunkGenerator;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HydrologyGameTests {
    private static final WaterSourceKey.MapRef MAP_REF = new WaterSourceKey.MapRef(
            "earth_002", 1, "0".repeat(64));

    private static WeatherFrame uniformFrame(long tick, double rainRate, double snowRate, int events, double pollution) {
        double[] values = new double[WeatherFrame.CELLS * WeatherFrame.FIELDS];
        for (int i = 0; i < WeatherFrame.CELLS; i++) {
            int at = i * WeatherFrame.FIELDS;
            values[at + WeatherFrame.RAIN] = rainRate;
            values[at + WeatherFrame.SNOW] = snowRate;
            values[at + WeatherFrame.EVENTS] = events;
            values[at + WeatherFrame.POLLUTION] = pollution;
        }
        return new WeatherFrame(tick, 0, values);
    }

    private static List<WaterSourceDefinition> tenSourceCatalogue() {
        var defs = new ArrayList<WaterSourceDefinition>();
        for (var spec : HydrologyModel.specs().values()) {
            long cap = 100_000_000_000L;
            long init = 50_000_000_000L;
            var kind = WaterSourceKey.Kind.valueOf(spec.kindName());
            defs.add(new WaterSourceDefinition(new WaterSourceKey(MAP_REF, kind, spec.localKey()),
                    AshenFrontierCore.id(spec.qualityPath()), Optional.of(new WaterSourceDefinition.Stock(cap, init))));
        }
        defs.add(new WaterSourceDefinition(new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.SURFACE, "ice_g01"),
                AshenFrontierCore.id("raw_water"), Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 10_000_000L))));
        return List.copyOf(defs);
    }

    private static Map<String, DynamicWaterSources.CellWeights> singleCellWeights(int cell) {
        var map = new HashMap<String, DynamicWaterSources.CellWeights>();
        var w = new DynamicWaterSources.CellWeights(new int[]{cell}, new double[]{1.0});
        for (var spec : HydrologyModel.specs().values()) map.put(spec.localKey(), w);
        return map;
    }

    private static void interactPump(ServerLevel level, BlockPos pumpPos, ServerPlayer player) {
        var hit = new BlockHitResult(Vec3.atCenterOf(pumpPos), Direction.UP, pumpPos, false);
        level.getBlockState(pumpPos).useWithoutItem(level, player, hit);
    }

    private static void unlockWaterSupply(GameTestHelper h, ServerPlayer player) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NatureContent.item("plant_fiber")));
        ResearchManager.report(player, AshenFrontierCore.id("primitive_observation"), "fiber");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        ResearchManager.report(player, AshenFrontierCore.id("primitive_crafting"), "cordage");
        ResearchManager.report(player, AshenFrontierCore.id("primitive_event"), "friction_ignition");
        ResearchManager.report(player, AshenFrontierCore.id("primitive_event"), "ceramic_pot");
        ResearchManager.report(player, AshenFrontierCore.id("water_event"), "water_source_observed");
        h.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/water_supply")), "t0/water_supply解放");
    }

    private static void workPump(BlockEntity entity) throws Exception {
        var method = entity.getClass().getDeclaredMethod("work");
        method.setAccessible(true);
        method.invoke(entity);
    }

    private static void deleteRecursively(Path root) {
        if (root == null || Files.notExists(root)) return;
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }

    /** 同一帯水層での複数ポンプ採水による動的headY低下・揚程超過停止・降雨涵養による再開を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "hydrology_136", timeoutTicks = 400)
    public static void multiplePumpsDropDynamicHeadStopAtLiftLimitAndRecoverWithRecharge(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            BlockPos pumpA = f.pos.offset(6, 8, 0);
            BlockPos pumpB = f.pos.offset(8, 8, 0);
            BlockPos aqA = pumpA.below();
            BlockPos aqB = pumpB.below();
            for (var p : List.of(pumpA, pumpB)) {
                for (int y = p.getY(); y < f.level.getMaxBuildHeight(); y++) {
                    f.level.setBlock(new BlockPos(p.getX(), y, p.getZ()), Blocks.AIR.defaultBlockState(), 3);
                }
            }
            var pumpBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("hand_pump"));
            f.level.setBlock(aqA, Blocks.GRAVEL.defaultBlockState(), 3);
            f.level.setBlock(aqB, Blocks.GRAVEL.defaultBlockState(), 3);
            f.level.setBlock(pumpA, pumpBlock.defaultBlockState(), 3);
            f.level.setBlock(pumpB, pumpBlock.defaultBlockState(), 3);
            var beA = f.level.getBlockEntity(pumpA);
            var beB = f.level.getBlockEntity(pumpB);
            beA.onLoad();
            beB.onLoad();

            // 動的帯水層: h_min = pumpY - 10, h_max = pumpY, cap = 10 kg, init = 5 kg (headY = pumpY - 5 -> 揚程5m <= 6.7m OK)
            // 1台目採水後: 残量4 kg -> headY = pumpY - 6 -> 揚程6m <= 6.7m OK（2台目も揚水完了）
            // 2台目採水後: 残量3 kg -> headY = pumpY - 7 -> 揚程7m > 6.7m で揚程超過停止する
            int hMin = pumpA.getY() - 10;
            int hMax = pumpA.getY();
            long capMg = 10_000_000L;
            long initMg = 5_000_000L;
            var key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            var def = new WaterSourceDefinition(key, AshenFrontierCore.id("raw_water"),
                    Optional.of(new WaterSourceDefinition.Stock(capMg, initMg)));
            WaterSourceAccessProvider provider = (level, intake, kind) -> {
                if (kind != WaterSourceKey.Kind.AQUIFER || (!intake.equals(aqA) && !intake.equals(aqB)))
                    return Optional.empty();
                long rem = WaterSources.remainingMg(level, key).orElse(initMg);
                int headY = DynamicWaterSources.dynamicHeadY(hMin, hMax, rem, capMg);
                double exact = DynamicWaterSources.continuousHeadY(hMin, hMax, rem, capMg);
                return Optional.of(new WaterSourceAccessProvider.Access(key, false, headY, exact));
            };
            WaterSources.initializeNewWorld(f.level, MAP_REF, List.of(def), provider);

            f.ready(h, 0, 0);
            for (var p : List.of(pumpA, pumpB)) {
                for (int n = 0; n < 20000 && EnvironmentQuery.samples(f.level, p, 0, 0).isEmpty(); n++) {
                    EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 8192);
                    RoomAir.get(f.level).work();
                }
            }

            var p1 = FakePlayerFactory.get(f.level, new GameProfile(UUID.randomUUID(), "hydro_p1"));
            var p2 = FakePlayerFactory.get(f.level, new GameProfile(UUID.randomUUID(), "hydro_p2"));
            p1.setPos(pumpA.getX() + 0.5, pumpA.getY(), pumpA.getZ() + 0.5);
            p2.setPos(pumpB.getX() + 0.5, pumpB.getY(), pumpB.getZ() + 0.5);
            f.level.addNewPlayer(p1);
            f.level.addNewPlayer(p2);
            unlockWaterSupply(h, p1);
            unlockWaterSupply(h, p2);

            // 1回目: 2台同時に実右クリック操作で揚水（各1 kg、計2 kg）
            interactPump(f.level, pumpA, p1);
            interactPump(f.level, pumpB, p2);
            f.clock.setGameTime(200);
            for (var p : List.of(pumpA, pumpB)) {
                for (int n = 0; n < 20000 && EnvironmentQuery.samples(f.level, p, 0, 200).isEmpty(); n++) {
                    EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 8192);
                    RoomAir.get(f.level).work();
                }
            }
            workPump(beA);
            workPump(beB);
            double tankA1 = ((WaterTankOwner) beA).waterTank().contents().massKg();
            double tankB1 = ((WaterTankOwner) beB).waterTank().contents().massKg();
            h.assertTrue(Math.abs(tankA1 - 1.0) < 1e-6 && Math.abs(tankB1 - 1.0) < 1e-6,
                    "2台同時に各1 kg揚水できる: A=" + tankA1 + " B=" + tankB1);
            long remAfterPump = WaterSources.remainingMg(f.level, key).orElseThrow();
            h.assertTrue(remAfterPump == 3_000_000L, "残量が3 kgに減少: " + remAfterPump);
            int droppedHead = provider.resolve(f.level, aqA, WaterSourceKey.Kind.AQUIFER).orElseThrow().headY();
            h.assertTrue(droppedHead == pumpA.getY() - 7, "動的headYが7m下へ低下: " + droppedHead);

            // 2回目: 揚程7m > 局所気圧での限界(~6.7m)のため停止し採水できない
            interactPump(f.level, pumpA, p1);
            f.clock.setGameTime(400);
            for (int n = 0; n < 20000 && EnvironmentQuery.samples(f.level, pumpA, 200, 400).isEmpty(); n++) {
                EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 8192);
                RoomAir.get(f.level).work();
            }
            workPump(beA);
            h.assertTrue(Math.abs(((WaterTankOwner) beA).waterTank().contents().massKg() - 1.0) < 1e-6,
                    "動的headY低下による揚程超過で揚水停止");

            // 3回目: 通常雨涵養で残量+3 kg回復 -> 再び揚水可能
            var rainFrame = uniformFrame(0, 3.0e-5 / 1440.0, 0.0, 0, 0.0);
            HydrologyService.applyFrame(f.level, rainFrame, 0, 400, 1440.0,
                    singleCellWeights(0), HydrologyModel.MeltInput.ZERO);
            long remAfterRecharge = WaterSources.remainingMg(f.level, key).orElseThrow();
            h.assertTrue(remAfterRecharge > 6_000_000L, "降雨涵養で残量が回復: " + remAfterRecharge);
            int recoveredHead = provider.resolve(f.level, aqA, WaterSourceKey.Kind.AQUIFER).orElseThrow().headY();
            h.assertTrue(recoveredHead >= pumpA.getY() - 4, "動的headYが回復: " + recoveredHead);

            interactPump(f.level, pumpA, p1);
            f.clock.setGameTime(600);
            for (int n = 0; n < 20000 && (EnvironmentQuery.samples(f.level, pumpA, 400, 600).isEmpty()
                    || EnvironmentQuery.samples(f.level, pumpA, 600, 600).isEmpty()); n++) {
                EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 8192);
                RoomAir.get(f.level).work();
            }
            workPump(beA);
            double tankA2 = ((WaterTankOwner) beA).waterTank().contents().massKg();
            h.assertTrue(Math.abs(tankA2 - 2.0) < 1e-6, "涵養後に再び揚水できる: " + tankA2);
        }
        h.succeed();
    }

    /** 枯渇(DEPLETED)の実採水拒否→降雨涵養再開、Q8同品質規則、降雪除外、overflow、重複・欠落拒否を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "hydrology_136", timeoutTicks = 400)
    public static void acidRainNormalRainQ8SnowExcludedAndDepletedRecovery(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            var defs = new ArrayList<WaterSourceDefinition>();
            for (var d : tenSourceCatalogue()) {
                if (d.key().localKey().equals("a02_agriculture")) {
                    // a02_agriculture は枯渇(0 mg)、容量10 kgで枯渇→回復→overflowを順に検証する
                    defs.add(new WaterSourceDefinition(d.key(), d.quality(),
                            Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 0L))));
                } else {
                    defs.add(d);
                }
            }
            BlockPos intakePos = f.pos.offset(10, 2, 0);
            f.level.setBlock(intakePos, Blocks.GRAVEL.defaultBlockState(), 3);
            var a02Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            WaterSourceAccessProvider provider = (level, pos, kind) ->
                    kind == WaterSourceKey.Kind.AQUIFER && pos.equals(intakePos)
                            ? Optional.of(new WaterSourceAccessProvider.Access(a02Key, false, intakePos.getY() + 2))
                            : Optional.empty();
            var weights = singleCellWeights(0);
            WaterSources.initializeNewWorld(f.level, MAP_REF, defs, provider);
            var nw05Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.SURFACE, "nw05");
            var a01Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a01_central");
            var a03Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a03_mining");
            var a04Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a04_arid");
            var a05Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a05_industry");
            var a06Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a06_coast");
            var iceKey = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.SURFACE, "ice_g01");

            // 初期枯渇状態で WaterTransfers.inspect が DEPLETED を返す
            h.assertTrue(WaterTransfers.inspect(f.level, intakePos, WaterSourceKey.Kind.AQUIFER).status() == WaterTransfers.Status.DEPLETED,
                    "枯渇状態はinspectでDEPLETED");

            // 1) 降雪のみ窓 [0, 600]: 全水源 0 mg（cursorのみ進行）
            f.clock.setGameTime(600);
            HydrologyService.applyFrame(f.level, uniformFrame(0, 0.0, 1.0e-3, 0, 0.0),
                    0, 600, 2160.0, weights, HydrologyModel.MeltInput.ZERO);
            h.assertTrue(WaterTransfers.inspect(f.level, intakePos, WaterSourceKey.Kind.AQUIFER).status() == WaterTransfers.Status.DEPLETED,
                    "降雪のみで枯渇水源が回復しない");
            h.assertTrue(WaterSources.rechargeThroughTick(f.level, a02Key) == 600L, "0 mg窓でもcursorは進行");

            // 2) 酸性雨窓 [600, 1200]: a03_mining と a05_industry のみ増加、raw_water 5水源・a01・塩類は非汚染(0 mg)
            f.clock.setGameTime(1200);
            HydrologyService.applyFrame(f.level, uniformFrame(600, 1.0e-5, 0.0, WeatherEvent.ACID_RAIN.bit(), 0.0),
                    600, 1200, 2160.0, weights, HydrologyModel.MeltInput.ZERO);
            h.assertTrue(WaterSources.remainingMg(f.level, nw05Key).orElseThrow() == 50_000_000_000L, "酸性雨でraw水源nw05は増えない");
            h.assertTrue(WaterSources.remainingMg(f.level, a01Key).orElseThrow() == 50_000_000_000L, "酸性雨でa01は増えない");
            h.assertTrue(WaterTransfers.inspect(f.level, intakePos, WaterSourceKey.Kind.AQUIFER).status() == WaterTransfers.Status.DEPLETED,
                    "酸性雨でraw帯水層a02は回復しない");
            h.assertTrue(WaterSources.remainingMg(f.level, a03Key).orElseThrow() > 50_000_000_000L, "酸性雨でa03が補給される");
            h.assertTrue(WaterSources.remainingMg(f.level, a05Key).orElseThrow() > 50_000_000_000L, "酸性雨でa05が補給される");
            h.assertTrue(WaterSources.remainingMg(f.level, a04Key).orElseThrow() == 50_000_000_000L, "a04は常時0 mg");
            h.assertTrue(WaterSources.remainingMg(f.level, a06Key).orElseThrow() == 50_000_000_000L, "a06は常時0 mg");
            h.assertTrue(WaterSources.remainingMg(f.level, iceKey).orElseThrow() == 10_000_000L, "固体氷源は0 mg");

            // 3) 通常雨窓 [1200, 1800]: 枯渇していたa02が回復してSUCCESSかつ容量上限overflow発生、a03/a05/a01は0 mg
            long a03Before = WaterSources.remainingMg(f.level, a03Key).orElseThrow();
            long a05Before = WaterSources.remainingMg(f.level, a05Key).orElseThrow();
            f.clock.setGameTime(1800);
            HydrologyService.applyFrame(f.level, uniformFrame(1200, 1.0e-5, 0.0, 0, 0.0),
                    1200, 1800, 2160.0, weights, HydrologyModel.MeltInput.ZERO);
            h.assertTrue(WaterTransfers.inspect(f.level, intakePos, WaterSourceKey.Kind.AQUIFER).status() == WaterTransfers.Status.SUCCESS,
                    "通常雨で枯渇a02がSUCCESSへ回復");
            h.assertTrue(WaterSources.remainingMg(f.level, a02Key).orElseThrow() == 10_000_000L,
                    "容量上限10 kgで飽和しoverflow分は超過加算されない");
            h.assertTrue(WaterSources.remainingMg(f.level, nw05Key).orElseThrow() > 50_000_000_000L, "通常雨でnw05が補給される");
            h.assertTrue(WaterSources.remainingMg(f.level, a01Key).orElseThrow() == 50_000_000_000L, "通常雨でもa01は0 mg");
            h.assertTrue(WaterSources.remainingMg(f.level, a03Key).orElseThrow() == a03Before, "通常雨でa03は増えない");
            h.assertTrue(WaterSources.remainingMg(f.level, a05Key).orElseThrow() == a05Before, "通常雨でa05は増えない");

            // 4) 重複（別量）・過去窓・gap の拒否を実台帳で確認
            boolean gapRejected = false;
            try {
                WaterSources.applyRecharge(f.level, a02Key, AshenFrontierCore.id("raw_water"), 1900, 2400, 0L);
            } catch (IllegalArgumentException e) {
                gapRejected = true;
            }
            h.assertTrue(gapRejected, "gapのある涵養窓は拒否される");
            boolean pastRejected = false;
            try {
                WaterSources.applyRecharge(f.level, a02Key, AshenFrontierCore.id("raw_water"), 0, 600, 0L);
            } catch (IllegalArgumentException e) {
                pastRejected = true;
            }
            h.assertTrue(pastRejected, "直近より古い涵養窓は拒否される");
            boolean mismatchRejected = false;
            try {
                WaterSources.applyRecharge(f.level, a02Key, AshenFrontierCore.id("raw_water"), 1200, 1800, 1L);
            } catch (IllegalArgumentException e) {
                mismatchRejected = true;
            }
            h.assertTrue(mismatchRejected, "同一区間の別量再送は拒否される");
        }
        h.succeed();
    }

    /** 区間分割・保存再起動後の総量・端数・cursor一致、#178 readyThroughTick保留、実WeatherService連携を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "hydrology_136", timeoutTicks = 400)
    public static void saveReloadAndLiveWeatherIntegrationAreIdempotent(GameTestHelper h) throws Exception {
        var server = h.getLevel().getServer();
        var preset = ResourceKey.create(Registries.WORLD_PRESET, AshenFrontierCore.id("fixed_map"));
        var generator = (FixedMapChunkGenerator) h.getLevel().registryAccess().registryOrThrow(Registries.WORLD_PRESET)
                .getHolderOrThrow(preset).value().createWorldDimensions().overworld();
        var type = h.getLevel().registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, AshenFrontierCore.id("fixed_map")));
        Path tempDir = Files.createTempDirectory(Path.of("."), "hydrology-136-");
        try {
            var defs = tenSourceCatalogue();
            var weights = singleCellWeights(0);
            var a07Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a07_north");
            long savedRemaining;
            String savedRemainder;

            // セッション1: 5分割で端数を含む微雨を適用して保存
            var clock1 = new PrimaryLevelData(server.getWorldData().getLevelSettings(), new WorldOptions(47, false, false),
                    PrimaryLevelData.SpecialWorldProperty.NONE, Lifecycle.stable());
            clock1.setGameTime(0);
            var access1 = LevelStorageSource.createDefault(tempDir).createAccess("reload");
            var level1 = new ServerLevel(server, Util.backgroundExecutor(), access1, clock1, Level.OVERWORLD,
                    new LevelStem(type, generator), LoggerChunkProgressListener.createCompleted(), false, 47, List.of(), false, null);
            try {
                WaterSources.initializeNewWorld(level1, MAP_REF, defs, (l, p, k) -> Optional.empty());
                var frame = uniformFrame(0, 1.234567e-13, 0.0, 0, 0.0);
                for (int i = 0; i < 5; i++) {
                    long from = i * 120L, to = (i + 1) * 120L;
                    clock1.setGameTime(to);
                    HydrologyService.applyFrame(level1, frame, from, to, 432.0, weights, HydrologyModel.MeltInput.ZERO);
                }
                savedRemaining = WaterSources.remainingMg(level1, a07Key).orElseThrow();
                savedRemainder = HydrologyStore.get(level1).remainder(a07Key).toPlainString();
                level1.getDataStorage().save();
                IOUtilities.waitUntilIOWorkerComplete();
            } finally {
                EnvironmentProvider.detach(level1);
                HydrologyService.detach(level1);
                level1.close();
                access1.close();
            }

            // セッション2: 再起動ロード後、残量・cursor・端数が完全一致し、#178 readyThroughTick保留と実Weather連携を確認
            var clock2 = new PrimaryLevelData(server.getWorldData().getLevelSettings(), new WorldOptions(47, false, false),
                    PrimaryLevelData.SpecialWorldProperty.NONE, Lifecycle.stable());
            clock2.setGameTime(1200);
            var access2 = LevelStorageSource.createDefault(tempDir).createAccess("reload");
            var level2 = new ServerLevel(server, Util.backgroundExecutor(), access2, clock2, Level.OVERWORLD,
                    new LevelStem(type, generator), LoggerChunkProgressListener.createCompleted(), false, 47, List.of(), false, null);
            try {
                WaterSources.bindDefinitions(level2, MAP_REF, defs, (l, p, k) -> Optional.empty());
                h.assertTrue(WaterSources.remainingMg(level2, a07Key).orElseThrow() == savedRemaining,
                        "再起動後も残量が1 mgも変わらない");
                h.assertTrue(WaterSources.rechargeThroughTick(level2, a07Key) == 600L,
                        "再起動後もrechargeThroughTickが一致");
                h.assertTrue(HydrologyStore.get(level2).remainder(a07Key).toPlainString().equals(savedRemainder),
                        "再起動後も1 mg未満端数が一致");

                // 実WeatherServiceを1200 tickまで進める
                EnvironmentBudget.activate(level2);
                for (int n = 0; n < 200 && WeatherStore.get(level2).current.tick() < 1200; n++) {
                    EnvironmentBudget.beginTick(server);
                    WeatherService.work(level2);
                }
                h.assertTrue(WeatherStore.get(level2).current.tick() == 1200L, "気象が1200 tickまで確定");

                // #178 MeltInputのreadyThroughTick=600の間は600を超えて確定しない
                AtomicLong meltReady = new AtomicLong(600L);
                HydrologyService.setMeltInput(level2, new HydrologyModel.MeltInput() {
                    @Override public double meltKgM2(int cell, long from, long to, boolean contaminated) { return 0.0; }
                    @Override public long readyThroughTick() { return meltReady.get(); }
                });
                EnvironmentBudget.beginTick(server);
                HydrologyService.work(level2);
                h.assertTrue(WaterSources.rechargeThroughTick(level2, a07Key) == 600L,
                        "MeltInput未確定時は涵養cursorを進めない");

                // readyThroughTick=1200へ進めるとrecentFramesキャッシュから追従する
                meltReady.set(1200L);
                for (int n = 0; n < 200 && WaterSources.rechargeThroughTick(level2, a07Key) < 1200; n++) {
                    EnvironmentBudget.beginTick(server);
                    HydrologyService.work(level2);
                }
                h.assertTrue(WaterSources.rechargeThroughTick(level2, a07Key) == 1200L,
                        "実WeatherServiceからHydrologyServiceが1200 tickまで追従");
                long afterLive = WaterSources.remainingMg(level2, a07Key).orElseThrow();
                // 同じ時刻で再呼び出ししても冪等で変化ゼロ
                EnvironmentBudget.beginTick(server);
                HydrologyService.work(level2);
                h.assertTrue(WaterSources.remainingMg(level2, a07Key).orElseThrow() == afterLive,
                        "再呼び出しで残量が変化しない");
            } finally {
                EnvironmentProvider.detach(level2);
                HydrologyService.detach(level2);
                level2.close();
                access2.close();
            }
        } finally {
            deleteRecursively(tempDir);
        }
        h.succeed();
    }

    /** HydrologyStoreの破損NBT（未知format・不正型・重複キー・範囲外端数）を確実に拒否する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "hydrology_136", timeoutTicks = 400)
    public static void corruptHydrologyStoreNbtIsRejected(GameTestHelper h) {
        // 1) 未知format
        var badFormat = new CompoundTag();
        badFormat.putInt("format", 99);
        badFormat.put("sources", new ListTag());
        assertThrowsIllegalState(h, () -> HydrologyStore.verify(badFormat), "未知formatを拒否");

        // 2) sources要素型不正
        var badList = new CompoundTag();
        badList.putInt("format", 1);
        var ints = new ListTag();
        ints.add(IntTag.valueOf(1));
        badList.put("sources", ints);
        assertThrowsIllegalState(h, () -> HydrologyStore.verify(badList), "不正sources型を拒否");

        // 3) 負の端数・1以上の端数・パース不能端数・重複キー
        for (String badRem : List.of("-0.1", "1.0", "NaN")) {
            var tag = new CompoundTag();
            tag.putInt("format", 1);
            var list = new ListTag();
            var row = new CompoundTag();
            row.putString("key", "SURFACE:nw05");
            row.putString("remainder_mg", badRem);
            row.putLong("last_committed_tick", 600L);
            list.add(row);
            tag.put("sources", list);
            assertThrowsRuntime(h, () -> HydrologyStore.verify(tag), "不正端数を拒否: " + badRem);
        }
        var dup = new CompoundTag();
        dup.putInt("format", 1);
        var dupList = new ListTag();
        for (int i = 0; i < 2; i++) {
            var row = new CompoundTag();
            row.putString("key", "SURFACE:nw05");
            row.putString("remainder_mg", "0.25");
            row.putLong("last_committed_tick", 600L);
            dupList.add(row);
        }
        dup.put("sources", dupList);
        assertThrowsIllegalState(h, () -> HydrologyStore.verify(dup), "重複キーを拒否");
        h.succeed();
    }

    /** 事前初期化済みセル重み＋recentFramesキャッシュ下で、通常進行と複数step時間飛ばしが予算内(p95<1ms, p99<3ms)に収まることを共通時計方式で実測する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "hydrology_136", timeoutTicks = 400)
    public static void hydrologyBudgetAndMultiStepSkipStayWithinPerformanceTarget(GameTestHelper h) throws Exception {
        var cpu = new ThreadCpuClock();
        boolean useCpu = cpu.useCpu("hydrology_136_budget", 1_000_000);
        // EnvironmentPerformanceGameTestsと同じ共通方式：ウォームアップ1パス＋本計測3パスの中央値で判定
        measureHydrologyPass(h, cpu, useCpu);
        double[] p95s = new double[3];
        double[] p99s = new double[3];
        double[] wallP95s = new double[3];
        double[] wallP99s = new double[3];
        for (int pass = 0; pass < 3; pass++) {
            var m = measureHydrologyPass(h, cpu, useCpu);
            p95s[pass] = m.selectedP95Ms();
            p99s[pass] = m.selectedP99Ms();
            wallP95s[pass] = m.wallP95Ms();
            wallP99s[pass] = m.wallP99Ms();
        }
        double medianP95 = median3(p95s);
        double medianP99 = median3(p99s);
        LogUtils.getLogger().info(
                "M3-136 hydrology budget clock={} passes=3 pass_p95_ms={} pass_p99_ms={} median_p95_ms={} median_p99_ms={} wall_median_p95_ms={} wall_median_p99_ms={}",
                useCpu ? "cpu" : "wall", Arrays.toString(p95s), Arrays.toString(p99s),
                medianP95, medianP99, median3(wallP95s), median3(wallP99s));
        h.assertTrue(medianP95 < 1.0 && medianP99 < 3.0,
                "水文涵養は共有予算中央値内(p95<1ms, p99<3ms): p95=" + medianP95 + " p99=" + medianP99);
        h.succeed();
    }

    private record BudgetMetrics(double selectedP95Ms, double selectedP99Ms, double wallP95Ms, double wallP99Ms) {}

    private static double median3(double[] values) {
        double[] copy = values.clone();
        Arrays.sort(copy);
        return copy[1];
    }

    private static BudgetMetrics measureHydrologyPass(GameTestHelper h, ThreadCpuClock cpu, boolean useCpu) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            var server = f.level.getServer();
            var version = ClimateQuery.mapVersion(f.level).orElseThrow();
            DynamicWaterSources.weatherCellWeights(version);
            var defs = tenSourceCatalogue();
            WaterSources.initializeNewWorld(f.level, MAP_REF, defs, (l, p, k) -> Optional.empty());
            EnvironmentBudget.activate(f.level);

            // 複数ステップ(5ステップ = 3000 tick)先行させてrecentFramesキャッシュに溜める
            f.clock.setGameTime(3000);
            for (int n = 0; n < 400 && WeatherStore.get(f.level).current.tick() < 3000; n++) {
                EnvironmentBudget.beginTick(server);
                WeatherService.work(f.level);
            }
            h.assertTrue(WeatherStore.get(f.level).current.tick() == 3000L, "気象が3000 tickまで確定");

            long[] selectedNs = new long[200];
            long[] wallNs = new long[200];
            for (int i = 0; i < selectedNs.length; i++) {
                EnvironmentBudget.beginTick(server);
                long w0 = System.nanoTime();
                long c0 = useCpu ? cpu.now() : w0;
                HydrologyService.work(f.level);
                long c1 = useCpu ? cpu.now() : System.nanoTime();
                long w1 = System.nanoTime();
                selectedNs[i] = c1 - c0;
                wallNs[i] = w1 - w0;
            }
            var a02Key = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            h.assertTrue(WaterSources.rechargeThroughTick(f.level, a02Key) == 3000L,
                    "5ステップ遅延がrecentFramesから即追従する");
            Arrays.sort(selectedNs);
            Arrays.sort(wallNs);
            int i95 = (int) Math.floor(selectedNs.length * 0.95);
            int i99 = (int) Math.floor(selectedNs.length * 0.99);
            return new BudgetMetrics(
                    selectedNs[i95] / 1e6, selectedNs[i99] / 1e6,
                    wallNs[i95] / 1e6, wallNs[i99] / 1e6);
        }
    }

    private static void assertThrowsIllegalState(GameTestHelper h, Runnable action, String message) {
        boolean threw = false;
        try {
            action.run();
        } catch (IllegalStateException e) {
            threw = true;
        }
        h.assertTrue(threw, message);
    }

    private static void assertThrowsRuntime(GameTestHelper h, Runnable action, String message) {
        boolean threw = false;
        try {
            action.run();
        } catch (RuntimeException e) {
            threw = true;
        }
        h.assertTrue(threw, message);
    }
}
