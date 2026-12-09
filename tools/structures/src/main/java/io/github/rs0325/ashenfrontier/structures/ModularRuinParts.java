package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** #198で取り込んだ正規化済み廃墟パーツ群を読み込み、種別・破損マスク別に決定的に提供する。 */
final class ModularRuinParts {
    static final String HASH_PREFIX = "earth_003/v3/modular/";

    record Part(String name, RuinSourceWriter.PartKind kind, BlockPos size,
                RuinSourceWriter.DamageMask damageMask, String primaryFloorBlock,
                String primaryStructureBlock, List<BlockPos> entranceOpenings,
                Map<BlockPos, StructureInput.Cell> cells) {}

    private final Map<RuinSourceWriter.PartKind, List<Part>> byKind;

    private ModularRuinParts(Map<RuinSourceWriter.PartKind, List<Part>> byKind) {
        this.byKind = byKind;
    }

    /** <partsRoot>/parts/<kind> または <partsRoot>/<kind> 配下の .nbt/.json を読み込む。 */
    static ModularRuinParts load(Path partsRoot) throws IOException {
        Path base = Files.isDirectory(partsRoot.resolve("parts")) ? partsRoot.resolve("parts") : partsRoot;
        var map = new EnumMap<RuinSourceWriter.PartKind, List<Part>>(RuinSourceWriter.PartKind.class);
        for (var kind : RuinSourceWriter.PartKind.values()) {
            if (kind == RuinSourceWriter.PartKind.FULL) continue;
            var list = new ArrayList<Part>();
            Path dir = base.resolve(kind.key());
            if (Files.isDirectory(dir)) {
                List<Path> jsonFiles;
                try (var stream = Files.list(dir)) {
                    jsonFiles = stream
                            .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                            .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                            .toList();
                }
                for (var jsonPath : jsonFiles) {
                    String fileName = jsonPath.getFileName().toString();
                    String name = fileName.substring(0, fileName.length() - 5);
                    Path nbtPath = dir.resolve(name + ".nbt");
                    if (!Files.isRegularFile(nbtPath)) {
                        throw new IllegalArgumentException("パーツNBTが見つかりません: " + nbtPath);
                    }
                    list.add(readPart(name, kind, nbtPath, jsonPath));
                }
            }
            list.sort(Comparator.comparing(Part::name));
            map.put(kind, List.copyOf(list));
        }
        return new ModularRuinParts(map);
    }

    private static Part readPart(String name, RuinSourceWriter.PartKind kind, Path nbtPath, Path jsonPath)
            throws IOException {
        var json = JsonParser.parseString(Files.readString(jsonPath)).getAsJsonObject();
        var recordedKind = RuinSourceWriter.PartKind.parse(json.get("kind").getAsString());
        if (recordedKind != kind) {
            throw new IllegalArgumentException("パーツ種別がディレクトリと不一致です: " + jsonPath);
        }
        var input = StructureInput.vanilla(nbtPath);
        if (kind.expectedSize() != null && !input.size().equals(kind.expectedSize())) {
            throw new IllegalArgumentException("パーツ寸法が規格と不一致です: " + name + " " + input.size());
        }
        var maskObj = json.getAsJsonObject("damage_mask");
        var mask = maskObj == null ? RuinSourceWriter.DamageMask.NONE : new RuinSourceWriter.DamageMask(
                maskObj.get("tl").getAsBoolean(), maskObj.get("tr").getAsBoolean(),
                maskObj.get("bl").getAsBoolean(), maskObj.get("br").getAsBoolean());
        String primaryFloor = nullableString(json, "primary_floor_block");
        String primaryStructure = nullableString(json, "primary_structure_block");
        var openings = new ArrayList<BlockPos>();
        if (json.has("entrance_openings_xyz") && json.get("entrance_openings_xyz").isJsonArray()) {
            for (JsonElement elem : json.getAsJsonArray("entrance_openings_xyz")) {
                var arr = elem.getAsJsonArray();
                openings.add(new BlockPos(arr.get(0).getAsInt(), arr.get(1).getAsInt(), arr.get(2).getAsInt()));
            }
        }
        var cells = new LinkedHashMap<BlockPos, StructureInput.Cell>(input.cells().size());
        for (var cell : input.cells()) {
            cells.put(cell.pos().subtract(input.offset()), cell);
        }
        return new Part(name, kind, input.size(), mask, primaryFloor, primaryStructure,
                List.copyOf(openings), Collections.unmodifiableMap(cells));
    }

    private static String nullableString(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return null;
        String value = obj.get(key).getAsString();
        return value.isBlank() ? null : value;
    }

    List<Part> all(RuinSourceWriter.PartKind kind) {
        return byKind.getOrDefault(kind, List.of());
    }

    List<Part> matching(RuinSourceWriter.PartKind kind, RuinSourceWriter.DamageMask mask) {
        var result = new ArrayList<Part>();
        for (var part : all(kind)) {
            if (part.damageMask().equals(mask)) result.add(part);
        }
        return result;
    }

    boolean hasMatch(RuinSourceWriter.PartKind kind, RuinSourceWriter.DamageMask mask) {
        for (var part : all(kind)) {
            if (part.damageMask().equals(mask)) return true;
        }
        return false;
    }

    /** 必須パーツ（破損なしwall/corner/ground_entry）の存在を検査する。 */
    void requireEssentials() {
        for (var kind : List.of(RuinSourceWriter.PartKind.WALL,
                RuinSourceWriter.PartKind.CORNER, RuinSourceWriter.PartKind.GROUND_ENTRY)) {
            if (!hasMatch(kind, RuinSourceWriter.DamageMask.NONE)) {
                throw new IllegalArgumentException("必須の破損なしパーツが不足しています: " + kind.key());
            }
        }
    }

    /** "earth_003/v3/modular/" + buildingId + "/" + key のSHA-256先頭8byteを [0, 1) へ変換する。 */
    static double hashUnit(String buildingId, String key) {
        long bits = hashLong(buildingId, key);
        return (bits >>> 11) * 0x1.0p-53;
    }

    static long hashLong(String buildingId, String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((HASH_PREFIX + buildingId + "/" + key).getBytes(StandardCharsets.UTF_8));
            long value = 0L;
            for (int i = 0; i < 8; i++) {
                value = (value << 8) | (digest[i] & 0xFFL);
            }
            return value;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 候補名ASCII昇順に対して採用回数減衰 1/(1+count) で決定的に1件選ぶ。 */
    static <T> T selectWeighted(List<T> sortedCandidates, Function<T, String> keyFn,
                                Map<String, Integer> usageCounts, String buildingId, String hashKey) {
        if (sortedCandidates.isEmpty()) throw new IllegalArgumentException("選択候補が空です: " + hashKey);
        if (sortedCandidates.size() == 1) return sortedCandidates.getFirst();
        double total = 0.0;
        double[] weights = new double[sortedCandidates.size()];
        for (int i = 0; i < sortedCandidates.size(); i++) {
            int used = usageCounts == null ? 0 : usageCounts.getOrDefault(keyFn.apply(sortedCandidates.get(i)), 0);
            weights[i] = 1.0 / (1.0 + used);
            total += weights[i];
        }
        double target = hashUnit(buildingId, hashKey) * total;
        double acc = 0.0;
        for (int i = 0; i < sortedCandidates.size(); i++) {
            acc += weights[i];
            if (target < acc) return sortedCandidates.get(i);
        }
        return sortedCandidates.getLast();
    }
}
