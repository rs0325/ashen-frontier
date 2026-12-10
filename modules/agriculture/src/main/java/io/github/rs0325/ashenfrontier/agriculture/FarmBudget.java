package io.github.rs0325.ashenfrontier.agriculture;

/** 1人16面・4人64面＋補助区画の食料・種・残渣・水・薪・繊維収支を検証する純粋計算。 */
public final class FarmBudget {
    private FarmBudget() {}

    public record Plan(int players, int barleyPlots, int soybeanPlots, int leafyFoodPlots, int leafySeedPlots,
                       int flaxPlots, int willowPlots, int mushroomBeds, int compostBatchesPerDay) {
        public int totalFoodPlots() { return barleyPlots + soybeanPlots + leafyFoodPlots + leafySeedPlots; }
        public int totalAuxPlots() { return flaxPlots + willowPlots + mushroomBeds; }
    }

    public record Summary(
            double netBarleyKgPerDay,
            double netSoybeanKgPerDay,
            double netLeafyKgPerDay,
            double mushroomKgPerDay,
            double fiberKgPerDay,
            double dryFuelwoodKgPerDay,
            double residueProducedPerDay,
            double residueConsumedPerDay,
            double foodWaterKgPerDay,
            double auxWaterKgPerDay,
            double sixDayTotalWaterKg,
            boolean reseedSustainable,
            boolean residueBalanced
    ) {
        public double totalWaterKgPerDay() { return foodWaterKgPerDay + auxWaterKgPerDay; }
    }

    public static Plan onePersonBaseline() {
        // 16面（大麦8・大豆4・葉菜3食用+1採種）＋補助区画（亜麻4・萌芽ヤナギ6・菌床2）
        return new Plan(1, 8, 4, 3, 1, 4, 6, 2, 1);
    }

    public static Plan fourPersonExpanded() {
        // 64面（大麦32・大豆16・葉菜12食用+4採種）＋補助区画（亜麻16・萌芽ヤナギ24・菌床8）
        return new Plan(4, 32, 16, 12, 4, 16, 24, 8, 4);
    }

    public static Summary evaluate(Plan p) {
        double barleyPerDay = p.barleyPlots() / CropSpecies.BARLEY.cycleGameDays;
        double soyPerDay = p.soybeanPlots() / CropSpecies.SOYBEAN.cycleGameDays;
        double leafyFoodPerDay = p.leafyFoodPlots() / CropSpecies.LEAFY_GREENS.cycleGameDays;
        double leafySeedPerDay = p.leafySeedPlots() / CropSpecies.LEAFY_GREENS.cycleGameDays;
        double flaxPerDay = p.flaxPlots() / CropSpecies.FLAX.cycleGameDays;
        double willowPerDay = p.willowPlots() / CropSpecies.COPPICE_WILLOW.cycleGameDays;
        double mushroomPerDay = p.mushroomBeds() / CropSpecies.OYSTER_MUSHROOM.cycleGameDays;

        double netBarley = barleyPerDay * CropSpecies.BARLEY.netEdibleYieldKg();
        double netSoy = soyPerDay * CropSpecies.SOYBEAN.netEdibleYieldKg();
        double netLeafy = leafyFoodPerDay * CropSpecies.LEAFY_GREENS.netEdibleYieldKg();
        double mushroomKg = mushroomPerDay * CropSpecies.OYSTER_MUSHROOM.grossYieldKg();
        double fiberKg = flaxPerDay * CropSpecies.FLAX.grossYieldKg();
        double dryFuelwoodKg = willowPerDay * CropSpecies.COPPICE_WILLOW.grossYieldKg();

        // 食用作物から得られる清浄残渣（束/日）。菌床と堆肥槽で排他的に消費し二重利用しない。
        double certifiedResidueProduced = barleyPerDay * CropSpecies.BARLEY.residueBundles
                + soyPerDay * CropSpecies.SOYBEAN.residueBundles
                + (leafyFoodPerDay + leafySeedPerDay) * CropSpecies.LEAFY_GREENS.residueBundles;
        double residueForMushrooms = mushroomPerDay * CultivationModel.MUSHROOM_SUBSTRATE_RESIDUE;
        double residueForCompost = p.compostBatchesPerDay() * CultivationModel.COMPOST_REQUIRED_RESIDUE;
        double residueConsumed = residueForMushrooms + residueForCompost;

        double foodWater = p.totalFoodPlots() * 0.15;
        double auxWater = p.flaxPlots() * CropSpecies.FLAX.waterKgPerGameDay
                + p.willowPlots() * CropSpecies.COPPICE_WILLOW.waterKgPerGameDay
                + mushroomPerDay * CultivationModel.MUSHROOM_SUBSTRATE_WATER_KG
                + p.compostBatchesPerDay() * CultivationModel.COMPOST_REQUIRED_WATER_KG;

        // 葉菜は採種面1面で4粒/2日＝2粒/日。全葉菜面（食用＋採種）の再播種需要は(food+seed)/2日。
        double leafySeedsProduced = leafySeedPerDay * CropSpecies.LEAFY_SEED_MODE_YIELD;
        double leafySeedsNeeded = leafyFoodPerDay + leafySeedPerDay;
        boolean reseedOk = leafySeedsProduced >= leafySeedsNeeded - 1e-9
                && CropSpecies.BARLEY.reseedMassKg() >= 0.025 - 1e-9
                && Math.abs(CropSpecies.SOYBEAN.reseedMassKg() / CropSpecies.SOYBEAN.grossYieldKg() - 0.125) < 1e-9;

        boolean residueOk = certifiedResidueProduced >= residueConsumed - 1e-9;

        return new Summary(
                netBarley, netSoy, netLeafy, mushroomKg, fiberKg, dryFuelwoodKg,
                certifiedResidueProduced, residueConsumed,
                foodWater, auxWater,
                (foodWater + auxWater) * 6.0,
                reseedOk, residueOk
        );
    }
}
