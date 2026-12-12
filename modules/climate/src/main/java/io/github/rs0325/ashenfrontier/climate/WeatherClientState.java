package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.world.MapCoordinates;
import net.minecraft.resources.ResourceLocation;
import java.util.Map;
import java.util.Optional;

/** 受信済みの周辺セルだけを保持する。未受信を晴天・安全と見なさない。 */
public final class WeatherClientState {
    private static ResourceLocation dimension;
    private static long tick=-1;
    private static WeatherSettings settings;
    private static Map<Integer,WeatherState> cells=Map.of();
    private WeatherClientState() {}
    static void accept(WeatherCellsPayload packet) {
        if(packet.dimension().equals(dimension)&&packet.tick()<tick)return;
        dimension=packet.dimension();tick=packet.tick();settings=packet.settings();
        var next=new java.util.HashMap<Integer,WeatherState>();
        for(var cell:packet.cells())next.put(cell.index(),cell.state());
        cells=Map.copyOf(next);
    }
    public static Optional<WeatherState> cell(ResourceLocation currentDimension,int index) {
        return currentDimension.equals(dimension)?Optional.ofNullable(cells.get(index)):Optional.empty();
    }
    public static Optional<WeatherSettings> settings(ResourceLocation currentDimension) {
        return currentDimension.equals(dimension)?Optional.of(settings):Optional.empty();
    }

    /**
     * 受信済みの周辺最大9セルから WeatherReplay.spatial と同じ双線形補間で現在位置の気象状態を返す。
     * 未受信セルしかない場合は空を返し、晴天を補完しない。
     */
    public static Optional<WeatherState> sample(ResourceLocation currentDimension, double x, double z) {
        if (!currentDimension.equals(dimension) || cells.isEmpty()) return Optional.empty();
        double px = Math.clamp((x - MapCoordinates.MIN) / 512.0 - 0.5, 0.0, 63.0);
        double pz = Math.clamp((z - MapCoordinates.MIN) / 512.0 - 0.5, 0.0, 63.0);
        int ix = (int) px;
        int iz = (int) pz;
        int[] indices = {
                iz * 64 + ix,
                iz * 64 + Math.min(63, ix + 1),
                Math.min(63, iz + 1) * 64 + ix,
                Math.min(63, iz + 1) * 64 + Math.min(63, ix + 1)
        };
        double fx = px - ix;
        double fz = pz - iz;
        double[] weights = {(1.0 - fx) * (1.0 - fz), fx * (1.0 - fz), (1.0 - fx) * fz, fx * fz};

        double weightSum = 0.0;
        double p = 0, t = 0, v = 0, wx = 0, wz = 0, cl = 0, rn = 0, sn = 0, du = 0, po = 0, sv = 0;
        int events = 0;
        for (int i = 0; i < 4; i++) {
            WeatherState s = cells.get(indices[i]);
            if (s == null || weights[i] <= 0.0) continue;
            double w = weights[i];
            weightSum += w;
            p += s.pressureAnomalyPa() * w;
            t += s.temperatureAnomalyK() * w;
            v += s.vaporKgM2() * w;
            wx += s.windXMps() * w;
            wz += s.windZMps() * w;
            cl += s.cloudFraction() * w;
            rn += s.rainKgM2GameSecond() * w;
            sn += s.snowKgM2GameSecond() * w;
            du += s.dustKgM3() * w;
            po += s.pollutionKgM3() * w;
            sv += s.severity() * w;
            events |= s.events();
        }
        if (weightSum <= 0.0) return Optional.empty();
        double inv = 1.0 / weightSum;
        return Optional.of(new WeatherState(
                p * inv, t * inv, v * inv, wx * inv, wz * inv, cl * inv,
                rn * inv, sn * inv, du * inv, po * inv, events, sv * inv));
    }

    public static void clear() { dimension=null;tick=-1;settings=null;cells=Map.of(); }
}
