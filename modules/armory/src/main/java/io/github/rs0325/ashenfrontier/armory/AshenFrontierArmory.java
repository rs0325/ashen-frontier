package io.github.rs0325.ashenfrontier.armory;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** 作業衣類・初期防護装備モジュールのエントリポイント。 */
@Mod(AshenFrontierArmory.MOD_ID)
public final class AshenFrontierArmory {
    public static final String MOD_ID = "ashen_frontier_armory";

    public AshenFrontierArmory(IEventBus bus) {
        ArmoryArmorMaterials.register(bus);
        ArmoryContent.register(bus);
        ArmoryRecipes.register(bus);
        bus.addListener(ArmoryContent::addCreativeTabContents);
        ArmoryActions.register();
    }
}
