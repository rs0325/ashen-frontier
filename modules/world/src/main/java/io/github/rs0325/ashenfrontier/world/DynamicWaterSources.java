package io.github.rs0325.ashenfrontier.world;

import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.math.BigInteger;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * earth_002の固定水源配置（FixedWaterSources）へ動的ピエゾ水頭モデルと気象セル重みを提供するアダプタ。
 * 地形生成ソースのmanifestハッシュを変えずに、core台帳の現在残量から帯水層水頭を動的導出する。
 */
public final class DynamicWaterSources implements WaterSourceAccessProvider {
    /** 64×64気象セル（512B格子）に対する水源領域の面積重み。weightsの合計は1.0。 */
    public record CellWeights(int[] cells, double[] weights) {
        public CellWeights {
            if (cells.length == 0 || cells.length != weights.length)
                throw new IllegalArgumentException("気象セル重みの長さが不正です");
            cells = cells.clone();
            weights = weights.clone();
        }
    }

    private record AquiferRange(int low, int high, long initialMg, long capacityMg) {}

    private static final Set<ServerLevel> NEW = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<MapVersion, Map<String, CellWeights>> WEATHER_WEIGHTS = new HashMap<>();

    final FixedWaterSources base;
    private final Map<String, AquiferRange> ranges;

    DynamicWaterSources(FixedWaterSources base) {
        this.base = base;
        var map = new HashMap<String, AquiferRange>();
        var cat = base.catalogue;
        for (var a : cat.layout.aquifers) {
            var def = cat.definitions.stream()
                    .filter(d -> d.key().kind() == WaterSourceKey.Kind.AQUIFER && d.key().localKey().equals(a.id()))
                    .findFirst().orElseThrow();
            var stock = def.stock().orElseThrow();
            map.put(a.id(), new AquiferRange(a.low(), a.high(), stock.initialMg(), stock.capacityMg()));
        }
        this.ranges = Map.copyOf(map);
    }

    static void newWorld(ServerLevel level) {
        NEW.add(level);
    }

    static void connect(ServerLevel level, FixedMapChunkGenerator generator) {
        if (!generator.mapVersion().isPreview()) return;
        var base = new FixedWaterSources(generator.mapVersion(), generator.terrain());
        var provider = new DynamicWaterSources(base);
        if (NEW.remove(level)) {
            WaterSources.initializeNewWorld(level, base.catalogue.map, base.catalogue.definitions, provider);
        } else {
            WaterSources.bindDefinitions(level, base.catalogue.map, base.catalogue.definitions, provider);
        }
    }

    static Optional<FixedWaterSources> boundFixed(ServerLevel level) {
        return WaterSources.accessProvider(level).flatMap(p -> {
            if (p instanceof DynamicWaterSources d) return Optional.of(d.base);
            if (p instanceof FixedWaterSources f) return Optional.of(f);
            return Optional.empty();
        });
    }

    @Override
    public Optional<Access> resolve(ServerLevel level, BlockPos pos, WaterSourceKey.Kind kind) {
        var resolved = base.resolve(level, pos, kind);
        if (resolved.isEmpty()) return Optional.empty();
        var access = resolved.get();
        if (kind == WaterSourceKey.Kind.SURFACE) {
            int surfaceY = base.terrain.map().waterSurface(pos.getX(), pos.getZ());
            return Optional.of(new Access(access.key(), access.designatedOceanSource(), surfaceY));
        }
        var range = ranges.get(access.key().localKey());
        if (range == null) return resolved;
        long remainingMg = WaterSources.remainingMg(level, access.key()).orElse(range.initialMg());
        int headY = dynamicHeadY(range.low(), range.high(), remainingMg, range.capacityMg());
        double exactHeadY = continuousHeadY(range.low(), range.high(), remainingMg, range.capacityMg());
        return Optional.of(new Access(access.key(), false, headY, exactHeadY));
    }

    @Override
    public Optional<Access> resolveIce(ServerLevel level, BlockPos pos, BlockState removed) {
        return base.resolveIce(level, pos, removed);
    }

    /**
     * 不圧帯水層逆算式 h(t) = h_min + (h_max - h_min) * (M_rem / M_cap) の整数部 floor（範囲 [h_min, h_max]）。
     * 整数演算で算定し、doubleの丸め誤差やlongオーバーフローを避ける。
     */
    public static int dynamicHeadY(int hMin, int hMax, long remainingMg, long capacityMg) {
        if (hMin > hMax || capacityMg <= 0 || remainingMg < 0)
            throw new IllegalArgumentException("帯水層水頭の引数が不正です");
        if (remainingMg == 0) return hMin;
        if (remainingMg >= capacityMg) return hMax;
        long delta = BigInteger.valueOf((long) hMax - hMin)
                .multiply(BigInteger.valueOf(remainingMg))
                .divide(BigInteger.valueOf(capacityMg))
                .longValueExact();
        return (int) Math.clamp((long) hMin + delta, hMin, hMax);
    }

    /** 不圧帯水層逆算式の連続水頭 h(t)（範囲 [h_min, h_max]）。 */
    public static double continuousHeadY(int hMin, int hMax, long remainingMg, long capacityMg) {
        if (hMin > hMax || capacityMg <= 0 || remainingMg < 0)
            throw new IllegalArgumentException("帯水層水頭の引数が不正です");
        if (remainingMg == 0) return hMin;
        if (remainingMg >= capacityMg) return hMax;
        double ratio = (double) remainingMg / (double) capacityMg;
        return Math.clamp(hMin + (hMax - hMin) * ratio, hMin, hMax);
    }

    /**
     * earth_002の表流水3系・帯水層7系ごとの64×64気象セル（512B格子）面積重みを返す。
     * 初回のみ算定してキャッシュする。読み取り専用で残量やワールド状態を変更しない。
     */
    public static synchronized Map<String, CellWeights> weatherCellWeights(MapVersion version) {
        if (!version.isPreview()) return Map.of();
        return WEATHER_WEIGHTS.computeIfAbsent(version, v -> {
            var cat = FixedWaterSources.catalogue(v);
            var result = new LinkedHashMap<String, CellWeights>();
            long[][] surfaceCounts = surfaceWeatherCellCounts(v);
            String[] names = {"", "", "nw05", "nw06", "nw16"};
            for (int id = 2; id <= 4; id++) {
                result.put(names[id], toWeights(surfaceCounts[id]));
            }
            for (var a : cat.layout.aquifers) {
                long[] counts = new long[4096];
                int width = a.width(), depth = a.depth(), x0 = a.x0(), z0 = a.z0();
                // 包絡内を16B格子で走査し気象セル交差重みを算定（A_eff実列と同包絡）
                int step = 1;
                for (int dz = 0; dz < depth; dz += step) {
                    int wz = z0 + dz;
                    int cz = (wz - MapCoordinates.MIN) >> 9;
                    for (int dx = 0; dx < width; dx += step) {
                        int wx = x0 + dx;
                        if (!a.contains(wx, wz)) continue;
                        int cx = (wx - MapCoordinates.MIN) >> 9;
                        counts[cz * 64 + cx]++;
                    }
                }
                result.put(a.id(), toWeights(counts));
            }
            return Collections.unmodifiableMap(result);
        });
    }

    private static CellWeights toWeights(long[] counts) {
        long total = 0;
        int nonZero = 0;
        for (long c : counts) {
            if (c > 0) {
                total += c;
                nonZero++;
            }
        }
        if (total == 0) throw new IllegalStateException("水源の気象セル交差面積が0です");
        int[] cells = new int[nonZero];
        double[] weights = new double[nonZero];
        int pos = 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] > 0) {
                cells[pos] = i;
                weights[pos] = (double) counts[i] / (double) total;
                pos++;
            }
        }
        return new CellWeights(cells, weights);
    }

    private static long[][] surfaceWeatherCellCounts(MapVersion version) {
        long[][] counts = new long[5][4096];
        var map = FixedMapData.require(version);
        var index = BundledMaps.index(version, Set.of("hydrology_tiles"));
        var definition = index.getAsJsonObject("hydrology_tiles");
        var ids = definition.getAsJsonArray("inventory_ids");
        int[] inventory = new int[ids.size() + 1];
        for (int i = 0; i < ids.size(); i++) inventory[i + 1] = ids.get(i).getAsInt();
        int columns = definition.get("atlas_columns").getAsInt();
        String path = "/data/ashen_frontier/fixed_map/" + version.mapVersion() + "/hydrology_owner.png";
        try (var stream = DynamicWaterSources.class.getResourceAsStream(path)) {
            var image = ImageIO.read(stream);
            if (image == null) throw new IllegalStateException("表流水セル重み用のhydrology_owner.pngを読めません");
            var raster = image.getRaster();
            int n = 0;
            for (var value : definition.getAsJsonArray("tiles")) {
                var pair = value.getAsJsonArray();
                int tx = pair.get(0).getAsInt(), tz = pair.get(1).getAsInt();
                int wx0 = tx * 128, wz0 = tz * 128;
                if (MapCoordinates.contains(wx0, wz0)) {
                    int cell = ((wz0 - MapCoordinates.MIN) >> 9) * 64 + ((wx0 - MapCoordinates.MIN) >> 9);
                    int basePx = (n % columns) * 128, basePz = (n / columns) * 128;
                    for (int z = 0; z < 128; z++) {
                        for (int x = 0; x < 128; x++) {
                            int ownerId = raster.getSample(basePx + x, basePz + z, 0);
                            if (ownerId == 0) continue;
                            int inv = inventory[ownerId];
                            if (inv >= 2 && inv <= 4 && map.coastDistance(wx0 + x, wz0 + z) >= 0) {
                                counts[inv][cell]++;
                            }
                        }
                    }
                }
                n++;
            }
            image.flush();
        } catch (IOException e) {
            throw new IllegalStateException("表流水セル重みを読めません: " + version.mapVersion(), e);
        }
        return counts;
    }
}
