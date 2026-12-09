package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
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
        for(String stage:new String[]{"lightly_spalled_reinforced_concrete_mesh","lightly_broken_concrete","severely_broken_concrete","lightly_broken_hollow_concrete","severely_broken_hollow_concrete","lightly_spalled_brickwork","severely_spalled_brickwork"}) {
            var sample=new java.util.LinkedHashMap<BlockPos,String>();
            for(int y=3;y<9;y++)sample.put(new BlockPos(0,y,0),"ashen_frontier:"+stage+"[facing=north]");
            assertEquals(6,repeatedFace(sample),"新規段階の破断面連続を検出: "+stage);
        }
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
    @Test void worldCutoutAcceptsFreeNamesAndRotatesNorth(@TempDir Path temp) throws Exception {
        var fixture=Path.of(System.getProperty("ashen_frontier.structureFixturesPath"));
        var world=temp.resolve("world-copy");Files.createDirectories(world.resolve("region"));
        try(var files=Files.list(fixture.resolve("region"))) {
            for(var file:files.toList())Files.copy(file,world.resolve("region").resolve(file.getFileName()));
        }
        var source=StructureInput.vanilla(fixture.resolve("boundary.nbt"));
        for(String front:java.util.List.of("north","east")) {
            var output=temp.resolve(front);
            RuinSourceWriter.extractBuilding(world,new int[]{15,33,3,-49,-16,-1},front,"ruin_01-east",output);
            var result=StructureInput.vanilla(output.resolve("ruin_01-east.nbt"));
            assertEquals(front.equals("north")?FixtureWriter.SIZE:new BlockPos(5,50,65),result.size());
            var actual=new java.util.HashMap<BlockPos,StructureInput.Cell>();result.cells().forEach(c->actual.put(c.pos(),c));
            assertEquals(source.cells().size(),actual.size());
            for(var cell:source.cells()) {
                var pos=cell.pos();
                var expected=front.equals("north")?pos:new BlockPos(pos.getZ(),pos.getY(),64-pos.getX());
                var rotated=actual.remove(expected);assertNotNull(rotated);
                assertEquals(front.equals("north")?cell.state():cell.state().rotate(net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90),rotated.state());
                var nbt=rotated.nbt()==null?null:rotated.nbt().copy();
                if(nbt!=null){nbt.remove("x");nbt.remove("y");nbt.remove("z");}
                assertEquals(cell.nbt(),nbt);
            }
            assertTrue(actual.isEmpty());
            RuinSourceWriter.extractBuilding(world,new int[]{15,33,3,-49,-16,-1},front,"ruin_01-tilted",output);
            assertEquals(RegionInput.hash(output.resolve("ruin_01-east.nbt")),RegionInput.hash(output.resolve("ruin_01-tilted.nbt")));
            assertThrows(IllegalArgumentException.class,()->RuinSourceWriter.extractBuilding(world,new int[]{15,33,3,-49,-16,-1},front,"ruin_01-east",output));
            for(String invalid:java.util.List.of("../ruin","Ruin","ruin one","ruin/one",""))
                assertThrows(IllegalArgumentException.class,()->RuinSourceWriter.extractBuilding(world,new int[]{15,33,3,-49,-16,-1},front,invalid,output));


        }
        try(var files=Files.list(fixture.resolve("region"))) {
            for(var file:files.toList())assertEquals(RegionInput.hash(file),RegionInput.hash(world.resolve("region").resolve(file.getFileName())));
        }
    }

    @Test
    void approvedV3DensityIsAFixedSubset() throws Exception {
        var root=Path.of(System.getProperty("ashen_frontier.structureFixturesPath")).getParent().getParent().getParent();
        var plan=JsonParser.parseString(Files.readString(root.resolve("tools/structures/comparison-v6/composition-proposal.json"))).getAsJsonObject();
        assertEquals("確定",plan.get("status").getAsString());
        assertEquals("2026-12-06",plan.get("approved_on").getAsString());
        assertEquals(362,plan.getAsJsonObject("counts").get("hard_limit").getAsInt());
        var ids=new HashSet<String>();var expected=new HashSet<String>();
        int existing=0,remnants=0;
        var hash=java.security.MessageDigest.getInstance("SHA-256");
        String prefix=plan.getAsJsonObject("density").get("hash_prefix").getAsString();
        for(var value:plan.getAsJsonArray("placements")) {
            var row=value.getAsJsonObject();String id=row.get("id").getAsString();
            assertFalse(row.has("type"));assertTrue(ids.add(id));
            if(row.get("source").getAsString().equals("existing"))existing++;
            if(row.has("remnant"))remnants++;
            double probability=row.get("density_probability").getAsDouble();
            assertTrue(probability>0&&probability<=1);
            byte[] bytes=hash.digest((prefix+id).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if((bytes[0]&255)<128)expected.add(id);
        }
        assertEquals(362,ids.size());assertEquals(81,existing);assertEquals(31,remnants);
        assertFalse(plan.has("reference_dimensions_width_depth_height"));
        for(var district:plan.getAsJsonArray("districts")) {
            var row=district.getAsJsonObject();
            assertFalse(row.has("counts_by_type"));assertFalse(row.has("type_weights_core"));assertFalse(row.has("type_weights_fringe"));
        }

        var actual=new HashSet<String>();
        for(var id:plan.getAsJsonObject("density").getAsJsonArray("half_ids"))assertTrue(actual.add(id.getAsString()));
        assertEquals(174,actual.size());assertEquals(expected,actual);assertTrue(ids.containsAll(actual));
        var extra=ids.stream().filter(id->!expected.contains(id)).findFirst().orElseThrow();
        var altered=new HashSet<>(actual);altered.add(extra);
        assertNotEquals(expected,altered,"半分から外れた1棟の混入を拒否");
        altered=new HashSet<>(actual);altered.remove(actual.iterator().next());
        assertNotEquals(expected,altered,"半分の1棟欠落を拒否");
        var original=JsonParser.parseString(Files.readString(root.resolve("modules/world/src/main/resources/data/ashen_frontier/structures/earth_002/ruins-report.json"))).getAsJsonObject();
        for(var value:original.getAsJsonArray("buildings")) {
            var before=value.getAsJsonObject();String id=before.get("id").getAsString();
            var after=java.util.stream.StreamSupport.stream(plan.getAsJsonArray("placements").spliterator(),false)
                    .map(e->e.getAsJsonObject()).filter(e->e.get("id").getAsString().equals(id)).findFirst().orElseThrow();
            assertEquals(before.get("bounds"),after.get("bounds"));
            assertEquals(before.get("rotation"),after.get("rotation"));
        }
    }
}
