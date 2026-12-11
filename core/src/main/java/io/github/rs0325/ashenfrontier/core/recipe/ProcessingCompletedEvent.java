package io.github.rs0325.ashenfrontier.core.recipe;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;

/** ProcessingStation の加工が1回確定したときにサーバー側で発火するイベント。 */
public final class ProcessingCompletedEvent extends Event {
    private final ServerPlayer player;
    private final ResourceLocation facility;
    private final ResourceLocation recipeType;
    private final double toolWear;

    public ProcessingCompletedEvent(ServerPlayer player, ResourceLocation facility, ResourceLocation recipeType, double toolWear) {
        this.player = player;
        this.facility = facility;
        this.recipeType = recipeType;
        this.toolWear = toolWear;
    }

    public ServerPlayer player() {
        return player;
    }

    public ResourceLocation facility() {
        return facility;
    }

    public ResourceLocation recipeType() {
        return recipeType;
    }

    public double toolWear() {
        return toolWear;
    }
}
