package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.terminal.TerminalStatusRegistry;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@EventBusSubscriber(modid = AshenFrontierClimate.MOD_ID, value = Dist.CLIENT)
final class WeatherClientEvents {
    @EventBusSubscriber(modid = AshenFrontierClimate.MOD_ID, value = Dist.CLIENT)
    static final class ModEvents {
        @SubscribeEvent
        static void clientSetup(FMLClientSetupEvent event) {
            TerminalStatusRegistry.registerWeatherMemoProvider(WeatherClientEvents::buildWeatherMemo);
            ClimateSkyRenderer.install();
        }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        WeatherClientState.clear();
        WeatherMemoUpdate.clearClient();
        ClimateClientClock.clear();
    }

    static TerminalStatusRegistry.WeatherMemoSummary buildWeatherMemo() {
        return toWeatherMemoSummary(WeatherMemoUpdate.client());
    }

    static TerminalStatusRegistry.WeatherMemoSummary toWeatherMemoSummary(WeatherMemoUpdate memo) {
        String compassKey = WeatherObservationModel.COMPASS_16[memo.windCompassIndex() & 15];
        WeatherObservationModel.WindClass windClass = WeatherObservationModel.WindClass.byIndex(memo.windClassIndex());
        Component direction = Component.translatable("climate.ashen_frontier.compass." + compassKey);
        Component windClassText = Component.translatable("climate.ashen_frontier.wind_class." + windClass.key);
        Component rainQuality = Component.translatable(memo.rainContaminated()
                ? "climate.ashen_frontier.rain_gauge.quality.contaminated"
                : "climate.ashen_frontier.rain_gauge.quality.raw");

        List<Component> signs = new ArrayList<>();
        int mask = memo.weatherEvents();
        for (WeatherEvent event : WeatherEvent.values()) {
            if ((mask & event.bit()) != 0) {
                signs.add(Component.translatable("climate.ashen_frontier.event." + event.name().toLowerCase(Locale.ROOT)));
            }
        }
        return new TerminalStatusRegistry.WeatherMemoSummary(
                true,
                memo.hasWind(),
                memo.windTick(),
                direction,
                memo.windAngleDeg(),
                windClassText,
                windClass == WeatherObservationModel.WindClass.CALM,
                memo.hasRain(),
                memo.rainFromTick(),
                memo.rainToTick(),
                memo.rainMm(),
                memo.rainContaminated(),
                rainQuality,
                signs);
    }
}
