package io.github.rs0325.ashenfrontier.core.guide;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * クライアント専用の手引きデータローダーと O(1) 逆引き索引。
 * {@code assets/<namespace>/ashen_frontier/guide/<id>.json} を読み込み、ネットワーク同期は行わない。
 */
@EventBusSubscriber(modid = AshenFrontierCore.MOD_ID, value = Dist.CLIENT)
public final class GuideRegistry {
    public static final String DIRECTORY = "ashen_frontier/guide";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().create();
    private static final AtomicInteger VERSION = new AtomicInteger();

    private static volatile GuideIndex index = GuideIndex.EMPTY;

    private GuideRegistry() {}

    public static GuideIndex current() {
        return index;
    }

    public static List<GuideEntry> all() {
        return index.entries();
    }

    public static List<String> categories() {
        return index.categories();
    }

    public static GuideEntry findById(String id) {
        return index.findById(id);
    }

    public static GuideEntry findByItemId(String itemId) {
        return index.findByItemId(itemId);
    }

    /** アイテムから O(1) で対応する手引きエントリを逆引きする。 */
    public static GuideEntry findByItem(Item item) {
        if (item == null) return null;
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return key != null ? index.findByItemId(key.toString()) : null;
    }

    /** アイテムスタックからデータコンポーネント条件も考慮して手引きエントリを逆引きする。 */
    public static GuideEntry findByStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key == null) return null;
        return index.findByItemAndComponents(key.toString(), componentId -> {
            ResourceLocation compLoc = ResourceLocation.tryParse(componentId);
            if (compLoc == null) return null;
            DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(compLoc);
            if (type == null) return null;
            Object val = stack.get(type);
            return val != null ? val.toString() : null;
        });
    }

    /** 設置ブロックから O(1) で対応する手引きエントリを逆引きする。 */
    public static GuideEntry findByBlock(Block block) {
        if (block == null) return null;
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        return key != null ? index.findByItemId(key.toString()) : null;
    }

    public static int version() {
        return VERSION.get();
    }

    @SubscribeEvent
    public static void registerClientReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new Loader());
    }

    private static final class Loader extends SimpleJsonResourceReloadListener {
        Loader() {
            super(GSON, DIRECTORY);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> objects,
                             ResourceManager resourceManager,
                             ProfilerFiller profiler) {
            List<GuideEntry> loaded = new ArrayList<>();
            for (var pair : objects.entrySet()) {
                ResourceLocation id = pair.getKey();
                JsonElement element = pair.getValue();
                if (!element.isJsonObject()) {
                    LOGGER.warn("手引き定義 {} はJSONオブジェクトではないため無視しました。", id);
                    continue;
                }
                try {
                    loaded.add(GuideEntry.parse(id.toString(), element.getAsJsonObject()));
                } catch (IllegalArgumentException e) {
                    LOGGER.warn("手引き定義 {} の読み込みに失敗しました: {}", id, e.getMessage());
                }
            }
            index = GuideIndex.build(loaded);
            VERSION.incrementAndGet();
            LOGGER.info("手引き定義を {} 件読み込みました。", loaded.size());
        }
    }
}
