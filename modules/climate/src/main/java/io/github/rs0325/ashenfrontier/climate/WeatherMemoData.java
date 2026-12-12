package io.github.rs0325.ashenfrontier.climate;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;

/**
 * プレイヤーごとの直近の気象観測メモ（風向計・簡易雨量計のスナップショット）。
 * 未測定の気温K・気圧Pa・精密風速m/sは保持しない。
 */
public final class WeatherMemoData {
    public boolean hasWind;
    public long windTick;
    public int windCompassIndex;
    public int windAngleDeg;
    public int windClassIndex;

    public boolean hasRain;
    public long rainFromTick;
    public long rainToTick;
    public double rainMm;
    public boolean rainContaminated;

    public int weatherEvents;

    public void recordWind(long tick, WeatherObservationModel.WindReading reading, int events) {
        this.hasWind = true;
        this.windTick = tick;
        this.windCompassIndex = reading.compassIndex();
        this.windAngleDeg = reading.angleDeg();
        this.windClassIndex = reading.windClass().index;
        this.weatherEvents = events;
    }

    public void recordRain(long fromTick, long toTick, double rainMm, boolean contaminated, int events) {
        this.hasRain = true;
        this.rainFromTick = fromTick;
        this.rainToTick = toTick;
        this.rainMm = rainMm;
        this.rainContaminated = contaminated;
        this.weatherEvents = events;
    }

    public WeatherMemoUpdate toPayload() {
        return new WeatherMemoUpdate(
                hasWind, windTick, windCompassIndex, windAngleDeg, windClassIndex,
                hasRain, rainFromTick, rainToTick, rainMm, rainContaminated, weatherEvents);
    }

    public static final class Serializer implements IAttachmentSerializer<CompoundTag, WeatherMemoData> {
        @Override
        public WeatherMemoData read(IAttachmentHolder holder, CompoundTag tag, HolderLookup.Provider provider) {
            var data = new WeatherMemoData();
            if (tag.getInt("format") != 1) return data;
            data.hasWind = tag.getBoolean("has_wind");
            data.windTick = tag.getLong("wind_tick");
            data.windCompassIndex = tag.getInt("wind_compass") & 15;
            data.windAngleDeg = Math.floorMod(tag.getInt("wind_angle"), 360);
            data.windClassIndex = Math.clamp(tag.getInt("wind_class"), 0, WeatherObservationModel.WindClass.values().length - 1);
            data.hasRain = tag.getBoolean("has_rain");
            data.rainFromTick = tag.getLong("rain_from");
            data.rainToTick = tag.getLong("rain_to");
            data.rainMm = Math.max(0.0, tag.getDouble("rain_mm"));
            data.rainContaminated = tag.getBoolean("rain_contaminated");
            data.weatherEvents = tag.getInt("weather_events");
            return data;
        }

        @Override
        public CompoundTag write(WeatherMemoData data, HolderLookup.Provider provider) {
            var tag = new CompoundTag();
            tag.putInt("format", 1);
            tag.putBoolean("has_wind", data.hasWind);
            tag.putLong("wind_tick", data.windTick);
            tag.putInt("wind_compass", data.windCompassIndex);
            tag.putInt("wind_angle", data.windAngleDeg);
            tag.putInt("wind_class", data.windClassIndex);
            tag.putBoolean("has_rain", data.hasRain);
            tag.putLong("rain_from", data.rainFromTick);
            tag.putLong("rain_to", data.rainToTick);
            tag.putDouble("rain_mm", data.rainMm);
            tag.putBoolean("rain_contaminated", data.rainContaminated);
            tag.putInt("weather_events", data.weatherEvents);
            return tag;
        }
    }
}
