package io.github.rs0325.ashenfrontier.armory;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.equipment.ClothingArmorItem;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipmentItem;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 自製作業衣類・初期防護具11種の登録と共通クリエイティブタブ整列。 */
public final class ArmoryContent {
    public static final List<String> ORDERED_IDS = List.of(
            "cloth_dust_mask",
            "cartridge_respirator",
            "fiber_hat",
            "padded_hood",
            "fiber_tunic",
            "fiber_rain_cape",
            "padded_work_coat",
            "fiber_trousers",
            "padded_trousers",
            "fiber_boots",
            "fiber_gloves"
    );

    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, AshenFrontierCore.NAMESPACE);
    private static final Map<String, DeferredHolder<Item, ? extends Item>> ENTRIES = new LinkedHashMap<>();

    private ArmoryContent() {}

    public static void register(IEventBus bus) {
        registerArmor("cloth_dust_mask", ArmoryArmorMaterials.CLOTH_MASK, ArmorItem.Type.HELMET, 64);
        registerArmor("cartridge_respirator", ArmoryArmorMaterials.CARTRIDGE_RESPIRATOR, ArmorItem.Type.HELMET, 240);
        registerArmor("fiber_hat", ArmoryArmorMaterials.FIBER_HAT, ArmorItem.Type.HELMET, 80);
        registerArmor("padded_hood", ArmoryArmorMaterials.PADDED_CLOTHING, ArmorItem.Type.HELMET, 96);

        registerArmor("fiber_tunic", ArmoryArmorMaterials.FIBER_CLOTHING, ArmorItem.Type.CHESTPLATE, 96);
        registerArmor("fiber_rain_cape", ArmoryArmorMaterials.FIBER_RAIN_CAPE, ArmorItem.Type.CHESTPLATE, 80);
        registerArmor("padded_work_coat", ArmoryArmorMaterials.PADDED_CLOTHING, ArmorItem.Type.CHESTPLATE, 120);

        registerArmor("fiber_trousers", ArmoryArmorMaterials.FIBER_CLOTHING, ArmorItem.Type.LEGGINGS, 96);
        registerArmor("padded_trousers", ArmoryArmorMaterials.PADDED_CLOTHING, ArmorItem.Type.LEGGINGS, 120);

        registerArmor("fiber_boots", ArmoryArmorMaterials.FIBER_CLOTHING, ArmorItem.Type.BOOTS, 120);

        ENTRIES.put("fiber_gloves", ITEMS.register("fiber_gloves",
                () -> new HandEquipmentItem(clothingProperties(96))));

        ITEMS.register(bus);
    }

    private static void registerArmor(String id, Holder<ArmorMaterial> material, ArmorItem.Type type, double wearMax) {
        ENTRIES.put(id, ITEMS.register(id, () -> new ClothingArmorItem(material, type, clothingProperties(wearMax))));
    }

    private static Item.Properties clothingProperties(double wearMax) {
        return new Item.Properties()
                .stacksTo(1)
                .component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, wearMax))
                .component(NatureProperties.MOISTURE.get(), 0.0);
    }

    public static Item item(String id) {
        return ENTRIES.get(id).get();
    }

    public static boolean owns(Item item) {
        return ENTRIES.values().stream().anyMatch(holder -> holder.get() == item);
    }

    public static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().equals(CoreCreativeTab.TOOLS.getKey())) return;
        ItemStack anchor = RelicContent.item("medical_supplies").getDefaultInstance();
        boolean hasAnchor = event.getParentEntries().stream().anyMatch(stack -> ItemStack.isSameItem(stack, anchor));
        for (String id : ORDERED_IDS) {
            ItemStack stack = item(id).getDefaultInstance();
            if (hasAnchor) {
                event.insertBefore(anchor, stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            } else {
                event.accept(stack);
            }
        }
    }
}
