package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.terminal.TerminalStatusRegistry;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * 個人端末「状態」タブへ survival の主観状態一覧を供給するクライアントイベント。
 */
@EventBusSubscriber(modid = AshenFrontierSurvival.MOD_ID, value = Dist.CLIENT)
final class SurvivalClientEvents {
    private SurvivalClientEvents() {}

    @EventBusSubscriber(modid = AshenFrontierSurvival.MOD_ID, value = Dist.CLIENT)
    static final class ModEvents {
        @SubscribeEvent
        static void clientSetup(FMLClientSetupEvent event) {
            TerminalStatusRegistry.registerHealthProvider(SurvivalClientEvents::buildHealthSummary);
        }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        PhysiologyUpdate.clearClient();
    }

    static TerminalStatusRegistry.HealthSummary buildHealthSummary() {
        return SurvivalStatusMapper.toHealthSummary(PhysiologyUpdate.client());
    }
}
