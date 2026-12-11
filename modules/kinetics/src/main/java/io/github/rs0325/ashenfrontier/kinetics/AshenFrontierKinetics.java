package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

/** Tier 1回転動力モジュールのエントリポイント。 */
@Mod(AshenFrontierKinetics.MOD_ID)
public final class AshenFrontierKinetics {
    public static final String MOD_ID = "ashen_frontier_kinetics";

    public AshenFrontierKinetics(IEventBus bus, ModContainer container) {
        KineticsConfig.register(container);
        KineticsProperties.register(bus);
        KineticsContent.register(bus);
        bus.addListener(KineticsContent::addCreativeTabContents);
        KineticsActions.register();
        KineticNetworkManager.install();
    }
}
