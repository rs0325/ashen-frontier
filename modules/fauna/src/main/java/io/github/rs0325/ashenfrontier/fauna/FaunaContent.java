package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** faunaモジュールのアイテム・エンティティ登録とクリエイティブタブ追加。 */
public final class FaunaContent {
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, AshenFrontierCore.NAMESPACE);

    public static final DeferredHolder<Item, ContaminatedMeatItem> CONTAMINATED_MEAT =
            ITEMS.register("contaminated_meat", () -> new ContaminatedMeatItem(new Item.Properties()));

    public static final DeferredHolder<EntityType<?>, EntityType<InfectedStrayDogEntity>> INFECTED_STRAY_DOG =
            ENTITIES.register("infected_stray_dog", () -> EntityType.Builder
                    .of(InfectedStrayDogEntity::new, MobCategory.CREATURE)
                    .sized(0.7F, 0.85F)
                    .clientTrackingRange(10)
                    .build("infected_stray_dog"));

    public static final DeferredHolder<EntityType<?>, EntityType<FeralBoarEntity>> FERAL_BOAR =
            ENTITIES.register("feral_boar", () -> EntityType.Builder
                    .of(FeralBoarEntity::new, MobCategory.CREATURE)
                    .sized(0.95F, 0.9F)
                    .clientTrackingRange(10)
                    .build("feral_boar"));

    private FaunaContent() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(FaunaContent::registerAttributes);
        bus.addListener(FaunaContent::addCreativeTabContents);
    }

    private static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(INFECTED_STRAY_DOG.get(), InfectedStrayDogEntity.createAttributes().build());
        event.put(FERAL_BOAR.get(), FeralBoarEntity.createAttributes().build());
    }

    private static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CoreCreativeTab.MATERIALS.getKey())) {
            event.accept(CONTAMINATED_MEAT.get());
        }
    }
}
