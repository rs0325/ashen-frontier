package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.config.CoreConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** 気象空描画・雨雪・霧のクライアント軽量化設定。 */
public final class ClimateClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue WEATHER_VISUAL_QUALITY = BUILDER
            .comment("天候演出（雨雪粒子・動的霧補正）の品質（0: 削減、1: 軽量、2: 標準）")
            .defineInRange("visual.weatherVisualQuality", 2, 0, 2);
    public static final ModConfigSpec CLIENT = BUILDER.build();

    private ClimateClientConfig() {}

    static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, CLIENT);
    }

    public static int weatherVisualQuality() {
        return WEATHER_VISUAL_QUALITY.get();
    }

    /** CoreConfig.particleQuality と climate の weatherVisualQuality の厳しい側を返す。 */
    public static int effectiveVisualQuality() {
        return Math.min(CoreConfig.particleQuality(), weatherVisualQuality());
    }
}
