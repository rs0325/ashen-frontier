package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.medical.MedicalItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 自製する手作業品の登録。自然素材・初期工具はcoreの既存IDを使う。 */
public final class PrimitiveContent {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AshenFrontierCore.NAMESPACE);
    private static final Map<String, DeferredHolder<Item, ? extends Item>> ENTRIES = new LinkedHashMap<>();
    public static final DeferredHolder<Block, KnappingSurfaceBlock> SURFACE = BLOCKS.register("knapping_surface",
            () -> new KnappingSurfaceBlock(BlockBehaviour.Properties.of().strength(0.5f).noOcclusion()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<KnappingSurfaceEntity>> SURFACE_ENTITY =
            ENTITIES.register("knapping_surface", () -> BlockEntityType.Builder.of(KnappingSurfaceEntity::new, SURFACE.get()).build(null));

    public static final DeferredHolder<Block, ThermalStationBlock> HEARTH = BLOCKS.register("hearth",
            () -> new ThermalStationBlock(BlockBehaviour.Properties.of().strength(1).noOcclusion()
                    .lightLevel(state -> state.getValue(BlockStateProperties.LIT) ? 12 : 0)
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<Block, ThermalStationBlock> DRYING_RACK = BLOCKS.register("drying_rack",
            () -> new ThermalStationBlock(BlockBehaviour.Properties.of().strength(0.5f).noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ThermalStationEntity>> THERMAL_ENTITY =
            ENTITIES.register("primitive_processing", () -> BlockEntityType.Builder.of(ThermalStationEntity::new, HEARTH.get(), DRYING_RACK.get()).build(null));

    public static final DeferredHolder<Block, WaterFilterBlock> FILTER = BLOCKS.register("water_filter",
            () -> new WaterFilterBlock(BlockBehaviour.Properties.of().strength(0.5f).noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WaterFilterEntity>> FILTER_ENTITY =
            ENTITIES.register("water_filter", () -> BlockEntityType.Builder.of(WaterFilterEntity::new, FILTER.get()).build(null));

    public static final DeferredHolder<Block, HandPumpBlock> HAND_PUMP = BLOCKS.register("hand_pump",
            () -> new HandPumpBlock(BlockBehaviour.Properties.of().strength(1.0f).noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HandPumpEntity>> HAND_PUMP_ENTITY =
            ENTITIES.register("hand_pump", () -> BlockEntityType.Builder.of(HandPumpEntity::new, HAND_PUMP.get()).build(null));

    public static final DeferredHolder<Block, RainCollectorBlock> RAIN_COLLECTOR = BLOCKS.register("rain_collector",
            () -> new RainCollectorBlock(BlockBehaviour.Properties.of().strength(0.5f).noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RainCollectorEntity>> RAIN_COLLECTOR_ENTITY =
            ENTITIES.register("rain_collector", () -> BlockEntityType.Builder.of(RainCollectorEntity::new, RAIN_COLLECTOR.get()).build(null));

    public static final DeferredHolder<Block, SolarStillBlock> SOLAR_STILL = BLOCKS.register("solar_still",
            () -> new SolarStillBlock(BlockBehaviour.Properties.of().strength(0.5f).noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SolarStillEntity>> SOLAR_STILL_ENTITY =
            ENTITIES.register("solar_still", () -> BlockEntityType.Builder.of(SolarStillEntity::new, SOLAR_STILL.get()).build(null));

    public static final DeferredHolder<Block, FuelStillBlock> FUEL_STILL = BLOCKS.register("fuel_still",
            () -> new FuelStillBlock(BlockBehaviour.Properties.of().strength(1.0f).noOcclusion()
                    .lightLevel(state -> state.getValue(BlockStateProperties.LIT) ? 12 : 0)
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FuelStillEntity>> FUEL_STILL_ENTITY =
            ENTITIES.register("fuel_still", () -> BlockEntityType.Builder.of(FuelStillEntity::new, FUEL_STILL.get()).build(null));

    private PrimitiveContent() {}

    public static void register(IEventBus bus) {
        for (String id : new String[]{"chopper", "biface", "stone_flake", "cordage", "fiber_cloth", "tool_handle",
                "hafted_axe", "stone_adze", "digging_stick"}) {
            ENTRIES.put(id, ITEMS.register(id, () -> {
                var properties = new Item.Properties();
                if (id.equals("chopper") || id.equals("biface")) {
                    properties.stacksTo(1).component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, 64));
                } else if (id.equals("stone_flake")) {
                    properties.component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, 16));
                } else if (id.equals("hafted_axe") || id.equals("stone_adze") || id.equals("digging_stick")) {
                    return new PrimitiveToolItem(properties.stacksTo(1)
                            .component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, 64)));
                }
                return new Item(properties);
            }));
        }
        ENTRIES.put("knapping_surface", ITEMS.register("knapping_surface", () -> new BlockItem(SURFACE.get(), new Item.Properties())));
        for (String id : new String[]{"fire_drill", "tinder", "green_pot", "dried_pot", "ceramic_pot", "ceramic_lid", "ceramic_tube"}) {
            ENTRIES.put(id, ITEMS.register(id, () -> {
                var properties = new Item.Properties();
                if (id.equals("fire_drill")) properties.stacksTo(1).component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, 64));
                if (id.equals("green_pot") || id.equals("dried_pot")) properties.stacksTo(1).component(PotteryProperties.FORM.get(), "pot");
                if (id.equals("ceramic_pot")) {
                    properties.stacksTo(1).component(RelicProperties.CONTENT_MASS.get(), 0.0);
                    return MedicalItem.shiftWashOnly(properties);
                }
                return new Item(properties);
            }));
        }
        ENTRIES.put("hearth", ITEMS.register("hearth", () -> new BlockItem(HEARTH.get(), new Item.Properties().stacksTo(1))));
        ENTRIES.put("drying_rack", ITEMS.register("drying_rack", () -> new BlockItem(DRYING_RACK.get(), new Item.Properties().stacksTo(1))));
        ENTRIES.put("water_filter", ITEMS.register("water_filter", () -> new BlockItem(FILTER.get(), new Item.Properties().stacksTo(1))));
        ENTRIES.put("hand_pump", ITEMS.register("hand_pump", () -> new BlockItem(HAND_PUMP.get(), new Item.Properties().stacksTo(1))));
        ENTRIES.put("rain_collector", ITEMS.register("rain_collector", () -> new BlockItem(RAIN_COLLECTOR.get(), new Item.Properties().stacksTo(1))));
        ENTRIES.put("solar_still", ITEMS.register("solar_still", () -> new BlockItem(SOLAR_STILL.get(), new Item.Properties().stacksTo(1))));
        ENTRIES.put("fuel_still", ITEMS.register("fuel_still", () -> new BlockItem(FUEL_STILL.get(), new Item.Properties().stacksTo(1))));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
    }

    static boolean owns(Item item) { return ENTRIES.values().stream().anyMatch(holder -> holder.get() == item); }

    public static Item item(String id) { return ENTRIES.get(id).get(); }

    public static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CoreCreativeTab.FUNCTIONAL_BLOCKS.getKey())) {
            var anchor = event.getParentEntries().stream().findFirst().orElse(null);
            insertBeforeOrAccept(event, anchor, List.of("knapping_surface", "hearth", "drying_rack", "water_filter",
                    "hand_pump", "rain_collector", "solar_still", "fuel_still"));
        } else if (event.getTabKey().equals(CoreCreativeTab.TOOLS.getKey())) {
            var anchor = RelicContent.item("work_jacket").getDefaultInstance();
            var exists = event.getParentEntries().stream().anyMatch(stack -> ItemStack.isSameItem(stack, anchor));
            insertBeforeOrAccept(event, exists ? anchor : null, List.of(
                    "chopper", "biface", "stone_flake", "hafted_axe",
                    "stone_adze", "digging_stick", "fire_drill", "ceramic_pot"));
        } else if (event.getTabKey().equals(CoreCreativeTab.MATERIALS.getKey())) {
            for (String id : List.of("cordage", "fiber_cloth", "tool_handle", "tinder",
                    "green_pot", "dried_pot", "ceramic_lid", "ceramic_tube")) {
                event.accept(item(id));
            }
        }
    }

    private static void insertBeforeOrAccept(BuildCreativeModeTabContentsEvent event, ItemStack anchor, List<String> ids) {
        for (String id : ids) {
            var stack = item(id).getDefaultInstance();
            if (anchor != null) {
                event.insertBefore(anchor, stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            } else {
                event.accept(stack);
            }
        }
    }
}
