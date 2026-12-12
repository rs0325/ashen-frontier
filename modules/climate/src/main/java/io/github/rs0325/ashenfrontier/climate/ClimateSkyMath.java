package io.github.rs0325.ashenfrontier.climate;

/**
 * M3空描画・動的霧・天候演出の純粋計算モデル（単体テスト対象）。
 */
public final class ClimateSkyMath {
    public record Vec3d(double x, double y, double z) {}

    public record FogAdjustment(double distanceMultiplier, float tintR, float tintG, float tintB, float tintBlend) {
        public static final FogAdjustment NONE = new FogAdjustment(1.0, 0f, 0f, 0f, 0f);
    }

    public record SkyColors(
            float zenithR, float zenithG, float zenithB,
            float horizonR, float horizonG, float horizonB,
            float sunR, float sunG, float sunB, float sunAlpha
    ) {}

    private ClimateSkyMath() {}

    /**
     * SolarPosition（仰角 altitudeRad, 方位角 azimuthRad: 北=0, 東=π/2, 南=π, 西=3π/2）から
     * Minecraft座標（北=-Z, 東=+X, 上=+Y）の単位太陽方向ベクトルを返す。
     */
    public static Vec3d sunDirection(SolarPosition solar) {
        double cosAlt = Math.cos(solar.altitudeRad());
        double sinAlt = Math.sin(solar.altitudeRad());
        double x = cosAlt * Math.sin(solar.azimuthRad());
        double z = -cosAlt * Math.cos(solar.azimuthRad());
        return new Vec3d(x, sinAlt, z);
    }

    /**
     * 太陽仰角から昼夜の空明度 [0.05, 1.0] を算出する。
     * サーバーの日射判定と同じ仰角軸を使い、白夜では明るく、極夜では暗いまま保つ。
     */
    public static float skyBrightness(SolarPosition solar) {
        double deg = Math.toDegrees(solar.altitudeRad());
        // -12°(航海薄明)〜+8°(日出後)で滑らかに遷移
        double t = Math.clamp((deg + 12.0) / 20.0, 0.0, 1.0);
        double smooth = t * t * (3.0 - 2.0 * t);
        return (float) (0.05 + 0.95 * smooth);
    }

    /** 雲量と天候イベントから曇天度 [0, 1] を算出する。 */
    public static float overcastFactor(double cloudFraction, int events) {
        double base = Math.clamp(cloudFraction, 0.0, 1.0);
        if ((events & (WeatherEvent.FOG.bit() | WeatherEvent.BLIZZARD.bit() | WeatherEvent.THUNDERSTORM.bit())) != 0) {
            base = Math.max(base, 0.85);
        } else if ((events & (WeatherEvent.ACID_RAIN.bit() | WeatherEvent.SANDSTORM.bit())) != 0) {
            base = Math.max(base, 0.70);
        }
        return (float) base;
    }

    /** 太陽位置・曇天度・天候イベントから空の天頂色・地平線色・太陽色を算出する。 */
    public static SkyColors skyColors(SolarPosition solar, float overcast, int events) {
        float bright = skyBrightness(solar);
        double altDeg = Math.toDegrees(solar.altitudeRad());
        float twilight = (float) Math.clamp(1.0 - Math.abs(altDeg + 1.5) / 10.5, 0.0, 1.0);
        twilight *= (1.0f - overcast * 0.7f);

        // 晴天の昼〜夜グラデーション
        float clearZenithR = lerp(0.02f, 0.24f, bright);
        float clearZenithG = lerp(0.03f, 0.45f, bright);
        float clearZenithB = lerp(0.07f, 0.78f, bright);

        float clearHorizonR = lerp(0.05f, 0.56f, bright) + twilight * 0.36f;
        float clearHorizonG = lerp(0.06f, 0.70f, bright) + twilight * 0.14f;
        float clearHorizonB = lerp(0.11f, 0.88f, bright) - twilight * 0.12f;

        // 曇天時の灰色化
        float gray = lerp(0.07f, 0.54f, bright);
        float zR = lerp(clearZenithR, gray * 0.92f, overcast * 0.82f);
        float zG = lerp(clearZenithG, gray * 0.95f, overcast * 0.82f);
        float zB = lerp(clearZenithB, gray, overcast * 0.82f);

        float hR = lerp(clearHorizonR, gray, overcast * 0.80f);
        float hG = lerp(clearHorizonG, gray * 1.02f, overcast * 0.80f);
        float hB = lerp(clearHorizonB, gray * 1.04f, overcast * 0.80f);

        // 特殊天候のわずかな色味
        if ((events & WeatherEvent.SANDSTORM.bit()) != 0) {
            float b = 0.55f * (0.25f + 0.75f * bright);
            hR = lerp(hR, 0.72f * (0.2f + 0.8f * bright), b);
            hG = lerp(hG, 0.56f * (0.2f + 0.8f * bright), b);
            hB = lerp(hB, 0.34f * (0.2f + 0.8f * bright), b);
        } else if ((events & WeatherEvent.ACID_RAIN.bit()) != 0) {
            float b = 0.35f * (0.25f + 0.75f * bright);
            hR = lerp(hR, 0.48f * (0.2f + 0.8f * bright), b);
            hG = lerp(hG, 0.52f * (0.2f + 0.8f * bright), b);
            hB = lerp(hB, 0.38f * (0.2f + 0.8f * bright), b);
        }

        float sunVisible = (float) Math.clamp((altDeg + 4.0) / 8.0, 0.0, 1.0);
        float sunAlpha = sunVisible * (1.0f - overcast * 0.88f);
        float sunR = 1.0f;
        float sunG = lerp(0.55f, 0.96f, (float) Math.clamp((altDeg + 2.0) / 20.0, 0.0, 1.0));
        float sunB = lerp(0.28f, 0.84f, (float) Math.clamp((altDeg + 2.0) / 25.0, 0.0, 1.0));

        return new SkyColors(
                clamp01(zR), clamp01(zG), clamp01(zB),
                clamp01(hR), clamp01(hG), clamp01(hB),
                sunR, sunG, sunB, clamp01(sunAlpha));
    }

    /**
     * 動的気象セルから FixedMapClient と協調する霧距離係数と色補正を算出する。
     * visualQuality: 0=追加霧削減(1.0), 1=軽減(50%), 2=標準(100%)。
     */
    public static FogAdjustment dynamicFog(WeatherState weather, int visualQuality) {
        if (weather == null || visualQuality <= 0) return FogAdjustment.NONE;
        double qualityScale = visualQuality == 1 ? 0.5 : 1.0;

        double targetMult = 1.0;
        float tintR = 0.62f;
        float tintG = 0.66f;
        float tintB = 0.70f;
        float tintBlend = 0.0f;

        int events = weather.events();
        if ((events & WeatherEvent.FOG.bit()) != 0) {
            targetMult = Math.min(targetMult, 0.22);
            tintR = 0.70f; tintG = 0.73f; tintB = 0.76f;
            tintBlend = Math.max(tintBlend, 0.55f);
        }
        if ((events & WeatherEvent.SANDSTORM.bit()) != 0) {
            targetMult = Math.min(targetMult, 0.24);
            tintR = 0.76f; tintG = 0.60f; tintB = 0.38f;
            tintBlend = Math.max(tintBlend, 0.65f);
        }
        if ((events & WeatherEvent.BLIZZARD.bit()) != 0) {
            targetMult = Math.min(targetMult, 0.26);
            tintR = 0.78f; tintG = 0.84f; tintB = 0.90f;
            tintBlend = Math.max(tintBlend, 0.60f);
        }
        if ((events & WeatherEvent.ACID_RAIN.bit()) != 0) {
            targetMult = Math.min(targetMult, 0.55);
            tintR = 0.52f; tintG = 0.56f; tintB = 0.42f;
            tintBlend = Math.max(tintBlend, 0.35f);
        }
        // 通常降水・高雲量による穏やかな視界低下
        double precipRate = weather.rainKgM2GameSecond() + weather.snowKgM2GameSecond();
        if (precipRate > 1e-6) {
            double rainFactor = Math.clamp(precipRate / 0.002, 0.0, 1.0);
            targetMult = Math.min(targetMult, 1.0 - 0.35 * rainFactor);
            tintBlend = Math.max(tintBlend, (float) (0.20 * rainFactor));
        }

        double effectiveMult = 1.0 - (1.0 - targetMult) * qualityScale;
        float effectiveBlend = (float) (tintBlend * qualityScale);
        return new FogAdjustment(effectiveMult, tintR, tintG, tintB, effectiveBlend);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp01(float v) {
        return Math.clamp(v, 0.0f, 1.0f);
    }
}
