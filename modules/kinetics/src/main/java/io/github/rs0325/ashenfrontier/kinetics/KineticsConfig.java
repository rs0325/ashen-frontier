package io.github.rs0325.ashenfrontier.kinetics;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** 回転動力モジュールのクライアント描画負荷削減設定。 */
public final class KineticsConfig {
    private static final ModConfigSpec.Builder CLIENT_BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue ANIMATION_RENDER_DISTANCE = CLIENT_BUILDER
            .translation("config.ashen_frontier_kinetics.visual.animationRenderDistance")
            .comment("回転アニメーションを描画する最大距離（ブロック単位、0で無効）")
            .defineInRange("visual.animationRenderDistance", 32, 0, 128);
    private static final ModConfigSpec.BooleanValue SIMPLIFIED_ANIMATION = CLIENT_BUILDER
            .translation("config.ashen_frontier_kinetics.visual.simplifiedAnimation")
            .comment("回転アニメーションを簡略化・無効化して描画負荷を削減する")
            .define("visual.simplifiedAnimation", false);
    public static final ModConfigSpec CLIENT = CLIENT_BUILDER.build();

    private KineticsConfig() {}

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, CLIENT);
    }

    public static int animationRenderDistance() {
        return ANIMATION_RENDER_DISTANCE.get();
    }

    public static boolean simplifiedAnimation() {
        return SIMPLIFIED_ANIMATION.get();
    }
}
