package io.github.rs0325.ashenfrontier.agriculture;

/**
 * 生きた繁殖保全区（Q4承認）の母株/母菌床再取得モデル。
 * 2 GAME日以上の再生期間と区画の水・栄養予算を消費し、母株を残したまま種・菌種を再取得する。
 */
public final class SanctuaryModel {
    public static final double REGEN_GAME_SECONDS = 2.0 * CropSpecies.SECONDS_PER_GAME_DAY;
    public static final double EXTRACTION_WATER_KG = 0.5;
    public static final double EXTRACTION_NUTRIENT = 1.0;
    public static final double MAX_WATER_BUDGET_KG = 4.0;
    public static final double MAX_NUTRIENT_BUDGET = 4.0;

    private SanctuaryModel() {}

    public record State(double regenSeconds, double waterBudgetKg, double nutrientBudget) {
        public boolean ready() {
            return regenSeconds >= REGEN_GAME_SECONDS - 1e-9
                    && waterBudgetKg >= EXTRACTION_WATER_KG - 1e-9
                    && nutrientBudget >= EXTRACTION_NUTRIENT - 1e-9;
        }

        public String blockReason() {
            if (regenSeconds < REGEN_GAME_SECONDS - 1e-9) return "regenerating";
            if (waterBudgetKg < EXTRACTION_WATER_KG - 1e-9) return "water_budget";
            if (nutrientBudget < EXTRACTION_NUTRIENT - 1e-9) return "nutrient_budget";
            return "";
        }
    }

    public static State advance(State state, double gameSeconds, double temperatureK, CropSpecies species) {
        if (gameSeconds <= 0 || !Double.isFinite(gameSeconds)) return state;
        if (temperatureK < species.minTempK || temperatureK > species.maxTempK) return state;
        double nextRegen = Math.min(REGEN_GAME_SECONDS, state.regenSeconds() + gameSeconds);
        return new State(nextRegen, state.waterBudgetKg(), state.nutrientBudget());
    }

    public static State extract(State state) {
        if (!state.ready()) throw new IllegalStateException("保全区母株の再取得条件を満たしていません: " + state.blockReason());
        return new State(0.0,
                Math.max(0.0, state.waterBudgetKg() - EXTRACTION_WATER_KG),
                Math.max(0.0, state.nutrientBudget() - EXTRACTION_NUTRIENT));
    }

    public static State addWater(State state, double waterKg) {
        if (waterKg <= 0 || !Double.isFinite(waterKg)) return state;
        return new State(state.regenSeconds(), Math.min(MAX_WATER_BUDGET_KG, state.waterBudgetKg() + waterKg), state.nutrientBudget());
    }

    public static State addNutrient(State state, double amount) {
        if (amount <= 0 || !Double.isFinite(amount)) return state;
        return new State(state.regenSeconds(), state.waterBudgetKg(), Math.min(MAX_NUTRIENT_BUDGET, state.nutrientBudget() + amount));
    }
}
