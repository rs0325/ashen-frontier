package io.github.rs0325.ashenfrontier.core.medical;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/** 創傷洗浄・包帯・医薬品のサーバー側32 tick使用契約。未接続なら消費しない。 */
public final class MedicalUse extends Event {
    public enum Action { START, FINISH, CANCEL }

    private final ServerPlayer player;
    private final InteractionHand hand;
    private final Action action;
    private boolean accepted;
    private boolean handled;

    private MedicalUse(ServerPlayer player, InteractionHand hand, Action action) {
        this.player = player;
        this.hand = hand;
        this.action = action;
    }

    public ServerPlayer player() { return player; }
    public InteractionHand hand() { return hand; }
    public Action action() { return action; }
    public void accept() { accepted = true; handled = true; }
    public boolean accepted() { return accepted; }
    public void markHandled() { handled = true; }
    public boolean handled() { return handled; }

    public static MedicalUse post(ServerPlayer player, InteractionHand hand, Action action) {
        if (!player.server.isSameThread()) throw new IllegalStateException("医療処置はサーバースレッド専用です");
        return NeoForge.EVENT_BUS.post(new MedicalUse(player, hand, action));
    }

    public static boolean request(ServerPlayer player, InteractionHand hand, Action action) {
        return post(player, hand, action).accepted;
    }
}
