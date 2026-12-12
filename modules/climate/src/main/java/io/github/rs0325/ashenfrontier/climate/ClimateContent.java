package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/** climateモジュール所有の自製観測器2種・気象観測メモAttachment・研究条件登録。 */
public final class ClimateContent {
    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(Registries.BLOCK, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, AshenFrontierClimate.MOD_ID);

    public static final DeferredHolder<Block, WindVaneBlock> WIND_VANE = BLOCKS.register("wind_vane",
            () -> new WindVaneBlock(BlockBehaviour.Properties.of()
                    .strength(0.5f).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.DESTROY)));

    public static final DeferredHolder<Block, RainGaugeBlock> RAIN_GAUGE = BLOCKS.register("rain_gauge",
            () -> new RainGaugeBlock(BlockBehaviour.Properties.of()
                    .strength(0.5f).sound(SoundType.DECORATED_POT).noOcclusion().pushReaction(PushReaction.DESTROY)));

    public static final DeferredHolder<Item, BlockItem> WIND_VANE_ITEM = ITEMS.register("wind_vane",
            () -> new BlockItem(WIND_VANE.get(), new Item.Properties().stacksTo(1)));

    public static final DeferredHolder<Item, BlockItem> RAIN_GAUGE_ITEM = ITEMS.register("rain_gauge",
            () -> new BlockItem(RAIN_GAUGE.get(), new Item.Properties().stacksTo(1)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RainGaugeEntity>> RAIN_GAUGE_ENTITY =
            ENTITIES.register("rain_gauge",
                    () -> BlockEntityType.Builder.of(RainGaugeEntity::new, RAIN_GAUGE.get()).build(null));

    public static final Supplier<AttachmentType<WeatherMemoData>> WEATHER_MEMO = ATTACHMENTS.register("weather_memo",
            () -> AttachmentType.builder(WeatherMemoData::new)
                    .serialize(new WeatherMemoData.Serializer())
                    .copyOnDeath()
                    .build());

    private ClimateContent() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        ATTACHMENTS.register(modBus);
        modBus.addListener(ClimateContent::addCreativeTabContents);
        modBus.addListener(WeatherMemoUpdate::register);

        ResearchManager.registerConditionType(
                AshenFrontierCore.id("weather_observation"),
                (player, conditionId) -> "wind_vane".equals(conditionId) || "rain_gauge".equals(conditionId));

        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                WeatherMemoUpdate.send(player, player.getData(WEATHER_MEMO));
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                WeatherMemoUpdate.send(player, player.getData(WEATHER_MEMO));
            }
        });
    }

    private static void addCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CoreCreativeTab.FUNCTIONAL_BLOCKS.getKey())) {
            event.accept(WIND_VANE_ITEM.get());
            event.accept(RAIN_GAUGE_ITEM.get());
        }
    }
}
