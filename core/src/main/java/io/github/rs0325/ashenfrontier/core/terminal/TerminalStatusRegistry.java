package io.github.rs0325.ashenfrontier.core.terminal;

import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Supplier;

/**
 * 個人端末「状態」タブへ survival / climate から主観状態・気象観測メモを供給するための軽量レジストリ。
 * core が survival / climate へ逆依存しないよう表示データ契約のみを定義する。
 * 未測定の温度K・濃度ppm・線量Sv等の精密数値フィールドを持たない。
 */
public final class TerminalStatusRegistry {
    public enum Category {
        PHYSIOLOGY,
        EXPOSURE,
        INFECTION
    }

    /** 1件の主観状態エントリ（基本生理13・曝露4・発症中感染3）。 */
    public record SymptomEntry(
            int id,
            Category category,
            int stage,
            Component name,
            Component symptomText,
            Component remedy
    ) {}

    /** 生存・曝露・感染・判定状態の集約スナップショット（主観段階のみ）。 */
    public record HealthSummary(
            boolean available,
            boolean enabled,
            boolean pending,
            boolean corrupted,
            boolean exhausted,
            boolean unassessed,
            boolean approximate,
            boolean heavyInjury,
            boolean washed,
            boolean bandaged,
            boolean wet,
            List<SymptomEntry> entries
    ) {
        public static final HealthSummary UNAVAILABLE = new HealthSummary(
                false, true, false, false, false, false, false, false, false, false, false, List.of());

        public HealthSummary {
            entries = List.copyOf(entries);
        }
    }

    /** 自製観測器（風向計・簡易雨量計）の直近観測メモスナップショット。 */
    public record WeatherMemoSummary(
            boolean available,
            boolean hasWind,
            long windTick,
            Component windDirection,
            int windAngleDeg,
            Component windClass,
            boolean windCalm,
            boolean hasRain,
            long rainFromTick,
            long rainToTick,
            double rainMm,
            boolean rainContaminated,
            Component rainQuality,
            List<Component> eventSigns
    ) {
        public static final WeatherMemoSummary UNAVAILABLE = new WeatherMemoSummary(
                false, false, 0L, Component.empty(), 0, Component.empty(), true,
                false, 0L, 0L, 0.0, false, Component.empty(), List.of());

        public WeatherMemoSummary {
            eventSigns = List.copyOf(eventSigns);
        }
    }

    private static volatile Supplier<HealthSummary> healthProvider;
    private static volatile Supplier<WeatherMemoSummary> weatherMemoProvider;

    private TerminalStatusRegistry() {}

    public static void registerHealthProvider(Supplier<HealthSummary> provider) {
        healthProvider = provider;
    }

    public static void registerWeatherMemoProvider(Supplier<WeatherMemoSummary> provider) {
        weatherMemoProvider = provider;
    }

    public static HealthSummary health() {
        Supplier<HealthSummary> provider = healthProvider;
        if (provider == null) return HealthSummary.UNAVAILABLE;
        HealthSummary summary = provider.get();
        return summary != null ? summary : HealthSummary.UNAVAILABLE;
    }

    public static WeatherMemoSummary weatherMemo() {
        Supplier<WeatherMemoSummary> provider = weatherMemoProvider;
        if (provider == null) return WeatherMemoSummary.UNAVAILABLE;
        WeatherMemoSummary summary = provider.get();
        return summary != null ? summary : WeatherMemoSummary.UNAVAILABLE;
    }
}
