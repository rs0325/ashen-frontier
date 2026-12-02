package io.github.rs0325.ashenfrontier.world;

import static io.github.rs0325.ashenfrontier.world.LayoutJson.integer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** クラスパスに同梱した版だけを解決する。ワールドやデータパックから資産を上書きしない。 */
public final class BundledMaps {
    record Definitions(LandformLayout landform, HydrologyLayout hydrology) {}
    private static final Map<MapVersion, Definitions> VERIFIED = new HashMap<>();
    private static final Set<String> REQUIRED = Set.of("height.png", "region.png", "water.png", "soil.png",
            "geology.png", "coast_river.png", "index.json", "geology_profiles.json", "underground.json");
    private BundledMaps() {}

    /** 指定版のmanifestと資産を照合し、不足・不一致は版名を含む例外にする。 */
    public static synchronized void require(MapVersion version) {
        if (VERIFIED.containsKey(version)) return;
        String root = "/data/ashen_frontier/fixed_map/" + version.mapVersion() + "/";
        var definitions = verify(version, name -> read(root + name, version.mapVersion()));
        if (version.isPreview()) verifyFacilities(version, name -> read("/data/" + name, version.mapVersion()));
        VERIFIED.put(version, definitions);
    }

    // #59/#60の保護署名をそのまま照合し、必須施設の欠落をチャンク生成前に止める。
    static void verifyFacilities(MapVersion version, Function<String, byte[]> resource) {
        try {
            String root = "ashen_frontier/structures/" + version.mapVersion() + "/";
            var protection = json(resource.apply(root + "protection.json"));
            if (!protection.get("map_version").getAsString().equals(version.mapVersion())
                    || !protection.get("terrain_manifest_sha256").getAsString().equals(version.manifestHash()))
                throw new IllegalStateException("施設保護と地形の版・署名が一致しません");
            byte[] index = resource.apply(root + "index.json");
            if (!hash(index).equals(protection.get("structures_index_sha256").getAsString()))
                throw new IllegalStateException("施設索引のハッシュが一致しません");
            var templates = protection.getAsJsonObject("templates_sha256");
            for (var facility : JsonParser.parseString(new String(index, StandardCharsets.UTF_8)).getAsJsonArray())
                for (var piece : facility.getAsJsonObject().getAsJsonArray("pieces")) {
                    String[] id = piece.getAsJsonObject().get("template").getAsString().split(":", 2);
                    String name = id[0] + "/structure/" + id[1] + ".nbt";
                    if (!templates.has(name)) throw new IllegalStateException("施設断片の署名が不足しています " + name);
                }
            for (var entry : templates.entrySet())
                if (!hash(resource.apply(entry.getKey())).equals(entry.getValue().getAsString()))
                    throw new IllegalStateException("施設断片のハッシュが一致しません " + entry.getKey());
            resource.apply(root + "shelter.json");
        } catch (RuntimeException error) {
            throw new IllegalStateException("固定マップ版 " + version.mapVersion() + ": " + error.getMessage(), error);
        }
    }

    /** earth_002の地形制作定義。未同梱・旧版には旧地形からの代替を作らない。 */
    public static synchronized LandformLayout landform(MapVersion version) {
        require(version);
        var layout = VERIFIED.get(version).landform;
        if (layout == null) throw new IllegalStateException("固定マップ版 " + version.mapVersion() + ": 地形契約を持たない旧版です");
        return layout;
    }

    /** earth_002の初期水系。採取後の現況と残水量は返さない。 */
    public static synchronized HydrologyLayout hydrology(MapVersion version) {
        require(version);
        var layout = VERIFIED.get(version).hydrology;
        if (layout == null) throw new IllegalStateException("固定マップ版 " + version.mapVersion() + ": 水系契約を持たない旧版です");
        return layout;
    }

    // 同じ検証経路へ小fixtureと破損資産を渡し、クラスパスやキャッシュで失敗例を隠さない。
    static Definitions verify(MapVersion version, Function<String, byte[]> resource) {
        try {
            if (!Set.of("earth_001", "earth_002").contains(version.mapVersion()))
                throw new IllegalStateException("未知の固定マップ版です");
            byte[] bytes = resource.apply("manifest.json");
            var manifest = json(bytes);
            if (!manifest.get("map_version").getAsString().equals(version.mapVersion())
                    || integer(manifest.get("format_version")) != version.formatVersion()
                    || version.formatVersion() != 1 || !hash(bytes).equals(version.manifestHash()))
                throw new IllegalStateException("manifestの版・形式・ハッシュが一致しません");
            var files = manifest.getAsJsonObject("files");
            if (!files.keySet().containsAll(REQUIRED))
                throw new IllegalStateException("必須レイヤー・索引が不足しています");
            boolean preview = version.isPreview();
            if (preview && (!files.has("landform.json") || !files.has("hydrology.json")
                    || integer(manifest.get("landform_schema_version")) != 1
                    || integer(manifest.get("hydrology_schema_version")) != 1))
                throw new IllegalStateException("地形・水系の必須資産またはschemaが不足・不正です");
            for (var entry : files.entrySet()) {
                if (!entry.getKey().matches("[a-z0-9_]+\\.(png|json)"))
                    throw new IllegalStateException("不正な資産名 " + entry.getKey());
                if (!hash(resource.apply(entry.getKey())).equals(entry.getValue().getAsString()))
                    throw new IllegalStateException("資産ハッシュ不一致 " + entry.getKey());
            }
            if (preview && manifest.has("stage") && Set.of("D4","D5").contains(manifest.get("stage").getAsString())) {
                verifyUnderground(resource.apply("underground.json"),
                        manifest.get("stage").getAsString().equals("D5"));
            }
            return preview ? new Definitions(
                    LandformLayout.parse(json(resource.apply("landform.json")), version.mapVersion()),
                    HydrologyLayout.parse(json(resource.apply("hydrology.json")), version.mapVersion()))
                    : new Definitions(null, null);
        } catch (RuntimeException e) {
            throw new IllegalStateException("固定マップ版 " + version.mapVersion() + ": " + e.getMessage(), e);
        }
    }

    /** manifest照合後に、必要な索引欄だけを保持する。D5の全歩行点を地形補間側へ複製しない。 */
    static JsonObject index(MapVersion version, Set<String> fields) {
        String root="/data/ashen_frontier/fixed_map/"+version.mapVersion()+"/";
        try(var stream=BundledMaps.class.getResourceAsStream(root+"index.json");
            var reader=new JsonReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            var result=new JsonObject();
            reader.beginObject();
            while(reader.hasNext()) {
                String name=reader.nextName();
                if(fields.contains(name))result.add(name,JsonParser.parseReader(reader));
                else reader.skipValue();
            }
            reader.endObject();
            if(reader.peek()!=JsonToken.END_DOCUMENT)throw new IllegalStateException("索引の末尾が不正です");
            return result;
        } catch(IOException error) {
            throw new IllegalStateException("固定マップ版 "+version.mapVersion()+": 索引を読めません",error);
        }
    }

    private static void verifyUnderground(byte[] bytes, boolean d5) {
        int deposits=0, handoffs=0, columns=0, d4Schema=0, d5Schema=0;
        try (var reader=new JsonReader(new InputStreamReader(new ByteArrayInputStream(bytes),StandardCharsets.UTF_8))) {
            reader.beginObject();
            while(reader.hasNext()) {
                String name=reader.nextName();
                if(name.equals("deposits")) deposits=countEntries(reader);
                else if(name.equals("d4") || name.equals("d5")) {
                    boolean fourth=name.equals("d4");
                    reader.beginObject();
                    while(reader.hasNext()) {
                        String field=reader.nextName();
                        if(field.equals("schema_version")) {
                            int schema=integer(JsonParser.parseReader(reader));
                            if(fourth)d4Schema=schema; else d5Schema=schema;
                        } else if(fourth && field.equals("handoffs")) handoffs=countEntries(reader);
                        else if(!fourth && field.equals("columns")) columns=countEntries(reader);
                        else reader.skipValue();
                    }
                    reader.endObject();
                } else reader.skipValue();
            }
            reader.endObject();
            if(reader.peek()!=JsonToken.END_DOCUMENT)throw new IllegalStateException("地下資産の末尾が不正です");
        } catch(IOException error) {
            throw new IllegalStateException("地下資産の契約を読めません",error);
        }
        if(d4Schema!=1 || deposits!=40 || handoffs!=40)
            throw new IllegalStateException("D4の地質・残鉱・引継ぎ契約が不足しています");
        if(d5 && (d5Schema!=1 || columns==0))
            throw new IllegalStateException("D5の人工地下の固定列が不足しています");
    }

    private static int countEntries(JsonReader reader) throws IOException {
        int count=0;
        reader.beginArray();
        while(reader.hasNext()) {reader.skipValue();count++;}
        reader.endArray();
        return count;
    }

    private static JsonObject json(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] read(String path, String version) {
        try (var stream = BundledMaps.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException("固定マップ版 " + version + ": 同梱資産が不足しています " + path);
            return stream.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("固定マップ版 " + version + ": 資産を読めません " + path, e);
        }
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
