package io.github.rs0325.ashenfrontier.kinetics;

/**
 * Issue #253 の動力消費機械4種および修復済み旧製材機の純粋Java物理計算。
 * すべての内部単位はSI（N·m, rad/s, m, m³/s, kg, s）。
 */
public final class RotaryMachinePhysics {
    // 石臼 millstone
    public static final double MILLSTONE_REQ_TORQUE_NM = 14.0;
    public static final double MILLSTONE_VISCOUS = 1.5;
    public static final double MILLSTONE_MIN_OMEGA = 1.0;
    public static final double MILLSTONE_RATED_OMEGA = 10.0;
    public static final double MILLSTONE_RATED_TORQUE_NM = 300.0;
    public static final double MILLSTONE_IDLE_FRICTION_NM = 0.5;

    // 自製製材機 sawmill / 修復済み旧製材機 damaged_sawmill
    public static final double SAWMILL_REQ_TORQUE_NM = 24.0;
    public static final double SAWMILL_VISCOUS = 2.0;
    public static final double SAWMILL_MIN_OMEGA = 2.0;
    public static final double SAWMILL_RATED_OMEGA = 12.0;
    public static final double SAWMILL_RATED_TORQUE_NM = 300.0;
    public static final double SAWMILL_IDLE_FRICTION_NM = 0.5;
    public static final double DAMAGED_SAWMILL_RATED_OMEGA = 20.0;
    public static final double DAMAGED_SAWMILL_RATED_TORQUE_NM = 600.0;

    // 木製箱ふいご mechanical_bellows
    public static final double BELLOWS_REQ_TORQUE_NM = 8.0;
    public static final double BELLOWS_VISCOUS = 1.0;
    public static final double BELLOWS_MIN_OMEGA = 0.8;
    public static final double BELLOWS_RATED_OMEGA = 8.0;
    public static final double BELLOWS_RATED_TORQUE_NM = 200.0;
    public static final double BELLOWS_IDLE_FRICTION_NM = 0.3;
    public static final double BELLOWS_MAX_AIRFLOW_M3_S = 0.020;

    // 動力揚水ポンプ mechanical_pump
    public static final double PUMP_TORQUE_PER_M_HEAD_NM = 0.71;
    public static final double PUMP_BASE_TORQUE_NM = 4.0;
    public static final double PUMP_VISCOUS = 0.5;
    public static final double PUMP_MIN_OMEGA = 0.5;
    public static final double PUMP_RATED_OMEGA = 12.0;
    public static final double PUMP_RATED_TORQUE_NM = 300.0;
    public static final double PUMP_IDLE_FRICTION_NM = 0.4;
    public static final double PUMP_KG_PER_REV = 0.25;
    public static final double PUMP_TANK_CAPACITY_KG = 16.0;

    // 植物潤滑油（1本4回塗布）
    public static final int PLANT_OIL_MAX_USES = 4;
    public static final double PLANT_OIL_DURATION_SECONDS = 900.0;
    public static final int FLINT_SAW_BLADE_MAX_WEAR = 128;

    private RotaryMachinePhysics() {}

    /** 箱ふいごの角速度（rad/s）に応じた強制送風量（m³/s）。最低角速度未満は0、定格8.0 rad/sで最大0.020 m³/s。 */
    public static double bellowsAirflowM3PerSec(double omegaRadS) {
        if (!Double.isFinite(omegaRadS)) throw new IllegalArgumentException("角速度は有限値が必要です");
        double absOmega = Math.abs(omegaRadS);
        if (absOmega < BELLOWS_MIN_OMEGA - 1e-9) return 0.0;
        double ratio = Math.min(1.0, absOmega / BELLOWS_RATED_OMEGA);
        return BELLOWS_MAX_AIRFLOW_M3_S * ratio;
    }

    /** 動力ポンプの揚程 H（m）に対する必要トルク τ_req = 0.71 H + 4.0 N·m。 */
    public static double pumpRequiredTorqueNm(double headM) {
        if (!Double.isFinite(headM) || headM < 0.0) throw new IllegalArgumentException("揚程は非負の有限値が必要です");
        return PUMP_TORQUE_PER_M_HEAD_NM * headM + PUMP_BASE_TORQUE_NM;
    }

    /** 角速度 ω（rad/s）と経過実秒 dtSeconds における動力ポンプの揚水量（kg）。0.25 kg/rev。 */
    public static double pumpVolumeKg(double omegaRadS, double dtSeconds) {
        if (!Double.isFinite(omegaRadS) || !Double.isFinite(dtSeconds) || dtSeconds < 0.0) {
            throw new IllegalArgumentException("角速度・経過秒数が不正です");
        }
        double absOmega = Math.abs(omegaRadS);
        if (absOmega < PUMP_MIN_OMEGA - 1e-9 || dtSeconds == 0.0) return 0.0;
        double revolutions = (absOmega * dtSeconds) / (2.0 * Math.PI);
        return revolutions * PUMP_KG_PER_REV;
    }
}
