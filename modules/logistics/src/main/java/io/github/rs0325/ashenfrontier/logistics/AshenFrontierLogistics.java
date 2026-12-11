package io.github.rs0325.ashenfrontier.logistics;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

/** Tier 1初期搬送モジュールのエントリポイント（Issue #254）。 */
@Mod(AshenFrontierLogistics.MOD_ID)
public final class AshenFrontierLogistics {
    public static final String MOD_ID = "ashen_frontier_logistics";

    public AshenFrontierLogistics(IEventBus bus, ModContainer container) {
        LogisticsConfig.register(container);
        LogisticsContent.register(bus);
        bus.addListener(LogisticsContent::addCreativeTabContents);
        LogisticsActions.register();
    }
}
