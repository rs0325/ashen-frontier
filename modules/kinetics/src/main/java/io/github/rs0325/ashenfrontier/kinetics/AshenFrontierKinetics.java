package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeTypeRegistry;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** Tier 1回転動力モジュールのエントリポイント。 */
@Mod(AshenFrontierKinetics.MOD_ID)
public final class AshenFrontierKinetics {
    public static final String MOD_ID = "ashen_frontier_kinetics";

    public AshenFrontierKinetics(IEventBus bus, ModContainer container) {
        KineticsConfig.register(container);
        KineticsProperties.register(bus);
        KineticsContent.register(bus);
        RecipeTypeRegistry.register(bus, AshenFrontierCore.id("milling"));
        RecipeTypeRegistry.register(bus, AshenFrontierCore.id("sawmilling"));
        bus.addListener(KineticsContent::addCreativeTabContents);
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(DamagedSawmillHandler::registerRelicHooks));
        KineticsActions.register();
        KineticNetworkManager.install();
        MechanicalBellowsBlockEntity.installForcedDraftListener();
        DamagedSawmillHandler.register();
    }
}
