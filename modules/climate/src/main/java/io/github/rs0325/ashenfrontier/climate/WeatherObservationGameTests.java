package io.github.rs0325.ashenfrontier.climate;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Lifecycle;
import io.netty.buffer.Unpooled;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.time.DayLengthHistory;
import io.github.rs0325.ashenfrontier.world.FixedMapChunkGenerator;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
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
import java.util.List;
import java.util.UUID;

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WeatherObservationGameTests {
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID)
    public static void instrumentsMetadataRecipesAndCodecRoundTrip(GameTestHelper helper) {
        var level = helper.getLevel();
        ItemStack vane = new ItemStack(ClimateContent.WIND_VANE_ITEM.get());
        ItemStack gauge = new ItemStack(ClimateContent.RAIN_GAUGE_ITEM.get());

        var vaneMat = MaterialData.get(vane.getItem()).orElseThrow();
        var gaugeMat = MaterialData.get(gauge.getItem()).orElseThrow();
        helper.assertTrue(Math.abs(vaneMat.massKg() - 1.2) < 1e-6, "wind_vane 質量 1.2 kg");
        helper.assertTrue(Math.abs(gaugeMat.massKg() - 3.1) < 1e-6, "rain_gauge 質量 3.1 kg");

        var params = new CreativeModeTab.ItemDisplayParameters(FeatureFlags.VANILLA_SET, true, level.registryAccess());
        var tab = CoreCreativeTab.FUNCTIONAL_BLOCKS.get();
        tab.buildContents(params);
        helper.assertTrue(tab.getDisplayItems().stream().anyMatch(s -> ItemStack.isSameItem(s, vane)),
                "wind_vane が functional_blocks タブに含まれる");
        helper.assertTrue(tab.getDisplayItems().stream().anyMatch(s -> ItemStack.isSameItem(s, gauge)),
                "rain_gauge が functional_blocks タブに含まれる");

        // primitive導入済みGameTest環境でレシピが実ロードされていること
        var recipes = level.getServer().getRecipeManager();
        for (String path : List.of(
                "climate/wind_vane_branch",
                "climate/wind_vane_branch_biface",
                "climate/wind_vane_scrap",
                "climate/wind_vane_scrap_biface",
                "climate/rain_gauge")) {
            helper.assertTrue(recipes.byKey(AshenFrontierCore.id(path)).isPresent(),
                    "レシピがロードされていること: " + path);
        }

        // WeatherMemoUpdate STREAM_CODEC 往復
        var memo = new WeatherMemoUpdate(true, 1200L, 14, 315, 2, true, 600L, 1200L, 2.5, true, WeatherEvent.ACID_RAIN.bit());
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        WeatherMemoUpdate.CODEC.encode(buf, memo);
        var decodedMemo = WeatherMemoUpdate.CODEC.decode(buf);
        helper.assertTrue(memo.equals(decodedMemo), "WeatherMemoUpdate 往復一致");

        // ClimateClockSyncPayload STREAM_CODEC 往復
        var clockPayload = new ClimateClockSyncPayload(List.of(
                new DayLengthHistory.Change(0L, 24000L),
                new DayLengthHistory.Change(5000L, 12000L)));
        var buf2 = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        ClimateClockSyncPayload.CODEC.encode(buf2, clockPayload);
        var decodedClock = ClimateClockSyncPayload.CODEC.decode(buf2);
        helper.assertTrue(clockPayload.equals(decodedClock), "ClimateClockSyncPayload 往復一致");

        // WeatherClientState 双線形補間と未受信セル空応答
        WeatherClientState.clear();
        var dim = ResourceLocation.parse("minecraft:overworld");
        helper.assertTrue(WeatherClientState.sample(dim, 0, 0).isEmpty(), "未受信セルは空");
        var s0 = new WeatherState(0, 0, 5, 2.0, 0.0, 0.2, 0.0, 0.0, 0, 0, 0, 0);
        var s1 = new WeatherState(0, 0, 5, 6.0, 0.0, 0.8, 0.0, 0.0, 0, 0, WeatherEvent.FOG.bit(), 0.5);
        WeatherClientState.accept(new WeatherCellsPayload(
                dim, new io.github.rs0325.ashenfrontier.world.MapVersion("earth_003", 1, "test"),
                100L, new WeatherSettings(0, 600, 0x1FF, true),
                List.of(new WeatherCellsPayload.Cell(32 * 64 + 32, s0), new WeatherCellsPayload.Cell(32 * 64 + 33, s1))));
        var mid = WeatherClientState.sample(dim, 512.0, 256.0).orElseThrow();
        helper.assertTrue(Math.abs(mid.windXMps() - 4.0) < 1e-6, "風速の双線形補間");
        helper.assertTrue(Math.abs(mid.cloudFraction() - 0.5) < 1e-6, "雲量の双線形補間");
        helper.assertTrue((mid.events() & WeatherEvent.FOG.bit()) != 0, "イベントビット合成");
        WeatherClientState.clear();

        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 400)
    public static void fixedMapObservationResearchReportDelayedAccumulationAndReset(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var presetKey = ResourceKey.create(Registries.WORLD_PRESET, AshenFrontierCore.id("fixed_map"));
        var generator = (FixedMapChunkGenerator) helper.getLevel().registryAccess().registryOrThrow(Registries.WORLD_PRESET)
                .getHolderOrThrow(presetKey).value().createWorldDimensions().overworld();
        var type = helper.getLevel().registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, AshenFrontierCore.id("fixed_map")));
        var stem = new LevelStem(type, generator);
        var data = new PrimaryLevelData(server.getWorldData().getLevelSettings(),
                new WorldOptions(0, false, false),
                PrimaryLevelData.SpecialWorldProperty.NONE,
                Lifecycle.stable());
        data.setGameTime(3600L);
        var root = Files.createTempDirectory(Path.of("."), "climate-obs-");
        var source = LevelStorageSource.createDefault(root);
        try (var access = source.createAccess("fixture");
             var fixedLevel = new ServerLevel(server, Util.backgroundExecutor(),
                     access, data, Level.OVERWORLD, stem,
                     LoggerChunkProgressListener.createCompleted(),
                     false, 0, List.of(), false, null)) {
            helper.assertTrue(ClimateQuery.mapVersion(fixedLevel).isPresent(), "固定マップ生成器が有効であること");
            var store = WeatherStore.get(fixedLevel);
            // 気象を3600 tick（6ステップ）まで進めて履歴を作る
            while (store.current.tick() < 3600L) {
                store.service(3600L, 4096, System.nanoTime() + 50_000_000L);
            }

            var player = FakePlayerFactory.get(fixedLevel, new GameProfile(UUID.randomUUID(), "obs-fixed-tester"));
            player.setGameMode(GameType.SURVIVAL);
            var team = TeamData.get(server).ensurePersonalTeam(player);

            BlockPos basePos = new BlockPos(0, 200, 0);
            BlockPos vanePos = basePos.offset(0, 1, 0);
            BlockPos gaugePos = basePos.offset(2, 1, 0);
            fixedLevel.setBlockAndUpdate(vanePos.below(), Blocks.STONE.defaultBlockState());
            fixedLevel.setBlockAndUpdate(gaugePos.below(), Blocks.STONE.defaultBlockState());
            fixedLevel.setBlockAndUpdate(vanePos, ClimateContent.WIND_VANE.get().defaultBlockState());
            fixedLevel.setBlockAndUpdate(gaugePos, ClimateContent.RAIN_GAUGE.get().defaultBlockState());

            int retentionBefore = RoomAir.get(fixedLevel).retentionUsage().registeredPositions();

            // 1. 屋内（四方壁＋天井で完全に囲う）では観測を拒否し研究報告もされない
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        if (dx == 0 && dz == 0 && dy <= 1) continue;
                        fixedLevel.setBlockAndUpdate(vanePos.offset(dx, dy, dz), Blocks.STONE.defaultBlockState());
                    }
                }
            }
            fixedLevel.setBlockAndUpdate(gaugePos.above(2), Blocks.STONE.defaultBlockState());

            // RoomAir 探索を進めて INDOOR を確定させる
            RoomAir.get(fixedLevel).sample(vanePos.above(), 3600L);
            for (int i = 0; i < 8; i++) RoomAir.get(fixedLevel).work();

            rightClickBlock(fixedLevel, player, vanePos, false);
            rightClickBlock(fixedLevel, player, gaugePos, false);
            var memo = player.getData(ClimateContent.WEATHER_MEMO);
            helper.assertTrue(!memo.hasWind, "固定マップ屋内の風向計は観測拒否");
            helper.assertTrue(!memo.hasRain, "固定マップ遮蔽下の雨量計は観測拒否");
            var condsBefore = ResearchProgress.get(server).conditions(team.id());
            helper.assertTrue(!condsBefore.contains("ashen_frontier:weather_observation:wind_vane"), "屋内拒否時はwind_vane研究未報告");
            helper.assertTrue(!condsBefore.contains("ashen_frontier:weather_observation:rain_gauge"), "遮蔽拒否時はrain_gauge研究未報告");

            // 2. 囲いと屋根を撤去して露天にする
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        if (dx == 0 && dz == 0 && dy == 0) continue;
                        fixedLevel.setBlockAndUpdate(vanePos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                    }
                }
            }
            fixedLevel.setBlockAndUpdate(gaugePos.above(2), Blocks.AIR.defaultBlockState());

            var gaugeEntity = (RainGaugeEntity) fixedLevel.getBlockEntity(gaugePos);
            helper.assertTrue(gaugeEntity != null && gaugeEntity.fromTick() == 3600L, "設置直後に fromTick が初期化される");

            // 3. 風向計の屋外観測 -> メモ記録 + 研究条件報告（コロン区切り正本形式）
            rightClickBlock(fixedLevel, player, vanePos, false);
            helper.assertTrue(memo.hasWind && memo.windTick == 3600L, "屋外右クリックで風向メモと観測時刻が記録される");
            helper.assertTrue(ResearchProgress.get(server).conditions(team.id())
                    .contains("ashen_frontier:weather_observation:wind_vane"), "wind_vane 研究条件が報告される");

            // 4. 雨量計の長期遅延積算（fromTick=0 -> now=3600、複数クリックで段階前進・完了することを検証）
            gaugeEntity.reset(0L);
            for (int click = 0; click < 32 && !memo.hasRain; click++) {
                rightClickBlock(fixedLevel, player, gaugePos, false);
            }
            helper.assertTrue(memo.hasRain && memo.rainFromTick == 0L && memo.rainToTick == 3600L,
                    "露天右クリックで遅延積算が完了しメモと積算期間が記録される");
            helper.assertTrue(ResearchProgress.get(server).conditions(team.id())
                    .contains("ashen_frontier:weather_observation:rain_gauge"), "rain_gauge 研究条件が報告される");

            // 5. Shift+右クリックでリセット -> fromTick と accumulatedThroughTick が now へ戻る
            rightClickBlock(fixedLevel, player, gaugePos, true);
            helper.assertTrue(gaugeEntity.fromTick() == 3600L && gaugeEntity.accumulatedThroughTick() == 3600L,
                    "Shift+右クリックで積算がリセットされる");

            // 6. C06 保持登録が増えていないこと
            int retentionAfter = RoomAir.get(fixedLevel).retentionUsage().registeredPositions();
            helper.assertTrue(retentionAfter == retentionBefore, "観測器はC06保持登録を増やさない");
        } finally {
            IOUtilities.waitUntilIOWorkerComplete();
            try (var walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignored) {}
                });
            }
        }
        helper.succeed();
    }

    private static void rightClickBlock(ServerLevel level, ServerPlayer player, BlockPos pos, boolean shift) {
        player.setShiftKeyDown(shift);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var state = level.getBlockState(pos);
        var itemRes = state.useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
        if (itemRes == net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            state.useWithoutItem(level, player, hit);
        }
        player.setShiftKeyDown(false);
    }
}
