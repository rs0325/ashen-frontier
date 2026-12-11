package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeTypeRegistry;
import io.github.rs0325.ashenfrontier.core.recipe.TimeBasis;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** 栽培・菌床・堆肥・再生資材と食品加工型の登録。 */
@Mod(AshenFrontierAgriculture.MOD_ID)
public final class AshenFrontierAgriculture {
    public static final String MOD_ID = "ashen_frontier_agriculture";

    public AshenFrontierAgriculture(IEventBus bus) {
        RecipeTypeRegistry.register(bus, AshenFrontierCore.id("food_preparation"), TimeBasis.REAL);
        RecipeTypeRegistry.register(bus, AshenFrontierCore.id("food_drying"), TimeBasis.GAME);
        RecipeTypeRegistry.register(bus, AshenFrontierCore.id("food_soaking"), TimeBasis.GAME);
        ResearchManager.registerConditionType(AshenFrontierCore.id("agriculture_event"), (player, id) -> true);
        AgricultureContent.register(bus);
        ReseedRecipe.register(bus);
        bus.addListener(AgricultureContent::addCreativeTabContents);
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(CropController::registerCropHooks));
        CropController.registerEvents();
    }
}
