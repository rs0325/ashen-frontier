package io.github.rs0325.ashenfrontier.core.equipment;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;

/** 手部位（HANDS）装備がサーバー権威で変化したときに発火するイベント。 */
public final class HandEquipmentChangedEvent extends Event {
    private final ServerPlayer player;
    private final ItemStack previous;
    private final ItemStack current;

    public HandEquipmentChangedEvent(ServerPlayer player, ItemStack previous, ItemStack current) {
        this.player = player;
        this.previous = previous;
        this.current = current;
    }

    public ServerPlayer player() {
        return player;
    }

    public ItemStack previous() {
        return previous;
    }

    public ItemStack current() {
        return current;
    }
}
