package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;

/**
 * 木製水車・帆布風車の純粋Java物理モデル（SI単位、正本2.3節）。
 * ワールド・Minecraftクラスに依存せず単体テストで直接検証できる。
 */
public final class NaturalPrimeMoverModel {
    // 木製水車（3x3 B包絡）
    public static final double WATERWHEEL_UNDERSHOT_STALL_NM = 480.0;
    public static final double WATERWHEEL_UNDERSHOT_MAX_OMEGA = 2.0;
    public static final double WATERWHEEL_BREASTSHOT_STALL_NM = 800.0;
    public static final double WATERWHEEL_BREASTSHOT_MAX_OMEGA = 2.4;
    public static final double WATERWHEEL_FRICTION_NM = 0.50;
    public static final double WATERWHEEL_RATED_TORQUE_NM = 800.0;
    public static final double WATERWHEEL_RATED_OMEGA = 10.0;
    public static final double FREEZING_TEMP_K = 273.15;
    public static final int WATERWHEEL_COAXIAL_INTERFERENCE_RANGE = 3;

    // 帆布風車（5x5 B包絡、R=2.5 m, A=19.635 m²）
    public static final double WINDMILL_RADIUS_M = 2.5;
    public static final double WINDMILL_AREA_M2 = Math.PI * WINDMILL_RADIUS_M * WINDMILL_RADIUS_M;
    public static final double WINDMILL_CP_MAX = 0.20;
    public static final double WINDMILL_TSR_MAX = 2.5;
    public static final double WINDMILL_CUT_IN_MPS = 2.0;
    public static final double WINDMILL_STORM_MPS = 14.0;
    public static final double WINDMILL_MAX_POWER_W = 1200.0;
    public static final double WINDMILL_MAX_OMEGA_RAD_S = 10.0;
    public static final double WINDMILL_MAX_STALL_NM = 480.0;
    public static final double WINDMILL_FRICTION_NM = 0.60;
    public static final double WINDMILL_RATED_TORQUE_NM = 500.0;
    public static final double WINDMILL_RATED_OMEGA = 12.0;
    public static final double GAS_CONSTANT_DRY_AIR = 287.05;
    public static final double STORM_WEAR_INTERVAL_SECONDS = 60.0;
    public static final double STORM_WEAR_STEP = 0.25;
    public static final int WINDMILL_FORWARD_CLEARANCE = 4;
    public static final int WINDMILL_MIN_ROTOR_SEPARATION = 6;

    public enum WaterwheelMode {
        NONE,
        UNDERSHOT,
        BREASTSHOT
    }

    public record WaterwheelEvaluation(
            KineticStatus status,
            KineticSolver.SourceSpec source,
            WaterwheelMode mode
    ) {
        public static final WaterwheelEvaluation IDLE =
                new WaterwheelEvaluation(KineticStatus.IDLE, KineticSolver.SourceSpec.NONE, WaterwheelMode.NONE);
    }

    public record WindmillEvaluation(
            KineticStatus status,
            KineticSolver.SourceSpec source,
            double effectiveWindMps,
            double powerMaxW,
            boolean stormActive,
            boolean autoFeathered,
            boolean brakedActive
    ) {
        public static final WindmillEvaluation IDLE =
                new WindmillEvaluation(KineticStatus.IDLE, KineticSolver.SourceSpec.NONE, 0.0, 0.0, false, false, false);
    }

    public record StormWearResult(double sailWear, double stormSeconds, boolean sailDamaged) {}

    private NaturalPrimeMoverModel() {}

    /** 乾燥空気の理想気体式 ρ_air = p / (287.05 * T) [kg/m³]。 */
    public static double airDensityKgM3(double pressurePa, double temperatureK) {
        if (!Double.isFinite(pressurePa) || pressurePa <= 0.0 || !Double.isFinite(temperatureK) || temperatureK <= 0.0) {
            throw new IllegalArgumentException("気圧と気温は正の有限値が必要です");
        }
        return pressurePa / (GAS_CONSTANT_DRY_AIR * temperatureK);
    }

    /** 軸方向単位ベクトル n=(nx, nz) と水平風ベクトル v=(vx, vz) の内積絶対値 v_eff = |v · n| [m/s]。 */
    public static double effectiveWindSpeedMps(double windXMps, double windZMps, int normalX, int normalZ) {
        return Math.abs(windXMps * normalX + windZMps * normalZ);
    }

    /**
     * 木製水車の稼働条件と下掛け/段差出力を評価する。
     * 優先順:
     * 1. 同軸3 B以内重複または上半分水没は {@link KineticStatus#OBSTRUCTED}（τ=0）
     * 2. 下半分に流れのある非枯渇河川表流水がある場合: 気温 <= 273.15 K は {@link KineticStatus#FROZEN}、
     *    横/斜め上落差 ΔH >= 1 m がある場合は段差 480 W、それ以外は下掛け 240 W
     * 3. 流れのある河川表流水が無い場合: 枯渇した河川表流水があれば {@link KineticStatus#DEPLETED}、
     *    静水（海・湖・池、枯渇した静水を含む）があれば {@link KineticStatus#NO_FLOW}、それ以外は {@link KineticStatus#IDLE}
     */
    public static WaterwheelEvaluation evaluateWaterwheel(
            boolean lowerHasFlowingSurfaceWater,
            boolean lowerHasStillSurfaceWater,
            boolean lowerHasDepletedSurfaceWater,
            boolean hasHeadDropWater,
            boolean upperSubmerged,
            double temperatureK,
            boolean interfered
    ) {
        if (interfered || upperSubmerged) {
            return new WaterwheelEvaluation(KineticStatus.OBSTRUCTED, KineticSolver.SourceSpec.NONE, WaterwheelMode.NONE);
        }
        if (lowerHasFlowingSurfaceWater) {
            if (temperatureK <= FREEZING_TEMP_K) {
                return new WaterwheelEvaluation(KineticStatus.FROZEN, KineticSolver.SourceSpec.NONE, WaterwheelMode.NONE);
            }
            if (hasHeadDropWater) {
                return new WaterwheelEvaluation(
                        KineticStatus.RUNNING,
                        new KineticSolver.SourceSpec(WATERWHEEL_BREASTSHOT_STALL_NM, WATERWHEEL_BREASTSHOT_MAX_OMEGA, 1),
                        WaterwheelMode.BREASTSHOT
                );
            }
            return new WaterwheelEvaluation(
                    KineticStatus.RUNNING,
                    new KineticSolver.SourceSpec(WATERWHEEL_UNDERSHOT_STALL_NM, WATERWHEEL_UNDERSHOT_MAX_OMEGA, 1),
                    WaterwheelMode.UNDERSHOT
            );
        }
        if (lowerHasDepletedSurfaceWater) {
            return new WaterwheelEvaluation(KineticStatus.DEPLETED, KineticSolver.SourceSpec.NONE, WaterwheelMode.NONE);
        }
        if (lowerHasStillSurfaceWater) {
            return new WaterwheelEvaluation(KineticStatus.NO_FLOW, KineticSolver.SourceSpec.NONE, WaterwheelMode.NONE);
        }
        return WaterwheelEvaluation.IDLE;
    }

    /**
     * 帆布風車の稼働条件・Betz風力式・暴風保護を評価する。
     */
    public static WindmillEvaluation evaluateWindmill(
            boolean covered,
            boolean obstructed,
            boolean rotorInterfered,
            boolean braked,
            boolean hasSpringGovernor,
            boolean sailDamaged,
            double windXMps,
            double windZMps,
            int normalX,
            int normalZ,
            double pressurePa,
            double temperatureK
    ) {
        double vDotN = windXMps * normalX + windZMps * normalZ;
        double vEff = Math.abs(vDotN);
        boolean storm = vEff > WINDMILL_STORM_MPS;

        if (sailDamaged) {
            return new WindmillEvaluation(KineticStatus.WORN_OUT, KineticSolver.SourceSpec.NONE, vEff, 0.0, storm, false, braked);
        }
        if (covered || obstructed || rotorInterfered) {
            return new WindmillEvaluation(KineticStatus.OBSTRUCTED, KineticSolver.SourceSpec.NONE, vEff, 0.0, storm, false, braked);
        }
        if (braked) {
            return new WindmillEvaluation(KineticStatus.IDLE, KineticSolver.SourceSpec.NONE, vEff, 0.0, storm, false, true);
        }
        if (storm && hasSpringGovernor) {
            return new WindmillEvaluation(KineticStatus.IDLE, KineticSolver.SourceSpec.NONE, vEff, 0.0, true, true, false);
        }
        if (vEff < WINDMILL_CUT_IN_MPS) {
            return new WindmillEvaluation(KineticStatus.IDLE, KineticSolver.SourceSpec.NONE, vEff, 0.0, false, false, false);
        }

        double rho = airDensityKgM3(pressurePa, temperatureK);
        double rawPowerW = 0.5 * rho * WINDMILL_AREA_M2 * WINDMILL_CP_MAX * vEff * vEff * vEff;
        double rawOmega = (WINDMILL_TSR_MAX * vEff) / WINDMILL_RADIUS_M;

        double omegaMax = Math.min(WINDMILL_MAX_OMEGA_RAD_S, rawOmega);
        double powerMaxW = Math.min(WINDMILL_MAX_POWER_W, rawPowerW);
        double stallTorqueNm = Math.min(WINDMILL_MAX_STALL_NM, (4.0 * powerMaxW) / omegaMax);
        int sign = vDotN >= 0.0 ? 1 : -1;

        return new WindmillEvaluation(
                KineticStatus.RUNNING,
                new KineticSolver.SourceSpec(stallTorqueNm, omegaMax, sign),
                vEff,
                0.25 * stallTorqueNm * omegaMax,
                storm,
                false,
                false
        );
    }

    /**
     * 無保護暴風運転時の帆布摩耗を60実秒単位で進める。
     * ブレーキ中・spring自動保護中・暴風外では摩耗ゼロ。
     */
    public static StormWearResult advanceStormWear(
            double currentWear,
            double currentStormSeconds,
            double dtSeconds,
            boolean unprotectedStorm
    ) {
        if (!unprotectedStorm || dtSeconds <= 0.0 || currentWear >= 1.0) {
            return new StormWearResult(Math.min(1.0, currentWear), Math.max(0.0, currentStormSeconds), currentWear >= 1.0);
        }
        double accum = currentStormSeconds + dtSeconds;
        double wear = currentWear;
        while (accum >= STORM_WEAR_INTERVAL_SECONDS && wear < 1.0) {
            accum -= STORM_WEAR_INTERVAL_SECONDS;
            wear = Math.min(1.0, wear + STORM_WEAR_STEP);
        }
        boolean damaged = wear >= 1.0 - 1e-9;
        if (damaged) {
            wear = 1.0;
            accum = 0.0;
        }
        return new StormWearResult(wear, accum, damaged);
    }
}
