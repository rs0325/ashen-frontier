package io.github.rs0325.ashenfrontier.core.medical;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/** 動物接触・汚染肉接触・明示曝露からsurvivalへ単発感染抽選を通知する最小契約。 */
public final class InfectionContactEvent extends Event {
    public enum Cause {
        ENTERIC_DROWNING,
        ENTERIC_CONTAMINATED_INTAKE,
        WOUND_TRAUMA,
        WOUND_CONTAMINATED,
        ZOONOTIC_BITE,
        ZOONOTIC_MEAT_BARE_HAND,
        ZOONOTIC_MEAT_TOOL
    }

    private final ServerPlayer player;
    private final Cause cause;
    private final double barrierReduction;
    private boolean handled;

    private InfectionContactEvent(ServerPlayer player, Cause cause, double barrierReduction) {
        if (!Double.isFinite(barrierReduction) || barrierReduction < 0 || barrierReduction > 1) {
            throw new IllegalArgumentException("感染バリア軽減率が不正です");
        }
        this.player = player;
        this.cause = cause;
        this.barrierReduction = barrierReduction;
    }

    public ServerPlayer player() { return player; }
    public Cause cause() { return cause; }
    public double barrierReduction() { return barrierReduction; }
    public void markHandled() { handled = true; }
    public boolean handled() { return handled; }

    /** サーバースレッド上で単発接触イベントを通知する。未接続時はno-opでfalseを返す。 */
    public static boolean report(ServerPlayer player, Cause cause, double barrierReduction) {
        if (!player.server.isSameThread()) throw new IllegalStateException("感染接触通知はサーバースレッド専用です");
        return NeoForge.EVENT_BUS.post(new InfectionContactEvent(player, cause, barrierReduction)).handled;
    }

    /** 感染動物の近接攻撃命中（実ダメージ > 0 のみ有効）。#130 の本番接続先。 */
    public static boolean animalBite(ServerPlayer player, double actualDamage, double barrierReduction) {
        if (!Double.isFinite(actualDamage) || actualDamage <= 0) return false;
        return report(player, Cause.ZOONOTIC_BITE, barrierReduction);
    }

    /** 汚染生肉の回収・接触（素手/工具を区別）。#130 の本番接続先。 */
    public static boolean contaminatedMeatContact(ServerPlayer player, boolean usingTool, double barrierReduction) {
        return report(player, usingTool ? Cause.ZOONOTIC_MEAT_TOOL : Cause.ZOONOTIC_MEAT_BARE_HAND, barrierReduction);
    }

    /** 明示曝露fixture・将来の汚染摂取イベント向け通知。 */
    public static boolean contaminatedIntake(ServerPlayer player) {
        return report(player, Cause.ENTERIC_CONTAMINATED_INTAKE, 0.0);
    }
}
