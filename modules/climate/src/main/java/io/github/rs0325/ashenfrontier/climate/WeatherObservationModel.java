package io.github.rs0325.ashenfrontier.climate;

/**
 * 自製観測器（風向計・簡易雨量計）の純粋計算モデル。
 * WMO-No.8 および気象庁 Beaufort 風力階級表に基づく。
 */
public final class WeatherObservationModel {
    /** 16方位（北=0°、時計回りに22.5°刻み）。 */
    public static final String[] COMPASS_16 = {
            "n", "nne", "ne", "ene",
            "e", "ese", "se", "sse",
            "s", "ssw", "sw", "wsw",
            "w", "wnw", "nw", "nnw"
    };

    /** 定性風速階級（Beaufort 5区分）。 */
    public enum WindClass {
        CALM(0, "calm"),
        LIGHT_BREEZE(1, "light_breeze"),
        MODERATE_BREEZE(2, "moderate_breeze"),
        STRONG_BREEZE(3, "strong_breeze"),
        GALE(4, "gale");

        public final int index;
        public final String key;

        WindClass(int index, String key) {
            this.index = index;
            this.key = key;
        }

        public static WindClass byIndex(int index) {
            if (index < 0 || index >= values().length) return CALM;
            return values()[index];
        }
    }

    public record WindReading(int compassIndex, int angleDeg, WindClass windClass) {
        public String compassKey() {
            return COMPASS_16[compassIndex & 15];
        }
    }

    private WeatherObservationModel() {}

    /**
     * 風ベクトル (windXMps, windZMps) から風向（吹いてくる方向、北=0°、東=90°、南=180°、西=270°）と
     * 16方位・Beaufort 5区分を算出する。
     */
    public static WindReading observeWind(double windXMps, double windZMps) {
        if (!Double.isFinite(windXMps) || !Double.isFinite(windZMps)) {
            throw new IllegalArgumentException("風ベクトルが不正です");
        }
        double speed = Math.hypot(windXMps, windZMps);
        WindClass windClass = classifyWind(speed);
        if (speed < 1e-9) {
            return new WindReading(0, 0, windClass);
        }
        // Minecraft座標: 北=-Z, 東=+X, 南=+Z, 西=-X。風向は風が吹いてくる方向 (-vx, -vz)。
        double fromX = -windXMps;
        double fromZ = -windZMps;
        double deg = Math.toDegrees(Math.atan2(fromX, -fromZ));
        if (deg < 0.0) deg += 360.0;
        if (deg >= 360.0) deg -= 360.0;
        int angleDeg = (int) Math.round(deg) % 360;
        int compassIndex = ((int) Math.floor((deg + 11.25) / 22.5)) & 15;
        return new WindReading(compassIndex, angleDeg, windClass);
    }

    /** 気象庁・Beaufort風力階級準拠5区分（静穏/軟風/和風/強風/暴風）。 */
    public static WindClass classifyWind(double speedMps) {
        if (!Double.isFinite(speedMps) || speedMps < 0.0) {
            throw new IllegalArgumentException("風速が不正です");
        }
        if (speedMps < 0.5) return WindClass.CALM;
        if (speedMps < 3.4) return WindClass.LIGHT_BREEZE;
        if (speedMps < 8.0) return WindClass.MODERATE_BREEZE;
        if (speedMps < 13.9) return WindClass.STRONG_BREEZE;
        return WindClass.GALE;
    }

    /** 積算降水量 kg/m² (= mm) を 0.5 mm 刻みに丸める（端数切捨て、0.5 mm 未満は 0.0）。 */
    public static double roundRainMm(double rainKgM2) {
        if (!Double.isFinite(rainKgM2) || rainKgM2 < 0.0) {
            throw new IllegalArgumentException("降水量が不正です");
        }
        return Math.floor(rainKgM2 * 2.0 + 1e-9) / 2.0;
    }
}
