package io.github.rs0325.ashenfrontier.climate;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Lifecycle;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.world.FixedMapChunkGenerator;
import io.github.rs0325.ashenfrontier.world.FixedShelter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShelterRoomAirGameTests {
    private static final List<BlockPos> INNER_AIRLOCK = List.of(
            new BlockPos(-6689, 83, -8217), new BlockPos(-6688, 83, -8217));
    private static final List<BlockPos> OUTER_AIRLOCK = List.of(
            new BlockPos(-6689, 83, -8219), new BlockPos(-6688, 83, -8219));

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 2400, batch = "shelter_room_293")
    public static void earth002ShelterConfirmsIndoorAndAirlockTransitions(GameTestHelper h) throws Exception {
        var server = h.getLevel().getServer();
        var registry = h.getLevel().registryAccess();
        var preset = ResourceKey.create(Registries.WORLD_PRESET, AshenFrontierCore.id("fixed_map"));
        var generator = (FixedMapChunkGenerator) registry.registryOrThrow(Registries.WORLD_PRESET)
                .getHolderOrThrow(preset).value().createWorldDimensions().overworld();
        var type = registry.registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, AshenFrontierCore.id("fixed_map")));
        var clock = new PrimaryLevelData(server.getWorldData().getLevelSettings(), new WorldOptions(293, false, false),
                PrimaryLevelData.SpecialWorldProperty.NONE, Lifecycle.stable());
        clock.setGameTime(0);
        var access = LevelStorageSource.createDefault(Files.createTempDirectory(Path.of("."), "shelter-room-293-")).createAccess("fixture");
        var level = new ServerLevel(server, Util.backgroundExecutor(), access, clock, Level.OVERWORLD, new LevelStem(type, generator),
                LoggerChunkProgressListener.createCompleted(), false, 293, List.of(), false, null);
        try {
            var location = FixedShelter.location(level);
            h.assertTrue(location != null && "earth_002".equals(location.mapVersion()), "earth_002のシェルター位置を取得できません");
            var spawn = location.spawn();
            preloadChunks(level, spawn, 4);

            var rooms = RoomAir.get(level);
            var provider = EnvironmentProvider.get(level);

            // 1. 手動封鎖なしで spawn.above()・ベッド4床・初期栽培床16面直上が INDOOR(ventilated=true) で確定する
            var spawnSample = resolveRoom(level, rooms, provider, spawn.above(), 0);
            h.assertTrue(spawnSample.status() == RoomAir.Status.INDOOR && spawnSample.confirmed() && spawnSample.ventilated(),
                    "初期シェルターのspawn直上がINDOOR(換気あり)になりません: " + spawnSample);
            h.assertTrue(spawnSample.volumeM3() <= 4096, "初期シェルターの容積が4096を超えています: " + spawnSample.volumeM3());

            for (int bx : new int[]{-6682, -6679, -6673, -6670}) {
                var bedAir = new BlockPos(bx, 85, -8210);
                var bedSample = resolveRoom(level, rooms, provider, bedAir, 0);
                h.assertTrue(bedSample.status() == RoomAir.Status.INDOOR && bedSample.confirmed() && bedSample.ventilated(),
                        "ベッド位置がINDOORになりません: " + bedAir + " " + bedSample);
            }
            for (int cx = -6680; cx <= -6677; cx++) {
                for (int cz = -8198; cz <= -8195; cz++) {
                    var cropAir = new BlockPos(cx, 84, cz);
                    var cropSample = resolveRoom(level, rooms, provider, cropAir, 0);
                    h.assertTrue(cropSample.status() == RoomAir.Status.INDOOR && cropSample.confirmed() && cropSample.ventilated(),
                            "初期栽培床直上がINDOORになりません: " + cropAir + " " + cropSample);
                }
            }

            // EnvironmentQuery / EnvironmentProvider.exposure が応答する
            var env = resolveEnvironment(level, rooms, provider, spawn, 0);
            h.assertTrue(env.values().isPresent() && !env.values().get().isEmpty(),
                    "spawn位置のEnvironmentQueryが応答しません: " + env.reason());
            var exp = provider.exposure(spawn, 0, 0);
            h.assertTrue(exp.isPresent(),
                    "spawn位置のEnvironmentProvider.exposureが応答しません");
            var cropEnv = resolveEnvironment(level, rooms, provider, new BlockPos(-6680, 83, -8198), 0);
            h.assertTrue(cropEnv.values().isPresent() && !cropEnv.values().get().isEmpty(),
                    "栽培床のEnvironmentQueryが応答しません: " + cropEnv.reason());

            // 2. 素手右クリックで気密扉を開閉できる
            var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "shelter-293"));
            player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var testDoor = INNER_AIRLOCK.getFirst();
            player.setPos(testDoor.getX() + 0.5, testDoor.getY(), testDoor.getZ() + 1.5);
            var hit = new BlockHitResult(Vec3.atCenterOf(testDoor), Direction.SOUTH, testDoor, false);
            player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(level.getBlockState(testDoor).getValue(DoorBlock.OPEN), "素手右クリックで気密扉を開けません");
            player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(!level.getBlockState(testDoor).getValue(DoorBlock.OPEN), "素手右クリックで気密扉を閉められません");

            // 3. 片側のみ開放してもエアロックにより INDOOR を維持する
            clock.setGameTime(20);
            setAirlockOpen(level, rooms, INNER_AIRLOCK, true);
            var oneOpen = resolveRoom(level, rooms, provider, spawn.above(), 20);
            h.assertTrue(oneOpen.status() == RoomAir.Status.INDOOR && oneOpen.confirmed() && oneOpen.ventilated(),
                    "エアロック片側開放でINDOORを維持できません: " + oneOpen);

            // 4. 両側同時開放で LIMIT になる（D5地下鉄・斜坑の周辺チャンクを事前読込してUNLOADEDではなくLIMIT到達を確認）
            preloadRect(level, new BlockPos(-6689, 82, -8229), -7, 7, -7, 7);
            clock.setGameTime(40);
            setAirlockOpen(level, rooms, OUTER_AIRLOCK, true);
            var bothOpen = resolveRoom(level, rooms, provider, spawn.above(), 40);
            h.assertTrue(bothOpen.status() == RoomAir.Status.LIMIT && !bothOpen.confirmed(),
                    "エアロック両側同時開放でLIMITになりません: " + bothOpen);

            // 5. 閉鎖すれば再探索で INDOOR へ復帰する
            clock.setGameTime(60);
            setAirlockOpen(level, rooms, INNER_AIRLOCK, false);
            setAirlockOpen(level, rooms, OUTER_AIRLOCK, false);
            var recovered = resolveRoom(level, rooms, provider, spawn.above(), 60);
            h.assertTrue(recovered.status() == RoomAir.Status.INDOOR && recovered.confirmed() && recovered.ventilated(),
                    "エアロック閉鎖後にINDOORへ復帰しません: " + recovered);

            LogUtils.getLogger().info("SHELTER_ROOM_293 volume_m3={} one_open_volume_m3={} recovered_volume_m3={}",
                    spawnSample.volumeM3(), oneOpen.volumeM3(), recovered.volumeM3());
        } finally {
            EnvironmentProvider.detach(level);
            var drained = new AtomicBoolean();
            server.tell(new TickTask(server.getTickCount(), () -> drained.set(true)));
            server.managedBlock(drained::get);
            level.getDataStorage().save();
            IOUtilities.waitUntilIOWorkerComplete();
            level.close();
            access.close();
        }
        h.succeed();
    }

    private static void preloadChunks(ServerLevel level, BlockPos center, int radius) {
        preloadRect(level, center, -radius, radius, -radius, radius);
    }

    private static void preloadRect(ServerLevel level, BlockPos center, int minDx, int maxDx, int minDz, int maxDz) {
        int cx = center.getX() >> 4, cz = center.getZ() >> 4;
        for (int dx = minDx; dx <= maxDx; dx++) {
            for (int dz = minDz; dz <= maxDz; dz++) {
                level.getChunk(cx + dx, cz + dz);
            }
        }
    }

    private static RoomAir.Sample resolveRoom(ServerLevel level, RoomAir rooms, EnvironmentProvider provider, BlockPos pos, long tick) {
        var sample = rooms.sample(pos, tick);
        for (int n = 0; n < 2000 && (sample.status() == RoomAir.Status.SCANNING || sample.status() == RoomAir.Status.MISSING_BOUNDARY || sample.status() == RoomAir.Status.HISTORY_MISSING); n++) {
            provider.work(Long.MAX_VALUE, 8192);
            rooms.work();
            sample = rooms.sample(pos, tick);
        }
        return sample;
    }

    private static EnvironmentQuery resolveEnvironment(ServerLevel level, RoomAir rooms, EnvironmentProvider provider, BlockPos pos, long tick) {
        for (int n = 0; n < 2000; n++) {
            var result = EnvironmentQuery.query(level, pos, tick, tick);
            if (result.values().isPresent()) return result;
            provider.work(Long.MAX_VALUE, 8192);
            rooms.work();
        }
        return EnvironmentQuery.query(level, pos, tick, tick);
    }

    private static void setAirlockOpen(ServerLevel level, RoomAir rooms, List<BlockPos> doors, boolean open) {
        for (var lower : doors) {
            var state = level.getBlockState(lower);
            if (state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                level.setBlock(lower, state.setValue(DoorBlock.OPEN, open), 10);
                var upper = lower.above();
                var upperState = level.getBlockState(upper);
                if (upperState.getBlock() instanceof DoorBlock) {
                    level.setBlock(upper, upperState.setValue(DoorBlock.OPEN, open), 10);
                }
                rooms.changed(lower);
                rooms.changed(upper);
            }
        }
    }
}
