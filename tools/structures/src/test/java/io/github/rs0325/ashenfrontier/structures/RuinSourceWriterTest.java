package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class RuinSourceWriterTest {
    @Test
    void missingRedistributionPermissionCannotCreateOutput(@TempDir Path temp) throws Exception {
        var input = temp.resolve("authoring.json");
        Files.writeString(input, "{\"bases\":[]}");
        Files.writeString(temp.resolve("rights.json"), "{\"redistribution\":false,\"modification\":true}");
        var output = temp.resolve("output");
        assertThrows(IllegalArgumentException.class, () -> RuinSourceWriter.write(input, output, null));
        assertFalse(Files.exists(output));
    }

    @Test
    void handAuthoredShellsStayWithinRegionalBudgetsAndHaveNoInventory() throws Exception {
        var root = Path.of(System.getProperty("ashen_frontier.structureFixturesPath")).getParent().resolve("ruins");
        var plan = StructureConverter.JSON.fromJson(Files.readString(root.resolve("authoring.json")), RuinSourceWriter.Plan.class);
        var distinct = new HashSet<String>();
        var groups = new HashSet<String>();
        int variants = 0;
        for (var base : plan.bases()) {
            groups.add(base.group());
            assertTrue(base.width() <= 24 && base.depth() <= 24);
            int height = switch (base.group()) {
                case "agriculture" -> 10;
                case "mining" -> 12;
                case "cold" -> 8;
                default -> 16;
            };
            assertTrue(base.height() <= height, base.id());
            var raw = JsonParser.parseString(Files.readString(root.resolve("upstream/lostcities/" + base.part()))).getAsJsonObject();
            var facade = new ArrayList<String>();
            for (var row : raw.getAsJsonArray("slices").get(2).getAsJsonArray()) facade.add(row.getAsString());
            for (var damage : base.damages()) {
                var cells = RuinSourceWriter.cells(base, damage, facade);
                assertTrue(distinct.add(cells.toString()), base.id() + "/" + damage.id());
                assertTrue(cells.values().stream().allMatch(id -> id.equals("minecraft:air") || id.startsWith("ashen_frontier:")));
                assertTrue(cells.values().stream().anyMatch(id -> id.endsWith(base.rubble())));
                assertTrue(cells.values().stream().anyMatch(id -> id.equals("minecraft:air")));
                for (var entry : cells.entrySet()) {
                    var p = entry.getKey();
                    assertTrue(p.getX() >= 0 && p.getX() < base.width() && p.getZ() >= 0 && p.getZ() < base.depth()
                            && p.getY() >= 0 && p.getY() < base.height());
                    if (entry.getValue().endsWith(base.rubble()))
                        assertFalse(cells.getOrDefault(p.below(), "minecraft:air").equals("minecraft:air"), "がれきの直下に床がない");
                }
                var entrance = new BlockPos(base.entrance()[0], 3, base.entrance()[1]);
                assertEquals("minecraft:air", cells.get(entrance));
                assertEquals("minecraft:air", cells.get(entrance.above()));
                variants++;
            }
        }
        assertEquals(5, groups.size());
        assertEquals(13, plan.bases().size());
        assertEquals(26, variants);
    }

    @Test
    void fractureFacesDoNotRepeatThroughSeveralFloors() throws Exception {
        var root=Path.of(System.getProperty("ashen_frontier.structureFixturesPath")).getParent().resolve("ruins");
        var plan=StructureConverter.JSON.fromJson(Files.readString(root.resolve("authoring.json")),RuinSourceWriter.Plan.class);
        var legacy=new java.util.LinkedHashMap<BlockPos,String>();
        for(int y=3;y<12;y++)legacy.put(new BlockPos(0,y,0),"ashen_frontier:spalled_reinforced_concrete[facing=north]");
        assertTrue(repeatedFace(legacy)>4,"負例は旧制作の階を貫く同形面");
        for(var base:plan.bases()) {
            var raw=JsonParser.parseString(Files.readString(root.resolve("upstream/lostcities/"+base.part()))).getAsJsonObject();
            var facade=new ArrayList<String>();
            for(var row:raw.getAsJsonArray("slices").get(2).getAsJsonArray())facade.add(row.getAsString());
            for(var damage:base.damages()) {
                var cells=RuinSourceWriter.cells(base,damage,facade);
                assertTrue(repeatedFace(cells)<=4,base.id()+"/"+damage.id());
            }
        }
    }

    private static int repeatedFace(java.util.Map<BlockPos,String> cells) {
        int maximum=0;
        for(var entry:cells.entrySet()) {
            String state=entry.getValue();
            if(!state.contains("spalled_")&&!state.contains("broken_concrete")&&!state.contains("broken_hollow_concrete"))continue;
            int run=1;var p=entry.getKey();
            while(state.equals(cells.get(p.above(run))))run++;
            maximum=Math.max(maximum,run);
        }
        return maximum;
    }

    @Test
    void upstreamFilesMatchTheRecordedImmutableSources() throws Exception {
        var root = Path.of(System.getProperty("ashen_frontier.structureFixturesPath")).getParent().resolve("ruins");
        var rights = JsonParser.parseString(Files.readString(root.resolve("rights.json"))).getAsJsonObject();
        assertEquals("MIT", rights.get("license").getAsString());
        assertTrue(rights.get("redistribution").getAsBoolean() && rights.get("modification").getAsBoolean());
        assertEquals(13, rights.getAsJsonArray("files").size());
        for (var file : rights.getAsJsonArray("files")) {
            var entry = file.getAsJsonObject();
            assertTrue(entry.get("source").getAsString().contains(rights.get("commit").getAsString()));
            assertEquals(entry.get("sha256").getAsString(), RegionInput.hash(root.resolve("upstream/lostcities/" + entry.get("file").getAsString())));
        }
    }
}
