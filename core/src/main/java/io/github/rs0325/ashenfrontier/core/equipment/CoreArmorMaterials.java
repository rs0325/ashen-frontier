package io.github.rs0325.ashenfrontier.core.equipment;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** core 所有の作業衣類遺物向け ArmorMaterial（バニラ防御値0・エンチャント不可）。 */
public final class CoreArmorMaterials {
    private static final DeferredRegister<ArmorMaterial> MATERIALS =
            DeferredRegister.create(Registries.ARMOR_MATERIAL, AshenFrontierCore.NAMESPACE);

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> WORK_RELIC = MATERIALS.register("work_relic",
            () -> zeroDefenseMaterial("work_relic"));

    private CoreArmorMaterials() {}

    public static void register(IEventBus bus) {
        MATERIALS.register(bus);
    }

    public static ArmorMaterial zeroDefenseMaterial(String layerName) {
        Map<ArmorItem.Type, Integer> defense = Util.make(new EnumMap<>(ArmorItem.Type.class), map -> {
            for (var type : ArmorItem.Type.values()) map.put(type, 0);
        });
        return new ArmorMaterial(defense, 0, SoundEvents.ARMOR_EQUIP_LEATHER, Ingredient::of,
                List.of(new ArmorMaterial.Layer(AshenFrontierCore.id(layerName))), 0.0f, 0.0f);
    }
}
