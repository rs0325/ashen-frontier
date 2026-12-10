package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RebarMeshModelTest {
    @Test
    void latticeUsesTwoBarsPerTransverseAxisAndReachesBlockEnds() throws Exception {
        var reference = json("catalog/directional-ruin-geometry.json");
        assertEquals(17, reference.size());
        for (String id : new String[]{"exposed_rebar_mesh", "corroded_rebar_mesh",
                "spalled_reinforced_concrete_mesh", "severely_spalled_reinforced_concrete_mesh"}) {
            var spec = reference.getAsJsonObject(id);
            var boxes = spec.getAsJsonArray("boxes");
            int concrete = spec.get("concrete_boxes").getAsInt();
            assertEquals(12, boxes.size() - concrete, id);
            var actual = new java.util.HashSet<java.util.List<Integer>>();
            for (int i = concrete; i < boxes.size(); i++) {
                var b = boxes.get(i).getAsJsonArray();
                actual.add(b.asList().stream().map(v -> v.getAsInt()).toList());
            }
            for (int axis = 0; axis < 3; axis++) for (int a : new int[]{3,11}) for (int b : new int[]{3,11}) {
                int[] low = new int[3], high = {16,16,16};
                low[(axis+1)%3] = a; high[(axis+1)%3] = a+2;
                low[(axis+2)%3] = b; high[(axis+2)%3] = b+2;
                assertTrue(actual.contains(java.util.List.of(low[0],low[1],low[2],high[0],high[1],high[2])), id);
            }
        }
        assertEquals(16, reference.getAsJsonObject("lightly_spalled_reinforced_concrete_mesh").getAsJsonArray("boxes").size());
        assertEquals(16, reference.getAsJsonObject("lightly_spalled_reinforced_concrete_mesh").get("concrete_boxes").getAsInt());
        assertTrue(reference.getAsJsonObject("thinned_rebar_mesh").getAsJsonArray("boxes").size() <= 16);
        assertEquals(0, reference.getAsJsonObject("thinned_rebar_mesh").get("concrete_boxes").getAsInt());
        assertTrue(reference.getAsJsonObject("broken_rebar_mesh").getAsJsonArray("boxes").size() <= 14);
        assertEquals(0, reference.getAsJsonObject("broken_rebar_mesh").get("concrete_boxes").getAsInt());
        int vExposed = voxelVolume(reference.getAsJsonObject("exposed_rebar_mesh"));
        int vCorroded = voxelVolume(reference.getAsJsonObject("corroded_rebar_mesh"));
        int vThinned = voxelVolume(reference.getAsJsonObject("thinned_rebar_mesh"));
        int vBroken = voxelVolume(reference.getAsJsonObject("broken_rebar_mesh"));
        assertTrue(vExposed == vCorroded && vCorroded > vThinned && vThinned > vBroken,
                "露出鉄筋4段階の体積単調減少: " + vExposed + "/" + vCorroded + "/" + vThinned + "/" + vBroken);
        for (String[] stages : new String[][]{
                {"lightly_spalled_reinforced_concrete_mesh", "spalled_reinforced_concrete_mesh", "severely_spalled_reinforced_concrete_mesh"},
                {"lightly_broken_concrete", "broken_concrete", "severely_broken_concrete"},
                {"lightly_broken_hollow_concrete", "broken_hollow_concrete", "severely_broken_hollow_concrete"},
                {"lightly_spalled_brickwork", "spalled_brickwork", "severely_spalled_brickwork"}}) {
            var light = reference.getAsJsonObject(stages[0]).getAsJsonArray("boxes");
            var medium = reference.getAsJsonObject(stages[1]).getAsJsonArray("boxes");
            var severe = reference.getAsJsonObject(stages[2]).getAsJsonArray("boxes");
            for (int i = 0; i < 16; i++) {
                int dl = light.get(i).getAsJsonArray().get(2).getAsInt();
                int dm = medium.get(i).getAsJsonArray().get(2).getAsInt();
                int ds = severe.get(i).getAsJsonArray().get(2).getAsInt();
                assertTrue(dl <= dm && dm < ds, stages[0] + " cell " + i);
                if (dm > 0) assertTrue(dl < dm, stages[0] + " positive cell " + i);
            }
        }
        var lightRc = reference.getAsJsonObject("lightly_spalled_reinforced_concrete_mesh").getAsJsonArray("boxes");
        for (int i = 0; i < 16; i++) assertTrue(lightRc.get(i).getAsJsonArray().get(2).getAsInt() <= 3);
    }

    private static final Map<String, String> PAIRS = Map.of(
            "exposed_rebar", "exposed_rebar_mesh",
            "corroded_exposed_rebar", "corroded_rebar_mesh",
            "spalled_reinforced_concrete", "spalled_reinforced_concrete_mesh",
            "severely_spalled_reinforced_concrete", "severely_spalled_reinforced_concrete_mesh");

    @Test
    void legacyGeometryAndModelsRemainIdenticalToV1() throws Exception {
        var baseline = json("catalog/legacy-rebar-models.json");
        for (var item : baseline.entrySet())
            assertEquals(item.getValue(), json("assets/ashen_frontier/models/block/" + item.getKey() + ".json"), item.getKey());
        assertEquals(16, baseline.size());
        assertEquals(16, RelicCatalog.entries().stream().filter(e -> RelicCatalog.isLegacy(e.id())).count());
        for (var pair : PAIRS.entrySet()) {
            var old = RelicCatalog.require(pair.getKey());
            var next = RelicCatalog.require(pair.getValue());
            assertTrue(RelicCatalog.isLegacy(old.id()));
            assertFalse(RelicCatalog.isLegacy(next.id()));
            assertEquals(old.id(), old.recovery());
            boolean spalledRc = next.id().contains("reinforced_concrete");
            assertEquals(spalledRc ? "concrete_rubble" : "steel_scrap", next.recovery());
            assertEquals(old.hardness(), next.hardness());
            double expectedMass = switch (next.id()) {
                case "exposed_rebar_mesh" -> 0.45;
                case "corroded_rebar_mesh" -> 0.4;
                case "spalled_reinforced_concrete_mesh" -> 0.75;
                case "severely_spalled_reinforced_concrete_mesh" -> 0.5;
                default -> old.massKg();
            };
            assertEquals(expectedMass, next.massKg());
            assertEquals(old.material(), next.material());
        }
    }

    private static final Map<String, String> SURFACE_TEXTURES = Map.ofEntries(
            Map.entry("lightly_spalled_reinforced_concrete_mesh", "cracked_reinforced_concrete"),
            Map.entry("spalled_reinforced_concrete_mesh", "cracked_reinforced_concrete"),
            Map.entry("severely_spalled_reinforced_concrete_mesh", "cracked_reinforced_concrete"),
            Map.entry("lightly_broken_concrete", "cracked_concrete"),
            Map.entry("broken_concrete", "cracked_concrete"),
            Map.entry("severely_broken_concrete", "cracked_concrete"),
            Map.entry("lightly_broken_hollow_concrete", "cracked_concrete"),
            Map.entry("broken_hollow_concrete", "cracked_concrete"),
            Map.entry("severely_broken_hollow_concrete", "cracked_concrete"),
            Map.entry("lightly_spalled_brickwork", "cracked_brickwork"),
            Map.entry("spalled_brickwork", "cracked_brickwork"),
            Map.entry("severely_spalled_brickwork", "cracked_brickwork"));

    @Test
    void everyDirectionalFaceMatchesTheCompleteExposedBoundary() throws Exception {
        var reference = json("catalog/directional-ruin-geometry.json");
        assertEquals(17, reference.size());
        for (var entry : reference.entrySet()) for (String facing : new String[]{"north","south","east","west","up","down"}) {
            var spec = entry.getValue().getAsJsonObject();
            var occupied = new int[16][16][16];
            int index = 0;
            for (var value : spec.getAsJsonArray("boxes")) {
                var b = value.getAsJsonArray();
                for (int x=b.get(0).getAsInt();x<b.get(3).getAsInt();x++)
                    for (int y=b.get(1).getAsInt();y<b.get(4).getAsInt();y++)
                        for (int z=b.get(2).getAsInt();z<b.get(5).getAsInt();z++) {
                            int[] p = switch (facing) {
                                case "east" -> new int[]{15-z,y,x};
                                case "south" -> new int[]{15-x,y,15-z};
                                case "west" -> new int[]{z,y,15-x};
                                case "up" -> new int[]{x,15-z,y};
                                case "down" -> new int[]{x,z,15-y};
                                default -> new int[]{x,y,z};
                            };
                            if (occupied[p[0]][p[1]][p[2]] == 0)
                                occupied[p[0]][p[1]][p[2]] = index < spec.get("concrete_boxes").getAsInt() ? 1 : 2;
                        }
                index++;
            }
            // 裸格子は自身の材、RCだけが別の鉄筋材を使う。剥落系12種は外殻残り面(plane∈{0,16})へ#surfaceを割当てる。
            boolean rc = entry.getKey().contains("reinforced_concrete");
            String surface = SURFACE_TEXTURES.get(entry.getKey());
            var expected = new java.util.HashMap<String,String>();
            String[] names = {"west","east","down","up","north","south"};
            for (int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++) {
                int value=occupied[x][y][z];if(value==0)continue;
                int[] p={x,y,z};
                for(int side=0;side<6;side++) {
                    int axis=side/2,sign=side%2==0?-1:1,u=(axis+1)%3,v=(axis+2)%3;
                    int q=p[axis]+sign;
                    int[] neighbor=p.clone();neighbor[axis]=q;
                    if(q>=0&&q<16&&occupied[neighbor[0]][neighbor[1]][neighbor[2]]!=0)continue;
                    int plane=p[axis]+(sign>0?1:0);
                    String tex=rc&&value==2?"#rebar":(surface!=null&&(plane==0||plane==16)?"#surface":"#all");
                    expected.put(names[side]+":"+plane+":"+p[u]+":"+p[v], tex);
                }
            }
            String path="assets/ashen_frontier/models/block/"+entry.getKey()+(facing.equals("north")?"":"_"+facing)+".json";
            var original=json(path);
            var textures=original.getAsJsonObject("textures");
            if (surface != null) {
                assertEquals("ashen_frontier:block/" + surface, textures.get("surface").getAsString(), path);
            } else {
                assertFalse(textures.has("surface"), path + " must not define #surface");
            }
            assertTrue(boundaryMatches(original,expected),path);
            assertTrue(original.getAsJsonArray("elements").size()<=spec.get("quad_bound").getAsInt(),path);
            if (facing.equals("north")) {
                var missing=original.deepCopy();
                var faces=missing.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
                faces.remove(faces.keySet().iterator().next());
                assertFalse(boundaryMatches(missing,expected),"必要面1枚の削除を見逃す");
                var duplicate=original.deepCopy();
                duplicate.getAsJsonArray("elements").add(duplicate.getAsJsonArray("elements").get(0).deepCopy());
                assertFalse(boundaryMatches(duplicate,expected),"共面の重複を見逃す");
                var shifted=original.deepCopy();
                var box=shifted.getAsJsonArray("elements").get(0).getAsJsonObject();
                box.getAsJsonArray("from").set(0,new com.google.gson.JsonPrimitive(box.getAsJsonArray("from").get(0).getAsDouble()+1));
                box.getAsJsonArray("to").set(0,new com.google.gson.JsonPrimitive(box.getAsJsonArray("to").get(0).getAsDouble()+1));
                assertFalse(boundaryMatches(shifted,expected),"1/16ずれを見逃す");
                var internal=original.deepCopy();
                var element=internal.getAsJsonArray("elements").get(0).getAsJsonObject().deepCopy();
                String name=element.getAsJsonObject("faces").keySet().iterator().next();
                int axis=name.equals("west")||name.equals("east")?0:name.equals("down")||name.equals("up")?1:2;
                int delta=name.equals("east")||name.equals("up")||name.equals("south")?-1:1;
                for(String corner:new String[]{"from","to"})element.getAsJsonArray(corner).set(axis,
                        new com.google.gson.JsonPrimitive(element.getAsJsonArray(corner).get(axis).getAsDouble()+delta));
                internal.getAsJsonArray("elements").add(element);
                assertFalse(boundaryMatches(internal,expected),"内部面の追加を見逃す");
            }
        }
    }

    @Test
    void carvedStairsAndSlabsMatchExposedBoundaryAndMonotonicVolume() throws Exception {
        var reference = json("catalog/directional-ruin-geometry.json");
        String[][] stages = {
                {"lightly_spalled_reinforced_concrete_mesh", "lightly_spalled_reinforced_concrete"},
                {"spalled_reinforced_concrete_mesh", "spalled_reinforced_concrete"},
                {"severely_spalled_reinforced_concrete_mesh", "severely_spalled_reinforced_concrete"},
                {"lightly_broken_concrete", "lightly_broken_concrete"},
                {"broken_concrete", "broken_concrete"},
                {"severely_broken_concrete", "severely_broken_concrete"},
                {"lightly_spalled_brickwork", "lightly_spalled_brickwork"},
                {"spalled_brickwork", "spalled_brickwork"},
                {"severely_spalled_brickwork", "severely_spalled_brickwork"},
                {"rotten_timber", "rotten_timber"}
        };
        String[] parts = {"slab_bottom", "slab_top", "stair_straight", "stair_inner", "stair_outer"};
        String[] names = {"west", "east", "down", "up", "north", "south"};
        var volumes = new java.util.HashMap<String, Integer>();
        int checkedModels = 0;
        for (String[] stage : stages) {
            String baseId = stage[0], prefix = stage[1];
            var spec = reference.getAsJsonObject(baseId);
            var boxes = spec.getAsJsonArray("boxes");
            boolean hasRebar = boxes.size() > spec.get("concrete_boxes").getAsInt();
            String surface = SURFACE_TEXTURES.get(baseId);

            // 二重ハーフは既存フルブロックの上向き欠損モデル <base>_up を参照する
            var slabState = json("assets/ashen_frontier/blockstates/" + prefix + "_slab.json").getAsJsonObject("variants");
            assertEquals("ashen_frontier:block/" + baseId + "_up",
                    slabState.getAsJsonObject("type=double").get("model").getAsString(), prefix + "_slab double");

            for (String part : parts) {
                int[][][] occupied = new int[16][16][16];
                int volume = 0;
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        int d = Math.min(boxes.get((z / 4) * 4 + (x / 4)).getAsJsonArray().get(2).getAsInt(), 6);
                        int yMin, yMax, rebarMin, rebarMax;
                        if (part.equals("slab_bottom")) {
                            yMin = 0; yMax = 8 - d; rebarMin = 0; rebarMax = 5;
                        } else if (part.equals("slab_top")) {
                            yMin = 8 + d; yMax = 16; rebarMin = 11; rebarMax = 16;
                        } else {
                            boolean upper = switch (part) {
                                case "stair_straight" -> x >= 8;
                                case "stair_inner" -> x >= 8 || z >= 8;
                                default -> x >= 8 && z >= 8;
                            };
                            yMin = 0; yMax = (upper ? 16 : 8) - d;
                            rebarMin = 0; rebarMax = upper ? 13 : 5;
                        }
                        for (int y = yMin; y < yMax; y++) {
                            occupied[x][y][z] = 1;
                            volume++;
                        }
                        if (hasRebar) {
                            for (int y = rebarMin; y < rebarMax; y++) {
                                if (occupied[x][y][z] == 0 && inRebarLattice(x, y, z)) {
                                    occupied[x][y][z] = 2;
                                    volume++;
                                }
                            }
                        }
                    }
                }
                volumes.put(prefix + ":" + part, volume);

                var expected = new java.util.HashMap<String, String>();
                for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                    int value = occupied[x][y][z];
                    if (value == 0) continue;
                    int[] p = {x, y, z};
                    for (int side = 0; side < 6; side++) {
                        int axis = side / 2, sign = side % 2 == 0 ? -1 : 1, u = (axis + 1) % 3, v = (axis + 2) % 3;
                        int q = p[axis] + sign;
                        int[] neighbor = p.clone();
                        neighbor[axis] = q;
                        if (q >= 0 && q < 16 && occupied[neighbor[0]][neighbor[1]][neighbor[2]] != 0) continue;
                        int plane = p[axis] + (sign > 0 ? 1 : 0);
                        String tex = value == 2 ? "#rebar" : (surface != null && (plane == 0 || plane == 16) ? "#surface" : "#all");
                        expected.put(names[side] + ":" + plane + ":" + p[u] + ":" + p[v], tex);
                    }
                }

                String modelName = switch (part) {
                    case "slab_bottom" -> prefix + "_slab";
                    case "slab_top" -> prefix + "_slab_top";
                    case "stair_straight" -> prefix + "_stairs";
                    case "stair_inner" -> prefix + "_stairs_inner";
                    default -> prefix + "_stairs_outer";
                };
                String path = "assets/ashen_frontier/models/block/" + modelName + ".json";
                var model = json(path);
                assertEquals("minecraft:cutout", model.get("render_type").getAsString(), path);
                var textures = model.getAsJsonObject("textures");
                assertEquals("ashen_frontier:block/" + baseId, textures.get("all").getAsString(), path);
                if (surface != null) {
                    assertEquals("ashen_frontier:block/" + surface, textures.get("surface").getAsString(), path);
                } else {
                    assertFalse(textures.has("surface"), path + " must not define #surface");
                }
                if (hasRebar) {
                    assertEquals("ashen_frontier:block/" + (baseId.startsWith("severely_") ? "corroded_rebar_mesh" : "exposed_rebar_mesh"),
                            textures.get("rebar").getAsString(), path);
                } else {
                    assertFalse(textures.has("rebar"), path + " must not define #rebar");
                }
                assertTrue(boundaryMatches(model, expected), path);
                checkedModels++;
            }
        }
        assertEquals(50, checkedModels);
        for (String[] family : new String[][]{
                {"lightly_spalled_reinforced_concrete", "spalled_reinforced_concrete", "severely_spalled_reinforced_concrete"},
                {"lightly_broken_concrete", "broken_concrete", "severely_broken_concrete"},
                {"lightly_spalled_brickwork", "spalled_brickwork", "severely_spalled_brickwork"}}) {
            for (String part : parts) {
                int vl = volumes.get(family[0] + ":" + part);
                int vm = volumes.get(family[1] + ":" + part);
                int vs = volumes.get(family[2] + ":" + part);
                assertTrue(vl > vm && vm > vs, family[0] + " " + part + ": " + vl + "/" + vm + "/" + vs);
            }
        }
    }

    private static boolean inRebarLattice(int x, int y, int z) {
        int count = (((x >= 3 && x < 5) || (x >= 11 && x < 13)) ? 1 : 0)
                + (((y >= 3 && y < 5) || (y >= 11 && y < 13)) ? 1 : 0)
                + (((z >= 3 && z < 5) || (z >= 11 && z < 13)) ? 1 : 0);
        return count >= 2;
    }

    private boolean boundaryMatches(JsonObject model, Map<String,String> expected) {
        var actual=new java.util.HashMap<String,String>();
        for(var value:model.getAsJsonArray("elements")) {
            var element=value.getAsJsonObject();var low=element.getAsJsonArray("from");var high=element.getAsJsonArray("to");
            int[] b=new int[6];
            for(int i=0;i<3;i++) {
                double min=low.get(i).getAsDouble(),max=high.get(i).getAsDouble();
                if(min!=Math.rint(min)||max!=Math.rint(max)||min<0||max>16||min>max)return false;
                b[i]=(int)min;b[i+3]=(int)max;
            }
            var faces=element.getAsJsonObject("faces");
            if(faces.size()!=1)return false;
            for(var face:faces.entrySet()) {
                String name=face.getKey();
                int axis=name.equals("west")||name.equals("east")?0:name.equals("down")||name.equals("up")?1:2;
                int u=(axis+1)%3,v=(axis+2)%3;
                if(b[axis]!=b[axis+3]||b[u]>=b[u+3]||b[v]>=b[v+3])return false;
                String texture=face.getValue().getAsJsonObject().get("texture").getAsString();
                for(int a=b[u];a<b[u+3];a++)for(int c=b[v];c<b[v+3];c++)
                    if(actual.put(name+":"+b[axis]+":"+a+":"+c,texture)!=null)return false;
            }
        }
        return expected.equals(actual);
    }

    private static int voxelVolume(JsonObject spec) {
        boolean[][][] occupied = new boolean[16][16][16];
        for (var value : spec.getAsJsonArray("boxes")) {
            var b = value.getAsJsonArray();
            for (int x = b.get(0).getAsInt(); x < b.get(3).getAsInt(); x++)
                for (int y = b.get(1).getAsInt(); y < b.get(4).getAsInt(); y++)
                    for (int z = b.get(2).getAsInt(); z < b.get(5).getAsInt(); z++)
                        occupied[x][y][z] = true;
        }
        int volume = 0;
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++)
                    if (occupied[x][y][z]) volume++;
        return volume;
    }

    private JsonObject json(String path) throws Exception {
        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/" + path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
