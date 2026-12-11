package io.github.rs0325.ashenfrontier.fauna;

import java.util.ArrayList;
import java.util.List;

/**
 * 感染動物2原型の出現条件・安全保護・地域同時上限の純粋ロジック。
 * 仕様正本: docs/design/14-m3-climate-survival.md #130 確定節。
 */
public final class FaunaSpawnRules {
    public static final double INITIAL_GRACE_GAME_SECONDS = 86_400.0; // 1 GAME日
    public static final double SHELTER_SAFE_RADIUS = 64.0;
    public static final double BED_SAFE_RADIUS = 24.0;
    public static final double WALKWAY_SAFE_DISTANCE = 4.0;
    public static final double MIN_SPAWN_DISTANCE = 32.0;
    public static final double MAX_SPAWN_DISTANCE = 72.0;
    public static final int SPAWN_INTERVAL_TICKS = 140; // 7 REAL秒（5〜10実秒周期）

    public static final int DOG_REGION_CAP = 4;
    public static final int BOAR_REGION_CAP = 3;

    public enum Species {
        INFECTED_STRAY_DOG(DOG_REGION_CAP, 2),
        FERAL_BOAR(BOAR_REGION_CAP, 1);

        private final int regionCap;
        private final int maxGroupSize;

        Species(int regionCap, int maxGroupSize) {
            this.regionCap = regionCap;
            this.maxGroupSize = maxGroupSize;
        }

        public int regionCap() {
            return regionCap;
        }

        public int maxGroupSize() {
            return maxGroupSize;
        }

        /** 確定仕様の出現地域（FixedMapData.region）。 */
        public boolean allowedInRegion(int regionId) {
            return switch (this) {
                case INFECTED_STRAY_DOG -> regionId == 1 || regionId == 2 || regionId == 5;
                case FERAL_BOAR -> regionId == 2 || regionId == 3;
            };
        }
    }

    public record SpawnContext(
            boolean configEnabled,
            boolean regionQueryConnected,
            double elapsedGameSeconds,
            int regionId,
            Species species,
            int currentRegionCount,
            boolean protectedSafeZone,
            double walkwayDistance,
            boolean nearValidBed,
            boolean indoor,
            boolean validOutdoorSurface,
            double nearestPlayerDistance
    ) {}

    private FaunaSpawnRules() {}

    public static boolean isGracePeriodActive(double elapsedGameSeconds) {
        return !Double.isFinite(elapsedGameSeconds) || elapsedGameSeconds < INITIAL_GRACE_GAME_SECONDS;
    }

    public static boolean isWithinSpawnRing(double distance) {
        return Double.isFinite(distance) && distance >= MIN_SPAWN_DISTANCE && distance <= MAX_SPAWN_DISTANCE;
    }

    public static boolean isWithinBedSafeZone(double distanceToBed) {
        return Double.isFinite(distanceToBed) && distanceToBed <= BED_SAFE_RADIUS;
    }

    public static boolean isWithinWalkwaySafeZone(double walkwayDistance) {
        return !Double.isFinite(walkwayDistance) || walkwayDistance <= WALKWAY_SAFE_DISTANCE;
    }

    public static List<Species> allowedSpecies(int regionId) {
        List<Species> result = new ArrayList<>(2);
        for (Species species : Species.values()) {
            if (species.allowedInRegion(regionId)) {
                result.add(species);
            }
        }
        return result;
    }

    public static boolean canSpawn(SpawnContext ctx) {
        if (!ctx.configEnabled() || !ctx.regionQueryConnected()) return false;
        if (isGracePeriodActive(ctx.elapsedGameSeconds())) return false;
        if (!ctx.species().allowedInRegion(ctx.regionId())) return false;
        if (ctx.currentRegionCount() >= ctx.species().regionCap()) return false;
        if (ctx.protectedSafeZone()) return false;
        if (isWithinWalkwaySafeZone(ctx.walkwayDistance())) return false;
        if (ctx.nearValidBed()) return false;
        if (ctx.indoor() || !ctx.validOutdoorSurface()) return false;
        return isWithinSpawnRing(ctx.nearestPlayerDistance());
    }

    /** 地域同時上限を超えない範囲で出現させる頭数を返す。 */
    public static int allowedGroupCount(Species species, int currentRegionCount, int desiredGroupSize) {
        int remaining = species.regionCap() - Math.max(0, currentRegionCount);
        if (remaining <= 0 || desiredGroupSize <= 0) return 0;
        return Math.min(remaining, Math.min(desiredGroupSize, species.maxGroupSize()));
    }
}
