package io.github.rs0325.ashenfrontier.logistics;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** 初期搬送モジュールのクライアント描画負荷削減設定。 */
public final class LogisticsConfig {
    private static final ModConfigSpec.Builder CLIENT_BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue CONVEYOR_ITEM_RENDER_DISTANCE = CLIENT_BUILDER
            .translation("config.ashen_frontier_logistics.visual.conveyorItemRenderDistance")
            .comment("ベルトコンベア上の荷物アイテムを描画する最大距離（ブロック単位、0で無効）")
            .defineInRange("visual.conveyorItemRenderDistance", 32, 0, 128);
    private static final ModConfigSpec.BooleanValue SIMPLIFIED_CONVEYOR_RENDERING = CLIENT_BUILDER
            .translation("config.ashen_frontier_logistics.visual.simplifiedConveyorRendering")
            .comment("ベルトコンベア上の荷物アニメーション補間を簡略化して描画負荷を削減する")
            .define("visual.simplifiedConveyorRendering", false);
    public static final ModConfigSpec CLIENT = CLIENT_BUILDER.build();

    private LogisticsConfig() {}

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, CLIENT);
    }

    public static int conveyorItemRenderDistance() {
        return CONVEYOR_ITEM_RENDER_DISTANCE.get();
    }

    public static boolean simplifiedConveyorRendering() {
        return SIMPLIFIED_CONVEYOR_RENDERING.get();
    }
}
