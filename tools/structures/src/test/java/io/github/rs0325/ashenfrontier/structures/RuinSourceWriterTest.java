package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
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

    @Test
    void modularPartsImportFromAllFourDirectionsViaMcaAndNbt(@TempDir Path temp) throws Exception {
        var fronts = java.util.List.of("north", "east", "south", "west");
        var inverse = java.util.Map.of(
                "north", net.minecraft.world.level.block.Rotation.NONE,
                "east", net.minecraft.world.level.block.Rotation.CLOCKWISE_90,
                "south", net.minecraft.world.level.block.Rotation.CLOCKWISE_180,
                "west", net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90
        );
        var specs = java.util.List.of(
                new PartSpec("wall", new BlockPos(10, 5, 6), new BlockPos(10, 5, 6), syntheticWall(false)),
                new PartSpec("ground_entry", new BlockPos(10, 5, 6), new BlockPos(10, 5, 6), syntheticWall(true)),
                new PartSpec("corner", new BlockPos(8, 5, 13), new BlockPos(8, 5, 13), syntheticCorner(5, false)),
                new PartSpec("roof_wall", new BlockPos(10, 2, 6), new BlockPos(10, 2, 6), syntheticRoofWall()),
                new PartSpec("roof_corner", new BlockPos(8, 2, 13), new BlockPos(8, 2, 13), syntheticCorner(2, false))
        );
        var outRoot = temp.resolve("out");
        for (var spec : specs) {
            var expectedCells = toCellMap(spec.cells());
            for (String front : fronts) {
                var rot = inverse.get(front);
                var rotated = rotateForInput(spec.inputSize(), spec.cells(), rot);

                var world = temp.resolve("world-" + spec.kind() + "-" + front);
                writeSyntheticWorld(world, rotated.size(), rotated.cells());
                String mcaName = spec.kind() + "_mca_" + front;
                RuinSourceWriter.extractBuilding(world,
                        new int[]{0, 0, 0, rotated.size().getX() - 1, rotated.size().getY() - 1, rotated.size().getZ() - 1},
                        front, mcaName, outRoot, spec.kind(), "tl+br");
                var mcaDir = outRoot.resolve("parts").resolve(spec.kind());
                var mcaResult = StructureInput.vanilla(mcaDir.resolve(mcaName + ".nbt"));
                assertEquals(spec.expectedSize(), mcaResult.size(), mcaName);
                assertCellMapsEqual(expectedCells, toCellMap(mcaResult.cells()), mcaName);
                var mcaJson = JsonParser.parseString(Files.readString(mcaDir.resolve(mcaName + ".json"))).getAsJsonObject();
                assertEquals(spec.kind(), mcaJson.get("kind").getAsString());
                assertEquals("mca", mcaJson.get("source").getAsString());
                assertEquals("ashen_frontier:cracked_concrete", mcaJson.get("primary_floor_block").getAsString());
                assertEquals("ashen_frontier:weathered_concrete", mcaJson.get("primary_structure_block").getAsString());
                var mask = mcaJson.getAsJsonObject("damage_mask");
                assertTrue(mask.get("tl").getAsBoolean() && !mask.get("tr").getAsBoolean()
                        && !mask.get("bl").getAsBoolean() && mask.get("br").getAsBoolean());

                var nbtIn = temp.resolve(spec.kind() + "-" + front + ".nbt");
                net.minecraft.nbt.NbtIo.writeCompressed(StructureConverter.templateTag(rotated.size(), rotated.cells()), nbtIn);
                String nbtName = spec.kind() + "_nbt_" + front;
                RuinSourceWriter.importBuildingNbt(nbtIn, front.equals("north") ? "" : front, nbtName, outRoot, spec.kind(), "none");
                var nbtResult = StructureInput.vanilla(mcaDir.resolve(nbtName + ".nbt"));
                assertEquals(spec.expectedSize(), nbtResult.size(), nbtName);
                assertCellMapsEqual(expectedCells, toCellMap(nbtResult.cells()), nbtName);
                var nbtJson = JsonParser.parseString(Files.readString(mcaDir.resolve(nbtName + ".json"))).getAsJsonObject();
                assertEquals("nbt", nbtJson.get("source").getAsString());
                assertEquals(RegionInput.hash(nbtIn), nbtJson.get("input_sha256").getAsString());
                if (spec.kind().equals("ground_entry")) {
                    var openings = nbtJson.getAsJsonArray("entrance_openings_xyz");
                    assertTrue(openings.size() >= 1);
                    var first = openings.get(0).getAsJsonArray();
                    assertEquals(1, first.get(0).getAsInt());
                    assertEquals(1, first.get(1).getAsInt());
                    assertEquals(0, first.get(2).getAsInt());
                }
            }
        }
    }

    @Test
    void oversizedCornerAutoTrimsAndCleansesControlBlocks(@TempDir Path temp) throws Exception {
        for (int height : new int[]{5, 2}) {
            String kind = height == 5 ? "corner" : "roof_corner";
            var full18 = syntheticCorner(height, true);
            var controlNbt = new net.minecraft.nbt.CompoundTag();
            controlNbt.putString("id", "minecraft:structure_block");
            controlNbt.putString("mode", "SAVE");
            var jigsawNbt = new net.minecraft.nbt.CompoundTag();
            jigsawNbt.putString("id", "minecraft:jigsaw");

            var withControl = new ArrayList<StructureInput.Cell>();
            for (var cell : full18) {
                if (cell.pos().equals(new BlockPos(0, 1, 0))) {
                    withControl.add(new StructureInput.Cell(cell.pos(), StructureInput.state("minecraft:structure_block[mode=save]"), controlNbt));
                } else if (cell.pos().equals(new BlockPos(2, 1, 2))) {
                    withControl.add(new StructureInput.Cell(cell.pos(), StructureInput.state("minecraft:jigsaw[orientation=north_up]"), jigsawNbt));
                } else {
                    withControl.add(cell);
                }
            }
            var inputSize = new BlockPos(18, height, 18);
            var rotated = rotateForInput(inputSize, withControl, net.minecraft.world.level.block.Rotation.CLOCKWISE_90);
            var nbtIn = temp.resolve(kind + "_18.nbt");
            net.minecraft.nbt.NbtIo.writeCompressed(StructureConverter.templateTag(rotated.size(), rotated.cells()), nbtIn);

            var out = temp.resolve("trim-out");
            RuinSourceWriter.importBuildingNbt(nbtIn, "east", kind + "_trimmed", out, kind, "t");

            var partDir = out.resolve("parts").resolve(kind);
            var result = StructureInput.vanilla(partDir.resolve(kind + "_trimmed.nbt"));
            assertEquals(new BlockPos(8, height, 13), result.size());
            var actualMap = toCellMap(result.cells());
            assertEquals(8 * height * 13, actualMap.size());
            for (var orig : full18) {
                var p = orig.pos();
                if (p.getX() >= 8 || p.getZ() >= 13) continue;
                var cell = actualMap.get(p);
                assertNotNull(cell, "trimmed cell missing at " + p);
                if (p.equals(new BlockPos(0, 1, 0)) || p.equals(new BlockPos(2, 1, 2))) {
                    assertEquals(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), cell.state());
                    assertNull(cell.nbt());
                } else {
                    assertEquals(orig.state(), cell.state(), "mismatch at " + p);
                }
            }
            var json = JsonParser.parseString(Files.readString(partDir.resolve(kind + "_trimmed.json"))).getAsJsonObject();
            assertEquals(18, json.getAsJsonArray("trimmed_from_size_xyz").get(0).getAsInt());
            assertEquals(2, json.getAsJsonArray("removed_control_blocks_xyz").size());
            var mask = json.getAsJsonObject("damage_mask");
            assertTrue(mask.get("tl").getAsBoolean() && mask.get("tr").getAsBoolean()
                    && !mask.get("bl").getAsBoolean() && !mask.get("br").getAsBoolean());
        }
    }

    @Test
    void damageMaskAndNegativeValidationRejectInvalidInputs(@TempDir Path temp) throws Exception {
        assertEquals(new RuinSourceWriter.DamageMask(false, false, false, false), RuinSourceWriter.DamageMask.parse(""));
        assertEquals(new RuinSourceWriter.DamageMask(false, false, false, false), RuinSourceWriter.DamageMask.parse("none"));
        assertEquals(new RuinSourceWriter.DamageMask(true, true, false, false), RuinSourceWriter.DamageMask.parse("t"));
        assertEquals(new RuinSourceWriter.DamageMask(false, false, true, true), RuinSourceWriter.DamageMask.parse("b"));
        assertEquals(new RuinSourceWriter.DamageMask(true, false, true, false), RuinSourceWriter.DamageMask.parse("l"));
        assertEquals(new RuinSourceWriter.DamageMask(false, true, false, true), RuinSourceWriter.DamageMask.parse("r"));
        assertEquals(new RuinSourceWriter.DamageMask(true, true, true, true), RuinSourceWriter.DamageMask.parse("all"));
        assertEquals(new RuinSourceWriter.DamageMask(true, false, false, true), RuinSourceWriter.DamageMask.parse("tl+br"));
        for (String bad : java.util.List.of("foo", "tl+", "+tl", "tl++tr", "none+tl", "TL")) {
            assertThrows(IllegalArgumentException.class, () -> RuinSourceWriter.DamageMask.parse(bad), "bad tag: " + bad);
        }

        var out = temp.resolve("neg-out");
        var wallNbt = temp.resolve("wall.nbt");
        net.minecraft.nbt.NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), syntheticWall(false)), wallNbt);

        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(wallNbt, "north", "bad_kind", out, "unknown_kind", "none"));
        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(wallNbt, "north", "full_dmg", out, "full", "tl"));
        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(wallNbt, "north", "wrong_dim_corner", out, "corner", "none"));
        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(wallNbt, "north", "wrong_dim_roof", out, "roof_wall", "none"));
        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(temp.resolve("missing.nbt"), "north", "missing", out, "wall", "none"));

        // ground_entry negative cases: blocked by curb, #190 rebar mesh, #195 pane, or missing floor
        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(wallNbt, "north", "blocked_wall", out, "ground_entry", "none"));
        for (String blocker : java.util.List.of(
                "ashen_frontier:weathered_concrete",
                "ashen_frontier:exposed_rebar_mesh[facing=north]",
                "ashen_frontier:cracked_glass_pane",
                "ashen_frontier:clear_glass",
                "ashen_frontier:broken_glass")) {
            var blocked = replaceCell(syntheticWall(true), new BlockPos(1, 1, 4), blocker);
            var blockedNbt = temp.resolve("blocked_" + blocker.hashCode() + ".nbt");
            net.minecraft.nbt.NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), blocked), blockedNbt);
            assertThrows(IllegalArgumentException.class,
                    () -> RuinSourceWriter.importBuildingNbt(blockedNbt, "north", "entry_blocked", out, "ground_entry", "none"),
                    "should reject blocker: " + blocker);
        }
        var curbNotCut = replaceCell(syntheticWall(true), new BlockPos(1, 1, 0), "ashen_frontier:weathered_concrete");
        var curbNbt = temp.resolve("curb_not_cut.nbt");
        net.minecraft.nbt.NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), curbNotCut), curbNbt);
        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(curbNbt, "north", "curb_blocked", out, "ground_entry", "none"));

        // Overwrite rejection for parts
        RuinSourceWriter.importBuildingNbt(wallNbt, "north", "wall_dup", out, "wall", "none");
        assertThrows(IllegalArgumentException.class,
                () -> RuinSourceWriter.importBuildingNbt(wallNbt, "north", "wall_dup", out, "wall", "none"));
    }

    @Test
    void deletedIntactConcreteAliasesNormalizeAcrossMcaNbtAndSponge(@TempDir Path temp) throws Exception {
        var cases = Map.of(
                "ashen_frontier:intact_concrete", "ashen_frontier:concrete_floor",
                "ashen_frontier:intact_concrete_stairs[facing=east,half=top,shape=inner_left,waterlogged=true]",
                "ashen_frontier:concrete_stairs[facing=east,half=top,shape=inner_left,waterlogged=true]",
                "ashen_frontier:intact_concrete_slab[type=top,waterlogged=false]",
                "ashen_frontier:concrete_slab[type=top,waterlogged=false]",
                "ashen_frontier:intact_reinforced_concrete", "ashen_frontier:reinforced_concrete_floor",
                "ashen_frontier:intact_reinforced_concrete_stairs[facing=south,half=bottom,shape=outer_right,waterlogged=false]",
                "ashen_frontier:reinforced_concrete_stairs[facing=south,half=bottom,shape=outer_right,waterlogged=false]",
                "ashen_frontier:intact_reinforced_concrete_slab[type=double,waterlogged=false]",
                "ashen_frontier:reinforced_concrete_slab[type=double,waterlogged=false]"
        );
        for (var entry : cases.entrySet()) {
            assertEquals(StructureInput.state(entry.getValue()), StructureInput.state(entry.getKey()), entry.getKey());
        }

        // 旧 intact_* パレットを含む単一 .nbt の正規化を検証する
        var nbtTag = new CompoundTag();
        nbtTag.putInt("DataVersion", StructureInput.DATA_VERSION);
        nbtTag.put("size", StructureInput.ints(6, 1, 1));
        var palette = new ListTag();
        var blocks = new ListTag();
        var orderedKeys = new ArrayList<>(cases.keySet());
        for (int i = 0; i < orderedKeys.size(); i++) {
            String spec = orderedKeys.get(i);
            palette.add(rawPaletteEntry(spec));
            var cellTag = new CompoundTag();
            cellTag.put("pos", StructureInput.ints(i, 0, 0));
            cellTag.putInt("state", i);
            blocks.add(cellTag);
        }
        nbtTag.put("palette", palette);
        nbtTag.put("blocks", blocks);
        nbtTag.put("entities", new ListTag());
        var nbtPath = temp.resolve("legacy-intact.nbt");
        NbtIo.writeCompressed(nbtTag, nbtPath);
        var loadedNbt = StructureInput.vanilla(nbtPath);
        assertEquals(6, loadedNbt.cells().size());
        for (int i = 0; i < orderedKeys.size(); i++) {
            assertEquals(StructureInput.state(cases.get(orderedKeys.get(i))), loadedNbt.cells().get(i).state(), orderedKeys.get(i));
        }

        // 旧 intact_* パレットキーを含む Sponge v3 .schem の正規化を検証する
        var schem = new CompoundTag();
        schem.putInt("Version", 3);
        schem.putInt("DataVersion", StructureInput.DATA_VERSION);
        schem.putShort("Width", (short) 6);
        schem.putShort("Height", (short) 1);
        schem.putShort("Length", (short) 1);
        var spongeBlocks = new CompoundTag();
        var spongePalette = new CompoundTag();
        byte[] spongeData = new byte[6];
        for (int i = 0; i < orderedKeys.size(); i++) {
            spongePalette.putInt(orderedKeys.get(i), i);
            spongeData[i] = (byte) i;
        }
        spongeBlocks.put("Palette", spongePalette);
        spongeBlocks.putByteArray("Data", spongeData);
        spongeBlocks.put("BlockEntities", new ListTag());
        schem.put("Blocks", spongeBlocks);
        var schemPath = temp.resolve("legacy-intact.schem");
        NbtIo.writeCompressed(schem, schemPath);
        var loadedSponge = StructureInput.sponge(schemPath);
        assertEquals(6, loadedSponge.cells().size());
        for (int i = 0; i < orderedKeys.size(); i++) {
            assertEquals(StructureInput.state(cases.get(orderedKeys.get(i))), loadedSponge.cells().get(i).state(), orderedKeys.get(i));
        }

        // セクションの block_states に旧 intact_* パレットを含む MCA ワールド切り出しの正規化を検証する
        var mcaWorld = temp.resolve("legacy-mca-world");
        var regionDir = mcaWorld.resolve("region");
        Files.createDirectories(regionDir);
        var info = new RegionStorageInfo("test",
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld")), "chunk");
        var cpos = new ChunkPos(0, 0);
        try (var region = new RegionFile(info, regionDir.resolve("r.0.0.mca"), regionDir, false)) {
            var chunkTag = new CompoundTag();
            chunkTag.putInt("DataVersion", StructureInput.DATA_VERSION);
            chunkTag.putInt("xPos", 0);
            chunkTag.putInt("zPos", 0);
            chunkTag.putString("Status", "minecraft:full");
            var section = new CompoundTag();
            section.putByte("Y", (byte) 0);
            var storage = new SimpleBitStorage(4, 4096);
            var sectionPalette = new ListTag();
            sectionPalette.add(rawPaletteEntry("minecraft:air"));
            for (int i = 0; i < orderedKeys.size(); i++) {
                sectionPalette.add(rawPaletteEntry(orderedKeys.get(i)));
                storage.set(i, i + 1);
            }
            var data = new CompoundTag();
            data.put("palette", sectionPalette);
            data.putLongArray("data", storage.getRaw());
            section.put("block_states", data);
            var sections = new ListTag();
            sections.add(section);
            chunkTag.put("sections", sections);
            chunkTag.put("block_entities", new ListTag());
            try (var stream = region.getChunkDataOutputStream(cpos)) {
                NbtIo.write(chunkTag, stream);
            }
        }
        var mcaOut = temp.resolve("legacy-mca-out");
        RuinSourceWriter.extractBuilding(mcaWorld, new int[]{0, 0, 0, 5, 0, 0}, "north", "legacy_norm", mcaOut);
        var extracted = StructureInput.vanilla(mcaOut.resolve("legacy_norm.nbt"));
        var extractedMap = toCellMap(extracted.cells());
        for (int i = 0; i < orderedKeys.size(); i++) {
            assertEquals(StructureInput.state(cases.get(orderedKeys.get(i))),
                    extractedMap.get(new BlockPos(i, 0, 0)).state(), orderedKeys.get(i));
        }
    }

    @Test
    void vanillaGlassAliasesNormalizeAcrossMcaNbtAndSponge(@TempDir Path temp) throws Exception {
        var allCases = new java.util.LinkedHashMap<String, String>();
        allCases.put("minecraft:glass", "ashen_frontier:clear_glass");
        allCases.put("minecraft:tinted_glass", "ashen_frontier:clouded_glass");
        allCases.put("minecraft:glass_pane[east=true,north=false,south=false,waterlogged=false,west=true]",
                "ashen_frontier:clear_glass_pane[east=true,north=false,south=false,waterlogged=false,west=true]");
        for (String color : java.util.List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink",
                "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black")) {
            allCases.put("minecraft:" + color + "_stained_glass", "ashen_frontier:clouded_glass");
            allCases.put("minecraft:" + color + "_stained_glass_pane[east=false,north=true,south=true,waterlogged=false,west=false]",
                    "ashen_frontier:clouded_glass_pane[east=false,north=true,south=true,waterlogged=false,west=false]");
        }
        allCases.put("minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]",
                "minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]");
        allCases.put("minecraft:oak_slab[type=bottom,waterlogged=false]",
                "minecraft:oak_slab[type=bottom,waterlogged=false]");
        for (var entry : allCases.entrySet()) {
            assertEquals(StructureInput.state(entry.getValue()), StructureInput.state(entry.getKey()), entry.getKey());
        }

        var sample = new java.util.LinkedHashMap<String, String>();
        sample.put("minecraft:glass", "ashen_frontier:clear_glass");
        sample.put("minecraft:tinted_glass", "ashen_frontier:clouded_glass");
        sample.put("minecraft:light_gray_stained_glass", "ashen_frontier:clouded_glass");
        sample.put("minecraft:glass_pane[east=true,north=false,south=false,waterlogged=false,west=true]",
                "ashen_frontier:clear_glass_pane[east=true,north=false,south=false,waterlogged=false,west=true]");
        sample.put("minecraft:red_stained_glass_pane[east=false,north=true,south=true,waterlogged=false,west=false]",
                "ashen_frontier:clouded_glass_pane[east=false,north=true,south=true,waterlogged=false,west=false]");
        sample.put("minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]",
                "minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]");
        var keys = new ArrayList<>(sample.keySet());

        var nbtTag = new CompoundTag();
        nbtTag.putInt("DataVersion", StructureInput.DATA_VERSION);
        nbtTag.put("size", StructureInput.ints(keys.size(), 1, 1));
        var palette = new ListTag();
        var blocks = new ListTag();
        for (int i = 0; i < keys.size(); i++) {
            palette.add(rawPaletteEntry(keys.get(i)));
            var cellTag = new CompoundTag();
            cellTag.put("pos", StructureInput.ints(i, 0, 0));
            cellTag.putInt("state", i);
            blocks.add(cellTag);
        }
        nbtTag.put("palette", palette);
        nbtTag.put("blocks", blocks);
        nbtTag.put("entities", new ListTag());
        var nbtPath = temp.resolve("vanilla-glass.nbt");
        NbtIo.writeCompressed(nbtTag, nbtPath);
        var loadedNbt = StructureInput.vanilla(nbtPath);
        for (int i = 0; i < keys.size(); i++) {
            assertEquals(StructureInput.state(sample.get(keys.get(i))), loadedNbt.cells().get(i).state(), keys.get(i));
        }

        var schem = new CompoundTag();
        schem.putInt("Version", 3);
        schem.putInt("DataVersion", StructureInput.DATA_VERSION);
        schem.putShort("Width", (short) keys.size());
        schem.putShort("Height", (short) 1);
        schem.putShort("Length", (short) 1);
        var spongeBlocks = new CompoundTag();
        var spongePalette = new CompoundTag();
        byte[] spongeData = new byte[keys.size()];
        for (int i = 0; i < keys.size(); i++) {
            spongePalette.putInt(keys.get(i), i);
            spongeData[i] = (byte) i;
        }
        spongeBlocks.put("Palette", spongePalette);
        spongeBlocks.putByteArray("Data", spongeData);
        spongeBlocks.put("BlockEntities", new ListTag());
        schem.put("Blocks", spongeBlocks);
        var schemPath = temp.resolve("vanilla-glass.schem");
        NbtIo.writeCompressed(schem, schemPath);
        var loadedSponge = StructureInput.sponge(schemPath);
        for (int i = 0; i < keys.size(); i++) {
            assertEquals(StructureInput.state(sample.get(keys.get(i))), loadedSponge.cells().get(i).state(), keys.get(i));
        }

        var mcaWorld = temp.resolve("glass-mca-world");
        var regionDir = mcaWorld.resolve("region");
        Files.createDirectories(regionDir);
        var info = new RegionStorageInfo("test",
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld")), "chunk");
        try (var region = new RegionFile(info, regionDir.resolve("r.0.0.mca"), regionDir, false)) {
            var chunkTag = new CompoundTag();
            chunkTag.putInt("DataVersion", StructureInput.DATA_VERSION);
            chunkTag.putInt("xPos", 0);
            chunkTag.putInt("zPos", 0);
            chunkTag.putString("Status", "minecraft:full");
            var section = new CompoundTag();
            section.putByte("Y", (byte) 0);
            var storage = new SimpleBitStorage(4, 4096);
            var sectionPalette = new ListTag();
            sectionPalette.add(rawPaletteEntry("minecraft:air"));
            for (int i = 0; i < keys.size(); i++) {
                sectionPalette.add(rawPaletteEntry(keys.get(i)));
                storage.set(i, i + 1);
            }
            var data = new CompoundTag();
            data.put("palette", sectionPalette);
            data.putLongArray("data", storage.getRaw());
            section.put("block_states", data);
            var sections = new ListTag();
            sections.add(section);
            chunkTag.put("sections", sections);
            chunkTag.put("block_entities", new ListTag());
            try (var stream = region.getChunkDataOutputStream(new ChunkPos(0, 0))) {
                NbtIo.write(chunkTag, stream);
            }
        }
        var mcaOut = temp.resolve("glass-mca-out");
        RuinSourceWriter.extractBuilding(mcaWorld, new int[]{0, 0, 0, keys.size() - 1, 0, 0}, "north", "glass_norm", mcaOut);
        var extractedMap = toCellMap(StructureInput.vanilla(mcaOut.resolve("glass_norm.nbt")).cells());
        for (int i = 0; i < keys.size(); i++) {
            assertEquals(StructureInput.state(sample.get(keys.get(i))),
                    extractedMap.get(new BlockPos(i, 0, 0)).state(), keys.get(i));
        }
    }

    @Test
    void primaryBlockPrefersFullBlocksOverStairsSlabsAndGlass(@TempDir Path temp) throws Exception {
        var cells = new ArrayList<StructureInput.Cell>();
        var slab = StructureInput.state("ashen_frontier:intact_asphalt_slab[type=bottom,waterlogged=false]");
        var stairs = StructureInput.state("ashen_frontier:weathered_timber_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]");
        var glass = StructureInput.state("ashen_frontier:clear_glass");
        var floorFull = StructureInput.state("ashen_frontier:intact_asphalt");
        var wallFull = StructureInput.state("ashen_frontier:weathered_timber");
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            var state = air;
            if (y == 0) state = (x == 0 && z == 0) ? floorFull : slab;
            else if (y == 1 && x == 0 && z == 0) state = wallFull;
            else if (y == 1) state = stairs;
            else if (y == 2 && x < 5) state = glass;
            cells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        var nbt = temp.resolve("stairs-heavy-wall.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), cells), nbt);
        var out = temp.resolve("out");
        RuinSourceWriter.importBuildingNbt(nbt, "north", "stairs_heavy", out, "wall", "none");
        var json = JsonParser.parseString(Files.readString(out.resolve("parts/wall/stairs_heavy.json"))).getAsJsonObject();
        assertEquals("ashen_frontier:intact_asphalt", json.get("primary_floor_block").getAsString());
        assertEquals("ashen_frontier:weathered_timber", json.get("primary_structure_block").getAsString());

        // フルブロックが一切存在しないパーツのみ階段・ハーフへフォールバックする
        var fallbackCells = new ArrayList<StructureInput.Cell>();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            var state = y == 0 ? slab : (y == 1 ? stairs : air);
            fallbackCells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        var fbNbt = temp.resolve("slab-only-wall.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), fallbackCells), fbNbt);
        RuinSourceWriter.importBuildingNbt(fbNbt, "north", "slab_only", out, "wall", "none");
        var fbJson = JsonParser.parseString(Files.readString(out.resolve("parts/wall/slab_only.json"))).getAsJsonObject();
        assertEquals("ashen_frontier:intact_asphalt_slab", fbJson.get("primary_floor_block").getAsString());
        assertEquals("ashen_frontier:weathered_timber_stairs", fbJson.get("primary_structure_block").getAsString());

        // 中・小鉄骨は主床材・主構造材候補から除外される
        var steelFrame = StructureInput.state("ashen_frontier:intact_medium_steel_beam");
        var smallFrame = StructureInput.state("ashen_frontier:weathered_small_steel_beam");
        var frameCells = new ArrayList<StructureInput.Cell>();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            var state = air;
            if (y == 0) state = (x == 0 && z == 0) ? floorFull : steelFrame;
            else if (y == 1 && x == 0 && z == 0) state = wallFull;
            else if (y == 1) state = smallFrame;
            frameCells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        var frameNbt = temp.resolve("steel-frame-wall.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), frameCells), frameNbt);
        RuinSourceWriter.importBuildingNbt(frameNbt, "north", "steel_frame_heavy", out, "wall", "none");
        var frameJson = JsonParser.parseString(Files.readString(out.resolve("parts/wall/steel_frame_heavy.json"))).getAsJsonObject();
        assertEquals("ashen_frontier:intact_asphalt", frameJson.get("primary_floor_block").getAsString());
        assertEquals("ashen_frontier:weathered_timber", frameJson.get("primary_structure_block").getAsString());
    }

    private static CompoundTag rawPaletteEntry(String spec) {
        var entry = new CompoundTag();
        int bracket = spec.indexOf('[');
        if (bracket < 0) {
            entry.putString("Name", spec);
            return entry;
        }
        entry.putString("Name", spec.substring(0, bracket));
        var props = new CompoundTag();
        for (String pair : spec.substring(bracket + 1, spec.length() - 1).split(",")) {
            String[] kv = pair.split("=", 2);
            props.putString(kv[0], kv[1]);
        }
        entry.put("Properties", props);
        return entry;
    }

    private record PartSpec(String kind, BlockPos inputSize, BlockPos expectedSize, java.util.List<StructureInput.Cell> cells) {}

    private static java.util.List<StructureInput.Cell> syntheticWall(boolean withGroundEntry) {
        var cells = new ArrayList<StructureInput.Cell>();
        var floor = StructureInput.state("ashen_frontier:cracked_concrete");
        var pillar = StructureInput.state("ashen_frontier:weathered_concrete");
        var glass = StructureInput.state("minecraft:tinted_glass");
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            var state = air;
            if (y == 0) state = floor;
            else if (z == 0 && y == 1) state = pillar;
            else if (x >= 5 && z >= 3) state = pillar;
            else if (x == 7 && (z == 1 || z == 2)) state = pillar;
            else if (x < 5 && z == 4) state = glass;
            if (withGroundEntry && (x == 1 || x == 2) && (y == 1 || y == 2)) state = air;
            cells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        return cells;
    }

    private static java.util.List<StructureInput.Cell> syntheticRoofWall() {
        var cells = new ArrayList<StructureInput.Cell>();
        var floor = StructureInput.state("ashen_frontier:cracked_concrete");
        var parapet = StructureInput.state("ashen_frontier:weathered_concrete");
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        for (int y = 0; y < 2; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            var state = y == 0 ? floor : (z == 0 ? parapet : air);
            cells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        return cells;
    }

    private static java.util.List<StructureInput.Cell> syntheticCorner(int height, boolean full18) {
        int sx = full18 ? 18 : 8, sz = full18 ? 18 : 13;
        var cells = new ArrayList<StructureInput.Cell>();
        var floor = StructureInput.state("ashen_frontier:cracked_concrete");
        var pillar = StructureInput.state("ashen_frontier:weathered_concrete");
        var glass = StructureInput.state("minecraft:tinted_glass");
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        for (int y = 0; y < height; y++) for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) {
            var state = air;
            if (y == 0) state = floor;
            else if ((z == 0 || x == 0) && y == 1) state = pillar;
            else if (height == 5 && x >= 3 && x <= 7 && z >= 3 && z <= 7) state = pillar;
            else if (height == 5 && x == 4 && z >= 8 && z <= 12) state = glass;
            else if (height == 5 && full18 && (x >= 8 || z >= 13)) state = pillar;
            cells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        return cells;
    }

    private static java.util.List<StructureInput.Cell> replaceCell(java.util.List<StructureInput.Cell> cells, BlockPos target, String stateStr) {
        var replacement = StructureInput.state(stateStr);
        var out = new ArrayList<StructureInput.Cell>(cells.size());
        for (var cell : cells) {
            out.add(cell.pos().equals(target) ? new StructureInput.Cell(target, replacement, null) : cell);
        }
        return out;
    }

    private static StructureInput rotateForInput(BlockPos size, java.util.List<StructureInput.Cell> cells,
                                                 net.minecraft.world.level.block.Rotation rotation) {
        var corner = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                size.offset(-1, 0, -1), net.minecraft.world.level.block.Mirror.NONE, rotation, BlockPos.ZERO);
        int minX = Math.min(0, corner.getX()), minZ = Math.min(0, corner.getZ());
        var newSize = new BlockPos(Math.abs(corner.getX()) + 1, size.getY(), Math.abs(corner.getZ()) + 1);
        var out = new ArrayList<StructureInput.Cell>(cells.size());
        for (var cell : cells) {
            var pos = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                    cell.pos(), net.minecraft.world.level.block.Mirror.NONE, rotation, BlockPos.ZERO).offset(-minX, 0, -minZ);
            out.add(new StructureInput.Cell(pos, cell.state().rotate(rotation), cell.nbt() == null ? null : cell.nbt().copy()));
        }
        return new StructureInput(newSize, BlockPos.ZERO, out);
    }

    private static java.util.Map<BlockPos, StructureInput.Cell> toCellMap(java.util.List<StructureInput.Cell> cells) {
        var map = new java.util.HashMap<BlockPos, StructureInput.Cell>();
        for (var cell : cells) map.put(cell.pos(), cell);
        return map;
    }

    private static void assertCellMapsEqual(java.util.Map<BlockPos, StructureInput.Cell> expected,
                                            java.util.Map<BlockPos, StructureInput.Cell> actual, String label) {
        assertEquals(expected.size(), actual.size(), label);
        for (var entry : expected.entrySet()) {
            var got = actual.get(entry.getKey());
            assertNotNull(got, label + " missing " + entry.getKey());
            assertEquals(entry.getValue().state(), got.state(), label + " at " + entry.getKey());
        }
    }

    private static void writeSyntheticWorld(Path worldDir, BlockPos size, java.util.List<StructureInput.Cell> cells) throws Exception {
        var regionDir = worldDir.resolve("region");
        Files.createDirectories(regionDir);
        var info = new net.minecraft.world.level.chunk.storage.RegionStorageInfo("test",
                net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        net.minecraft.resources.ResourceLocation.parse("minecraft:overworld")), "chunk");
        var chunks = new java.util.LinkedHashMap<net.minecraft.world.level.ChunkPos, java.util.List<StructureInput.Cell>>();
        for (var cell : cells) {
            chunks.computeIfAbsent(new net.minecraft.world.level.ChunkPos(cell.pos()), k -> new ArrayList<>()).add(cell);
        }
        for (var entry : chunks.entrySet()) {
            var cpos = entry.getKey();
            var path = regionDir.resolve("r." + cpos.getRegionX() + "." + cpos.getRegionZ() + ".mca");
            try (var region = new net.minecraft.world.level.chunk.storage.RegionFile(info, path, regionDir, false)) {
                var tag = new net.minecraft.nbt.CompoundTag();
                tag.putInt("DataVersion", StructureInput.DATA_VERSION);
                tag.putInt("xPos", cpos.x);
                tag.putInt("zPos", cpos.z);
                tag.putString("Status", "minecraft:full");
                var sections = new net.minecraft.nbt.ListTag();
                var beList = new net.minecraft.nbt.ListTag();
                for (int sy = 0; sy <= Math.floorDiv(size.getY() - 1, 16); sy++) {
                    var section = new net.minecraft.nbt.CompoundTag();
                    section.putByte("Y", (byte) sy);
                    var storage = new net.minecraft.util.SimpleBitStorage(4, 4096);
                    var sectionPalette = new net.minecraft.nbt.ListTag();
                    var sectionStates = new ArrayList<net.minecraft.world.level.block.state.BlockState>();
                    sectionStates.add(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    for (var cell : entry.getValue()) {
                        if (Math.floorDiv(cell.pos().getY(), 16) != sy) continue;
                        int idx = sectionStates.indexOf(cell.state());
                        if (idx < 0) { idx = sectionStates.size(); sectionStates.add(cell.state()); }
                        storage.set((cell.pos().getY() & 15) * 256 + (cell.pos().getZ() & 15) * 16 + (cell.pos().getX() & 15), idx);
                        if (cell.nbt() != null) {
                            var be = cell.nbt().copy();
                            be.putInt("x", cell.pos().getX()); be.putInt("y", cell.pos().getY()); be.putInt("z", cell.pos().getZ());
                            beList.add(be);
                        }
                    }
                    sectionStates.forEach(s -> sectionPalette.add(net.minecraft.nbt.NbtUtils.writeBlockState(s)));
                    var data = new net.minecraft.nbt.CompoundTag();
                    data.put("palette", sectionPalette);
                    if (sectionStates.size() > 1) data.putLongArray("data", storage.getRaw());
                    section.put("block_states", data);
                    sections.add(section);
                }
                tag.put("sections", sections);
                tag.put("block_entities", beList);
                try (var stream = region.getChunkDataOutputStream(cpos)) {
                    net.minecraft.nbt.NbtIo.write(tag, stream);
                }
            }
        }
    }
}
