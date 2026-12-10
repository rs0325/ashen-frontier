package io.github.rs0325.ashenfrontier.survival;

import java.util.UUID;

/** 気絶（死亡）時の長期状態保持・致命値の救命補正・遺留品回収権限の純粋計算。 */
public final class Fainting {
    public static final double RESCUE_CORE_MIN = 309.15;
    public static final double RESCUE_CORE_MAX = 311.15;
    public static final double RESCUE_SKIN_MIN = 303.15;
    public static final double RESCUE_SKIN_MAX = 308.15;
    public static final double RESCUE_WATER_MIN = 39.5;
    public static final double RESCUE_ENERGY_MIN = 2_000_000;
    public static final double RESCUE_STAMINA_MIN = 25.0;
    public static final double RESCUE_ACUTE_GAS_MAX = 0.4;

    private Fainting() {}

    /**
     * 長期状態・デバフ・累積線量・化学物質負荷を保持し、
     * 復帰直後に連続気絶を引き起こす致命値だけを最低限の救命域へ補正する。
     */
    public static void applyRescue(Body body, Exposure.State exposure) {
        body.core = Math.clamp(body.core, RESCUE_CORE_MIN, RESCUE_CORE_MAX);
        body.skin = Math.clamp(body.skin, RESCUE_SKIN_MIN, RESCUE_SKIN_MAX);
        body.wet = 0;
        body.coldFeeling = 0;
        body.coldStrong = 0;
        body.coldDanger = 0;
        body.warmFeeling = 0;
        body.water = Math.max(body.water, RESCUE_WATER_MIN);
        body.energy = Math.max(body.energy, RESCUE_ENERGY_MIN);
        body.emptyEnergy = 0;
        body.stamina = Math.max(body.stamina, RESCUE_STAMINA_MIN);
        body.exhausted = false;
        body.damage = 0;
        // 救命補正した項目（寒・暑・渇き・空腹・息切れ）のみ段階を再計算し、長期デバフのヒステリシス段階は保持する
        body.levels[0] = 0;
        body.levels[1] = 0;
        body.levels[2] = 0;
        body.levels[3] = 0;
        body.levels[8] = 0;
        Physiology.refresh(body);

        for (int i = 0; i < 3; i++) {
            exposure.load[i] = Math.min(exposure.load[i], RESCUE_ACUTE_GAS_MAX);
            exposure.stages[i] = 0;
        }
        exposure.pulse = 0;
        exposure.pulseLead = 0;
        exposure.pulsePcb = 0;
        exposure.pulseBq = 0;
        exposure.damage = 0;
        exposure.grace = 30;
        exposure.notified = false;
        exposure.notificationTick = -1;
        Exposure.refresh(exposure);
    }

    /** 本人または同チームメンバーのみ遺留品を回収可能。 */
    public static boolean canRecover(UUID ownerId, String ownerTeamId, UUID actorId, String actorTeamId) {
        if (ownerId == null || actorId == null) return false;
        if (ownerId.equals(actorId)) return true;
        return ownerTeamId != null && !ownerTeamId.isEmpty() && ownerTeamId.equals(actorTeamId);
    }
}
