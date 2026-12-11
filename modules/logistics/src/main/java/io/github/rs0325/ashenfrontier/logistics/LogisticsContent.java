package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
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

/** Issue #254で追加する初期搬送・保管設備の登録。 */
public final class LogisticsContent {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AshenFrontierCore.NAMESPACE);
    private static final Map<String, DeferredHolder<Item, ? extends Item>> ENTRIES = new LinkedHashMap<>();

    public static final DeferredHolder<Block, WoodenCrateBlock> WOODEN_CRATE = BLOCKS.register("wooden_crate",
            () -> new WoodenCrateBlock(woodProps(1.5f, true)));
    public static final DeferredHolder<Block, WoodenChuteBlock> WOODEN_CHUTE = BLOCKS.register("wooden_chute",
            () -> new WoodenChuteBlock(woodProps(1.2f, false)));
    public static final DeferredHolder<Block, BeltConveyorBlock> BELT_CONVEYOR = BLOCKS.register("belt_conveyor",
            () -> new BeltConveyorBlock(woodProps(1.2f, false)));
    public static final DeferredHolder<Block, MechanicalSorterBlock> MECHANICAL_SORTER = BLOCKS.register("mechanical_sorter",
            () -> new MechanicalSorterBlock(woodProps(1.8f, true)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WoodenCrateBlockEntity>> WOODEN_CRATE_ENTITY =
            ENTITIES.register("wooden_crate", () -> BlockEntityType.Builder.of(
                    WoodenCrateBlockEntity::new, WOODEN_CRATE.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WoodenChuteBlockEntity>> WOODEN_CHUTE_ENTITY =
            ENTITIES.register("wooden_chute", () -> BlockEntityType.Builder.of(
                    WoodenChuteBlockEntity::new, WOODEN_CHUTE.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BeltConveyorBlockEntity>> BELT_CONVEYOR_ENTITY =
            ENTITIES.register("belt_conveyor", () -> BlockEntityType.Builder.of(
                    BeltConveyorBlockEntity::new, BELT_CONVEYOR.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MechanicalSorterBlockEntity>> MECHANICAL_SORTER_ENTITY =
            ENTITIES.register("mechanical_sorter", () -> BlockEntityType.Builder.of(
                    MechanicalSorterBlockEntity::new, MECHANICAL_SORTER.get()).build(null));

    private LogisticsContent() {}

    private static BlockBehaviour.Properties woodProps(float strength, boolean full) {
        var props = BlockBehaviour.Properties.of()
                .strength(strength)
                .sound(SoundType.WOOD)
                .pushReaction(PushReaction.BLOCK);
        return full ? props : props.noOcclusion();
    }

    public static void register(IEventBus bus) {
        registerBlockItem("wooden_crate", WOODEN_CRATE, 1);
        registerBlockItem("wooden_chute", WOODEN_CHUTE, 64);
        registerBlockItem("belt_conveyor", BELT_CONVEYOR, 64);
        registerBlockItem("mechanical_sorter", MECHANICAL_SORTER, 16);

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
        if (event.getTabKey().equals(CoreCreativeTab.FUNCTIONAL_BLOCKS.getKey())) {
            for (String id : List.of("wooden_crate", "wooden_chute", "belt_conveyor", "mechanical_sorter")) {
                event.accept(item(id));
            }
        }
    }
}
