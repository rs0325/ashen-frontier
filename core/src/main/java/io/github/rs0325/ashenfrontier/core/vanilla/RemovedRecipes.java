package io.github.rs0325.ashenfrontier.core.vanilla;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SuspiciousStewRecipe;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@EventBusSubscriber(modid = AshenFrontierCore.MOD_ID)
public final class RemovedRecipes {
    private RemovedRecipes() {}

    @SubscribeEvent
    public static void afterServerStarts(ServerStartedEvent event) {
        removeTaggedRecipes(event.getServer());
    }

    @SubscribeEvent
    public static void afterDatapackReload(OnDatapackSyncEvent event) {
        removeTaggedRecipes(event.getPlayerList().getServer());
    }

    private static void removeTaggedRecipes(MinecraftServer server) {
        var manager = server.getRecipeManager();
        boolean disableSuspiciousStew = Items.SUSPICIOUS_STEW.getDefaultInstance().is(RemovedItems.RECIPE_DISABLED);
        manager.replaceRecipes(manager.getRecipes().stream()
                .filter(holder -> !(disableSuspiciousStew && holder.value() instanceof SuspiciousStewRecipe)
                        && !RemovedItems.isRemoved(holder.value()
                                .getResultItem(server.registryAccess()))
                        && !holder.value().getResultItem(server.registryAccess())
                                .is(RemovedItems.RECIPE_DISABLED))
                .toList());
    }
}
