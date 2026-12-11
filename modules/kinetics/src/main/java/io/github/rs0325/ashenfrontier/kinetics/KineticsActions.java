package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Set;

/** 回転動力モジュールの研究条件登録とアイテム入手・クラフト監視。 */
public final class KineticsActions {
    private static final Set<String> CRAFTING_CONDITIONS = Set.of("timber_board", "wooden_shaft");
    private static final Set<String> ITEM_CONDITIONS = Set.of("gear_obtained");
    private static final Set<String> EVENT_CONDITIONS = Set.of(
            "network_operated", "natural_power_observed", "rotary_processing_ready");
    private static final int NATURAL_OBSERVE_INTERVAL_TICKS = 100;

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
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                checkNaturalPowerObservation(player);
            }
        });
    }

    private static void checkNaturalPowerObservation(ServerPlayer player) {
        if (player.tickCount % NATURAL_OBSERVE_INTERVAL_TICKS != 0) return;
        if (!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/power_transmission"))) return;
        if (ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/natural_prime_movers"))) return;

        ServerLevel level = player.serverLevel();
        BlockPos origin = player.blockPosition();
        long now = level.getGameTime();
        var env = EnvironmentQuery.queryFirst(level, origin, now, now);
        if (env.values().isPresent() && !env.values().get().isEmpty()) {
            var sample = env.values().get().getFirst();
            if (!sample.covered() && Math.hypot(sample.windXMps(), sample.windZMps()) >= NaturalPrimeMoverModel.WINDMILL_CUT_IN_MPS) {
                ResearchManager.report(player, AshenFrontierCore.id("kinetics_event"), "natural_power_observed");
                return;
            }
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (WaterTransfers.inspect(level, p, WaterSourceKey.Kind.SURFACE).status() == WaterTransfers.Status.SUCCESS) {
                        ResearchManager.report(player, AshenFrontierCore.id("kinetics_event"), "natural_power_observed");
                        return;
                    }
                }
            }
        }
    }

    private static void checkGearObtained(ServerPlayer player, ItemStack stack) {
        if (stack.is(KineticsContent.item("small_wooden_gear")) || stack.is(RelicContent.item("gear"))) {
            ResearchManager.report(player, AshenFrontierCore.id("kinetics_item"), "gear_obtained");
        }
    }
}
