package io.github.rs0325.ashenfrontier.climate;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Lifecycle;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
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
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.AABB;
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

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SeasonalSnowGameTests {
    private static final WaterSourceKey.MapRef MAP_REF = new WaterSourceKey.MapRef(
            "earth_002", 1, "0".repeat(64));
    private static final long MEMORY_BUDGET_BYTES = 8L * 1024L * 1024L;

    /** WaterSources.dataFileがメインOVERWORLDと衝突しない独立ディメンション付き隔離レベル。 */
    private static final class IsolatedLevel implements AutoCloseable {
        final Path tempDir;
        final LevelStorageSource.LevelStorageAccess access;
        final PrimaryLevelData clock;
        final ResourceKey<Level> dimension;
        final ServerLevel level;

        IsolatedLevel(GameTestHelper h, long seed) throws Exception {
            this(h.getLevel().getServer(), h.getLevel(), Files.createTempDirectory(Path.of("."), "snow-178-"),
                    "isolated", uniqueDimKey(), seed);
        }

        IsolatedLevel(MinecraftServer server, ServerLevel template, Path tempDir, String saveName,
                      ResourceKey<Level> dimension, long seed) throws Exception {
            this.tempDir = tempDir;
            this.dimension = dimension;
            var preset = ResourceKey.create(Registries.WORLD_PRESET, AshenFrontierCore.id("fixed_map"));
            var generator = (FixedMapChunkGenerator) template.registryAccess().registryOrThrow(Registries.WORLD_PRESET)
                    .getHolderOrThrow(preset).value().createWorldDimensions().overworld();
            var type = template.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                    .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, AshenFrontierCore.id("fixed_map")));
            this.clock = new PrimaryLevelData(server.getWorldData().getLevelSettings(), new WorldOptions(seed, false, false),
                    PrimaryLevelData.SpecialWorldProperty.NONE, Lifecycle.stable());
            this.clock.setGameTime(0);
            this.access = LevelStorageSource.createDefault(tempDir).createAccess(saveName);
            this.level = new ServerLevel(server, Util.backgroundExecutor(), access, clock, dimension,
                    new LevelStem(type, generator), LoggerChunkProgressListener.createCompleted(), false, seed, List.of(), false, null);
            ClimateQuery.registerTestLevel(this.level);
        }

        @Override
        public void close() throws Exception {
            ClimateQuery.unregisterTestLevel(level);
            EnvironmentProvider.detach(level);
            SeasonalSnowService.detach(level);
            HydrologyService.detach(level);
            level.close();
            access.close();
            deleteRecursively(tempDir);
        }
    }

    private static ResourceKey<Level> uniqueDimKey() {
        return ResourceKey.create(Registries.DIMENSION,
                AshenFrontierCore.id("seasonal_snow_test_" + UUID.randomUUID().toString().replace("-", "")));
    }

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
        var version = ClimateQuery.mapVersion(level).orElseThrow();
        var mapData = FixedMapData.require(version);
        var entrance = SeasonalSnowZones.surfaceEntrance(level);
        for (int cx = -420; cx <= -380; cx++) {
            for (int cz = -530; cz <= -490; cz++) {
                int minX = (cx << 4) + 2;
                int minZ = (cz << 4) + 2;
                int y = Math.max(80, (int) Math.ceil(mapData.height(minX + 6, minZ + 6)) + 10);
                boolean ok = true;
                for (int dx = -1; dx <= 12 && ok; dx++) {
                    for (int dz = -1; dz <= 12 && ok; dz++) {
                        int x = minX + dx;
                        int z = minZ + dz;
                        if (SeasonalSnowZones.isSnowExcluded(version, mapData, x, y + 1, z)
                                || mapData.waterSurface(x, z) != Integer.MIN_VALUE) {
                            ok = false;
                        }
                        if (entrance != null) {
                            long ex = (long) x - entrance.getX();
                            long ez = (long) z - entrance.getZ();
                            if (ex * ex + ez * ez <= 16L * 16L) ok = false;
                        }
                    }
                }
                if (ok) return new BlockPos(minX, y, minZ);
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

    /** 適格地表への1〜4層配置、各種除外（屋内・未確定屋根・入口/床ハッチ・歩道・農地/肥沃土・水際・常雪・earth_002保護域/D5徒歩路）、草SNOWY、128列/tick上限を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void seasonalSnowPlacementExclusionsAndQueueBudget(GameTestHelper h) throws Exception {
        try (var iso = new IsolatedLevel(h, 47L)) {
            var level = iso.level;
            var version = ClimateQuery.mapVersion(level).orElseThrow();
            var mapData = FixedMapData.require(version);
            SeasonalSnowZones.prepare(version);

            // earth_002 の protection.json（cultivation_future64 / cultivation_reserved_land）および初期採取保護域が除外されることを直接確認
            h.assertTrue(SeasonalSnowZones.isSnowExcluded(version, mapData, -5412, 102, -8180),
                    "earth_002 protection.json の栽培保護域が除外される");
            h.assertTrue(SeasonalSnowZones.isSnowExcluded(version, mapData, -6678, 84, -8196),
                    "earth_002 protection.json の初期栽培床保護域が除外される");

            BlockPos origin = findEligibleLandOrigin(level);
            for (int dx = 0; dx < 12; dx++) {
                for (int dz = 0; dz < 12; dz++) {
                    BlockPos floor = origin.offset(dx, 0, dz);
                    level.setBlock(floor.below(), Blocks.STONE.defaultBlockState(), 3);
                    level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
                    clearColumnAbove(level, floor.above());
                }
            }

            // 1) 適格地表（石＋草ブロックでSNOWY更新も検証）
            BlockPos eligible = origin.offset(0, 0, 0);
            BlockPos grassFloor = origin.offset(1, 0, 0);
            level.setBlock(grassFloor, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            // 2) 農地（バニラFARMLAND＋Ashen Frontier fertile_soil）
            BlockPos farmland = origin.offset(2, 0, 0);
            level.setBlock(farmland, Blocks.FARMLAND.defaultBlockState(), 3);
            BlockPos fertileSoil = origin.offset(3, 0, 0);
            level.setBlock(fertileSoil, NatureContent.block("fertile_soil").defaultBlockState(), 3);
            // 3) 歩行床（草の道）と床ハッチ（閉じた上付きトラップドア）
            BlockPos path = origin.offset(4, 0, 0);
            level.setBlock(path, Blocks.DIRT_PATH.defaultBlockState(), 3);
            BlockPos hatch = origin.offset(5, 0, 0);
            level.setBlock(hatch, Blocks.OAK_TRAPDOOR.defaultBlockState()
                    .setValue(TrapDoorBlock.HALF, Half.TOP).setValue(TrapDoorBlock.OPEN, false), 3);
            // 4) 水面と水際（1B隣接）
            BlockPos waterPos = origin.offset(6, 0, 0);
            BlockPos shorePos = origin.offset(7, 0, 0);
            level.setBlock(waterPos, Blocks.WATER.defaultBlockState(), 3);
            // 5) 入口（ドア隣接）
            BlockPos doorPos = origin.offset(9, 1, 0);
            BlockPos entranceFloor = origin.offset(10, 0, 0);
            level.setBlock(doorPos, Blocks.OAK_DOOR.defaultBlockState(), 3);
            // 6) M2常雪（S1追跡外のバニラ雪層）
            BlockPos permSnow = origin.offset(0, 1, 3);
            level.setBlock(permSnow, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 6), 3);
            // 7) 初期素材・草（非フル面ブロック）
            BlockPos grassPos = origin.offset(2, 1, 3);
            level.setBlock(grassPos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            level.setBlock(grassPos, Blocks.SHORT_GRASS.defaultBlockState(), 3);
            // 8) 未確定の庇（下が空気だが屋内確定していない屋根）
            BlockPos overhang = origin.offset(4, 3, 3);
            level.setBlock(overhang, Blocks.STONE.defaultBlockState(), 3);
            // 9) 確定済みINDOORの室と屋根上
            BlockPos roomCenter = origin.offset(8, 1, 6);
            for (int rx = -2; rx <= 2; rx++) {
                for (int rz = -2; rz <= 2; rz++) {
                    for (int ry = -1; ry <= 3; ry++) {
                        boolean wall = rx == -2 || rx == 2 || rz == -2 || rz == 2 || ry == -1 || ry == 3;
                        level.setBlock(roomCenter.offset(rx, ry, rz),
                                (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
                    }
                }
            }
            var rooms = RoomAir.get(level);
            BlockPos indoorAir = roomCenter.above();
            rooms.sample(indoorAir, 0);
            for (int n = 0; n < 2000 && !rooms.isConfirmedIndoor(indoorAir); n++) {
                rooms.work();
                EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
            }
            h.assertTrue(rooms.isConfirmedIndoor(indoorAir), "室内がINDOORとして確定する");
            BlockPos confirmedRoof = roomCenter.offset(0, 3, 0);

            int cell = SeasonalSnowModel.cellIndex(eligible.getX(), eligible.getZ());
            SeasonalSnowStore.get(level).setCellSwe(cell, 12.0, 0.0);
            ChunkPos chunkPos = new ChunkPos(eligible);
            SeasonalSnowService.enqueueChunkForTest(level, chunkPos);

            int firstBatch = SeasonalSnowService.processSurfaceForTest(level, 128);
            int secondBatch = SeasonalSnowService.processSurfaceForTest(level, 128);
            h.assertTrue(firstBatch == 128 && secondBatch == 128,
                    "128列/tick上限で256列を2回に分割処理: " + firstBatch + "/" + secondBatch);

            var eligibleState = level.getBlockState(eligible.above());
            h.assertTrue(eligibleState.is(Blocks.SNOW) && eligibleState.getValue(SnowLayerBlock.LAYERS) == 4,
                    "適格地表は最大4層: " + eligibleState);
            h.assertTrue(SeasonalSnowChunk.isSeasonal(level, eligible.above()), "S1追跡フラグが付く");
            h.assertTrue(level.getBlockState(grassFloor.above()).is(Blocks.SNOW)
                    && level.getBlockState(grassFloor).getValue(GrassBlock.SNOWY),
                    "草ブロック上の積雪でSNOWY=trueが更新される");

            h.assertTrue(level.getBlockState(farmland.above()).isAir(), "農地の上は除外");
            h.assertTrue(level.getBlockState(fertileSoil.above()).isAir(), "Ashen Frontier栽培床(fertile_soil)の上は除外");
            h.assertTrue(level.getBlockState(path.above()).isAir(), "歩行床(dirt_path)の上は除外");
            h.assertTrue(level.getBlockState(hatch.above()).isAir(), "床ハッチ(上付きトラップドア)の上は除外");
            h.assertTrue(level.getBlockState(waterPos.above()).isAir(), "水面の上は除外");
            h.assertTrue(level.getBlockState(shorePos.above()).isAir(), "水際(水面隣接1B)は除外");
            h.assertTrue(level.getBlockState(entranceFloor.above()).isAir(), "入口(ドア隣接)は除外");
            h.assertTrue(level.getBlockState(grassPos).is(Blocks.SHORT_GRASS), "初期素材・草を雪で上書きしない");
            h.assertTrue(level.getBlockState(overhang.above()).isAir(), "屋内未確定の庇上は除外");
            h.assertTrue(level.getBlockState(roomCenter).isAir(), "屋内床には積もらない");
            h.assertTrue(level.getBlockState(confirmedRoof.above()).is(Blocks.SNOW)
                    && level.getBlockState(confirmedRoof.above()).getValue(SnowLayerBlock.LAYERS) == 4,
                    "支持＋屋内確定済みの屋根上には積もる");
            h.assertTrue(level.getBlockState(permSnow).is(Blocks.SNOW)
                    && level.getBlockState(permSnow).getValue(SnowLayerBlock.LAYERS) == 6,
                    "M2常雪(6層)を上書きしない");

            // 融雪(SWE=0)でS1雪層と草のSNOWYが戻り、M2常雪は残る
            SeasonalSnowStore.get(level).setCellSwe(cell, 0.0, 0.0);
            SeasonalSnowService.enqueueChunkForTest(level, chunkPos);
            for (int n = 0; n < 32 && SeasonalSnowService.processSurfaceForTest(level, 128) > 0; n++) {
                // キュー内の全チャンクを128列/tick上限で消化する
            }
            h.assertTrue(level.getBlockState(eligible.above()).isAir(), "融雪(SWE=0)でS1雪層が除去される");
            h.assertTrue(!level.getBlockState(grassFloor).getValue(GrassBlock.SNOWY), "融雪後に草のSNOWY=falseへ戻る");
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(level, eligible.above()), "除去後にS1追跡も消える");
            h.assertTrue(level.getBlockState(permSnow).is(Blocks.SNOW)
                    && level.getBlockState(permSnow).getValue(SnowLayerBlock.LAYERS) == 6,
                    "SWE=0でもM2常雪は消えない");
        }
        h.succeed();
    }

    /** シャベル・素手・支持破壊・爆発・非プレイヤー置換（溶岩等）でのドロップ抑止＆SWE減算、およびプレイヤー雪層重ね置き拒否を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void breakingSeasonalSnowDropsNothingAndDeductsSwe(GameTestHelper h) throws Exception {
        try (var iso = new IsolatedLevel(h, 47L)) {
            var level = iso.level;
            BlockPos base = findEligibleLandOrigin(level);
            BlockPos shovelPos = base.above();
            BlockPos handPos = base.offset(2, 1, 0);
            BlockPos supportPos = base.offset(4, 0, 0);
            BlockPos supportSnowPos = supportPos.above();
            BlockPos stackPos = base.offset(6, 1, 0);
            BlockPos explodePos = base.offset(8, 1, 0);
            BlockPos lavaPos = base.offset(0, 1, 6);

            for (var p : List.of(base, base.offset(2, 0, 0), supportPos,
                    base.offset(6, 0, 0), base.offset(8, 0, 0), base.offset(0, 0, 6))) {
                level.setBlock(p.below(), Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
                clearColumnAbove(level, p.above());
            }

            int cell = SeasonalSnowModel.cellIndex(base.getX(), base.getZ());
            var store = SeasonalSnowStore.get(level);
            store.setCellSwe(cell, 4.5, 0.0); // 2層
            ChunkPos cp = new ChunkPos(base);
            SeasonalSnowService.enqueueChunkForTest(level, cp);
            SeasonalSnowService.processSurfaceForTest(level, 256);

            h.assertTrue(level.getBlockState(shovelPos).is(Blocks.SNOW)
                    && level.getBlockState(shovelPos).getValue(SnowLayerBlock.LAYERS) == 2, "2層配置");

            var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "snow_breaker"));
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
            level.addNewPlayer(player);

            // 1) シャベル実破壊
            double cellBefore = store.totalSwe(cell);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SHOVEL));
            h.assertTrue(player.gameMode.destroyBlock(shovelPos), "シャベルで季節雪を破壊できる");
            h.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(shovelPos).inflate(3.0)).isEmpty(),
                    "シャベル破壊で雪玉/雪アイテムがドロップしない");
            h.assertTrue(store.totalSwe(cell) < cellBefore && store.totalSwe(cell) >= 0.0,
                    "セルSWEから層分が減算され負にならない");
            h.assertTrue(SeasonalSnowModel.layersForSwe(store.effectiveColumnSwe(shovelPos.getX(), shovelPos.getZ())) == 0,
                    "破壊列の有効層数が0になる");
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(level, shovelPos), "追跡が解除される");

            SeasonalSnowService.enqueueChunkForTest(level, cp);
            SeasonalSnowService.processSurfaceForTest(level, 256);
            h.assertTrue(level.getBlockState(shovelPos).isAir(), "破壊済み列へ再反映で増殖しない");

            // 2) 素手実破壊
            int handLayers = level.getBlockState(handPos).getValue(SnowLayerBlock.LAYERS);
            double handBefore = store.effectiveColumnSwe(handPos.getX(), handPos.getZ());
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.assertTrue(player.gameMode.destroyBlock(handPos), "素手で季節雪を破壊できる");
            double handAfter = store.effectiveColumnSwe(handPos.getX(), handPos.getZ());
            double expectedHandAfter = Math.max(0.0, handBefore - SeasonalSnowModel.breakDeductionKgM2(handLayers));
            h.assertTrue(Math.abs(handAfter - expectedHandAfter) < 1e-3 && SeasonalSnowModel.layersForSwe(handAfter) == 0,
                    "素手破壊でも層分SWEが減算される");
            h.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(handPos).inflate(3.0)).isEmpty(),
                    "素手破壊でもドロップなし");

            // 3) 支持ブロック破壊による連鎖消滅
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            h.assertTrue(player.gameMode.destroyBlock(supportPos), "支持ブロックを破壊");
            var snowDrops = level.getEntitiesOfClass(ItemEntity.class, new AABB(supportSnowPos).inflate(3.0))
                    .stream().filter(e -> e.getItem().is(Items.SNOWBALL) || e.getItem().is(Items.SNOW)).toList();
            h.assertTrue(snowDrops.isEmpty(), "支持破壊でも雪アイテムがドロップしない");
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(level, supportSnowPos), "支持破壊で追跡解除");

            // 4) 季節雪へのプレイヤー雪層(Items.SNOW)重ね置きは拒否され、アイテム消費・分離破綻しない
            ItemStack snowItem = new ItemStack(Items.SNOW, 4);
            player.setItemInHand(InteractionHand.MAIN_HAND, snowItem);
            var hit = new BlockHitResult(Vec3.atCenterOf(stackPos), Direction.UP, stackPos, false);
            snowItem.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
            h.assertTrue(level.getBlockState(stackPos).is(Blocks.SNOW)
                    && level.getBlockState(stackPos).getValue(SnowLayerBlock.LAYERS) == 2,
                    "季節雪への重ね置きが拒否され層数が変わらない");
            h.assertTrue(snowItem.getCount() == 4, "拒否された重ね置きでItems.SNOWが消費されない");

            // 5) 爆発による破壊：ドロップなし＋追跡解除＋SWE減算
            double explodeBefore = store.effectiveColumnSwe(explodePos.getX(), explodePos.getZ());
            level.explode(null, explodePos.getX() + 0.5, explodePos.getY() + 0.5, explodePos.getZ() + 0.5,
                    1.5f, Level.ExplosionInteraction.TNT);
            var expSnowDrops = level.getEntitiesOfClass(ItemEntity.class, new AABB(explodePos).inflate(4.0))
                    .stream().filter(e -> e.getItem().is(Items.SNOWBALL) || e.getItem().is(Items.SNOW)).toList();
            h.assertTrue(expSnowDrops.isEmpty(), "爆発破壊でも雪アイテムがドロップしない");
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(level, explodePos), "爆発破壊で追跡解除");
            h.assertTrue(store.effectiveColumnSwe(explodePos.getX(), explodePos.getZ()) < explodeBefore,
                    "爆発破壊でも列SWEが減算される");

            // 6) 非プレイヤー置換（溶岩設置等、NeighborNotifyEvent経路）：追跡解除＋SWE減算
            h.assertTrue(SeasonalSnowChunk.isSeasonal(level, lavaPos), "溶岩置換前は季節雪として追跡中");
            double lavaBefore = store.effectiveColumnSwe(lavaPos.getX(), lavaPos.getZ());
            level.setBlock(lavaPos, Blocks.LAVA.defaultBlockState(), 3);
            h.assertTrue(!SeasonalSnowChunk.isSeasonal(level, lavaPos), "溶岩置換で追跡解除");
            h.assertTrue(store.effectiveColumnSwe(lavaPos.getX(), lavaPos.getZ()) < lavaBefore,
                    "溶岩置換でも列SWEが減算される");
        }
        h.succeed();
    }

    /** 降雪→SWE保留→Degree-Day融雪→#136水源回復の品質分離と一回計上を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void snowfallRetainedAndMeltRechargesHydrologyByQuality(GameTestHelper h) throws Exception {
        try (var iso = new IsolatedLevel(h, 47L)) {
            var level = iso.level;
            var defs = sourceCatalogue();
            WaterSources.initializeNewWorld(level, MAP_REF, defs, (l, p, k) -> Optional.empty());
            var weights = singleCellWeights(0);
            var a01 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a01_central");
            var a02 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            var a03 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a03_mining");
            long initA01 = WaterSources.remainingMg(level, a01).orElseThrow();
            long initA02 = WaterSources.remainingMg(level, a02).orElseThrow();
            long initA03 = WaterSources.remainingMg(level, a03).orElseThrow();

            SeasonalSnowService.attach(level);
            var meltInput = HydrologyService.meltInput(level);

            iso.clock.setGameTime(600);
            var normalSnow = uniformFrame(0, 0.0, 1.0e-3, 0, 0.0);
            SeasonalSnowService.applyFrameForTest(level, normalSnow, 0, 600, 2160.0, 268.15);
            HydrologyService.applyFrame(level, normalSnow, 0, 600, 2160.0, weights, meltInput);
            h.assertTrue(Math.abs(SeasonalSnowStore.get(level).rawSwe(0) - 2.16) < 1e-9, "通常雪2.16 kg/m²保留");
            h.assertTrue(WaterSources.remainingMg(level, a02).orElseThrow() == initA02, "降雪中はa02へ即時涵養しない");
            h.assertTrue(WaterSources.remainingMg(level, a03).orElseThrow() == initA03, "降雪中はa03へ即時涵養しない");

            iso.clock.setGameTime(1200);
            var acidSnow = uniformFrame(600, 0.0, 5.0e-4, WeatherEvent.ACID_RAIN.bit(), 0.0);
            SeasonalSnowService.applyFrameForTest(level, acidSnow, 600, 1200, 2160.0, 268.15);
            HydrologyService.applyFrame(level, acidSnow, 600, 1200, 2160.0, weights, meltInput);
            h.assertTrue(Math.abs(SeasonalSnowStore.get(level).contaminatedSwe(0) - 1.08) < 1e-9, "汚染雪1.08 kg/m²保留");
            h.assertTrue(WaterSources.remainingMg(level, a03).orElseThrow() == initA03, "汚染降雪中も即時涵養しない");

            iso.clock.setGameTime(1800);
            var dryWarm = uniformFrame(1200, 0.0, 0.0, 0, 0.0);
            SeasonalSnowService.applyFrameForTest(level, dryWarm, 1200, 1800, 86_400.0, 283.15);
            HydrologyService.applyFrame(level, dryWarm, 1200, 1800, 86_400.0, weights, meltInput);

            h.assertTrue(SeasonalSnowStore.get(level).totalSwe(0) == 0.0, "全量融雪でSWE=0");
            long afterA01 = WaterSources.remainingMg(level, a01).orElseThrow();
            long afterA02 = WaterSources.remainingMg(level, a02).orElseThrow();
            long afterA03 = WaterSources.remainingMg(level, a03).orElseThrow();
            h.assertTrue(afterA01 == initA01, "clean帯水層a01は融雪でも増えない");
            h.assertTrue(afterA02 == 100_000_000_000L, "通常融雪でraw帯水層a02が回復: " + afterA02);
            h.assertTrue(afterA03 == initA03 + 26_333_100_000L,
                    "汚染融雪のみがa03へ厳密一致で涵養: " + (afterA03 - initA03));

            HydrologyService.applyFrame(level, dryWarm, 1200, 1800, 86_400.0, weights, meltInput);
            h.assertTrue(WaterSources.remainingMg(level, a03).orElseThrow() == afterA03, "再送で重複加算しない");
        }
        h.succeed();
    }

    /** 保存再起動・未ロード復帰・日長変更・実Weather/Hydrology接続と破損NBT（片側欠落・重複キー含む）拒否を検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void saveReloadUnloadedRecoveryAndCorruptNbt(GameTestHelper h) throws Exception {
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

        // cleared_valsのみ片側欠落
        var halfCleared = new CompoundTag();
        halfCleared.putInt("format", 1);
        halfCleared.putLong("through_tick", 0L);
        halfCleared.putLongArray("raw_swe", new long[WeatherFrame.CELLS]);
        halfCleared.putLongArray("contaminated_swe", new long[WeatherFrame.CELLS]);
        halfCleared.put("melt_records", new ListTag());
        halfCleared.putLongArray("cleared_vals", new long[]{Double.doubleToLongBits(2.0)});
        assertThrowsIllegalState(h, () -> SeasonalSnowStore.verify(halfCleared), "cleared_vals片側のみを拒否");

        // cleared_keys重複
        var dupCleared = new CompoundTag();
        dupCleared.putInt("format", 1);
        dupCleared.putLong("through_tick", 0L);
        dupCleared.putLongArray("raw_swe", new long[WeatherFrame.CELLS]);
        dupCleared.putLongArray("contaminated_swe", new long[WeatherFrame.CELLS]);
        dupCleared.put("melt_records", new ListTag());
        dupCleared.putLongArray("cleared_keys", new long[]{123L, 123L});
        dupCleared.putLongArray("cleared_vals", new long[]{Double.doubleToLongBits(2.0), Double.doubleToLongBits(2.0)});
        assertThrowsIllegalState(h, () -> SeasonalSnowStore.verify(dupCleared), "cleared_keys重複を拒否");

        var server = h.getLevel().getServer();
        var isolatedDim = uniqueDimKey();
        Path tempDir = Files.createTempDirectory(Path.of("."), "seasonal-snow-178-");
        try {
            var defs = sourceCatalogue();
            var a02 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            double savedRaw0, savedCont0;
            long savedThrough;

            // セッション1
            var iso1 = new IsolatedLevel(server, h.getLevel(), tempDir, "reload", isolatedDim, 73L);
            try {
                WaterSources.initializeNewWorld(iso1.level, MAP_REF, defs, (l, p, k) -> Optional.empty());
                iso1.clock.setGameTime(600);
                EnvironmentBudget.activate(iso1.level);
                SeasonalSnowService.attach(iso1.level);
                SeasonalSnowStore.get(iso1.level).setCellSwe(0, 5.25, 1.75);
                for (int n = 0; n < 300 && WaterSources.rechargeThroughTick(iso1.level, a02) < 600; n++) {
                    EnvironmentBudget.beginTick(server);
                    WeatherService.work(iso1.level);
                    SeasonalSnowService.work(iso1.level);
                    HydrologyService.work(iso1.level);
                }
                h.assertTrue(SeasonalSnowStore.get(iso1.level).throughTick() == 600L, "セッション1でSWEが600まで確定");
                h.assertTrue(WaterSources.rechargeThroughTick(iso1.level, a02) == 600L, "セッション1で水源が600まで確定");
                h.assertTrue(ClimateClock.get(iso1.level).changeDayLength(600L, 12000L), "日長変更を記録");
                savedRaw0 = SeasonalSnowStore.get(iso1.level).rawSwe(0);
                savedCont0 = SeasonalSnowStore.get(iso1.level).contaminatedSwe(0);
                savedThrough = SeasonalSnowStore.get(iso1.level).throughTick();
                iso1.level.getDataStorage().save();
                IOUtilities.waitUntilIOWorkerComplete();
            } finally {
                ClimateQuery.unregisterTestLevel(iso1.level);
                EnvironmentProvider.detach(iso1.level);
                SeasonalSnowService.detach(iso1.level);
                HydrologyService.detach(iso1.level);
                iso1.level.close();
                iso1.access.close();
            }

            // セッション2（同一isolatedDimで保存済みファイルを復元）
            var iso2 = new IsolatedLevel(server, h.getLevel(), tempDir, "reload", isolatedDim, 73L);
            try {
                iso2.clock.setGameTime(2400);
                WaterSources.bindDefinitions(iso2.level, MAP_REF, defs, (l, p, k) -> Optional.empty());
                var loaded = SeasonalSnowStore.get(iso2.level);
                h.assertTrue(loaded.throughTick() == savedThrough, "再起動後もthroughTickが一致");
                h.assertTrue(loaded.rawSwe(0) == savedRaw0 && loaded.contaminatedSwe(0) == savedCont0,
                        "再起動後もSWEが完全一致");

                EnvironmentBudget.activate(iso2.level);
                SeasonalSnowService.attach(iso2.level);
                for (int n = 0; n < 500 && WaterSources.rechargeThroughTick(iso2.level, a02) < 2400; n++) {
                    EnvironmentBudget.beginTick(server);
                    WeatherService.work(iso2.level);
                    SeasonalSnowService.work(iso2.level);
                    HydrologyService.work(iso2.level);
                }
                h.assertTrue(WeatherStore.get(iso2.level).current.tick() == 2400L, "気象が2400まで復帰");
                h.assertTrue(SeasonalSnowStore.get(iso2.level).throughTick() == 2400L, "SWEが日長変更・skip後に2400まで一致");
                h.assertTrue(WaterSources.rechargeThroughTick(iso2.level, a02) == 2400L, "水文cursorが2400まで一致");
                EnvironmentBudget.beginTick(server);
                SeasonalSnowService.work(iso2.level);
                h.assertTrue(SeasonalSnowStore.get(iso2.level).meltRecordCount() == 0, "消費済み融雪記録が回収される");
            } finally {
                ClimateQuery.unregisterTestLevel(iso2.level);
                EnvironmentProvider.detach(iso2.level);
                SeasonalSnowService.detach(iso2.level);
                HydrologyService.detach(iso2.level);
                iso2.level.close();
                iso2.access.close();
            }
        } finally {
            deleteRecursively(tempDir);
        }
        h.succeed();
    }

    /** キューが常に埋まった実負荷状態（全tickで実128列反映＋水文連携）の性能(p95<1ms, p99<3ms)とチャンクAttachment込みメモリ予算(<8 MiB)を実測する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178", timeoutTicks = 400)
    public static void seasonalSnowPerformanceAndMemoryStayWithinBudget(GameTestHelper h) throws Exception {
        var cpu = new ThreadCpuClock();
        boolean useCpu = cpu.useCpu("seasonal_snow_178_sustained", 1_000_000);
        measureSustainedPass(h, cpu, useCpu);
        double[] p95s = new double[3];
        double[] p99s = new double[3];
        double[] wallP95s = new double[3];
        double[] wallP99s = new double[3];
        long maxBytes = 0L;
        for (int pass = 0; pass < 3; pass++) {
            var m = measureSustainedPass(h, cpu, useCpu);
            p95s[pass] = m.selectedP95Ms();
            p99s[pass] = m.selectedP99Ms();
            wallP95s[pass] = m.wallP95Ms();
            wallP99s[pass] = m.wallP99Ms();
            maxBytes = Math.max(maxBytes, m.memoryBytes());
        }
        double medianP95 = median3(p95s);
        double medianP99 = median3(p99s);
        LogUtils.getLogger().info(
                "M3-178 sustained snow budget clock={} passes=3 pass_p95_ms={} pass_p99_ms={} median_p95_ms={} median_p99_ms={} wall_median_p95_ms={} wall_median_p99_ms={} memory_bytes={}",
                useCpu ? "cpu" : "wall", Arrays.toString(p95s), Arrays.toString(p99s),
                medianP95, medianP99, median3(wallP95s), median3(wallP99s), maxBytes);
        h.assertTrue(medianP95 < 1.0 && medianP99 < 3.0,
                "連続128列反映時の季節積雪処理が性能目標内(p95<1ms, p99<3ms): p95=" + medianP95 + " p99=" + medianP99);
        h.assertTrue(maxBytes < MEMORY_BUDGET_BYTES,
                "チャンクAttachment込みの台帳＋キューが8 MiB予算内: " + maxBytes + " bytes");
        h.succeed();
    }

    /** 既存M3統合負荷（4人・4096セル・64室・40設備）へ季節積雪＋水文を合算し、p95<1ms・p99<3msを共通時計方式で検証する。 */
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, batch = "seasonal_snow_178_integrated", timeoutTicks = 400)
    public static void seasonalSnowIntegratedWithM3WorkloadWithinBudget(GameTestHelper h) throws Exception {
        EnvironmentPerformanceGameTests.runWorkload(h, (level, players) -> {
            SeasonalSnowService.work(level);
            HydrologyService.work(level);
        }, "seasonal_snow_178_integrated");
        h.succeed();
    }

    private record PassMetrics(double selectedP95Ms, double selectedP99Ms, double wallP95Ms, double wallP99Ms, long memoryBytes) {}

    private static double median3(double[] values) {
        double[] copy = values.clone();
        Arrays.sort(copy);
        return copy[1];
    }

    private static PassMetrics measureSustainedPass(GameTestHelper h, ThreadCpuClock cpu, boolean useCpu) throws Exception {
        try (var iso = new IsolatedLevel(h, 47L)) {
            var level = iso.level;
            var server = level.getServer();
            var version = ClimateQuery.mapVersion(level).orElseThrow();
            DynamicWaterSources.weatherCellWeights(version);
            SeasonalSnowZones.prepare(version);
            WaterSources.initializeNewWorld(level, MAP_REF, sourceCatalogue(), (l, p, k) -> Optional.empty());
            EnvironmentBudget.activate(level);
            SeasonalSnowService.attach(level);

            iso.clock.setGameTime(3000);
            for (int n = 0; n < 400 && WeatherStore.get(level).current.tick() < 3000; n++) {
                EnvironmentBudget.beginTick(server);
                WeatherService.work(level);
            }
            h.assertTrue(WeatherStore.get(level).current.tick() == 3000L, "気象が3000 tickまで確定");

            // 16チャンク（4096列 = 128列/tickで32 tick以上連続稼働）の実陸地チャンクを事前に積む
            BlockPos landOrigin = findEligibleLandOrigin(level);
            ChunkPos center = new ChunkPos(landOrigin);
            int cell = SeasonalSnowModel.cellIndex(landOrigin.getX(), landOrigin.getZ());
            SeasonalSnowStore.get(level).setCellSwe(cell, 4.0, 0.0);
            var chunks = new ArrayList<ChunkPos>(16);
            for (int dx = 0; dx < 4; dx++) {
                for (int dz = 0; dz < 4; dz++) {
                    ChunkPos cp = new ChunkPos(center.x + dx, center.z + dz);
                    level.getChunk(cp.x, cp.z);
                    chunks.add(cp);
                    SeasonalSnowService.enqueueChunkForTest(level, cp);
                }
            }

            // 200 tick連続計測：32 tickごとに16チャンクを再投入し、90%以上のtickで実地表反映負荷を計測（空振り希釈なし）
            long[] selectedNs = new long[200];
            long[] wallNs = new long[200];
            long peakBytes = 0L;
            int totalProcessed = 0;
            int activeTicks = 0;
            for (int i = 0; i < selectedNs.length; i++) {
                if (i > 0 && (i & 31) == 0) {
                    double nextSwe = ((i >> 5) & 1) == 0 ? 4.0 : 6.0;
                    SeasonalSnowStore.get(level).setCellSwe(cell, nextSwe, 0.0);
                    for (var cp : chunks) SeasonalSnowService.enqueueChunkForTest(level, cp);
                }
                EnvironmentBudget.beginTick(server);
                long w0 = System.nanoTime();
                long c0 = useCpu ? cpu.now() : w0;
                int cols = SeasonalSnowService.work(level);
                HydrologyService.work(level);
                long c1 = useCpu ? cpu.now() : System.nanoTime();
                long w1 = System.nanoTime();
                totalProcessed += cols;
                if (cols > 0) activeTicks++;
                selectedNs[i] = c1 - c0;
                wallNs[i] = w1 - w0;
                peakBytes = Math.max(peakBytes, SeasonalSnowService.estimatedMemoryBytes(level));
            }
            h.assertTrue(activeTicks >= 180 && totalProcessed >= activeTicks,
                    "計測tickで継続的に実列反映が実行された: activeTicks=" + activeTicks + " totalProcessed=" + totalProcessed);
            h.assertTrue(SeasonalSnowStore.get(level).throughTick() == 3000L, "SWEが3000 tickまで追従");
            var a02 = new WaterSourceKey(MAP_REF, WaterSourceKey.Kind.AQUIFER, "a02_agriculture");
            h.assertTrue(WaterSources.rechargeThroughTick(level, a02) == 3000L, "水文が3000 tickまで追従");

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
