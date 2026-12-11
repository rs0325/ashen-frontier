package io.github.rs0325.ashenfrontier.fauna;

/**
 * 感染動物2原型の検知・追跡解除・移動速度換算の純粋ロジック。
 * 仕様正本: docs/design/14-m3-climate-survival.md #130 確定表。
 */
public final class FaunaBehaviorRules {
    /** Mobの通常地面(摩擦0.6)における定常歩行速度換算係数 [m/s per speed attribute]。 */
    public static final double MOB_SPEED_MPS_PER_ATTR = 44.05;

    // infected_stray_dog（感染野犬）
    public static final double DOG_MAX_HEALTH = 14.0;
    public static final double DOG_WALK_MPS = 2.8;
    public static final double DOG_CHASE_MPS = 4.6;
    public static final double DOG_ATTACK_DAMAGE = 3.0;
    public static final double DOG_DETECTION_RANGE = 16.0;
    public static final double DOG_SNEAK_OR_BEHIND_RANGE = 8.0;
    public static final double DOG_DISENGAGE_DISTANCE = 24.0;
    public static final int DOG_LOS_TIMEOUT_TICKS = 200; // 10 REAL秒
    public static final double DOG_HOME_LEASH_DISTANCE = 40.0;

    // feral_boar（凶暴化した野生化ブタ）
    public static final double BOAR_MAX_HEALTH = 22.0;
    public static final double BOAR_WALK_MPS = 2.2;
    public static final double BOAR_CHASE_MPS = 4.2;
    public static final double BOAR_ATTACK_DAMAGE = 4.5;
    public static final double BOAR_TERRITORY_RANGE = 10.0;
    public static final double BOAR_DISENGAGE_DISTANCE = 24.0;
    public static final double BOAR_HOME_LEASH_DISTANCE = 32.0;

    private FaunaBehaviorRules() {}

    /** SI移動速度[m/s]をMobのMOVEMENT_SPEED属性値へ換算する。 */
    public static double speedAttributeForMps(double mps) {
        return mps / MOB_SPEED_MPS_PER_ATTR;
    }

    /** 感染野犬の視覚検知判定。背後またはしゃがみ時は8m、それ以外は16m。 */
    public static boolean canDogDetect(double distance, boolean targetCrouching, boolean targetBehind, boolean hasLineOfSight) {
        if (!hasLineOfSight || !Double.isFinite(distance) || distance < 0.0) return false;
        double range = (targetCrouching || targetBehind) ? DOG_SNEAK_OR_BEHIND_RANGE : DOG_DETECTION_RANGE;
        return distance <= range;
    }

    /** 感染野犬の追跡解除判定。距離24m以上・発生点40m超・視線遮断10REAL秒(200tick)以上で解除。 */
    public static boolean shouldDogDisengage(double distanceToTarget, double distanceFromHome, int ticksWithoutLos) {
        return distanceToTarget >= DOG_DISENGAGE_DISTANCE
                || distanceFromHome > DOG_HOME_LEASH_DISTANCE
                || ticksWithoutLos >= DOG_LOS_TIMEOUT_TICKS;
    }

    /** 野生化ブタの敵対判定。10m以内接近（視認）または被攻撃時のみ敵対（12m離隔歩行で回避可）。 */
    public static boolean canBoarAggro(double distance, boolean provokedByAttack, boolean hasLineOfSight) {
        if (!Double.isFinite(distance) || distance < 0.0) return false;
        if (provokedByAttack) return distance < BOAR_DISENGAGE_DISTANCE;
        return hasLineOfSight && distance <= BOAR_TERRITORY_RANGE;
    }

    /** 野生化ブタの追跡解除判定。距離24m以上・発生点32m超で解除。 */
    public static boolean shouldBoarDisengage(double distanceToTarget, double distanceFromHome) {
        return distanceToTarget >= BOAR_DISENGAGE_DISTANCE
                || distanceFromHome > BOAR_HOME_LEASH_DISTANCE;
    }

    /** ターゲットがエンティティの背後（視線ベクトルとの内積 < 0）にいるかを判定する。 */
    public static boolean isTargetBehind(double lookX, double lookZ, double toTargetX, double toTargetZ) {
        double lookLen = Math.hypot(lookX, lookZ);
        double targetLen = Math.hypot(toTargetX, toTargetZ);
        if (lookLen < 1.0e-6 || targetLen < 1.0e-6) return false;
        double dot = (lookX * toTargetX + lookZ * toTargetZ) / (lookLen * targetLen);
        return dot < 0.0;
    }
}
