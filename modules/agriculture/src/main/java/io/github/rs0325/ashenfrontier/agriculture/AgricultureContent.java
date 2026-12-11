package io.github.rs0325.ashenfrontier.agriculture;

import com.mojang.serialization.Codec;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.IntakeItem;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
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

/** agriculture所有の再生資材・設備・データ成分の登録。作物と収穫物自体はcore登録を使う。 */
public final class AgricultureContent {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(AshenFrontierCore.NAMESPACE);
    private static final Map<String, DeferredHolder<Item, ? extends Item>> ENTRIES = new LinkedHashMap<>();

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> SUBSTRATE_STATE =
            COMPONENTS.registerComponentType("substrate_state",
                    b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> FOOD_PREP =
            COMPONENTS.registerComponentType("food_prep",
                    b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    public static final List<String> FOOD_IDS = List.of(
            "grain_meal", "cooked_staple", "cooked_soy", "vegetable_soup", "dried_vegetables", "dried_mushrooms");

    public static final DeferredHolder<Block, CompostBinBlock> COMPOST_BIN = BLOCKS.register("compost_bin",
            () -> new CompostBinBlock(BlockBehaviour.Properties.of().strength(0.8f).noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CompostBinEntity>> COMPOST_BIN_ENTITY =
            ENTITIES.register("compost_bin", () -> BlockEntityType.Builder.of(CompostBinEntity::new, COMPOST_BIN.get()).build(null));

    public static final DeferredHolder<Block, MushroomBedBlock> MUSHROOM_BED = BLOCKS.register("mushroom_bed",
            () -> new MushroomBedBlock(BlockBehaviour.Properties.of().strength(0.8f).noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MushroomBedEntity>> MUSHROOM_BED_ENTITY =
            ENTITIES.register("mushroom_bed", () -> BlockEntityType.Builder.of(MushroomBedEntity::new, MUSHROOM_BED.get()).build(null));

    private AgricultureContent() {}

    public static void register(IEventBus bus) {
        ENTRIES.put("crop_residue", ITEMS.register("crop_residue", () -> new Item(new Item.Properties())));
        ENTRIES.put("fuelwood", ITEMS.register("fuelwood", () -> new Item(new Item.Properties())));
        ENTRIES.put("compost", ITEMS.register("compost", () -> new Item(new Item.Properties())));
        for (String foodId : FOOD_IDS) {
            ENTRIES.put(foodId, ITEMS.register(foodId, () -> new IntakeItem(new Item.Properties(), false)));
        }
        ENTRIES.put("compost_bin", ITEMS.register("compost_bin", () -> new BlockItem(COMPOST_BIN.get(), new Item.Properties().stacksTo(1))));
        ENTRIES.put("mushroom_bed", ITEMS.register("mushroom_bed", () -> new BlockItem(MUSHROOM_BED.get(), new Item.Properties().stacksTo(1))));
        COMPONENTS.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
    }

    public static Item item(String id) {
        return ENTRIES.get(id).get();
    }

    public static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CoreCreativeTab.FUNCTIONAL_BLOCKS.getKey())) {
            // damaged_* 遺物設備の先頭（primitive設備群の直後）へ挿入する
            ItemStack anchor = null;
            for (var stack : event.getParentEntries()) {
                var key = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
                if (key.startsWith("damaged_")) {
                    anchor = stack;
                    break;
                }
            }
            for (String id : List.of("compost_bin", "mushroom_bed")) {
                var stack = item(id).getDefaultInstance();
                if (anchor != null) {
                    event.insertBefore(anchor, stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                } else {
                    event.accept(stack);
                }
            }
        } else if (event.getTabKey().equals(CoreCreativeTab.FOOD.getKey())) {
            for (String id : FOOD_IDS) {
                event.accept(item(id));
            }
        } else if (event.getTabKey().equals(CoreCreativeTab.MATERIALS.getKey())) {
            replaceWithSpeciesVariants(event, NatureContent.item("preserved_seed"),
                    List.of(CropSpecies.BARLEY, CropSpecies.SOYBEAN, CropSpecies.LEAFY_GREENS,
                            CropSpecies.FLAX, CropSpecies.COPPICE_WILLOW));
            replaceWithSpeciesVariants(event, NatureContent.item("preserved_fungus"),
                    List.of(CropSpecies.OYSTER_MUSHROOM));
            for (String id : List.of("crop_residue", "fuelwood", "compost")) {
                event.accept(item(id));
            }
        }
    }

    private static void replaceWithSpeciesVariants(BuildCreativeModeTabContentsEvent event,
                                                   Item baseItem, List<CropSpecies> speciesList) {
        ItemStack anchor = null;
        for (var stack : event.getParentEntries()) {
            if (stack.is(baseItem) && !stack.has(FoodProperties.CROP_SPECIES.get())) {
                anchor = stack;
                break;
            }
        }
        if (anchor != null) {
            for (int i = speciesList.size() - 1; i >= 0; i--) {
                var variant = new ItemStack(baseItem);
                variant.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(speciesList.get(i).id));
                event.insertAfter(anchor, variant, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            }
            event.remove(anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
        } else {
            for (var species : speciesList) {
                var variant = new ItemStack(baseItem);
                variant.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id(species.id));
                event.accept(variant);
            }
        }
    }
}
