package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.fauna.FaunaSpawnRules.SpawnContext;
import io.github.rs0325.ashenfrontier.fauna.FaunaSpawnRules.Species;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FaunaSpawnRulesTest {
    private static SpawnContext validDogContext() {
        return new SpawnContext(
                true,
                true,
                FaunaSpawnRules.INITIAL_GRACE_GAME_SECONDS,
                1,
                Species.INFECTED_STRAY_DOG,
                0,
                false,
                12.0,
                false,
                false,
                true,
                48.0
        );
    }

    @Test
    void gracePeriodBlocksFirstGameDay() {
        assertTrue(FaunaSpawnRules.isGracePeriodActive(0.0));
        assertTrue(FaunaSpawnRules.isGracePeriodActive(86_399.9));
        assertFalse(FaunaSpawnRules.isGracePeriodActive(86_400.0));

        var base = validDogContext();
        assertTrue(FaunaSpawnRules.canSpawn(base));
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 86_399.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 12.0, false, false, true, 48.0)));
    }

    @Test
    void regionEligibilityMatchesSpec() {
        assertTrue(Species.INFECTED_STRAY_DOG.allowedInRegion(1));
        assertTrue(Species.INFECTED_STRAY_DOG.allowedInRegion(2));
        assertFalse(Species.INFECTED_STRAY_DOG.allowedInRegion(3));
        assertFalse(Species.INFECTED_STRAY_DOG.allowedInRegion(4));
        assertTrue(Species.INFECTED_STRAY_DOG.allowedInRegion(5));
        assertFalse(Species.INFECTED_STRAY_DOG.allowedInRegion(0));

        assertFalse(Species.FERAL_BOAR.allowedInRegion(1));
        assertTrue(Species.FERAL_BOAR.allowedInRegion(2));
        assertTrue(Species.FERAL_BOAR.allowedInRegion(3));
        assertFalse(Species.FERAL_BOAR.allowedInRegion(4));
        assertFalse(Species.FERAL_BOAR.allowedInRegion(5));
    }

    @Test
    void safetyZonesWalkwayBedIndoorAndDistanceRingEnforced() {
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                false, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 12.0, false, false, true, 48.0)), "設定OFFで禁止");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, false, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 12.0, false, false, true, 48.0)), "WorldRegionQuery未接続で禁止");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                true, 12.0, false, false, true, 48.0)), "初期シェルター保護域で禁止");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 4.0, false, false, true, 48.0)), "主要歩道4m以内で禁止");
        assertTrue(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 4.1, false, false, true, 48.0)), "主要歩道4m超は許可");
        assertTrue(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, Double.POSITIVE_INFINITY, false, false, true, 48.0)), "歩道未定義(POSITIVE_INFINITY)は許可");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, Double.NaN, false, false, true, 48.0)), "NaN距離は安全側で禁止");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 12.0, true, false, true, 48.0)), "有効寝床24m以内で禁止");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 12.0, false, true, true, 48.0)), "屋内で禁止");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 12.0, false, false, true, 31.9)), "32m未満は禁止");
        assertFalse(FaunaSpawnRules.canSpawn(new SpawnContext(
                true, true, 90_000.0, 1, Species.INFECTED_STRAY_DOG, 0,
                false, 12.0, false, false, true, 72.1)), "72m超は禁止");
    }

    @Test
    void regionCapsAndGroupCountsAreBounded() {
        assertEquals(4, Species.INFECTED_STRAY_DOG.regionCap());
        assertEquals(3, Species.FERAL_BOAR.regionCap());
        assertEquals(2, FaunaSpawnRules.allowedGroupCount(Species.INFECTED_STRAY_DOG, 2, 2));
        assertEquals(1, FaunaSpawnRules.allowedGroupCount(Species.INFECTED_STRAY_DOG, 3, 2));
        assertEquals(0, FaunaSpawnRules.allowedGroupCount(Species.INFECTED_STRAY_DOG, 4, 2));
        assertEquals(1, FaunaSpawnRules.allowedGroupCount(Species.FERAL_BOAR, 2, 2));
        assertEquals(0, FaunaSpawnRules.allowedGroupCount(Species.FERAL_BOAR, 3, 1));
    }
}
