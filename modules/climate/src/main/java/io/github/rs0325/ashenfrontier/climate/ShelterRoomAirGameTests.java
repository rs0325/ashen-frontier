package io.github.rs0325.ashenfrontier.climate;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Lifecycle;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.world.FixedMapChunkGenerator;
import io.github.rs0325.ashenfrontier.world.FixedShelter;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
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
    private static JsonObject readShelterJson(net.minecraft.server.MinecraftServer server) throws java.io.IOException {
        var resource = server.getResourceManager()
                .getResource(AshenFrontierCore.id("structures/earth_002/shelter.json")).orElseThrow();
        try (var reader = resource.openAsReader()) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static List<List<BlockPos>> airlockPairs(JsonObject shelter) {
        var byZ = new TreeMap<Integer, List<BlockPos>>(Comparator.reverseOrder());
        for (var entry : shelter.getAsJsonArray("d5_airlock_doors_xyz")) {
            var p = entry.getAsJsonArray();
            var pos = new BlockPos(p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt());
            byZ.computeIfAbsent(pos.getZ(), k -> new ArrayList<>()).add(pos);
        }
        return List.copyOf(byZ.values());
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 2400, batch = "shelter_room_293")
    public static void earth002ShelterConfirmsIndoorAndAirlockTransitions(GameTestHelper h) throws Exception {
        var server = h.getLevel().getServer();
        var shelter = readShelterJson(server);
        var pairs = airlockPairs(shelter);
        h.assertTrue(pairs.size() == 2, "shelter.jsonのd5_airlock_doors_xyzが2か所構成ではありません: " + pairs.size());
        var innerAirlock = pairs.get(0);
        var outerAirlock = pairs.get(1);
        var d5Contact = shelter.getAsJsonArray("d5_contact_xyz");
        var d5Anchor = new BlockPos(d5Contact.get(0).getAsInt(), d5Contact.get(1).getAsInt(), d5Contact.get(2).getAsInt());
        var cropBounds = shelter.getAsJsonArray("crop_soil_bounds");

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

            // 1. 手動封鎖なしで spawn.above()・ベッド4床(foot/head)・初期栽培床16面直上が INDOOR(ventilated=true) で確定する
            var spawnSample = resolveRoom(rooms, provider, spawn.above(), 0);
            h.assertTrue(spawnSample.status() == RoomAir.Status.INDOOR && spawnSample.confirmed() && spawnSample.ventilated(),
                    "初期シェルターのspawn直上がINDOOR(換気あり)になりません: " + spawnSample);
            h.assertTrue(spawnSample.volumeM3() <= 4096, "初期シェルターの容積が4096を超えています: " + spawnSample.volumeM3());

            for (int bx : new int[]{-6682, -6679, -6673, -6670}) {
                for (int bz : new int[]{-8210, -8209}) {
                    var bedAir = new BlockPos(bx, 85, bz);
                    var bedSample = resolveRoom(rooms, provider, bedAir, 0);
                    h.assertTrue(bedSample.status() == RoomAir.Status.INDOOR && bedSample.confirmed() && bedSample.ventilated(),
                            "ベッド位置がINDOORになりません: " + bedAir + " " + bedSample);
                }
            }
            for (int cx = cropBounds.get(0).getAsInt(); cx <= cropBounds.get(3).getAsInt(); cx++) {
                for (int cz = cropBounds.get(2).getAsInt(); cz <= cropBounds.get(5).getAsInt(); cz++) {
                    var cropAir = new BlockPos(cx, cropBounds.get(1).getAsInt() + 1, cz);
                    var cropSample = resolveRoom(rooms, provider, cropAir, 0);
                    h.assertTrue(cropSample.status() == RoomAir.Status.INDOOR && cropSample.confirmed() && cropSample.ventilated(),
                            "初期栽培床直上がINDOORになりません: " + cropAir + " " + cropSample);
                }
            }

            // EnvironmentQuery / EnvironmentProvider.exposure が応答する
            var env = resolveEnvironment(level, rooms, provider, spawn, 0);
            h.assertTrue(env.values().isPresent() && !env.values().get().isEmpty(),
                    "spawn位置のEnvironmentQueryが応答しません: " + env.reason());
            var exp = provider.exposure(spawn, 0, 0);
            h.assertTrue(exp.isPresent(), "spawn位置のEnvironmentProvider.exposureが応答しません");
            var cropOrigin = new BlockPos(cropBounds.get(0).getAsInt(), cropBounds.get(1).getAsInt(), cropBounds.get(2).getAsInt());
            var cropEnv = resolveEnvironment(level, rooms, provider, cropOrigin, 0);
            h.assertTrue(cropEnv.values().isPresent() && !cropEnv.values().get().isEmpty(),
                    "栽培床のEnvironmentQueryが応答しません: " + cropEnv.reason());

            // 2. 手動 rooms.changed() を使わず、素手右クリックの実操作のみで扉開閉・RoomAir遷移を検証する
            var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "shelter-293"));
            player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            // 2a. 内側扉のみ素手右クリックで開放 → エアロックにより INDOOR 維持かつ容積増加
            clock.setGameTime(20);
            clickDoors(h, player, level, innerAirlock, true);
            var innerOpen = resolveRoom(rooms, provider, spawn.above(), 20);
            h.assertTrue(innerOpen.status() == RoomAir.Status.INDOOR && innerOpen.confirmed() && innerOpen.ventilated(),
                    "内側扉のみ開放でINDOORを維持できません: " + innerOpen);
            h.assertTrue(innerOpen.volumeM3() > spawnSample.volumeM3(),
                    "素手右クリックによる内側扉開放がRoomAirへ反映されていません: before=" + spawnSample.volumeM3() + " after=" + innerOpen.volumeM3());

            // 2b. 外側扉も素手右クリックで開放（両側同時開放）→ LIMIT へ遷移
            preloadRect(level, d5Anchor, -7, 7, -7, 7);
            clock.setGameTime(40);
            clickDoors(h, player, level, outerAirlock, true);
            var bothOpen = resolveRoom(rooms, provider, spawn.above(), 40);
            h.assertTrue(bothOpen.status() == RoomAir.Status.LIMIT && !bothOpen.confirmed(),
                    "素手右クリックの両側同時開放でLIMITになりません: " + bothOpen);

            // 2c. 内側扉を素手右クリックで閉鎖（外側扉のみ開放状態）→ LIMIT から INDOOR へ復帰
            clock.setGameTime(60);
            clickDoors(h, player, level, innerAirlock, false);
            var outerOnlyOpen = resolveRoom(rooms, provider, spawn.above(), 60);
            h.assertTrue(outerOnlyOpen.status() == RoomAir.Status.INDOOR && outerOnlyOpen.confirmed() && outerOnlyOpen.ventilated(),
                    "内側扉閉鎖（外側単独開放）でINDOORへ復帰しません: " + outerOnlyOpen);
            h.assertTrue(outerOnlyOpen.volumeM3() == spawnSample.volumeM3(),
                    "内側扉閉鎖後の容積が初期状態へ戻りません: " + outerOnlyOpen.volumeM3());

            // 2d. 外側扉も素手右クリックで閉鎖 → INDOOR 維持
            clock.setGameTime(80);
            clickDoors(h, player, level, outerAirlock, false);
            var bothClosed = resolveRoom(rooms, provider, spawn.above(), 80);
            h.assertTrue(bothClosed.status() == RoomAir.Status.INDOOR && bothClosed.confirmed() && bothClosed.ventilated(),
                    "両側閉鎖後にINDOORを維持できません: " + bothClosed);

            LogUtils.getLogger().info("SHELTER_ROOM_293 closed_m3={} inner_open_m3={} outer_only_m3={} recovered_m3={}",
                    spawnSample.volumeM3(), innerOpen.volumeM3(), outerOnlyOpen.volumeM3(), bothClosed.volumeM3());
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

    private static void clickDoors(GameTestHelper h, FakePlayer player, ServerLevel level, List<BlockPos> doors, boolean expectedOpen) {
        for (var doorPos : doors) {
            player.setPos(doorPos.getX() + 0.5, doorPos.getY(), doorPos.getZ() + 1.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var hit = new BlockHitResult(Vec3.atCenterOf(doorPos), Direction.SOUTH, doorPos, false);
            player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(level.getBlockState(doorPos).getValue(DoorBlock.OPEN) == expectedOpen,
                    "素手右クリックで扉の開閉状態が変化しません: " + doorPos + " expected=" + expectedOpen);
            h.assertTrue(level.getBlockState(doorPos.above()).getValue(DoorBlock.OPEN) == expectedOpen,
                    "素手右クリックで扉上段の開閉状態が連動しません: " + doorPos.above() + " expected=" + expectedOpen);
        }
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

    private static RoomAir.Sample resolveRoom(RoomAir rooms, EnvironmentProvider provider, BlockPos pos, long tick) {
        var sample = rooms.sample(pos, tick);
        for (int n = 0; n < 2000 && (sample.status() == RoomAir.Status.SCANNING
                || sample.status() == RoomAir.Status.MISSING_BOUNDARY
                || sample.status() == RoomAir.Status.HISTORY_MISSING); n++) {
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
}
