package io.github.rs0325.ashenfrontier.core.equipment;

import io.github.rs0325.ashenfrontier.core.ItemProperties;

/** 装備の摩耗段階・性能係数・上限低下修理の純粋計算。 */
public final class EquipmentWear {
    public static final double WORN_RATIO = 0.75;
    public static final double REPAIR_MAX_DECAY_RATIO = 0.10;
    public static final double MIN_MAX_RATIO = 0.30;

    public enum Stage {
        INTACT,
        WORN,
        BROKEN
    }

    private EquipmentWear() {}

    public static Stage stage(double value, double maximum) {
        if (maximum <= 0.0 || value >= maximum) return Stage.BROKEN;
        if (value / maximum >= WORN_RATIO) return Stage.WORN;
        return Stage.INTACT;
    }

    public static Stage stage(ItemProperties.Wear wear) {
        return wear == null ? Stage.INTACT : stage(wear.value(), wear.maximum());
    }

    /** 摩耗性能係数 k_wear ∈ {1.0, 0.5, 0.0} を返す。 */
    public static double factor(double value, double maximum) {
        return switch (stage(value, maximum)) {
            case INTACT -> 1.0;
            case WORN -> 0.5;
            case BROKEN -> 0.0;
        };
    }

    public static double factor(ItemProperties.Wear wear) {
        return wear == null ? 1.0 : factor(wear.value(), wear.maximum());
    }

    /** 1回の補修で減算する摩耗上限値（初期最大値 M_0 の 10%、整数丸め、最低 1）。 */
    public static double repairStep(double initialMax) {
        return Math.max(1.0, Math.round(initialMax * REPAIR_MAX_DECAY_RATIO));
    }

    /** 補修による摩耗上限の下限値 M_min = round(0.30 * M_0)（最低 1）。 */
    public static double minMaximum(double initialMax) {
        return Math.max(1.0, Math.round(initialMax * MIN_MAX_RATIO));
    }

    /** 補修後の摩耗上限値を計算する（M_min で下限停止）。 */
    public static double repairedMaximum(double currentMax, double initialMax) {
        return Math.max(minMaximum(initialMax), currentMax - repairStep(initialMax));
    }

    /** 摩耗を delta だけ進めた結果を [0, maximum] にクランプする。 */
    public static double clampWear(double currentValue, double delta, double maximum) {
        return Math.min(maximum, Math.max(0.0, currentValue + delta));
    }

    /** 上限低下修理後の摩耗を返す。value は 0 へ回復し、maximum は M_min で止まる。 */
    public static ItemProperties.Wear repaired(ItemProperties.Wear current, double initialMax) {
        double currentMax = current == null ? initialMax : current.maximum();
        return ItemProperties.Wear.of(0.0, repairedMaximum(currentMax, initialMax));
    }

    /** 摩耗を delta だけ進める。上限到達時は破断状態（value == maximum）で止まり消滅させない。 */
    public static ItemProperties.Wear wearBy(ItemProperties.Wear current, double delta) {
        return ItemProperties.Wear.of(clampWear(current.value(), delta, current.maximum()), current.maximum());
    }

    /** 摩耗係数に応じた実効日射透過係数（健全時 s_0、損耗時 1 - 0.5*(1 - s_0)、破断時 1.0）。 */
    public static double effectiveSolarTransmittance(double nominalTransmittance, double wearFactor) {
        return 1.0 - (1.0 - nominalTransmittance) * wearFactor;
    }
}
