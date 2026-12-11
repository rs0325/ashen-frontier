package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.core.world.WorldRegionQuery;
import io.github.rs0325.ashenfrontier.fauna.FaunaSpawnRules.Species;
import io.github.rs0325.ashenfrontier.survival.AshenFrontierSurvival;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * プレイヤー周囲32〜72mの屋外地表のみを低頻度（7実秒周期）で判定する感染動物スポーナー。
 * 全チャンク走査や未ロードチャンクの強制生成を行わない。
 */
public final class FaunaSpawner {
    private static final int ATTEMPTS_PER_PLAYER = 4;

    private FaunaSpawner() {}

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level.getGameTime() % FaunaSpawnRules.SPAWN_INTERVAL_TICKS != 0) return;
        trySpawnCycle(level);
    }

    /** 1周期分のスポーン判定を実行する。GameTestからも直接呼び出せる。 */
    public static int trySpawnCycle(ServerLevel level) {
        if (!AshenFrontierFauna.isSpawnEnabled()) return 0;
        if (!WorldRegionQuery.isConnected()) return 0;
        double elapsedGameSeconds = AshenFrontierSurvival.elapsedGameSeconds(level);
        if (FaunaSpawnRules.isGracePeriodActive(elapsedGameSeconds)) return 0;

        List<ServerPlayer> players = level.players().stream()
                .filter(p -> p.isAlive() && !p.isSpectator())
                .toList();
        if (players.isEmpty()) return 0;

        List<BlockPos> playerBeds = collectPlayerBeds(level, players);
        RandomSource random = level.getRandom();
        int spawnedTotal = 0;

        for (ServerPlayer player : players) {
            for (int attempt = 0; attempt < ATTEMPTS_PER_PLAYER; attempt++) {
                double angle = random.nextDouble() * Math.PI * 2.0;
                double radius = FaunaSpawnRules.MIN_SPAWN_DISTANCE
                        + random.nextDouble() * (FaunaSpawnRules.MAX_SPAWN_DISTANCE - FaunaSpawnRules.MIN_SPAWN_DISTANCE);
                int x = (int) Math.floor(player.getX() + Math.cos(angle) * radius);
                int z = (int) Math.floor(player.getZ() + Math.sin(angle) * radius);
                BlockPos probe = new BlockPos(x, player.getBlockY(), z);
                if (!level.isLoaded(probe)) continue;

                int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos candidate = new BlockPos(x, surfaceY, z);
                int regionId = WorldRegionQuery.regionId(level, candidate);
                List<Species> allowed = FaunaSpawnRules.allowedSpecies(regionId);
                if (allowed.isEmpty()) continue;

                Species species = allowed.get(random.nextInt(allowed.size()));
                int spawned = trySpawnAt(level, candidate, species, players, playerBeds, elapsedGameSeconds);
                if (spawned > 0) {
                    spawnedTotal += spawned;
                    break;
                }
            }
        }
        return spawnedTotal;
    }

    /** 指定候補位置に1グループ分のスポーンを試行する。GameTestでの決定的検証にも使用する。 */
    public static int trySpawnAt(ServerLevel level, BlockPos candidate, Species species) {
        List<ServerPlayer> players = level.players().stream()
                .filter(p -> p.isAlive() && !p.isSpectator())
                .toList();
        return trySpawnAt(level, candidate, species, players);
    }

    static int trySpawnAt(ServerLevel level, BlockPos candidate, Species species, List<ServerPlayer> players) {
        return trySpawnAt(level, candidate, species, players, collectPlayerBeds(level, players),
                AshenFrontierSurvival.elapsedGameSeconds(level));
    }

    private static int trySpawnAt(ServerLevel level, BlockPos candidate, Species species,
                                  List<ServerPlayer> players, List<BlockPos> playerBeds, double elapsedGameSeconds) {
        // 安価な判定から先に弾き、POI検索やエンティティ集計の不要な実行を避ける。
        if (!AshenFrontierFauna.isSpawnEnabled() || !WorldRegionQuery.isConnected()) return 0;
        if (FaunaSpawnRules.isGracePeriodActive(elapsedGameSeconds)) return 0;
        if (!level.isLoaded(candidate)) return 0;

        int regionId = WorldRegionQuery.regionId(level, candidate);
        if (!species.allowedInRegion(regionId)) return 0;

        double nearestPlayer = nearestPlayerDistance(candidate, players);
        if (!FaunaSpawnRules.isWithinSpawnRing(nearestPlayer)) return 0;

        boolean protectedSafe = WorldRegionQuery.isProtectedSafeZone(level, candidate);
        if (protectedSafe) return 0;

        double walkwayDist = WorldRegionQuery.walkwayDistance(level, candidate);
        if (FaunaSpawnRules.isWithinWalkwaySafeZone(walkwayDist)) return 0;

        boolean indoor = AshenFrontierSurvival.isIndoor(level, candidate);
        if (indoor) return 0;

        boolean validSurface = isValidOutdoorSurface(level, candidate);
        if (!validSurface) return 0;

        int currentCount = countInRegion(level, species, regionId);
        if (currentCount >= species.regionCap()) return 0;

        boolean nearBed = isNearAnyValidBed(level, candidate, playerBeds);
        if (nearBed) return 0;

        var ctx = new FaunaSpawnRules.SpawnContext(
                true,
                true,
                elapsedGameSeconds,
                regionId,
                species,
                currentCount,
                false,
                walkwayDist,
                false,
                false,
                true,
                nearestPlayer
        );
        if (!FaunaSpawnRules.canSpawn(ctx)) return 0;

        int desired = species == Species.INFECTED_STRAY_DOG && level.getRandom().nextBoolean() ? 2 : 1;
        int groupCount = FaunaSpawnRules.allowedGroupCount(species, currentCount, desired);
        int spawned = 0;
        for (int i = 0; i < groupCount; i++) {
            BlockPos pos = i == 0 ? candidate : findCompanionPos(level, candidate, regionId, players, playerBeds);
            if (pos == null) break;
            if (spawnSingle(level, pos, species, regionId) != null) {
                spawned++;
            }
        }
        return spawned;
    }

    private static BlockPos findCompanionPos(ServerLevel level, BlockPos origin, int expectedRegionId,
                                             List<ServerPlayer> players, List<BlockPos> playerBeds) {
        RandomSource random = level.getRandom();
        for (int i = 0; i < 6; i++) {
            int dx = random.nextInt(7) - 3;
            int dz = random.nextInt(7) - 3;
            if (dx == 0 && dz == 0) continue;
            int x = origin.getX() + dx;
            int z = origin.getZ() + dz;
            BlockPos probe = new BlockPos(x, origin.getY(), z);
            if (!level.isLoaded(probe)) continue;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            if (Math.abs(y - origin.getY()) > 3) continue;
            if (WorldRegionQuery.regionId(level, pos) != expectedRegionId) continue;
            if (!FaunaSpawnRules.isWithinSpawnRing(nearestPlayerDistance(pos, players))) continue;
            if (WorldRegionQuery.isProtectedSafeZone(level, pos)) continue;
            if (WorldRegionQuery.isWithinWalkway(level, pos, FaunaSpawnRules.WALKWAY_SAFE_DISTANCE)) continue;
            if (AshenFrontierSurvival.isIndoor(level, pos)) continue;
            if (!isValidOutdoorSurface(level, pos)) continue;
            if (isNearAnyValidBed(level, pos, playerBeds)) continue;
            return pos;
        }
        return null;
    }

    private static InfectedFaunaEntity spawnSingle(ServerLevel level, BlockPos pos, Species species, int regionId) {
        InfectedFaunaEntity entity = switch (species) {
            case INFECTED_STRAY_DOG -> FaunaContent.INFECTED_STRAY_DOG.get().create(level);
            case FERAL_BOAR -> FaunaContent.FERAL_BOAR.get().create(level);
        };
        if (entity == null) return null;
        entity.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, level.getRandom().nextFloat() * 360.0F, 0.0F);
        entity.setHomePos(pos);
        entity.setSpawnRegionId(regionId);
        if (!level.addFreshEntity(entity)) return null;
        FaunaPopulationData.get(level).register(entity.getUUID(), species, regionId);
        return entity;
    }

    /** 対象種・地域のロード中およびアンロード済み生存個体数を数える（4人マルチでも地域単位で上限固定）。 */
    public static int countInRegion(ServerLevel level, Species species, int regionId) {
        if (regionId <= 0) return 0;
        var type = species == Species.INFECTED_STRAY_DOG
                ? FaunaContent.INFECTED_STRAY_DOG.get()
                : FaunaContent.FERAL_BOAR.get();
        Set<UUID> loadedIds = new HashSet<>();
        for (InfectedFaunaEntity entity : level.getEntities(type, e -> e.isAlive() && !e.isRemoved())) {
            int entityRegion = entity.spawnRegionId();
            if (entityRegion <= 0) {
                entityRegion = WorldRegionQuery.regionId(level, entity.blockPosition());
            }
            if (entityRegion == regionId) {
                loadedIds.add(entity.getUUID());
            }
        }
        return loadedIds.size() + FaunaPopulationData.get(level).count(species, regionId, loadedIds);
    }

    private static List<BlockPos> collectPlayerBeds(ServerLevel level, List<ServerPlayer> players) {
        List<BlockPos> beds = new ArrayList<>();
        for (ServerPlayer player : players) {
            BlockPos respawn = player.getRespawnPosition();
            if (respawn != null && player.getRespawnDimension() == Level.OVERWORLD
                    && level.isLoaded(respawn) && level.getBlockState(respawn).getBlock() instanceof BedBlock) {
                beds.add(respawn);
            }
        }
        return beds;
    }

    private static boolean isNearAnyValidBed(ServerLevel level, BlockPos candidate, List<BlockPos> playerBeds) {
        double maxSq = FaunaSpawnRules.BED_SAFE_RADIUS * FaunaSpawnRules.BED_SAFE_RADIUS;
        for (BlockPos bed : playerBeds) {
            if (candidate.distSqr(bed) <= maxSq) return true;
        }
        return level.getPoiManager().findAll(
                poi -> poi.is(PoiTypes.HOME),
                pos -> pos.distSqr(candidate) <= maxSq && level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof BedBlock,
                candidate,
                (int) FaunaSpawnRules.BED_SAFE_RADIUS,
                PoiManager.Occupancy.ANY).findAny().isPresent();
    }

    private static double nearestPlayerDistance(BlockPos candidate, List<ServerPlayer> players) {
        double bestSq = Double.POSITIVE_INFINITY;
        double cx = candidate.getX() + 0.5;
        double cy = candidate.getY();
        double cz = candidate.getZ() + 0.5;
        for (ServerPlayer player : players) {
            double dSq = player.distanceToSqr(cx, cy, cz);
            if (dSq < bestSq) bestSq = dSq;
        }
        return Double.isFinite(bestSq) ? Math.sqrt(bestSq) : Double.POSITIVE_INFINITY;
    }

    private static boolean isValidOutdoorSurface(ServerLevel level, BlockPos pos) {
        if (!level.canSeeSky(pos)) return false;
        if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) > pos.getY()) return false;
        BlockPos below = pos.below();
        BlockState ground = level.getBlockState(below);
        if (!ground.isFaceSturdy(level, below, Direction.UP)) return false;
        if (!ground.getFluidState().isEmpty() || ground.is(BlockTags.LEAVES)) return false;
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        if (!feet.getFluidState().isEmpty() || !head.getFluidState().isEmpty()) return false;
        return feet.getCollisionShape(level, pos).isEmpty()
                && head.getCollisionShape(level, pos.above()).isEmpty();
    }
}
