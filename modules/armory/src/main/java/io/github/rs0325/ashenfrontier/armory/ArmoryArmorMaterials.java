package io.github.rs0325.ashenfrontier.armory;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.equipment.CoreArmorMaterials;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ArmorMaterial;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 自製衣類・防護具の三人称着用レイヤー用 ArmorMaterial（バニラ防御値0）。 */
public final class ArmoryArmorMaterials {
    private static final DeferredRegister<ArmorMaterial> MATERIALS =
            DeferredRegister.create(Registries.ARMOR_MATERIAL, AshenFrontierCore.NAMESPACE);

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> CLOTH_MASK =
            register("cloth_mask");
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> CARTRIDGE_RESPIRATOR =
            register("cartridge_respirator");
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> FIBER_HAT =
            register("fiber_hat");
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> FIBER_CLOTHING =
            register("fiber_clothing");
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> FIBER_RAIN_CAPE =
            register("fiber_rain_cape");
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> PADDED_CLOTHING =
            register("padded_clothing");

    private ArmoryArmorMaterials() {}

    public static void register(IEventBus bus) {
        MATERIALS.register(bus);
    }

    private static DeferredHolder<ArmorMaterial, ArmorMaterial> register(String name) {
        return MATERIALS.register(name, () -> CoreArmorMaterials.zeroDefenseMaterial(name));
    }
}
