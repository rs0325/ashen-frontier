package io.github.rs0325.ashenfrontier.agriculture;

/** Minecraft非依存の栽培・堆肥・菌床の区間評価モデル。毎tick更新せず区間積算する。 */
public final class CultivationModel {
    public static final double COMPOST_CYCLE_GAME_SECONDS = 4.0 * CropSpecies.SECONDS_PER_GAME_DAY;
    public static final double COMPOST_MIN_TEMP_K = 278.15;
    public static final double COMPOST_REQUIRED_WATER_KG = 0.5;
    public static final int COMPOST_REQUIRED_RESIDUE = 2;

    public static final double MUSHROOM_MAX_INOCULATION_TEMP_K = 303.15;
    public static final double MUSHROOM_MIN_HUMIDITY = 0.40;
    public static final double MUSHROOM_SUBSTRATE_WATER_KG = 1.0;
    public static final int MUSHROOM_SUBSTRATE_RESIDUE = 2;

    public static final double MAX_PLOT_WATER_KG = 2.0;

    private CultivationModel() {}

    public enum SoilQuality {
        FERTILE(1.0, "fertile_soil", null),
        DIRT(0.75, "dirt", "fertile_soil"),
        POOR(0.50, "poor_soil", "dirt"),
        DEGRADED(0.25, "degraded_soil", "poor_soil");

        public final double growthFactor;
        public final String id;
        public final String improvedId;

        SoilQuality(double growthFactor, String id, String improvedId) {
            this.growthFactor = growthFactor;
            this.id = id;
            this.improvedId = improvedId;
        }

        public boolean canImprove() {
            return improvedId != null;
        }

        public static SoilQuality fromBlockPath(String path) {
            return switch (path) {
                case "fertile_soil" -> FERTILE;
                case "dirt" -> DIRT;
                case "poor_soil" -> POOR;
                case "degraded_soil" -> DEGRADED;
                default -> null;
            };
        }
    }

    public record StepResult(double progressSeconds, double waterReserveKg, String stopReason) {
        public boolean stopped() { return stopReason != null && !stopReason.isEmpty(); }
    }

    /**
     * 作物1区間の生育と水分消費を評価する。
     * 環境不適合または乾燥時は成長を停止し、残余水分がある分だけ部分進行する。
     */
    public static StepResult advanceCrop(CropSpecies species, double progressSeconds, double waterReserveKg,
                                         double soilFactor, double gameSeconds, double temperatureK) {
        if (gameSeconds <= 0 || !Double.isFinite(gameSeconds)) {
            return new StepResult(progressSeconds, Math.max(0.0, waterReserveKg), "");
        }
        double cycle = species.cycleGameSeconds();
        if (progressSeconds >= cycle) {
            return new StepResult(cycle, Math.max(0.0, waterReserveKg), "");
        }
        if (soilFactor <= 0) return new StepResult(progressSeconds, Math.max(0.0, waterReserveKg), "soil");
        if (temperatureK < species.minTempK) return new StepResult(progressSeconds, Math.max(0.0, waterReserveKg), "cold");
        if (temperatureK > species.maxTempK) return new StepResult(progressSeconds, Math.max(0.0, waterReserveKg), "hot");
        if (species.waterKgPerGameDay > 0 && waterReserveKg <= 1e-9) {
            return new StepResult(progressSeconds, 0.0, "dry");
        }

        double maxNeededTime = (cycle - progressSeconds) / soilFactor;
        double effectiveGameSeconds = Math.min(gameSeconds, maxNeededTime);
        double waterNeeded = species.waterKgPerGameDay * (effectiveGameSeconds / CropSpecies.SECONDS_PER_GAME_DAY);

        if (waterNeeded > waterReserveKg && waterNeeded > 0) {
            double ratio = waterReserveKg / waterNeeded;
            double nextProgress = Math.min(cycle, progressSeconds + effectiveGameSeconds * ratio * soilFactor);
            return new StepResult(nextProgress, 0.0, nextProgress >= cycle ? "" : "dry");
        }

        double nextProgress = Math.min(cycle, progressSeconds + effectiveGameSeconds * soilFactor);
        double nextWater = Math.max(0.0, waterReserveKg - waterNeeded);
        return new StepResult(nextProgress, nextWater, "");
    }

    /** 進捗から0〜3の視覚段階を返す。3が収穫可能。 */
    public static int stage(CropSpecies species, double progressSeconds) {
        double ratio = progressSeconds / species.cycleGameSeconds();
        if (ratio >= 1.0 - 1e-9) return 3;
        if (ratio >= 0.66) return 2;
        if (ratio >= 0.33) return 1;
        return 0;
    }

    /** 堆肥槽1区間の熟成を評価する（4 GAME日・5℃以上・水分0.5 kg以上）。 */
    public static StepResult advanceCompost(double progressSeconds, double waterKg, double gameSeconds, double temperatureK) {
        if (gameSeconds <= 0 || !Double.isFinite(gameSeconds)) {
            return new StepResult(progressSeconds, Math.max(0.0, waterKg), "");
        }
        if (progressSeconds >= COMPOST_CYCLE_GAME_SECONDS) {
            return new StepResult(COMPOST_CYCLE_GAME_SECONDS, Math.max(0.0, waterKg), "");
        }
        if (waterKg < COMPOST_REQUIRED_WATER_KG - 1e-9) {
            return new StepResult(progressSeconds, Math.max(0.0, waterKg), "dry");
        }
        if (temperatureK < COMPOST_MIN_TEMP_K) {
            return new StepResult(progressSeconds, waterKg, "cold");
        }
        double next = Math.min(COMPOST_CYCLE_GAME_SECONDS, progressSeconds + gameSeconds);
        return new StepResult(next, waterKg, "");
    }

    /** 菌床の接種可否（加熱済み・30℃以下冷却済み・未消耗）。 */
    public static String inoculationBlockReason(boolean substrateHeated, boolean spent, double substrateTempK) {
        if (spent) return "spent";
        if (!substrateHeated) return "unheated";
        if (substrateTempK > MUSHROOM_MAX_INOCULATION_TEMP_K) return "too_hot";
        return "";
    }

    /** 接種済み菌床1区間の生育を評価する（3 GAME日・10〜25℃・湿度0.40以上）。 */
    public static StepResult advanceMushroom(double progressSeconds, double gameSeconds,
                                             double temperatureK, double relativeHumidity) {
        if (gameSeconds <= 0 || !Double.isFinite(gameSeconds)) {
            return new StepResult(progressSeconds, 0.0, "");
        }
        double cycle = CropSpecies.OYSTER_MUSHROOM.cycleGameSeconds();
        if (progressSeconds >= cycle) return new StepResult(cycle, 0.0, "");
        if (temperatureK < CropSpecies.OYSTER_MUSHROOM.minTempK) return new StepResult(progressSeconds, 0.0, "cold");
        if (temperatureK > CropSpecies.OYSTER_MUSHROOM.maxTempK) return new StepResult(progressSeconds, 0.0, "hot");
        if (relativeHumidity < MUSHROOM_MIN_HUMIDITY) return new StepResult(progressSeconds, 0.0, "dry");
        double next = Math.min(cycle, progressSeconds + gameSeconds);
        return new StepResult(next, 0.0, "");
    }
}
