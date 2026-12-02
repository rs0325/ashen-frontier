package io.github.rs0325.ashenfrontier.world;

import com.mojang.serialization.JsonOps;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MapVersionTest {
    @Test
    void newManifestRecordsTheCurrentGenerationSources() throws Exception {
        var root=java.nio.file.Path.of(System.getProperty("ashen_frontier.structureFixturesPath"))
                .getParent().getParent().getParent();
        var manifest=JsonParser.parseString(new String(resource("ashen_frontier/fixed_map/earth_002/manifest.json"),StandardCharsets.UTF_8))
                .getAsJsonObject();
        var files=manifest.getAsJsonObject("tool").getAsJsonObject("files");
        assertTrue(files.has("modules/world/src/main/java/io/github/rs0325/ashenfrontier/world/FixedSoil.java"));
        assertTrue(files.has("modules/world/src/main/java/io/github/rs0325/ashenfrontier/world/FixedTerrain.java"));
        for(var entry:files.entrySet()) {
            var digest=MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(root.resolve(entry.getKey())));
            assertEquals(entry.getValue().getAsString(),HexFormat.of().formatHex(digest),entry.getKey());
        }
    }

    @Test
    void codecPreservesSelectedVersionAndManifestHash() {
        var version = new MapVersion("earth_001", 7, "0123456789abcdef");
        var encoded = MapVersion.CODEC.encodeStart(JsonOps.INSTANCE, version).getOrThrow();
        assertEquals(version, MapVersion.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
        assertEquals("earth_001", encoded.getAsJsonObject().get("map_version").getAsString());
        assertEquals(7, encoded.getAsJsonObject().get("format_version").getAsInt());
    }

    @Test
    void normalPresetUsesTheBundledNewVersionWithoutRemovingTheOldOne() throws Exception {
        var preset = JsonParser.parseString(new String(resource("ashen_frontier/worldgen/world_preset/fixed_map.json"), StandardCharsets.UTF_8));
        var generator = preset.getAsJsonObject().getAsJsonObject("dimensions").getAsJsonObject("minecraft:overworld").getAsJsonObject("generator");
        var selected = MapVersion.CODEC.parse(JsonOps.INSTANCE, generator.get("map")).getOrThrow();
        assertEquals("earth_002", selected.mapVersion());
        assertEquals(2, generator.get("ruin_density").getAsInt());
        assertEquals(selected, MapVersion.CODEC.parse(JsonOps.INSTANCE, generator.getAsJsonObject("biome_source").get("map")).getOrThrow());
        for (String version : new String[]{"earth_001", "earth_002"}) {
            byte[] bytes = resource("ashen_frontier/fixed_map/" + version + "/manifest.json");
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            var pinned = new MapVersion(version, 1, hash);
            BundledMaps.verify(pinned, name -> resource("ashen_frontier/fixed_map/" + version + "/" + name));
            if (version.equals("earth_002")) {
                assertEquals(pinned, selected);
                BundledMaps.verifyFacilities(pinned, MapVersionTest::resource);
            }
        }
    }

    @Test
    void missingOrChangedFacilityAssetsStopWithTheVersionAndReason() throws Exception {
        byte[] manifest = resource("ashen_frontier/fixed_map/earth_002/manifest.json");
        var version = new MapVersion("earth_002", 1, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(manifest)));
        for (String missing : new String[]{"ashen_frontier/structures/earth_002/index.json", "ashen_frontier/structure/facilities/spawn/0_0_0.nbt"}) {
            var error = assertThrows(IllegalStateException.class, () -> BundledMaps.verifyFacilities(version, name -> {
                if (name.equals(missing)) throw new IllegalStateException("資産不足 " + name);
                return resource(name);
            }));
            assertTrue(error.getMessage().contains("earth_002") && error.getMessage().contains(missing));
        }
        var error = assertThrows(IllegalStateException.class, () -> BundledMaps.verifyFacilities(version, name ->
                name.endsWith("/index.json") ? "[]".getBytes(StandardCharsets.UTF_8) : resource(name)));
        assertTrue(error.getMessage().contains("earth_002") && error.getMessage().contains("ハッシュ"));
    }

    private static byte[] resource(String name) {
        try (var stream = MapVersionTest.class.getResourceAsStream("/data/" + name)) {
            if (stream == null) throw new IllegalStateException("資産不足 " + name);
            return stream.readAllBytes();
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
}
