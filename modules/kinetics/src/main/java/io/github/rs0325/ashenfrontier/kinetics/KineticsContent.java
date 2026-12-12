package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Issue #249で追加する回転動力部材・工具・原動機・伝動ブロックの登録。 */
public final class KineticsContent {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AshenFrontierCore.NAMESPACE);
    private static final Map<String, DeferredHolder<Item, ? extends Item>> ENTRIES = new LinkedHashMap<>();

    public static final DeferredHolder<Block, KineticBlock.HandCrankBlock> HAND_CRANK = BLOCKS.register("hand_crank",
            () -> new KineticBlock.HandCrankBlock(woodProps(1.2f, false)));
    public static final DeferredHolder<Block, KineticBlock.AxisBlock> WOODEN_SHAFT = BLOCKS.register("wooden_shaft",
            () -> new KineticBlock.AxisBlock(KineticPartType.WOODEN_SHAFT, woodProps(1.0f, false)));
    public static final DeferredHolder<Block, KineticBlock.AxisBlock> WOODEN_BEARING_BLOCK = BLOCKS.register("wooden_bearing_block",
            () -> new KineticBlock.AxisBlock(KineticPartType.WOODEN_BEARING_BLOCK, woodProps(1.5f, true)));
    public static final DeferredHolder<Block, KineticBlock.AxisBlock> SALVAGED_BEARING_BLOCK = BLOCKS.register("salvaged_bearing_block",
            () -> new KineticBlock.AxisBlock(KineticPartType.SALVAGED_BEARING_BLOCK, metalProps(2.5f)));
    public static final DeferredHolder<Block, KineticBlock.AxisBlock> SMALL_WOODEN_GEAR = BLOCKS.register("small_wooden_gear",
            () -> new KineticBlock.AxisBlock(KineticPartType.SMALL_WOODEN_GEAR, woodProps(1.0f, false)));
    public static final DeferredHolder<Block, KineticBlock.AxisBlock> LARGE_WOODEN_GEAR = BLOCKS.register("large_wooden_gear",
            () -> new KineticBlock.AxisBlock(KineticPartType.LARGE_WOODEN_GEAR, woodProps(1.2f, false)));
    public static final DeferredHolder<Block, KineticBlock.AxisBlock> WOODEN_GEARBOX = BLOCKS.register("wooden_gearbox",
            () -> new KineticBlock.AxisBlock(KineticPartType.WOODEN_GEARBOX, woodProps(1.8f, true)));
    public static final DeferredHolder<Block, KineticBlock.AxisBlock> SALVAGED_GEARBOX = BLOCKS.register("salvaged_gearbox",
            () -> new KineticBlock.AxisBlock(KineticPartType.SALVAGED_GEARBOX, metalProps(2.8f)));
    public static final DeferredHolder<Block, KineticBlock.PulleyBlock> WOODEN_PULLEY = BLOCKS.register("wooden_pulley",
            () -> new KineticBlock.PulleyBlock(woodProps(1.2f, false)));
    public static final DeferredHolder<Block, KineticBlock.ClutchBlock> WOODEN_CLUTCH = BLOCKS.register("wooden_clutch",
            () -> new KineticBlock.ClutchBlock(woodProps(1.5f, true)));
    public static final DeferredHolder<Block, WaterwheelBlock> WATERWHEEL = BLOCKS.register("waterwheel",
            () -> new WaterwheelBlock(woodProps(1.8f, false)));
    public static final DeferredHolder<Block, WindmillBlock> WINDMILL = BLOCKS.register("windmill",
            () -> new WindmillBlock(woodProps(1.8f, false)));
    public static final DeferredHolder<Block, RotaryProcessorBlock> MILLSTONE = BLOCKS.register("millstone",
            () -> new RotaryProcessorBlock(RotaryProcessorBlock.Kind.MILLSTONE, stoneProps(2.5f)));
    public static final DeferredHolder<Block, RotaryProcessorBlock> SAWMILL = BLOCKS.register("sawmill",
            () -> new RotaryProcessorBlock(RotaryProcessorBlock.Kind.SAWMILL, woodProps(1.8f, true)));
    public static final DeferredHolder<Block, MechanicalBellowsBlock> MECHANICAL_BELLOWS = BLOCKS.register("mechanical_bellows",
            () -> new MechanicalBellowsBlock(woodProps(1.4f, true)));
    public static final DeferredHolder<Block, MechanicalPumpBlock> MECHANICAL_PUMP = BLOCKS.register("mechanical_pump",
            () -> new MechanicalPumpBlock(woodProps(1.8f, true)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<KineticBlockEntity>> KINETIC_ENTITY =
            ENTITIES.register("kinetic_part", () -> BlockEntityType.Builder.of(
                    KineticBlockEntity::new,
                    HAND_CRANK.get(),
                    WOODEN_SHAFT.get(),
                    WOODEN_BEARING_BLOCK.get(),
                    SALVAGED_BEARING_BLOCK.get(),
                    SMALL_WOODEN_GEAR.get(),
                    LARGE_WOODEN_GEAR.get(),
                    WOODEN_GEARBOX.get(),
                    SALVAGED_GEARBOX.get(),
                    WOODEN_PULLEY.get(),
                    WOODEN_CLUTCH.get()
            ).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WaterwheelBlockEntity>> WATERWHEEL_ENTITY =
            ENTITIES.register("waterwheel", () -> BlockEntityType.Builder.of(
                    WaterwheelBlockEntity::new,
                    WATERWHEEL.get()
            ).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindmillBlockEntity>> WINDMILL_ENTITY =
            ENTITIES.register("windmill", () -> BlockEntityType.Builder.of(
                    WindmillBlockEntity::new,
                    WINDMILL.get()
            ).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RotaryProcessorBlockEntity>> ROTARY_PROCESSOR_ENTITY =
            ENTITIES.register("rotary_processor", () -> BlockEntityType.Builder.of(
                    RotaryProcessorBlockEntity::new,
                    MILLSTONE.get(),
                    SAWMILL.get()
            ).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MechanicalBellowsBlockEntity>> MECHANICAL_BELLOWS_ENTITY =
            ENTITIES.register("mechanical_bellows", () -> BlockEntityType.Builder.of(
                    MechanicalBellowsBlockEntity::new,
                    MECHANICAL_BELLOWS.get()
            ).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MechanicalPumpBlockEntity>> MECHANICAL_PUMP_ENTITY =
            ENTITIES.register("mechanical_pump", () -> BlockEntityType.Builder.of(
                    MechanicalPumpBlockEntity::new,
                    MECHANICAL_PUMP.get()
            ).build(null));

    private KineticsContent() {}

    private static BlockBehaviour.Properties woodProps(float strength, boolean full) {
        var props = BlockBehaviour.Properties.of()
                .strength(strength)
                .sound(SoundType.WOOD)
                .pushReaction(PushReaction.BLOCK);
        return full ? props : props.noOcclusion();
    }

    private static BlockBehaviour.Properties metalProps(float strength) {
        return BlockBehaviour.Properties.of()
                .strength(strength)
                .sound(SoundType.METAL)
                .pushReaction(PushReaction.BLOCK);
    }

    private static BlockBehaviour.Properties stoneProps(float strength) {
        return BlockBehaviour.Properties.of()
                .strength(strength)
                .sound(SoundType.STONE)
                .pushReaction(PushReaction.BLOCK);
    }

    public static void register(IEventBus bus) {
        ENTRIES.put("timber_board", ITEMS.register("timber_board", () -> new Item(new Item.Properties())));
        ENTRIES.put("woven_belt", ITEMS.register("woven_belt", () -> new Item(new Item.Properties().stacksTo(16))));
        ENTRIES.put("millstone_disc", ITEMS.register("millstone_disc", () -> new Item(new Item.Properties().stacksTo(16))));
        ENTRIES.put("plant_oil", ITEMS.register("plant_oil", () -> new Item(new Item.Properties()
                .stacksTo(1)
                .component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, RotaryMachinePhysics.PLANT_OIL_MAX_USES)))));
        ENTRIES.put("flint_saw_blade", ITEMS.register("flint_saw_blade", () -> new Item(new Item.Properties()
                .stacksTo(1)
                .component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, RotaryMachinePhysics.FLINT_SAW_BLADE_MAX_WEAR)))));
        ENTRIES.put("wooden_mallet", ITEMS.register("wooden_mallet", () -> new Item(new Item.Properties()
                .stacksTo(1)
                .component(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, 96)))));

        registerBlockItem("hand_crank", HAND_CRANK, 16);
        registerBlockItem("waterwheel", WATERWHEEL, 16);
        registerBlockItem("windmill", WINDMILL, 16);
        registerBlockItem("wooden_shaft", WOODEN_SHAFT, 64);
        registerBlockItem("wooden_bearing_block", WOODEN_BEARING_BLOCK, 64);
        registerBlockItem("salvaged_bearing_block", SALVAGED_BEARING_BLOCK, 64);
        registerBlockItem("small_wooden_gear", SMALL_WOODEN_GEAR, 64);
        registerBlockItem("large_wooden_gear", LARGE_WOODEN_GEAR, 64);
        registerBlockItem("wooden_gearbox", WOODEN_GEARBOX, 64);
        registerBlockItem("salvaged_gearbox", SALVAGED_GEARBOX, 64);
        registerBlockItem("wooden_pulley", WOODEN_PULLEY, 64);
        registerBlockItem("wooden_clutch", WOODEN_CLUTCH, 64);
        registerBlockItem("millstone", MILLSTONE, 16);
        registerBlockItem("sawmill", SAWMILL, 16);
        registerBlockItem("mechanical_bellows", MECHANICAL_BELLOWS, 16);
        registerBlockItem("mechanical_pump", MECHANICAL_PUMP, 16);

        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
    }

    private static void registerBlockItem(String id, DeferredHolder<Block, ? extends Block> block, int stackSize) {
        ENTRIES.put(id, ITEMS.register(id, () -> new BlockItem(block.get(), new Item.Properties().stacksTo(stackSize))));
    }

    public static Item item(String id) {
        return ENTRIES.get(id).get();
    }

    public static List<String> allIds() {
        return List.copyOf(ENTRIES.keySet());
    }

    public static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CoreCreativeTab.MATERIALS.getKey())) {
            event.accept(item("timber_board"));
            event.accept(item("woven_belt"));
            event.accept(item("millstone_disc"));
            event.accept(item("plant_oil"));
        } else if (event.getTabKey().equals(CoreCreativeTab.TOOLS.getKey())) {
            event.accept(item("wooden_mallet"));
            event.accept(item("flint_saw_blade"));
        } else if (event.getTabKey().equals(CoreCreativeTab.FUNCTIONAL_BLOCKS.getKey())) {
            for (String id : List.of(
                    "hand_crank", "waterwheel", "windmill",
                    "wooden_shaft", "wooden_bearing_block", "salvaged_bearing_block",
                    "small_wooden_gear", "large_wooden_gear", "wooden_gearbox", "salvaged_gearbox",
                    "wooden_pulley", "wooden_clutch",
                    "millstone", "sawmill", "mechanical_bellows", "mechanical_pump")) {
                event.accept(item(id));
            }
        }
    }
}
