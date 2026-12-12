package io.github.rs0325.ashenfrontier.agriculture;

import java.util.Optional;

/** Tier 0 栽培対象の5植物＋ヒラタケの確定仕様。作期・収量・灌水は設計13の集約栽培モデル。 */
public enum CropSpecies {
    BARLEY("barley", true, "barley_crop", "barley_grain", 4.0, 16, 0.025, 1, 1, 278.15, 305.15, 0.15, false, false),
    SOYBEAN("soybean", true, "soybean_crop", "soybean", 4.0, 10, 0.025, 1, 1, 283.15, 308.15, 0.15, false, false),
    LEAFY_GREENS("leafy_greens", true, "leafy_crop", "leafy_greens", 2.0, 1, 0.25, 0, 1, 278.15, 301.15, 0.15, true, false),
    FLAX("flax", false, "flax_crop", "plant_fiber", 4.0, 1, 1.0, 0, 1, 278.15, 305.15, 0.10, false, false),
    COPPICE_WILLOW("coppice_willow", false, "coppice_willow", "fuelwood", 6.0, 2, 1.0, 0, 0, 275.15, 308.15, 0.10, true, true),
    OYSTER_MUSHROOM("oyster_mushroom", true, null, "oyster_mushroom", 3.0, 2, 0.25, 0, 0, 283.15, 298.15, 0.0, false, false);

    public static final double SECONDS_PER_GAME_DAY = 86_400.0;
    public static final int LEAFY_SEED_MODE_YIELD = 4;
    public static final int FLAX_SEED_YIELD = 2;
    public static final int WILLOW_CUTTING_YIELD = 2;
    public static final int MUSHROOM_SPAWN_YIELD = 2;

    public final String id;
    public final boolean edible;
    public final String blockId;
    public final String harvestItemId;
    public final double cycleGameDays;
    public final int yieldCount;
    public final double unitMassKg;
    public final int reseedHarvestItems;
    public final int residueBundles;
    public final double minTempK;
    public final double maxTempK;
    public final double waterKgPerGameDay;
    public final boolean supportsSeedMode;
    public final boolean coppice;

    CropSpecies(String id, boolean edible, String blockId, String harvestItemId, double cycleGameDays,
                int yieldCount, double unitMassKg, int reseedHarvestItems, int residueBundles,
                double minTempK, double maxTempK, double waterKgPerGameDay,
                boolean supportsSeedMode, boolean coppice) {
        this.id = id;
        this.edible = edible;
        this.blockId = blockId;
        this.harvestItemId = harvestItemId;
        this.cycleGameDays = cycleGameDays;
        this.yieldCount = yieldCount;
        this.unitMassKg = unitMassKg;
        this.reseedHarvestItems = reseedHarvestItems;
        this.residueBundles = residueBundles;
        this.minTempK = minTempK;
        this.maxTempK = maxTempK;
        this.waterKgPerGameDay = waterKgPerGameDay;
        this.supportsSeedMode = supportsSeedMode;
        this.coppice = coppice;
    }

    public double cycleGameSeconds() {
        return cycleGameDays * SECONDS_PER_GAME_DAY;
    }

    public double grossYieldKg() {
        return yieldCount * unitMassKg;
    }

    public double reseedMassKg() {
        return reseedHarvestItems * unitMassKg;
    }

    public double netEdibleYieldKg() {
        return edible ? (yieldCount - reseedHarvestItems) * unitMassKg : 0.0;
    }

    public double waterPerCycleKg() {
        return waterKgPerGameDay * cycleGameDays;
    }

    public boolean isPlantCrop() {
        return blockId != null;
    }

    public static Optional<CropSpecies> fromId(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String path = raw.startsWith("ashen_frontier:") ? raw.substring("ashen_frontier:".length()) : raw;
        if (path.equals("willow")) return Optional.of(COPPICE_WILLOW);
        for (var species : values()) {
            if (species.id.equals(path)) return Optional.of(species);
        }
        return Optional.empty();
    }

    public static Optional<CropSpecies> fromBlockId(String blockId) {
        if (blockId == null) return Optional.empty();
        for (var species : values()) {
            if (blockId.equals(species.blockId)) return Optional.of(species);
        }
        return Optional.empty();
    }
}
