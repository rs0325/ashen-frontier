package io.github.rs0325.ashenfrontier.climate;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Lifecycle;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.testing.ThreadCpuClock;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceDefinition;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.world.DynamicWaterSources;
import io.github.rs0325.ashenfrontier.world.FixedMapChunkGenerator;
import io.github.rs0325.ashenfrontier.world.FixedMapData;
import io.github.rs0325.ashenfrontier.world.SeasonalSnowZones;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.AABB;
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

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SeasonalSnowGameTests {
    private static final WaterSourceKey.MapRef MAP_REF = new WaterSourceKey.MapRef(
            "earth_002", 1, "0".repeat(64));
    private static final long MEMORY_BUDGET_BYTES = 8L * 1024L * 1024L;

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

    private static List<WaterSourceDefinition> sourceCatalogue() {
        var defs = new ArrayList<WaterSourceDefinition>();
        for (var spec : HydrologyModel.specs().values()) {
            long cap = 100_000_000_000L;
            long init = 50_000_000_000L;
            var kind = WaterSourceKey.Kind.valueOf(spec.kindName());
            defs.add(new WaterSourceDefinition(new WaterSourceKey(MAP_REF, kind, spec.localKey()),
                    AshenFrontierCore.id(spec.qualityPath()), Optional.of(new WaterSourceDefinition.Stock(cap, init))));
        }
        return List.copyOf(defs);
    }

    private static Map<String, DynamicWaterSources.CellWeights> singleCellWeights(int cell) {
        var map = new HashMap<String, DynamicWaterSources.CellWeights>();
        var w = new DynamicWaterSources.CellWeights(new int[]{cell}, new double[]{1.0});
        for (var spec : HydrologyModel.specs().values()) map.put(spec.localKey(), w);
        return map;
    }

    private static void clearColumnAbove(ServerLevel level, BlockPos pos) {
        for (int y = pos.getY(); y < level.getMaxBuildHeight(); y++) {
            level.setBlock(new BlockPos(pos.getX(), y, pos.getZ()), Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /** 固定マップ上で12×12の試験領域が完全に陸地かつ非除外域となるチャンク基準座標を探す。 */
    private static BlockPos findEligibleLandOrigin(ServerLevel level) {
        var mapData = FixedMapData.require(ClimateQuery.mapVersion(level).orElseThrow());
        var entrance = SeasonalSnowZones.surfaceEntrance(level);
        for (int cx = -420; cx <= -380; cx++) {
            for (int cz = -530; cz <= -490; cz++) {
                int minX = (cx << 4) + 2;
                int minZ = (cz << 4) + 2;
                boolean ok = true;
                for (int dx = -1; dx <= 12 && ok; dx++) {
                    for (int dz = -1; dz <= 12 && ok; dz++) {
                        int x = minX + dx;
                        int z = minZ + dz;
                        if (SeasonalSnowZones.isSnowExcluded(mapData, x, z) || mapData.waterSurface(x, z) != Integer.MIN_VALUE) {
                            ok = false;
                        }
                        if (entrance != null) {
                            long ex = (long) x - entrance.getX();
                            long ez = (long) z - entrance.getZ();
                            if (ex * ex + ez * ez <= 16L * 16L) ok = false;
                        }
                    }
                }
                if (ok) {
                    int y = Math.max(80, (int) Math.ceil(mapData.height(minX + 6, minZ + 6)) + 10);
                    return new BlockPos(minX, y, minZ);
                }
            }
        }
        throw new IllegalStateException("試験用の非除外陸地チャンクが見つかりません");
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

    /** 適格地表への1〜4層配置、各種除外（屋内・未確定屋根・入口・歩道・農地・水際・常雪・初期素材）、128列/tick上限を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void seasonalSnowPlacementExclusionsAndQueueBudget(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            BlockPos origin = findEligibleLandOrigin(f.level);
            for (int dx = 0; dx < 12; dx++) {
                for (int dz = 0; dz < 12; dz++) {
                    BlockPos floor = origin.offset(dx, 0, dz);
                    f.level.setBlock(floor.below(), Blocks.STONE.defaultBlockState(), 3);
                    f.level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
                    clearColumnAbove(f.level, floor.above());
                }
            }

            // 1) 適格地表
            BlockPos eligible = origin.offset(0, 0, 0);
            // 2) 農地
            BlockPos farmland = origin.offset(2, 0, 0);
            f.level.setBlock(farmland, Blocks.FARMLAND.defaultBlockState(), 3);
            // 3) 歩行床（草の道）
            BlockPos path = origin.offset(4, 0, 0);
            f.level.setBlock(path, Blocks.DIRT_PATH.defaultBlockState(), 3);
            // 4) 水面と水際（1B隣接）
            BlockPos waterPos = origin.offset(6, 0, 0);
            BlockPos shorePos = origin.offset(7, 0, 0);
            f.level.setBlock(waterPos, Blocks.WATER.defaultBlockState(), 3);
            // 5) 入口（ドア隣接）
            BlockPos doorPos = origin.offset(9, 1, 0);
            BlockPos entranceFloor = origin.offset(10, 0, 0);
            f.level.setBlock(doorPos, Blocks.OAK_DOOR.defaultBlockState(), 3);
            // 6) M2常雪（S1追跡外のバニラ雪層）
            BlockPos permSnow = origin.offset(0, 1, 3);
            f.level.setBlock(permSnow, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 6), 3);
            // 7) 初期素材・草（非フル面ブロック）
            BlockPos grassPos = origin.offset(2, 1, 3);
            f.level.setBlock(grassPos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            f.level.setBlock(grassPos, Blocks.SHORT_GRASS.defaultBlockState(), 3);
            // 8) 未確定の庇（下が空気だが屋内確定していない屋根）
            BlockPos overhang = origin.offset(4, 3, 3);
            f.level.setBlock(overhang, Blocks.STONE.defaultBlockState(), 3);
            // 9) 確定済みINDOORの室と屋根上
            BlockPos roomCenter = origin.offset(8, 1, 6);
            for (int rx = -2; rx <= 2; rx++) {
                for (int rz = -2; rz <= 2; rz++) {
                    for (int ry = -1; ry <= 3; ry++) {
                        boolean wall = rx == -2 || rx == 2 || rz == -2 || rz == 2 || ry == -1 || ry == 3;
                        f.level.setBlock(roomCenter.offset(rx, ry, rz),
                                (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
                    }
                }
            }
            var rooms = RoomAir.get(f.level);
            BlockPos indoorAir = roomCenter.above(); // y = roomCenter.y + 1, ceiling is y = roomCenter.y + 3
            rooms.sample(indoorAir, 0);
            for (int n = 0; n < 2000 && !rooms.isConfirmedIndoor(indoorAir); n++) {
                rooms.work();
                EnvironmentProvider.get(f.level).work(Long.MAX_VALUE, 8192);
            }
            h.assertTrue(rooms.isConfirmedIndoor(indoorAir), "室内がINDOORとして確定する");
            BlockPos confirmedRoof = roomCenter.offset(0, 3, 0); // 直下(0,2,0)はINDOOR

            // SWE = 12.0 kg/m²（>= 8.0 なので上限4層 = 1/2 B になる）
            int cell = SeasonalSnowModel.cellIndex(eligible.getX(), eligible.getZ());
            SeasonalSnowStore.get(f.level).setCellSwe(cell, 12.0, 0.0);
            ChunkPos chunkPos = new ChunkPos(eligible);
            SeasonalSnowService.enqueueChunkForTest(f.level, chunkPos);

            // 128列/tick上限：1回目はちょうど128列だけ処理、2回目で残り128列を完了
            int firstBatch = SeasonalSnowService.processSurfaceForTest(f.level, 128);
            int secondBatch = SeasonalSnowService.processSurfaceForTest(f.level, 128);
            h.assertTrue(firstBatch == 128 && secondBatch == 128,
                    "128列/tick上限で256列を2回に分割処理: " + firstBatch + "/" + secondBatch);

            // 適格地表は最大4層（1/2 B）かつS1追跡済み
            var eligibleState = f.level.getBlockState(eligible.above());
            h.assertTrue(eligibleState.is(Blocks.SNOW) && eligibleState.getValue(SnowLayerBlock.LAYERS) == 4,
                    "適格地表は最大4層: " + eligibleState);
            h.assertTrue(SeasonalSnowChunk.isSeasonal(f.level, eligible.above()), "S1追跡フラグが付く");

            // 各種除外の確認
            h.assertTrue(f.level.getBlockState(farmland.above()).isAir(), "農地の上は除外");
            h.assertTrue(f.level.getBlockState(path.above()).isAir(), "歩行床(dirt_path)の上は除外");
            h.assertTrue(f.level.getBlockState(waterPos.above()).isAir(), "水面の上は除外");
            h.assertTrue(f.level.getBlockState(shorePos.above()).isAir(), "水際(水面隣接1B)は除外");
            h.assertTrue(f.level.getBlockState(entranceFloor.above()).isAir(), "入口(ドア隣接)は除外");
            h.assertTrue(f.level.getBlockState(grassPos).is(Blocks.SHORT_GRASS), "初期素材・草を雪で上書きしない");
            h.assertTrue(f.level.getBlockState(overhang.above()).isAir(), "屋内未確定の庇上は除外");
            h.assertTrue(f.level.getBlockState(roomCenter).isAir(), "屋内床には積もらない");
            h.assertTrue(f.level.getBlockState(confirmedRoof.above()).is(Blocks.SNOW)
                    && f.level.getBlockState(confirmedRoof.above()).getValue(SnowLayerBlock.LAYERS) == 4,
                    "支持＋屋内確定済みの屋根上には積もる");

            // M2常雪は上書きされず、SWE=0の融雪でも消えない
            h.assertTrue(f.level.getBlockState(permSnow).is(Blocks.SNOW)
                    && f.level.getBlockState(permSnow).getValue(SnowLayerBlock.LAYERS) == 6,
                    "M2常雪(6層)を上書きしない");

            SeasonalSnowStore.get(f.level).setCellSwe(cell, 0.0, 0.0);
            SeasonalSnowService.enqueueChunkForTest(f.level, chunkPos);
            SeasonalSnowService.processSurfaceForTest(f.level, 128);
            SeasonalSnowService.processSurfaceForTest(f.level, 128);
            h.assertTrue(f.level.getBlockState(eligible.above()).isAir(), "融雪(SWE=0)でS1雪層が除去される");
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(f.level, eligible.above()), "除去後にS1追跡も消える");
            h.assertTrue(f.level.getBlockState(permSnow).is(Blocks.SNOW)
                    && f.level.getBlockState(permSnow).getValue(SnowLayerBlock.LAYERS) == 6,
                    "SWE=0でもM2常雪は消えない");
        }
        h.succeed();
    }

    /** 実プレイヤーのシャベル・素手破壊および支持破壊で雪アイテムがドロップせずSWEが減算されることを検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void breakingSeasonalSnowDropsNothingAndDeductsSwe(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            BlockPos base = findEligibleLandOrigin(f.level);
            BlockPos shovelPos = base.above();
            BlockPos handPos = base.offset(2, 1, 0);
            BlockPos supportPos = base.offset(4, 0, 0);
            BlockPos supportSnowPos = supportPos.above();

            for (var p : List.of(base, base.offset(2, 0, 0), supportPos)) {
                f.level.setBlock(p.below(), Blocks.STONE.defaultBlockState(), 3);
                f.level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
                clearColumnAbove(f.level, p.above());
            }

            // SWE = 4.0 kg/m² -> 2層
            int cell = SeasonalSnowModel.cellIndex(base.getX(), base.getZ());
            var store = SeasonalSnowStore.get(f.level);
            store.setCellSwe(cell, 4.0, 0.0);
            ChunkPos cp = new ChunkPos(base);
            SeasonalSnowService.enqueueChunkForTest(f.level, cp);
            SeasonalSnowService.processSurfaceForTest(f.level, 256);

            h.assertTrue(f.level.getBlockState(shovelPos).is(Blocks.SNOW)
                    && f.level.getBlockState(shovelPos).getValue(SnowLayerBlock.LAYERS) == 2, "2層配置");
            h.assertTrue(f.level.getBlockState(handPos).is(Blocks.SNOW), "素手テスト位置にも配置");
            h.assertTrue(f.level.getBlockState(supportSnowPos).is(Blocks.SNOW), "支持破壊テスト位置にも配置");

            var player = FakePlayerFactory.get(f.level, new GameProfile(UUID.randomUUID(), "snow_breaker"));
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
            f.level.addNewPlayer(player);

            // 1) シャベル実破壊（destroyBlock経路：BreakEvent + BlockDropsEvent）
            double cellBefore = store.totalSwe(cell);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SHOVEL));
            h.assertTrue(player.gameMode.destroyBlock(shovelPos), "シャベルで季節雪を破壊できる");
            var drops = f.level.getEntitiesOfClass(ItemEntity.class, new AABB(shovelPos).inflate(3.0));
            h.assertTrue(drops.isEmpty(), "シャベル破壊で雪玉/雪アイテムがドロップしない: " + drops.size());
            h.assertTrue(store.effectiveColumnSwe(shovelPos.getX(), shovelPos.getZ()) == 0.0,
                    "破壊列の有効SWEが0に減算される");
            h.assertTrue(store.totalSwe(cell) < cellBefore && store.totalSwe(cell) >= 0.0,
                    "セルSWEから層分が減算され負にならない");
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(f.level, shovelPos), "追跡が解除される");

            // 再反映しても破壊済み列へ即座に再出現しない
            SeasonalSnowService.enqueueChunkForTest(f.level, cp);
            SeasonalSnowService.processSurfaceForTest(f.level, 256);
            h.assertTrue(f.level.getBlockState(shovelPos).isAir(), "破壊済み列へ再反映で増殖しない");

            // 2) 素手実破壊（サバイバル素手：BreakEventのみ発火）
            int handLayers = f.level.getBlockState(handPos).getValue(SnowLayerBlock.LAYERS);
            double handBefore = store.effectiveColumnSwe(handPos.getX(), handPos.getZ());
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.assertTrue(player.gameMode.destroyBlock(handPos), "素手で季節雪を破壊できる");
            double handAfter = store.effectiveColumnSwe(handPos.getX(), handPos.getZ());
            double expectedHandAfter = Math.max(0.0, handBefore - SeasonalSnowModel.breakDeductionKgM2(handLayers));
            h.assertTrue(Math.abs(handAfter - expectedHandAfter) < 1e-3 && SeasonalSnowModel.layersForSwe(handAfter) == 0,
                    "素手破壊でも層分SWEが減算される: before=" + handBefore + " layers=" + handLayers + " after=" + handAfter);
            h.assertTrue(f.level.getEntitiesOfClass(ItemEntity.class, new AABB(handPos).inflate(3.0)).isEmpty(),
                    "素手破壊でもドロップなし");

            // 3) 支持ブロック破壊による連鎖消滅（BlockDropsEventのみ発火）
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            h.assertTrue(player.gameMode.destroyBlock(supportPos), "支持ブロックを破壊");
            var snowDrops = f.level.getEntitiesOfClass(ItemEntity.class, new AABB(supportSnowPos).inflate(3.0))
                    .stream().filter(e -> e.getItem().is(Items.SNOWBALL) || e.getItem().is(Items.SNOW)).toList();
            h.assertTrue(snowDrops.isEmpty(), "支持破壊でも雪アイテムがドロップしない");
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(f.level, supportSnowPos), "支持破壊で追跡解除");
        }
        h.succeed();
    }

    /** 降雪→SWE保留→Degree-Day融雪→#136水源回復の品質分離と一回計上を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void snowfallRetainedAndMeltRechargesHydrologyByQuality(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            var defs = sourceCatalogue();
            WaterSources.initializeNewWorld(f.level, MAP_REF, defs, (l, p, k) -> Optional.empty());
            var weights = singleCellWeights(0);
            var a01 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a01_central");
            var a02 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            var a03 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a03_mining");
            long initA01 = WaterSources.remainingMg(f.level, a01).orElseThrow();
            long initA02 = WaterSources.remainingMg(f.level, a02).orElseThrow();
            long initA03 = WaterSources.remainingMg(f.level, a03).orElseThrow();

            SeasonalSnowService.attach(f.level);
            var meltInput = HydrologyService.meltInput(f.level);

            // 1) 氷点下・通常雪 [0, 600] (2160 GAME秒): SWEに保留、水源は0 mg
            f.clock.setGameTime(600);
            var normalSnow = uniformFrame(0, 0.0, 1.0e-3, 0, 0.0);
            SeasonalSnowService.applyFrameForTest(f.level, normalSnow, 0, 600, 2160.0, 268.15);
            HydrologyService.applyFrame(f.level, normalSnow, 0, 600, 2160.0, weights, meltInput);
            h.assertTrue(Math.abs(SeasonalSnowStore.get(f.level).rawSwe(0) - 2.16) < 1e-9, "通常雪2.16 kg/m²保留");
            h.assertTrue(WaterSources.remainingMg(f.level, a02).orElseThrow() == initA02, "降雪中はa02へ即時涵養しない");
            h.assertTrue(WaterSources.remainingMg(f.level, a03).orElseThrow() == initA03, "降雪中はa03へ即時涵養しない");

            // 2) 氷点下・汚染雪 [600, 1200]: contaminatedSweに保留、水源は0 mg
            f.clock.setGameTime(1200);
            var acidSnow = uniformFrame(600, 0.0, 5.0e-4, WeatherEvent.ACID_RAIN.bit(), 0.0);
            SeasonalSnowService.applyFrameForTest(f.level, acidSnow, 600, 1200, 2160.0, 268.15);
            HydrologyService.applyFrame(f.level, acidSnow, 600, 1200, 2160.0, weights, meltInput);
            h.assertTrue(Math.abs(SeasonalSnowStore.get(f.level).contaminatedSwe(0) - 1.08) < 1e-9, "汚染雪1.08 kg/m²保留");
            h.assertTrue(WaterSources.remainingMg(f.level, a03).orElseThrow() == initA03, "汚染降雪中も即時涵養しない");

            // 3) 気温上昇(283.15 K = +10°C)・降水なし [1200, 1800]: 全量融雪→品質別にa02/a03へ1回だけ涵養
            f.clock.setGameTime(1800);
            var dryWarm = uniformFrame(1200, 0.0, 0.0, 0, 0.0);
            SeasonalSnowService.applyFrameForTest(f.level, dryWarm, 1200, 1800, 86_400.0, 283.15);
            HydrologyService.applyFrame(f.level, dryWarm, 1200, 1800, 86_400.0, weights, meltInput);

            h.assertTrue(SeasonalSnowStore.get(f.level).totalSwe(0) == 0.0, "全量融雪でSWE=0");
            // 期待涵養量: a02 (A=772,100, c_r=0.15) × 2.16 kg/m² × 1e6 = 250,160,400,000 mg（容量100Bに飽和 -> +50B）
            // a03 (A=487,650, c_r=0.05) × 1.08 kg/m² × 1e6 = 26,333,100,000 mg
            long afterA01 = WaterSources.remainingMg(f.level, a01).orElseThrow();
            long afterA02 = WaterSources.remainingMg(f.level, a02).orElseThrow();
            long afterA03 = WaterSources.remainingMg(f.level, a03).orElseThrow();
            h.assertTrue(afterA01 == initA01, "clean帯水層a01は融雪でも増えない");
            h.assertTrue(afterA02 == 100_000_000_000L, "通常融雪でraw帯水層a02が回復: " + afterA02);
            h.assertTrue(afterA03 == initA03 + 26_333_100_000L,
                    "汚染融雪のみがa03へ厳密一致で涵養: " + (afterA03 - initA03));

            // 同一区間の再送はWaterSources側で冪等（重複計上しない）
            HydrologyService.applyFrame(f.level, dryWarm, 1200, 1800, 86_400.0, weights, meltInput);
            h.assertTrue(WaterSources.remainingMg(f.level, a03).orElseThrow() == afterA03, "再送で重複加算しない");
        }
        h.succeed();
    }

    /** 保存再起動・未ロード復帰・日長変更・実Weather/Hydrology接続と破損NBT拒否を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void saveReloadUnloadedRecoveryAndCorruptNbt(GameTestHelper h) throws Exception {
        // 破損NBT拒否の確認
        var badFormat = new CompoundTag();
        badFormat.putInt("format", 99);
        assertThrowsIllegalState(h, () -> SeasonalSnowStore.verify(badFormat), "未知formatを拒否");

        var badSweLen = new CompoundTag();
        badSweLen.putInt("format", 1);
        badSweLen.putLong("through_tick", 0L);
        badSweLen.putLongArray("raw_swe", new long[10]);
        badSweLen.putLongArray("contaminated_swe", new long[10]);
        badSweLen.put("melt_records", new ListTag());
        assertThrowsIllegalState(h, () -> SeasonalSnowStore.verify(badSweLen), "配列長不正を拒否");

        var badList = new CompoundTag();
        badList.putInt("format", 1);
        badList.putLong("through_tick", 0L);
        badList.putLongArray("raw_swe", new long[WeatherFrame.CELLS]);
        badList.putLongArray("contaminated_swe", new long[WeatherFrame.CELLS]);
        var ints = new ListTag();
        ints.add(IntTag.valueOf(1));
        badList.put("melt_records", ints);
        assertThrowsIllegalState(h, () -> SeasonalSnowStore.verify(badList), "melt_records要素型不正を拒否");

        // 実保存再起動＋日長変更＋実Weather/Hydrology接続
        var server = h.getLevel().getServer();
        var preset = ResourceKey.create(Registries.WORLD_PRESET, AshenFrontierCore.id("fixed_map"));
        var generator = (FixedMapChunkGenerator) h.getLevel().registryAccess().registryOrThrow(Registries.WORLD_PRESET)
                .getHolderOrThrow(preset).value().createWorldDimensions().overworld();
        var type = h.getLevel().registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, AshenFrontierCore.id("fixed_map")));
        Path tempDir = Files.createTempDirectory(Path.of("."), "seasonal-snow-178-");
        try {
            var defs = sourceCatalogue();
            var a02 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            double savedRaw0, savedCont0;
            long savedThrough;

            // セッション1: 実WeatherService -> SeasonalSnowService -> HydrologyService を600 tickまで進め、日長変更後に保存
            var clock1 = new PrimaryLevelData(server.getWorldData().getLevelSettings(), new WorldOptions(73, false, false),
                    PrimaryLevelData.SpecialWorldProperty.NONE, Lifecycle.stable());
            clock1.setGameTime(0);
            var access1 = LevelStorageSource.createDefault(tempDir).createAccess("reload");
            var level1 = new ServerLevel(server, Util.backgroundExecutor(), access1, clock1, Level.OVERWORLD,
                    new LevelStem(type, generator), LoggerChunkProgressListener.createCompleted(), false, 73, List.of(), false, null);
            try {
                WaterSources.initializeNewWorld(level1, MAP_REF, defs, (l, p, k) -> Optional.empty());
                clock1.setGameTime(600);
                EnvironmentBudget.activate(level1);
                SeasonalSnowService.attach(level1);
                // 初期SWEを一部設定し、通常進行の保存復元を確かめる
                SeasonalSnowStore.get(level1).setCellSwe(0, 5.25, 1.75);
                for (int n = 0; n < 300 && WaterSources.rechargeThroughTick(level1, a02) < 600; n++) {
                    EnvironmentBudget.beginTick(server);
                    WeatherService.work(level1);
                    SeasonalSnowService.work(level1);
                    HydrologyService.work(level1);
                }
                h.assertTrue(SeasonalSnowStore.get(level1).throughTick() == 600L, "セッション1でSWEが600まで確定");
                h.assertTrue(WaterSources.rechargeThroughTick(level1, a02) == 600L, "セッション1で水源が600まで確定");
                // 日長変更を境界600で記録
                h.assertTrue(ClimateClock.get(level1).changeDayLength(600L, 12000L), "日長変更を記録");
                savedRaw0 = SeasonalSnowStore.get(level1).rawSwe(0);
                savedCont0 = SeasonalSnowStore.get(level1).contaminatedSwe(0);
                savedThrough = SeasonalSnowStore.get(level1).throughTick();
                level1.getDataStorage().save();
                IOUtilities.waitUntilIOWorkerComplete();
            } finally {
                EnvironmentProvider.detach(level1);
                SeasonalSnowService.detach(level1);
                HydrologyService.detach(level1);
                level1.close();
                access1.close();
            }

            // セッション2: 睡眠skip / 長期未ロード相当（600 -> 2400 tick）へ飛ばして復帰・一致検証
            var clock2 = new PrimaryLevelData(server.getWorldData().getLevelSettings(), new WorldOptions(73, false, false),
                    PrimaryLevelData.SpecialWorldProperty.NONE, Lifecycle.stable());
            clock2.setGameTime(2400);
            var access2 = LevelStorageSource.createDefault(tempDir).createAccess("reload");
            var level2 = new ServerLevel(server, Util.backgroundExecutor(), access2, clock2, Level.OVERWORLD,
                    new LevelStem(type, generator), LoggerChunkProgressListener.createCompleted(), false, 73, List.of(), false, null);
            try {
                WaterSources.bindDefinitions(level2, MAP_REF, defs, (l, p, k) -> Optional.empty());
                var loaded = SeasonalSnowStore.get(level2);
                h.assertTrue(loaded.throughTick() == savedThrough, "再起動後もthroughTickが一致");
                h.assertTrue(loaded.rawSwe(0) == savedRaw0 && loaded.contaminatedSwe(0) == savedCont0,
                        "再起動後もSWEが完全一致");

                EnvironmentBudget.activate(level2);
                SeasonalSnowService.attach(level2);
                for (int n = 0; n < 500 && WaterSources.rechargeThroughTick(level2, a02) < 2400; n++) {
                    EnvironmentBudget.beginTick(server);
                    WeatherService.work(level2);
                    SeasonalSnowService.work(level2);
                    HydrologyService.work(level2);
                }
                h.assertTrue(WeatherStore.get(level2).current.tick() == 2400L, "気象が2400まで復帰");
                h.assertTrue(SeasonalSnowStore.get(level2).throughTick() == 2400L, "SWEが日長変更・skip後に2400まで一致");
                h.assertTrue(WaterSources.rechargeThroughTick(level2, a02) == 2400L, "水文cursorが2400まで一致");
                // 次tickで消費済みの最終融雪記録が回収されることを確認
                EnvironmentBudget.beginTick(server);
                SeasonalSnowService.work(level2);
                h.assertTrue(SeasonalSnowStore.get(level2).meltRecordCount() == 0, "消費済み融雪記録が回収される");
            } finally {
                EnvironmentProvider.detach(level2);
                SeasonalSnowService.detach(level2);
                HydrologyService.detach(level2);
                level2.close();
                access2.close();
            }
        } finally {
            deleteRecursively(tempDir);
        }
        h.succeed();
    }

    /** 128列/tick反映＋SWE更新＋水文連携の性能(p95<1ms, p99<3ms)とメモリ予算(<8 MiB)を共通時計方式で実測する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void seasonalSnowPerformanceAndMemoryStayWithinBudget(GameTestHelper h) throws Exception {
        var cpu = new ThreadCpuClock();
        boolean useCpu = cpu.useCpu("seasonal_snow_178_budget", 1_000_000);
        // 共通計測方式：ウォームアップ1パス＋本計測3パスの中央値
        measurePass(h, cpu, useCpu);
        double[] p95s = new double[3];
        double[] p99s = new double[3];
        double[] wallP95s = new double[3];
        double[] wallP99s = new double[3];
        long maxBytes = 0L;
        for (int pass = 0; pass < 3; pass++) {
            var m = measurePass(h, cpu, useCpu);
            p95s[pass] = m.selectedP95Ms();
            p99s[pass] = m.selectedP99Ms();
            wallP95s[pass] = m.wallP95Ms();
            wallP99s[pass] = m.wallP99Ms();
            maxBytes = Math.max(maxBytes, m.memoryBytes());
        }
        double medianP95 = median3(p95s);
        double medianP99 = median3(p99s);
        LogUtils.getLogger().info(
                "M3-178 seasonal snow budget clock={} passes=3 pass_p95_ms={} pass_p99_ms={} median_p95_ms={} median_p99_ms={} wall_median_p95_ms={} wall_median_p99_ms={} memory_bytes={}",
                useCpu ? "cpu" : "wall", Arrays.toString(p95s), Arrays.toString(p99s),
                medianP95, medianP99, median3(wallP95s), median3(wallP99s), maxBytes);
        h.assertTrue(medianP95 < 1.0 && medianP99 < 3.0,
                "季節積雪処理が性能目標内(p95<1ms, p99<3ms): p95=" + medianP95 + " p99=" + medianP99);
        h.assertTrue(maxBytes < MEMORY_BUDGET_BYTES,
                "季節積雪の台帳＋キューが8 MiB予算内: " + maxBytes + " bytes");
        h.succeed();
    }

    private record PassMetrics(double selectedP95Ms, double selectedP99Ms, double wallP95Ms, double wallP99Ms, long memoryBytes) {}

    private static double median3(double[] values) {
        double[] copy = values.clone();
        Arrays.sort(copy);
        return copy[1];
    }

    private static PassMetrics measurePass(GameTestHelper h, ThreadCpuClock cpu, boolean useCpu) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            var server = f.level.getServer();
            var version = ClimateQuery.mapVersion(f.level).orElseThrow();
            DynamicWaterSources.weatherCellWeights(version);
            WaterSources.initializeNewWorld(f.level, MAP_REF, sourceCatalogue(), (l, p, k) -> Optional.empty());
            EnvironmentBudget.activate(f.level);
            SeasonalSnowService.attach(f.level);

            // 5ステップ(3000 tick)分の気象を確定させる
            f.clock.setGameTime(3000);
            for (int n = 0; n < 400 && WeatherStore.get(f.level).current.tick() < 3000; n++) {
                EnvironmentBudget.beginTick(server);
                WeatherService.work(f.level);
            }
            h.assertTrue(WeatherStore.get(f.level).current.tick() == 3000L, "気象が3000 tickまで確定");

            // 周辺4チャンク（実陸地）をキューへ積み、128列/tick反映とSWE/水文追従を同時に計測する
            BlockPos landOrigin = findEligibleLandOrigin(f.level);
            ChunkPos center = new ChunkPos(landOrigin);
            int cell = SeasonalSnowModel.cellIndex(landOrigin.getX(), landOrigin.getZ());
            SeasonalSnowStore.get(f.level).setCellSwe(cell, 4.0, 0.0);
            for (int dx = 0; dx < 2; dx++) {
                for (int dz = 0; dz < 2; dz++) {
                    ChunkPos cp = new ChunkPos(center.x + dx, center.z + dz);
                    f.level.getChunk(cp.x, cp.z);
                    SeasonalSnowService.enqueueChunkForTest(f.level, cp);
                }
            }

            long[] selectedNs = new long[200];
            long[] wallNs = new long[200];
            long peakBytes = 0L;
            for (int i = 0; i < selectedNs.length; i++) {
                EnvironmentBudget.beginTick(server);
                long w0 = System.nanoTime();
                long c0 = useCpu ? cpu.now() : w0;
                SeasonalSnowService.work(f.level);
                HydrologyService.work(f.level);
                long c1 = useCpu ? cpu.now() : System.nanoTime();
                long w1 = System.nanoTime();
                selectedNs[i] = c1 - c0;
                wallNs[i] = w1 - w0;
                peakBytes = Math.max(peakBytes, SeasonalSnowService.estimatedMemoryBytes(f.level));
            }
            h.assertTrue(SeasonalSnowStore.get(f.level).throughTick() == 3000L, "SWEが3000 tickまで追従");
            var a02 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            h.assertTrue(WaterSources.rechargeThroughTick(f.level, a02) == 3000L, "水文が3000 tickまで追従");

            Arrays.sort(selectedNs);
            Arrays.sort(wallNs);
            int i95 = (int) Math.floor(selectedNs.length * 0.95);
            int i99 = (int) Math.floor(selectedNs.length * 0.99);
            return new PassMetrics(
                    selectedNs[i95] / 1e6, selectedNs[i99] / 1e6,
                    wallNs[i95] / 1e6, wallNs[i99] / 1e6, peakBytes);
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
}
