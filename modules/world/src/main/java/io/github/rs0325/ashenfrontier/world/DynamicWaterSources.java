package io.github.rs0325.ashenfrontier.world;

import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * earth_002の固定水源配置（FixedWaterSources）へ動的ピエゾ水頭モデルと気象セル重みを提供するアダプタ。
 * 地形生成ソースのmanifestハッシュを変えずに、core台帳の現在残量から帯水層水頭と取水面範囲を動的解決する。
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

    private record AquiferMask(WaterLayout.Aquifer aquifer, byte[] bits, long initialMg, long capacityMg) {
        boolean contains(int x, int z) {
            var a = aquifer;
            if (x < a.x0() || z < a.z0() || x >= a.x0() + a.width() || z >= a.z0() + a.depth()) return false;
            int at = (z - a.z0()) * a.width() + x - a.x0();
            return (bits[at >> 3] & (1 << (at & 7))) != 0;
        }
    }

    private static final Set<ServerLevel> NEW = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<MapVersion, List<AquiferMask>> AQUIFER_MASKS = new HashMap<>();
    private static final Map<MapVersion, Map<String, CellWeights>> WEATHER_WEIGHTS = new HashMap<>();

    final FixedWaterSources base;
    private final List<AquiferMask> masks;

    DynamicWaterSources(MapVersion version, FixedWaterSources base) {
        this.base = base;
        this.masks = aquiferMasks(version);
    }

    static synchronized List<AquiferMask> aquiferMasks(MapVersion version) {
        if (!version.isPreview()) return List.of();
        return AQUIFER_MASKS.computeIfAbsent(version, v -> {
            var cat = FixedWaterSources.catalogue(v);
            String path = "/data/ashen_frontier/fixed_map/" + v.mapVersion() + "/water_sources.json";
            try (var stream = DynamicWaterSources.class.getResourceAsStream(path)) {
                if (stream == null) throw new IllegalStateException("水源配置がありません");
                var doc = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                var rows = doc.getAsJsonArray("aquifers");
                var list = new ArrayList<AquiferMask>(rows.size());
                for (int i = 0; i < rows.size(); i++) {
                    var row = rows.get(i).getAsJsonObject();
                    var a = cat.layout.aquifers.get(i);
                    byte[] bits = Base64.getDecoder().decode(row.get("eligible_bits").getAsString());
                    list.add(new AquiferMask(a, bits, row.get("initial_mg").getAsLong(), row.get("capacity_mg").getAsLong()));
                }
                return List.copyOf(list);
            } catch (IOException e) {
                throw new IllegalStateException("水源配置を読めません", e);
            }
        });
    }

    /**
     * 新規ワールド生成時に対象 {@link ServerLevel} を初回初期化対象として登録する。
     * <p>副作用: 静的集合 {@code NEW} へ {@code level} への強参照を保持し、後続の
     * {@link #connect(ServerLevel, FixedMapChunkGenerator)} 呼び出し時に取り出して消費する。
     * 呼び出し元は必ず同一 {@code level} に対して {@code connect} を続けて実行すること。
     */
    public static void newWorld(ServerLevel level) {
        NEW.add(level);
    }

    /**
     * 固定マップ（プレビュー版）の動的有限水源プロバイダを {@link WaterSources} へ接続する。
     * <p>前提: {@code generator.mapVersion().isPreview()} が真であること（それ以外は何もしない）。
     * {@link #newWorld(ServerLevel)} で登録済みの場合は新規ワールド初期化を行い、未登録なら定義のみ再接続する。
     */
    public static void connect(ServerLevel level, FixedMapChunkGenerator generator) {
        if (!generator.mapVersion().isPreview()) return;
        var base = new FixedWaterSources(generator.mapVersion(), generator.terrain());
        var provider = new DynamicWaterSources(generator.mapVersion(), base);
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
        if (kind == WaterSourceKey.Kind.SURFACE) {
            var resolved = base.resolve(level, pos, kind);
            if (resolved.isEmpty()) return Optional.empty();
            var access = resolved.get();
            int surfaceY = base.terrain.map().waterSurface(pos.getX(), pos.getZ());
            boolean flowing = (base.terrain.map().waterMask(pos.getX(), pos.getZ()) & 2) != 0;
            return Optional.of(new Access(
                    access.key(),
                    access.designatedOceanSource(),
                    surfaceY,
                    surfaceY,
                    flowing));
        }
        if (!level.hasChunkAt(pos)) return Optional.empty();
        int x = pos.getX(), z = pos.getZ(), y = pos.getY();
        if (!MapCoordinates.contains(x, z)) return Optional.empty();
        for (var mask : masks) {
            var a = mask.aquifer;
            if (!mask.contains(x, z) || y < a.low() || y >= a.high()) continue;
            var key = base.catalogue.key(kind, a.id());
            long remainingMg = WaterSources.remainingMg(level, key).orElse(mask.initialMg);
            double exactHeadY = continuousHeadY(a.low(), a.high(), remainingMg, mask.capacityMg);
            // 動的水頭より上の高所取水面は水頭外として拒否し、満水側へ上昇した帯は解決を許可する。
            if (y >= exactHeadY) continue;
            var original = base.terrain.column(x, z);
            if (original.waterProtected(y) || !a.permeable(original.state(y))
                    || !level.getBlockState(pos).equals(original.state(y))) return Optional.empty();
            for (var direction : Direction.Plane.HORIZONTAL) {
                var air = pos.relative(direction);
                if (!level.hasChunkAt(air) || !level.getBlockState(air).isAir()
                        || !level.getBlockState(air.above()).isAir()) continue;
                var support = level.getBlockState(air.below());
                if (!support.getCollisionShape(level, air.below()).isEmpty()) {
                    int headY = dynamicHeadY(a.low(), a.high(), remainingMg, mask.capacityMg);
                    return Optional.of(new Access(key, false, headY, exactHeadY));
                }
            }
        }
        return Optional.empty();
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
     * ServerStartedEventで事前初期化してキャッシュし、稼働中tickのスパイクを防ぐ。
     */
    public static synchronized Map<String, CellWeights> weatherCellWeights(MapVersion version) {
        if (!version.isPreview()) return Map.of();
        return WEATHER_WEIGHTS.computeIfAbsent(version, v -> {
            var result = new LinkedHashMap<String, CellWeights>();
            long[][] surfaceCounts = surfaceWeatherCellCounts(v);
            String[] names = {"", "", "nw05", "nw06", "nw16"};
            for (int id = 2; id <= 4; id++) {
                result.put(names[id], toWeights(surfaceCounts[id]));
            }
            for (var mask : aquiferMasks(v)) {
                var a = mask.aquifer;
                long[] counts = new long[4096];
                int width = a.width(), depth = a.depth(), x0 = a.x0(), z0 = a.z0();
                byte[] bits = mask.bits;
                for (int dz = 0; dz < depth; dz++) {
                    int cz = (z0 + dz - MapCoordinates.MIN) >> 9;
                    int rowCellBase = cz * 64;
                    int rowOffset = dz * width;
                    for (int dx = 0; dx < width; dx++) {
                        int at = rowOffset + dx;
                        if ((bits[at >> 3] & (1 << (at & 7))) == 0) continue;
                        int cx = (x0 + dx - MapCoordinates.MIN) >> 9;
                        counts[rowCellBase + cx]++;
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
