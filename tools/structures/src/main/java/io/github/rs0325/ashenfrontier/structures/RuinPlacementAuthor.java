package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import io.github.rs0325.ashenfrontier.world.FixedTerrain;
import io.github.rs0325.ashenfrontier.world.MapVersion;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import io.github.rs0325.ashenfrontier.world.structure.RuinProtection;
import io.github.rs0325.ashenfrontier.world.structure.RuinEntrance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** 版固定の実列と確定保護を照合し、既存施設索引へ一般棟を一度だけ合成する制作処理。 */
final class RuinPlacementAuthor {
    private static final int[] MIN = {0,12,32,24,80,24,24,96};
    private static final int[] MAX = {0,36,96,80,160,64,80,192};
    private record Window(String id, int region, int[] bounds, int max_buildings) {}
    private record Plot(Window window, int cluster, int x, int z, int width, int depth) {}
    private final List<Window> windows;
    private final List<net.minecraft.world.phys.AABB> boxes = new ArrayList<>();
    private final Set<Long> underground = new HashSet<>();
    private final FixedTerrain terrain;
    private final JsonObject protection;
    private final JsonObject report = new JsonObject();
    private final List<Plot> plots = new ArrayList<>();
    private final List<FacilityManifest> selected = new ArrayList<>();

    private static long key(int x, int z) { return ((long)x << 32) ^ (z & 0xffffffffL); }
    private static int[] ints(com.google.gson.JsonElement value) {
        var a=value.getAsJsonArray();int[] result=new int[a.size()];
        for(int i=0;i<result.length;i++)result[i]=a.get(i).getAsInt();return result;
    }
    private static void json(Path p, Object value) throws IOException {
        Files.createDirectories(p.getParent());Files.writeString(p,StructureConverter.JSON.toJson(value)+"\n");
    }
    private boolean nearWindow(int x, int z) {
        return windows.stream().anyMatch(w -> x>=w.bounds[0]-20 && x<w.bounds[2]+20 && z>=w.bounds[1]-20 && z<w.bounds[3]+20);
    }
    private RuinPlacementAuthor(Path root, JsonObject config, List<Window> windows) throws IOException {
        this.windows=windows;
        terrain=new FixedTerrain(new MapVersion("earth_002",1,config.get("terrain_manifest_sha256").getAsString()));
        var resources=root.resolve("../../../modules/world/src/main/resources/data/ashen_frontier").normalize();
        protection=JsonParser.parseString(Files.readString(resources.resolve("structures/earth_002/protection.json"))).getAsJsonObject();
        boxes.addAll(RuinProtection.read(protection));
        try(var reader=new JsonReader(Files.newBufferedReader(resources.resolve("fixed_map/earth_002/underground.json")))) {
            reader.beginObject();
            while(reader.hasNext()) {
                String field=reader.nextName();
                if(!field.equals("d4")&&!field.equals("d5")){reader.skipValue();continue;}
                reader.beginObject();
                while(reader.hasNext()) {
                    if(!reader.nextName().equals("columns")){reader.skipValue();continue;}
                    reader.beginArray();
                    while(reader.hasNext()) {
                        int x=0,z=0;reader.beginObject();
                        while(reader.hasNext())switch(reader.nextName()){case "x"->x=reader.nextInt();case "z"->z=reader.nextInt();default->reader.skipValue();}
                        reader.endObject();if(nearWindow(x,z))underground.add(key(x,z));
                    }
                    reader.endArray();
                }
                reader.endObject();
            }
            reader.endObject();
        }
        var index=JsonParser.parseString(Files.readString(resources.resolve("fixed_map/earth_002/index.json"))).getAsJsonObject();
        for(var route:index.getAsJsonArray("walkways"))for(var point:route.getAsJsonObject().getAsJsonArray("points_x_z_y")) {
            var a=point.getAsJsonArray();int x=a.get(0).getAsInt(),z=a.get(1).getAsInt();
            if(nearWindow(x,z))for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)underground.add(key(x+dx,z+dz));
        }
        report.addProperty("terrain_manifest_sha256",config.get("terrain_manifest_sha256").getAsString());
        report.addProperty("protection_source","data/ashen_frontier/structures/earth_002/protection.json (objectsを変更せず保持)");
        report.addProperty("protection_contract","確定（ユーザー承認2026-12-01、Aで進める）");
        report.addProperty("underground_exclusion","D4/D5実施工列・歩行列の水平12Bを全高度で保留する保守的な候補除外。実保護を縮小しない。");
    }
    private static double gap(Plot a, Plot b) {
        int dx=Math.max(0,Math.max(a.x-b.x-b.width,b.x-a.x-a.width));
        int dz=Math.max(0,Math.max(a.z-b.z-b.depth,b.z-a.z-a.depth));return Math.hypot(dx,dz);
    }
    private String blocked(Window w, int cluster, int x,int z,int width,int depth,int[] floor) {
        int[] b=w.bounds;
        if(x<b[0]||z<b[1]||x+width>b[2]||z+depth>b[3])return "window";
        var plot=new Plot(w,cluster,x,z,width,depth);
        double nearest=Double.POSITIVE_INFINITY;
        for(var prior:plots) {
            double distance=gap(plot,prior);
            if(prior.window.region==w.region) {
                boolean otherCluster=w.region==1 && (prior.cluster!=cluster || prior.window!=w);
                if(distance<(otherCluster?80:MIN[w.region]))return "spacing";
                if(prior.window==w&&!otherCluster)nearest=Math.min(nearest,distance);
            } else if(distance<MIN[w.region])return "spacing";
        }
        if(Double.isFinite(nearest)&&nearest>MAX[w.region])return "spacing";
        int low=999,high=-999;
        for(int dx:new int[]{0,width/2,width-1})for(int dz:new int[]{0,depth/2,depth-1}) {
            int h=terrain.column(x+dx,z+dz).surfaceY();low=Math.min(low,h);high=Math.max(high,h);
        }
        if(high-low>2)return "relief";
        for(int dx=0;dx<width;dx++)for(int dz=0;dz<depth;dz++) {
            if(terrain.map().region(x+dx,z+dz)!=w.region)return "region";
            if(terrain.map().landformId(x+dx,z+dz)==39||terrain.map().landformId(x+dx,z+dz)==53)return "glacier_or_snow_valley";
            var column=terrain.column(x+dx,z+dz);int y=column.surfaceY();
            low=Math.min(low,y);high=Math.max(high,y);if(high-low>2)return "relief";
            var surface=column.state(y);
            if(!surface.getFluidState().isEmpty()||surface.is(Blocks.POWDER_SNOW)||surface.is(Blocks.ICE)||surface.is(Blocks.PACKED_ICE)||surface.is(Blocks.BLUE_ICE))return "wet_or_ice";
        }
        if(RuinProtection.intersects(new net.minecraft.world.level.levelgen.structure.BoundingBox(x,high-2,z,x+width-1,high+16,z+depth-1),boxes))return "facility_or_reserved";
        for(int xx=x-12;xx<x+width+12;xx++)for(int zz=z-12;zz<z+depth+12;zz++)if(underground.contains(key(xx,zz)))return "d4_d5";
        for(int xx=x-16;xx<x+width+16;xx++)for(int zz=z-16;zz<z+depth+16;zz++) {
            var column=terrain.column(xx,zz);
            if(!column.state(column.surfaceY()+1).getFluidState().isEmpty()||!column.state(column.surfaceY()).getFluidState().isEmpty())return "water_margin";
        }
        floor[0]=high;return null;
    }
    private static FacilityManifest at(FacilityManifest source,String id,int x,int y,int z,Rotation rotation) {
        int[] b=source.pieces().getFirst().bounds();
        int ox=x,oz=z;
        switch(rotation){case CLOCKWISE_90->ox+=b[5];case CLOCKWISE_180->{ox+=b[3];oz+=b[5];}case COUNTERCLOCKWISE_90->oz+=b[3];default->{}}
        var raw=new FacilityManifest(1,id,new int[]{ox,y,oz},rotation.name(),"NONE",source.sourceOffset(),source.rights(),source.pieces(),List.of(),List.of(),List.of(),Map.of());
        return new FacilityManifest(1,id,raw.origin(),raw.rotation(),raw.mirror(),raw.sourceOffset(),raw.rights(),raw.pieces(),raw.protectedPaths(),raw.loot(),raw.decay(),raw.index());
    }
    private void choose(Map<String,FacilityManifest> templates) {
        var rng=new Random(1572026);var zones=new JsonArray();var buildings=new JsonArray();
        String[][] types={null,{"row_house","row_house","apartment","repair_shop"},{"farmhouse","barn","barn","greenhouse_annex"},
                {"mine_office","worker_dormitory","workshop"},{"mine_office","warehouse","row_house"},
                {"small_factory","warehouse","warehouse","mine_office"},{"warehouse","warehouse","row_house","mine_office"},{"cold_dormitory","cold_store"}};
        for(var w:windows) {
            var rejections=new java.util.TreeMap<String,Integer>();int target=w.max_buildings/2,placed=0;
            for(int ordinal=0;ordinal<target;ordinal++) {
                String type=types[w.region][ordinal%types[w.region].length];
                String damage=ordinal%2==0?"side_collapse":"roof_floor_break";
                var source=templates.get("ashen_frontier_world:ruins/"+type+"/"+damage);
                int[] bounds=source.pieces().getFirst().bounds();
                boolean accepted=false;int cluster=w.region==1?ordinal/5:0;
                for(int attempt=0;attempt<6000;attempt++) {
                    var rotation=Rotation.values()[rng.nextInt(4)];
                    boolean swap=rotation==Rotation.CLOCKWISE_90||rotation==Rotation.COUNTERCLOCKWISE_90;
                    int width=bounds[swap?5:3]+1,depth=bounds[swap?3:5]+1;
                    int x,z;
                    var anchors=plots.stream().filter(p->p.window==w&&p.cluster==cluster).toList();
                    if(anchors.isEmpty()) {x=w.bounds[0]+rng.nextInt(w.bounds[2]-w.bounds[0]-width);z=w.bounds[1]+rng.nextInt(w.bounds[3]-w.bounds[1]-depth);}
                    else {var anchor=anchors.get(rng.nextInt(anchors.size()));double angle=rng.nextDouble()*Math.PI*2;
                        double radius=MIN[w.region]+Math.max(width,depth)+rng.nextDouble()*(MAX[w.region]-MIN[w.region]);
                        x=anchor.x+(int)Math.round(Math.cos(angle)*radius);z=anchor.z+(int)Math.round(Math.sin(angle)*radius);}
                    int[] floor={0};String reason=blocked(w,cluster,x,z,width,depth,floor);
                    if(reason!=null){rejections.merge(reason,1,Integer::sum);continue;}
                    var manifest=at(source,"ashen_frontier_world:ruins/"+w.id.toLowerCase(java.util.Locale.ROOT)+"/"+String.format(java.util.Locale.ROOT,"%03d",ordinal),x,floor[0]-2,z,rotation);
                    manifest.validate();selected.add(manifest);plots.add(new Plot(w,cluster,x,z,width,depth));
                    var row=new JsonObject();row.addProperty("id",manifest.id());row.addProperty("window",w.id);row.addProperty("region",w.region);
                    row.addProperty("type",type);row.addProperty("damage",damage);row.addProperty("rotation",rotation.name());row.addProperty("cluster",cluster);
                    row.add("bounds",StructureConverter.JSON.toJsonTree(new int[]{x,floor[0]-2,z,x+width-1,floor[0]+bounds[4]-2,z+depth-1}));
                    buildings.add(row);accepted=true;placed++;break;
                }
                if(!accepted)rejections.merge("unfilled_target",1,Integer::sum);
            }
            var zone=new JsonObject();zone.addProperty("id",w.id);zone.addProperty("region",w.region);zone.addProperty("approved_max",w.max_buildings);
            zone.addProperty("target",target);zone.addProperty("placed",placed);zone.add("excluded",StructureConverter.JSON.toJsonTree(rejections));zones.add(zone);
            System.out.println("R2_SELECTION window="+w.id+" placed="+placed+" target="+target+" excluded="+rejections);
        }
        for(int region=1;region<=7;region++){int id=region;if(plots.stream().noneMatch(p->p.window.region==id))throw new IllegalStateException("一般棟がない地域: "+region);}
        report.add("windows",zones);report.add("buildings",buildings);report.addProperty("standard_count",selected.size());
    }
    private boolean accessible(FacilityManifest manifest,RuinSourceWriter.Base base,RuinSourceWriter.Damage damage,List<String> facade,BlockPos local) {
        var cells=new HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        RuinSourceWriter.cells(base,damage,facade).forEach((p,s)->cells.put(manifest.transform(p),StructureInput.state(s).rotate(Rotation.valueOf(manifest.rotation()))));
        return RuinEntrance.accessible(manifest,local,p->cells.containsKey(p)?cells.get(p):terrain.column(p.getX(),p.getZ()).state(p.getY()));
    }
    static void write(Path configFile,HolderLookup.Provider registries) throws IOException {
        var root=configFile.toAbsolutePath().getParent();var config=JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();
        var out=root.resolve(config.get("output").getAsString()).normalize();
        if(Files.exists(out))throw new IllegalArgumentException("制作先は未作成にしてください: "+out);
        var raw=JsonParser.parseString(Files.readString(root.resolve(config.get("windows").getAsString()))).getAsJsonObject();
        var windows=new ArrayList<Window>();for(var w:raw.getAsJsonArray("zones"))windows.add(StructureConverter.JSON.fromJson(w,Window.class));
        var author=new RuinPlacementAuthor(root,config,windows);
        RuinSourceWriter.write(root.resolve("authoring.json"),out.resolve("sources"),registries);
        var sources=List.of(StructureConverter.JSON.fromJson(Files.readString(out.resolve("sources/templates.json")),FacilityManifest[].class));
        var lookup=new HashMap<String,FacilityManifest>();for(var s:sources)lookup.put(s.id(),s);
        author.choose(lookup);
        var plan=StructureConverter.JSON.fromJson(Files.readString(root.resolve("authoring.json")),RuinSourceWriter.Plan.class);
        var entryFailures=new ArrayList<String>();
        for(int i=0;i<author.selected.size();i++) {
            var row=author.report.getAsJsonArray("buildings").get(i).getAsJsonObject();String type=row.get("type").getAsString();
            var base=plan.bases().stream().filter(b->b.id().equals(type)).findFirst().orElseThrow();
            var manifest=author.selected.get(i);
            var damage=base.damages().stream().filter(d->d.id().equals(row.get("damage").getAsString())).findFirst().orElseThrow();
            var part=JsonParser.parseString(Files.readString(root.resolve("upstream/lostcities/"+base.part()))).getAsJsonObject();
            var facade=new ArrayList<String>();for(var line:part.getAsJsonArray("slices").get(2).getAsJsonArray())facade.add(line.getAsString());
            var local=new BlockPos(base.entrance()[0],3,base.entrance()[1]);
            row.add("entrance_local",StructureConverter.JSON.toJsonTree(new int[]{local.getX(),local.getY(),local.getZ()}));
            if(!author.accessible(manifest,base,damage,facade,local)) {
                var old=Rotation.valueOf(manifest.rotation());
                var opposite=switch(old){case NONE->Rotation.CLOCKWISE_180;case CLOCKWISE_180->Rotation.NONE;case CLOCKWISE_90->Rotation.COUNTERCLOCKWISE_90;case COUNTERCLOCKWISE_90->Rotation.CLOCKWISE_90;};
                int[] b=ints(row.get("bounds"));
                var source=lookup.get("ashen_frontier_world:ruins/"+type+"/"+damage.id());
                var candidate=at(source,manifest.id(),b[0],b[1],b[2],opposite);
                if(author.accessible(candidate,base,damage,facade,local)) {
                    row.addProperty("entrance_previous_rotation",manifest.rotation());row.addProperty("rotation",opposite.name());
                    author.selected.set(i,candidate);
                } else {
                    boolean found=false;
                    if(base.width()==base.depth())for(var rotation:Rotation.values()) {
                        var replacement=at(source,manifest.id(),b[0],b[1],b[2],rotation);
                        if(!author.accessible(replacement,base,damage,facade,local))continue;
                        row.addProperty("entrance_previous_rotation",manifest.rotation());row.addProperty("rotation",rotation.name());
                        author.selected.set(i,replacement);found=true;break;
                    }
                    if(!found)entryFailures.add(manifest.id());
                }
            }
        }
        json(out.resolve("entrance-audit.json"),author.report);
        if(!entryFailures.isEmpty())throw new IllegalStateException("入口の支持面差/頭上が不適合: "+entryFailures);
        var resourceRoot=root.resolve("../../../modules/world/src/main/resources").normalize();
        var majors=List.of(StructureConverter.JSON.fromJson(Files.readString(resourceRoot.resolve("data/ashen_frontier/structures/earth_002/index.json")),FacilityManifest[].class));
        var combined=new ArrayList<>(majors.stream().filter(m->!FacilityPlacement.isRuin(m)).toList());combined.addAll(author.selected);
        new FacilityPlacement(combined);
        var index=out.resolve("data/ashen_frontier/structures/earth_002/index.json");json(index,combined);
        var hashes=author.protection.getAsJsonObject("templates_sha256");
        var used=author.selected.stream().flatMap(m->m.pieces().stream()).map(FacilityManifest.Piece::template).collect(java.util.stream.Collectors.toSet());
        for(String key:new ArrayList<>(hashes.keySet()))if(key.startsWith("ashen_frontier_world/structure/ruins/"))hashes.remove(key);
        for(var m:sources)for(var piece:m.pieces()) {
            if(!used.contains(piece.template()))continue;
            var id=net.minecraft.resources.ResourceLocation.parse(piece.template());
            var relative=Path.of("data",id.getNamespace(),"structure",id.getPath()+".nbt");
            var source=out.resolve("sources/converted/"+m.id().substring(m.id().indexOf(":ruins/")+7)).resolve(relative);
            var target=out.resolve(relative);Files.createDirectories(target.getParent());Files.copy(source,target);
            hashes.addProperty(relative.subpath(1,relative.getNameCount()).toString().replace('\\','/'),RegionInput.hash(target));
        }
        author.protection.addProperty("structures_index_sha256",RegionInput.hash(index));
        json(out.resolve("data/ashen_frontier/structures/earth_002/protection.json"),author.protection);
        author.report.addProperty("structures_index_sha256",RegionInput.hash(index));
        json(out.resolve("data/ashen_frontier/structures/earth_002/ruins-report.json"),author.report);
        System.out.println("R2_PRODUCTION ruins="+author.selected.size()+" majors="+(combined.size()-author.selected.size()));
    }
}
