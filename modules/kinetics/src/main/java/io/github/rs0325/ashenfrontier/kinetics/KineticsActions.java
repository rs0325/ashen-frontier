package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Set;

/** 回転動力モジュールの研究条件登録とアイテム入手・クラフト監視。 */
public final class KineticsActions {
    private static final Set<String> CRAFTING_CONDITIONS = Set.of("timber_board", "wooden_shaft");
    private static final Set<String> ITEM_CONDITIONS = Set.of("gear_obtained");
    private static final Set<String> EVENT_CONDITIONS = Set.of("network_operated", "rotary_processing_ready");

    private KineticsActions() {}

    public static void register() {
        ResearchManager.registerConditionType(AshenFrontierCore.id("kinetics_crafting"),
                (player, id) -> CRAFTING_CONDITIONS.contains(id));
        ResearchManager.registerConditionType(AshenFrontierCore.id("kinetics_item"),
                (player, id) -> ITEM_CONDITIONS.contains(id));
        ResearchManager.registerConditionType(AshenFrontierCore.id("kinetics_event"),
                (player, id) -> EVENT_CONDITIONS.contains(id));

        NeoForge.EVENT_BUS.addListener((PlayerEvent.ItemCraftedEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                checkGearObtained(player, event.getCrafting());
            }
        });
        NeoForge.EVENT_BUS.addListener((ItemEntityPickupEvent.Post event) -> {
            if (event.getPlayer() instanceof ServerPlayer player) {
                checkGearObtained(player, event.getCurrentStack());
            }
        });
    }

    private static void checkGearObtained(ServerPlayer player, ItemStack stack) {
        if (stack.is(KineticsContent.item("small_wooden_gear")) || stack.is(RelicContent.item("gear"))) {
            ResearchManager.report(player, AshenFrontierCore.id("kinetics_item"), "gear_obtained");
        }
    }
}
