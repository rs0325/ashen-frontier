package io.github.rs0325.ashenfrontier.core.catalog;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ContaminationTools;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 6つの用途別クリエイティブタブと、core所有アイテムの系統・劣化順登録を定義する。 */
public final class CoreCreativeTab {
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, AshenFrontierCore.NAMESPACE);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> BUILDING_BLOCKS = registerTab(
            "building_blocks", () -> RelicContent.item("reinforced_concrete_floor"),
            (parameters, output) -> CoreCreativeTabOrder.buildingBlockIds()
                    .forEach(id -> output.accept(RelicContent.item(id))));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NATURAL_BLOCKS = registerTab(
            "natural_blocks", () -> NatureContent.item("gneiss"),
            (parameters, output) -> CoreCreativeTabOrder.naturalBlockIds()
                    .forEach(id -> output.accept(NatureContent.item(id))));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> FUNCTIONAL_BLOCKS = registerTab(
            "functional_blocks", () -> RelicContent.item("damaged_steam_engine"),
            (parameters, output) -> CoreCreativeTabOrder.functionalEquipmentIds()
                    .forEach(id -> output.accept(RelicContent.item(id))));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TOOLS = registerTab(
            "tools", () -> RelicContent.item("simple_wrench"),
            (parameters, output) -> coreToolItems().forEach(output::accept));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> FOOD = registerTab(
            "food", () -> RelicContent.item("canned_food"),
            (parameters, output) -> coreFoodItems().forEach(output::accept));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MATERIALS = registerTab(
            "materials", () -> RelicContent.item("steel_scrap"),
            (parameters, output) -> {
                CoreCreativeTabOrder.naturalMaterialIds().forEach(id -> output.accept(NatureContent.item(id)));
                CoreCreativeTabOrder.relicMaterialIds().forEach(id -> output.accept(RelicContent.item(id)));
            });

    private CoreCreativeTab() {}

    public static void register(IEventBus bus) { TABS.register(bus); }

    private static DeferredHolder<CreativeModeTab, CreativeModeTab> registerTab(
            String id, Supplier<Item> icon, CreativeModeTab.DisplayItemsGenerator generator) {
        return TABS.register(id, () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.ashen_frontier." + id))
                .icon(() -> icon.get().getDefaultInstance())
                .displayItems(generator)
                .build());
    }

    private static List<Item> coreToolItems() {
        return List.of(
                RelicContent.item("stone_hammer"),
                RelicContent.item("simple_wrench"),
                ContaminationTools.METER.get(),
                RelicContent.item("work_jacket"),
                RelicContent.item("work_boots"),
                RelicContent.item("protective_gloves"),
                RelicContent.item("medical_supplies"),
                RelicContent.item("bandage"),
                RelicContent.item("sealed_water_container"),
                RelicContent.item("sealed_oil_container"),
                RelicContent.item("sealed_reagent_container"),
                RelicContent.item("archive_document")
        );
    }

    private static List<Item> coreFoodItems() {
        return List.of(
                RelicContent.item("canned_food"),
                RelicContent.item("preserved_rations")
        );
    }
}
