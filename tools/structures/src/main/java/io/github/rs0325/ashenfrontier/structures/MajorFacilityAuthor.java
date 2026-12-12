package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.world.FixedTerrain;
import io.github.rs0325.ashenfrontier.world.MapVersion;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 承認済み素材を標準NBTへ制作し、#58の検査・分割へ渡す開発専用入口。 */
public final class MajorFacilityAuthor {
    private static final String NS = "ashen_frontier:";
    private static final Set<String> PRESERVED = java.util.stream.Stream.concat(NatureCatalog.entries().stream()
            .filter(e->Set.of("ore","coal","oil","ice").contains(e.kind()))
            .map(e->NS+e.id()),java.util.stream.Stream.of("minecraft:ice","minecraft:packed_ice","minecraft:blue_ice"))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    private final Path source, output;
    private final FixedTerrain terrain;
    private final HolderLookup.Provider registries;
    private final JsonObject protection = new JsonObject();
    private final JsonArray records = new JsonArray();
    private final List<FacilityManifest> manifests = new ArrayList<>();
    private final Map<BlockPos,BlockState> preview = new HashMap<>();
    private final List<double[]> materialApproaches = new ArrayList<>();
    private final Map<BlockPos,String> looseMaterials = new LinkedHashMap<>();

    private record Walk(int x, int z, int y) {}
    private record Plot(int x, int y, int z, int width, int depth, List<BlockPos> path) {}

    private static BlockState state(String id) { return StructureInput.state(id.contains(":") ? id : NS + id); }
    private static void json(Path path, Object value) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, StructureConverter.JSON.toJson(value) + "\n", StandardCharsets.UTF_8);
    }

    private MajorFacilityAuthor(Path plan, HolderLookup.Provider registries) throws IOException {
        source = plan.toAbsolutePath().getParent();
        var config = JsonParser.parseString(Files.readString(plan)).getAsJsonObject();
        output = source.resolve(config.get("output").getAsString()).normalize();
        if (Files.exists(output)) throw new IllegalArgumentException("制作先は未作成にしてください: " + output);
        this.registries = registries;
        terrain = new FixedTerrain(new MapVersion("earth_002", 1, config.get("terrain_manifest_sha256").getAsString()));
        protection.addProperty("format", 1);
        protection.addProperty("map_version", "earth_002");
        protection.addProperty("terrain_manifest_sha256", config.get("terrain_manifest_sha256").getAsString());
        protection.add("objects", records);
        protection.add("existing_protection",StructureConverter.JSON.toJsonTree(List.of(
                "ashen_frontier:fixed_map/earth_002/index.json", "ashen_frontier:fixed_map/earth_002/underground.json")));
        for(var bed:List.of(new int[]{-6680,-6676,-8198,-8194,83},new int[]{-5416,-5408,-8184,-8176,101})) {
            var row=new JsonObject();row.addProperty("id",bed[4]==83?"cultivation_initial16":"cultivation_future64");
            row.addProperty("owner",bed[4]==83?"#60":"#59");row.addProperty("horizontal_margin_B",32);
            row.add("bounds",StructureConverter.JSON.toJsonTree(new int[]{bed[0],bed[4]-1,bed[2],bed[1]-1,bed[4]+4,bed[3]-1}));records.add(row);
        }
        var water=JsonParser.parseString(Files.readString(source.resolve("../../fixed-map/input/earth_002/water_layout.json"))).getAsJsonObject();
        var stock=new JsonObject();stock.addProperty("id","spawn_shared_stock_handoff");stock.addProperty("owner","#60");
        stock.addProperty("horizontal_margin_B",32);stock.add("initial_stock",water.get("initial_stock").deepCopy());
        stock.add("bounds",StructureConverter.JSON.toJsonTree(new int[]{-6674,83,-8194,-6673,87,-8193}));records.add(stock);
        var reserve=new JsonObject();reserve.addProperty("id","cultivation_reserved_land");reserve.addProperty("owner","#111");
        reserve.addProperty("state","予備地を保護。繁殖保全区の具体配置は未承認");
        reserve.addProperty("vertical_scope","all");
        reserve.add("outline_xz",water.getAsJsonObject("beds").get("reserve_outline").deepCopy());records.add(reserve);
        var intake=new JsonObject();intake.addProperty("id","aquifer_a1_natural_contact");intake.addProperty("owner","#123");
        intake.addProperty("horizontal_margin_B",16);
        intake.add("bounds",StructureConverter.JSON.toJsonTree(new int[]{-6462,70,-8176,-6459,74,-8170}));
        intake.add("intake_xyz",StructureConverter.JSON.toJsonTree(new int[]{-6460,71,-8175}));
        intake.add("standing_xyz",StructureConverter.JSON.toJsonTree(new int[]{-6461,71,-8175}));records.add(intake);
    }

    /**
     * planの相対パスはその親から解決し、標準NBT・#58の変換結果・保護目録を未作成の出力先へ書く。
     * 登録完了後のレジストリを渡す。予約/通行/権利に適合しない入力はIllegalArgumentExceptionで停止する。
     */
    public static void write(Path plan, HolderLookup.Provider registries) throws IOException {
        var author = new MajorFacilityAuthor(plan, registries);
        var config = JsonParser.parseString(Files.readString(plan)).getAsJsonObject();
        var failures=new ArrayList<String>();
        for (var value : config.getAsJsonArray("sites")) {
            try { author.site(value.getAsJsonObject()); }
            catch (IllegalArgumentException e) { failures.add(e.getMessage()); }
        }
        if(!failures.isEmpty())throw new IllegalArgumentException(String.join(" / ",failures));
        new FacilityPlacement(author.manifests);
        json(author.output.resolve("work/geometry-input.json"),author.protection);
        author.resourceAccess();
        var index=author.output.resolve("data/ashen_frontier/structures/earth_002/index.json");
        json(index, author.manifests);
        author.protection.addProperty("structures_index_sha256",RegionInput.hash(index));
        var hashes=new java.util.TreeMap<String,String>();
        try(var files=Files.walk(author.output.resolve("data/ashen_frontier/structure"))) {
            for(var file:files.filter(Files::isRegularFile).toList())hashes.put(author.output.resolve("data").relativize(file).toString().replace('\\','/'),RegionInput.hash(file));
        }
        author.protection.add("templates_sha256",StructureConverter.JSON.toJsonTree(hashes));
        json(author.output.resolve("data/ashen_frontier/structures/earth_002/protection.json"), author.protection);
    }

    private void resourceAccess() throws IOException {
        var input=JsonParser.parseString(Files.readString(source.resolve("initial-deposits.json"))).getAsJsonObject();
        var pending=new LinkedHashMap<BlockPos,String>();
        for(var value:input.getAsJsonArray("proposal")) {
            var row=value.getAsJsonObject();
            for(var item:row.getAsJsonArray("cells_xyz")) {
                var p=item.getAsJsonArray();pending.put(new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt()),row.get("block_id").getAsString());
            }
        }
        var removed=new HashSet<BlockPos>();
        var gathering=miningRays(new LinkedHashMap<>(looseMaterials),removed);
        protection.add("gathering_access",gathering);
        protection.add("resource_access",miningRays(pending,removed));
    }

    private JsonArray miningRays(Map<BlockPos,String> pending,Set<BlockPos> removed) {
        var checks=new JsonArray();
        while(!pending.isEmpty()) {
            boolean progress=false;
            var entries=new ArrayList<>(pending.entrySet());
            for(var entry:entries) {
                var at=entry.getKey();
                if(!preview.get(at).equals(state(entry.getValue())))throw new IllegalArgumentException("材料の制作セルが不一致: "+at);
                var check=ray(at,removed,materialApproaches);
                if(check==null)continue;
                checks.add(check);removed.add(at);pending.remove(at);progress=true;
            }
            if(!progress)throw new IllegalArgumentException("承認済み材料へ採取rayが届きません: "+pending.keySet());
        }
        return checks;
    }

    private JsonObject ray(BlockPos at,Set<BlockPos> removed,List<double[]> approaches) {
        for(var w:approaches)for(double ox:new double[]{.35,1,1.65})for(double oz:new double[]{.35,1,1.65}) {
            double x=w[0]+ox,z=w[1]+oz;
            if(Math.hypot(Math.max(0,Math.max(at.getX()-x,x-at.getX()-1)),Math.max(0,Math.max(at.getZ()-z,z-at.getZ()-1)))>4.25||Math.abs(w[2]+1-at.getY())>5)continue;
            var feet=standingHeight(x,z,w[2]+1,removed);
            if(feet==null)continue;
            var eye=new Vec3(x,feet+1.62,z);
            for(var box:preview.get(at).getShape(EmptyBlockGetter.INSTANCE,at).toAabbs()) {
                var end=new Vec3(
                        Math.clamp(eye.x-at.getX(),box.minX+.0001,box.maxX-.0001)+at.getX(),
                        Math.clamp(eye.y-at.getY(),box.minY+.0001,box.maxY-.0001)+at.getY(),
                        Math.clamp(eye.z-at.getZ(),box.minZ+.0001,box.maxZ-.0001)+at.getZ());
                var targets=new ArrayList<Vec3>();targets.add(end);
                for(double tx:new double[]{.25,.5,.75})for(double tz:new double[]{.25,.5,.75})
                    targets.add(new Vec3(at.getX()+box.minX+(box.maxX-box.minX)*tx,at.getY()+box.maxY-.0001,at.getZ()+box.minZ+(box.maxZ-box.minZ)*tz));
                for(var aim:targets) {
                    if(eye.distanceTo(aim)>4.25||!clearRay(eye,at,removed,aim))continue;
                    var check=new JsonObject();check.add("xyz",StructureConverter.JSON.toJsonTree(new int[]{at.getX(),at.getY(),at.getZ()}));
                    check.add("standing_x_z_support_y",StructureConverter.JSON.toJsonTree(new double[]{w[0],w[1],feet-1}));check.add("eye_xyz",StructureConverter.JSON.toJsonTree(new double[]{eye.x,eye.y,eye.z}));
                    check.addProperty("block",net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(preview.get(at).getBlock()).toString());
                    check.add("aim_xyz",StructureConverter.JSON.toJsonTree(new double[]{aim.x,aim.y,aim.z}));
                    return check;
                }
            }
        }
        return null;
    }

    private Double standingHeight(double x,double z,double preferred,Set<BlockPos> removed) {
        var shapes=new ArrayList<VoxelShape>();
        var heights=new java.util.TreeSet<Double>(Comparator.<Double>comparingDouble(y->Math.abs(y-preferred)).thenComparingDouble(y->y));
        for(int bx=(int)Math.floor(x-.3);bx<=Math.floor(x+.3);bx++)for(int bz=(int)Math.floor(z-.3);bz<=Math.floor(z+.3);bz++) {
            var column=terrain.column(bx,bz);
            for(int y=(int)Math.floor(preferred)-2;y<=Math.ceil(preferred+2);y++) {
                var p=new BlockPos(bx,y,bz);
                if(removed.contains(p))continue;
                var shape=preview.getOrDefault(p,column.state(y)).getCollisionShape(EmptyBlockGetter.INSTANCE,p).move(bx,y,bz);
                shapes.add(shape);
                for(var box:shape.toAabbs())if(Math.abs(box.maxY-preferred)<=.500001)heights.add(box.maxY);
            }
        }
        var solid=Shapes.or(Shapes.empty(),shapes.toArray(VoxelShape[]::new));
        for(double feet:heights) {
            var body=Shapes.create(new AABB(x-.3,feet+.00001,z-.3,x+.3,feet+1.8,z+.3));
            var sole=Shapes.create(new AABB(x-.3,feet-.00001,z-.3,x+.3,feet,z+.3));
            if(!Shapes.joinIsNotEmpty(body,solid,BooleanOp.AND)
                    &&!Shapes.joinIsNotEmpty(sole,solid,BooleanOp.ONLY_FIRST))return feet;
        }
        return null;
    }

    private boolean clearRay(Vec3 eye,BlockPos target,Set<BlockPos> removed,Vec3 end) {
        for(int x=(int)Math.floor(Math.min(eye.x,end.x));x<=Math.floor(Math.max(eye.x,end.x));x++)
            for(int z=(int)Math.floor(Math.min(eye.z,end.z));z<=Math.floor(Math.max(eye.z,end.z));z++) {
                var column=terrain.column(x,z);
                for(int y=(int)Math.floor(Math.min(eye.y,end.y));y<=Math.floor(Math.max(eye.y,end.y));y++) {
                    var pos=new BlockPos(x,y,z);
                    if(pos.equals(target)||removed.contains(pos))continue;
                    if(preview.getOrDefault(pos,column.state(y)).getShape(EmptyBlockGetter.INSTANCE,pos).clip(eye,end,pos)!=null)return false;
                }
            }
        return true;
    }

    private final class Site {
        final String id;
        final int x0, z0, width, depth;
        final Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
        final Map<BlockPos, CompoundTag> tags = new HashMap<>();
        final Set<Long> occupied = new HashSet<>();
        final Set<BlockPos> retained = new HashSet<>();
        final List<Walk> walks = new ArrayList<>();
        final List<double[]> gatheringApproaches = new ArrayList<>();
        final List<double[]> existingWalks = new ArrayList<>();
        final Map<Long, Double> road = new HashMap<>();
        final Map<BlockPos,Double> ramps = new HashMap<>();
        final int[][] ground;
        final boolean[][] wet;
        final Map<Integer, Map<BlockPos,BlockPos>> connections = new HashMap<>();
        final Map<Long, FixedTerrain.Column> original = new HashMap<>();
        final List<int[]> paths = new ArrayList<>();
        final List<double[]> walkPoints = new ArrayList<>();
        final List<FacilityManifest.Loot> loot = new ArrayList<>();
        final JsonArray parts = new JsonArray();
        Plot supplyPlot;

        Site(JsonObject definition) throws IOException {
            id = definition.get("id").getAsString();
            var bounds = definition.getAsJsonArray("bounds");
            x0 = bounds.get(0).getAsInt(); z0 = bounds.get(1).getAsInt();
            width = bounds.get(2).getAsInt() - x0; depth = bounds.get(3).getAsInt() - z0;
            ground = new int[depth][width]; wet = new boolean[depth][width];
            for(int z=0;z<depth;z++)for(int x=0;x<width;x++) {
                var column=terrain.column(x0+x,z0+z);
                original.put(key(x0+x,z0+z),column);
                ground[z][x]=Math.min(column.surfaceY(),column.topY());
                wet[z][x]=!column.state(column.topY()).getFluidState().isEmpty();
            }
            var infra = JsonParser.parseString(Files.readString(source.resolve("../../fixed-map/input/earth_002/infrastructure.json"))).getAsJsonObject();
            for (var item : infra.getAsJsonArray("walkways")) {
                var row = item.getAsJsonObject();
                for (var point : row.getAsJsonArray("points")) {
                    var p = point.getAsJsonArray();
                    int x = p.get(0).getAsInt(), z = p.get(1).getAsInt();
                    double y = p.get(2).getAsDouble();
                    if(!row.get("kind").getAsString().equals("surface"))continue;
                    if(inside(x,z,2,2))for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++)road.put(key(x+dx,z+dz),y);
                    if (inside(x,z,2,2) && y == Math.rint(y)) walks.add(new Walk(x,z,(int)y));
                }
            }
            var compiled = JsonParser.parseString(Files.readString(source.resolve("../../../modules/world/src/main/resources/data/ashen_frontier/fixed_map/earth_002/index.json"))).getAsJsonObject();
            for(var item:compiled.getAsJsonArray("walkways"))for(var value:item.getAsJsonObject().getAsJsonArray("points_x_z_y")) {
                var p=value.getAsJsonArray();int x=p.get(0).getAsInt(),z=p.get(1).getAsInt();double y=p.get(2).getAsDouble();
                if(!inside(x,z,2,2))continue;
                existingWalks.add(new double[]{x,z,y});
                if(item.getAsJsonObject().get("kind").getAsString().equals("surface"))gatheringApproaches.add(new double[]{x,z,y});
                for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++)for(int yy=(int)Math.floor(y);yy<(int)Math.ceil(y+3);yy++)retained.add(new BlockPos(x+dx,yy,z+dz));
            }
            walks.sort(Comparator.comparingInt(Walk::x).thenComparingInt(Walk::z).thenComparingInt(Walk::y));
        }

        boolean inside(int x, int z, int w, int d) { return x >= x0 && z >= z0 && x+w <= x0+width && z+d <= z0+depth; }
        long key(int x,int z) { return ((long)x << 32) ^ (z & 0xffffffffL); }
        int ground(int x,int z) {
            return ground[z-z0][x-x0];
        }
        boolean open(int x,int z,int y) {
            if (!inside(x,z,2,2)) return false;
            for (int dz=0;dz<2;dz++) for(int dx=0;dx<2;dx++) {
                if (occupied.contains(key(x+dx,z+dz))) return false;
                var roadY=road.get(key(x+dx,z+dz));
                if(roadY!=null && roadY!=y)return false;
                if (Math.abs(ground(x+dx,z+dz)-y)>6 || wet[z+dz-z0][x+dx-x0]) return false;
            }
            return true;
        }
        List<BlockPos> connect(int x,int z,int y) {
            var start=new BlockPos(x,y,z);
            var previous=connections.computeIfAbsent(y,at-> {
                var links=new HashMap<BlockPos,BlockPos>();var queue=new ArrayDeque<BlockPos>();
                for(var p:walks)if(p.y==y && open(p.x,p.z,y)) {
                    var pos=new BlockPos(p.x,y,p.z);links.put(pos,pos);queue.addLast(pos);
                }
                while(!queue.isEmpty()) {
                    var p=queue.removeFirst();
                    for(var delta:new int[][]{{1,0},{0,1},{-1,0},{0,-1}}) {
                        var n=p.offset(delta[0],0,delta[1]);
                        if(!links.containsKey(n)&&open(n.getX(),n.getZ(),y)){links.put(n,p);queue.addLast(n);}
                    }
                }
                return links;
            });
            if(!previous.containsKey(start))return List.of();
            var path=new ArrayList<BlockPos>();var p=start;
            while(!previous.get(p).equals(p)){path.add(p);p=previous.get(p);}path.add(p);
            java.util.Collections.reverse(path);return path;
        }
        Plot fit(int w,int d,boolean station) {
            Plot best=null;double score=Double.POSITIVE_INFINITY;
            for(var walk:walks) for(int dz=-d-4;dz<=4;dz+=2) for(int dx=-w-4;dx<=4;dx+=2) {
                int x=walk.x+dx,z=walk.z+dz,y=walk.y;
                if(!inside(x,z,w,d))continue;
                boolean valid=true;
                for(int zz=z;valid&&zz<z+d;zz++) for(int xx=x;xx<x+w;xx++) {
                    if(occupied.contains(key(xx,zz))||!station&&road.containsKey(key(xx,zz))||Math.abs(ground(xx,zz)-y)>6||wet[zz-z0][xx-x0]) {valid=false;break;}
                }
                if(!valid)continue;
                for(var door:new int[][]{{x+w/2,z-2},{x+w/2,z+d},{x-2,z+d/2},{x+w,z+d/2}}) {
                    var path=connect(door[0],door[1],y);
                    if(path.isEmpty())continue;
                    double cost=path.size()+Math.hypot(x+w*.5-(x0+width*.5),z+d*.5-(z0+depth*.5))*.05;
                    if(cost<score){score=cost;best=new Plot(x,y,z,w,d,path);}
                }
            }
            if(best==null)throw new IllegalArgumentException(id+": 予約内で平坦面と既存踏面へ接続できません "+w+"x"+d);
            return best;
        }

        void put(int x,int y,int z,String block) {
            boolean connection=id.equals("spawn")&&x>=-6690&&x<=-6677&&z>=-8229&&z<-8212&&y>=81&&y<=87;
            if(!inside(x,z,1,1)&&!connection)throw new IllegalArgumentException(id+": 予約外 "+x+","+z);
            var pos=new BlockPos(x,y,z);
            if(retained.contains(pos))return;
            var before=original.computeIfAbsent(key(x,z),k->terrain.column(x,z)).state(y);
            if(!before.getFluidState().isEmpty())throw new IllegalArgumentException(id+": 水柱へ干渉 "+pos);
            if(PRESERVED.contains(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(before.getBlock()).toString()))
                throw new IllegalArgumentException(id+": 鉱床/氷の保護対象へ干渉 "+pos);
            cells.put(pos,state(block));
        }
        void floor(Plot p,int height) {
            connections.clear();
            for(int z=0;z<p.depth;z++)for(int x=0;x<p.width;x++) {
                int wx=p.x+x,wz=p.z+z;
                for(int y=Math.min(p.y,ground(wx,wz));y<=p.y;y++)put(wx,y,wz,"concrete_floor");
                for(int y=p.y+1;y<=p.y+height;y++)put(wx,y,wz,"minecraft:air");
                occupied.add(key(wx,wz));
            }
        }

        void entrance(Plot p) {
            var start=p.path.getLast();
            int x=start.getX(),z=start.getZ();
            int ix=Math.clamp(x,p.x,p.x+p.width-2),iz=Math.clamp(z,p.z,p.z+p.depth-2);
            for(int zz=Math.min(z,iz);zz<=Math.max(z,iz)+1;zz++) for(int xx=Math.min(x,ix);xx<=Math.max(x,ix)+1;xx++) {
                put(xx,p.y,zz,"concrete_floor");
                for(int y=1;y<=3;y++)put(xx,p.y+y,zz,"minecraft:air");
            }
            for(var at:p.path) for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++) {
                int wx=at.getX()+dx,wz=at.getZ()+dz;
                double h=ramps.getOrDefault(at,(double)p.y);int floor=(int)Math.ceil(h);
                for(int y=Math.min(floor,ground(wx,wz));y<floor;y++)put(wx,y,wz,"concrete_floor");
                put(wx,floor,wz,h==Math.rint(h)?"concrete_floor":"weathered_concrete_slab[type=bottom]");
                for(int y=floor+1;y<Math.ceil(h+3);y++)put(wx,y,wz,"minecraft:air");
                paths.add(new int[]{wx,floor+1,wz,wx,(int)Math.ceil(h+3)-1,wz});
                road.put(key(wx,wz),h);
            }
            for(var at:p.path) {
                double h=ramps.getOrDefault(at,(double)p.y);
                if(h==Math.rint(h))walks.add(new Walk(at.getX(),at.getZ(),(int)h));
                walkPoints.add(new double[]{at.getX(),at.getZ(),h});
                gatheringApproaches.add(new double[]{at.getX(),at.getZ(),h});
            }
            connections.clear();
        }
    }

    private void site(JsonObject definition) throws IOException {
        var site=new Site(definition);
        for(var value:definition.getAsJsonArray("parts")) {
            var part=value.getAsJsonObject();
            int w=part.get("width").getAsInt(),d=part.get("depth").getAsInt();
            String kind=part.get("kind").getAsString();
            Plot plot;
            if(kind.equals("greenhouse")) {
                var path=site.connect(-5406,-8176,100);
                if(path.isEmpty())throw new IllegalArgumentException("P2から既存踏面への接続がありません");
                if(path.size()<12)throw new IllegalArgumentException("P2取付けの斜路長不足");
                for(int i=0;i<path.size();i++)site.ramps.put(path.get(i),i<path.size()-8?100.:i<path.size()-4?100.5:101.);
                plot=new Plot(-5418,101,-8186,12,12,path);
            } else if(part.get("source").getAsString().equals("station_underground")) {
                plot = vaultApproach(site);
            } else plot=site.fit(w,d,part.get("source").getAsString().startsWith("station_"));
            switch(kind) {
                case "lostcities" -> lostCities(site,plot,part.get("source").getAsString());
                case "kenney" -> kenney(site,plot,part.get("source").getAsString(),part.get("height").getAsInt());
                case "greenhouse" -> greenhouse(site,plot);
                case "salt_pan" -> saltPan(site,plot);
                case "ship_cradle" -> shipCradle(site,plot);
                default -> throw new IllegalArgumentException("未対応の制作部品 "+kind);
            }
            site.entrance(plot);
            if(site.supplyPlot==null && kind.equals("lostcities")&&!part.get("source").getAsString().equals("radiotower")) site.supplyPlot=plot;
            var record=new JsonObject();record.addProperty("source",part.get("source").getAsString());
            record.add("origin",StructureConverter.JSON.toJsonTree(new int[]{plot.x,plot.y,plot.z}));site.parts.add(record);
        }
        if(site.id.equals("spawn")) { initialBed(site); shelter(site); }
        if(definition.has("retain_terrain"))for(var value:definition.getAsJsonArray("retain_terrain")) {
            var box=value.getAsJsonArray();
            for(int x=box.get(0).getAsInt();x<=box.get(3).getAsInt();x++)for(int y=box.get(1).getAsInt();y<=box.get(4).getAsInt();y++)for(int z=box.get(2).getAsInt();z<=box.get(5).getAsInt();z++) {
                var p=new BlockPos(x,y,z);var block=site.cells.get(p);
                if(block!=null) {
                    if(site.paths.stream().anyMatch(b->p.getX()==b[0]&&p.getZ()==b[2]&&p.getY()>=b[1]&&p.getY()<=b[4]))throw new IllegalArgumentException("残す岩が取付け路へ干渉: "+p);
                    site.cells.remove(p);
                }
            }
        }
        if(definition.has("wall_returns"))for(var value:definition.getAsJsonArray("wall_returns")) {
            var box=value.getAsJsonArray();
            for(int x=box.get(0).getAsInt();x<=box.get(3).getAsInt();x++)for(int y=box.get(1).getAsInt();y<=box.get(4).getAsInt();y++)for(int z=box.get(2).getAsInt();z<=box.get(5).getAsInt();z++) {
                var p=new BlockPos(x,y,z);
                if(site.retained.contains(p)||site.paths.stream().anyMatch(b->p.getX()==b[0]&&p.getZ()==b[2]))
                    throw new IllegalArgumentException("壁の折返しが既存動線へ干渉: "+p);
                site.put(x,y,z,"weathered_reinforced_concrete");
            }
        }
        if(site.id.equals("coastal_industry")) quay(site);
        supplies(site,site.supplyPlot);
        if(site.id.equals("spawn")){initialGathering(site,definition.getAsJsonArray("initial_gathering"));materialExposures(site);}
        writeSite(site);
    }

    private void supplies(Site site,Plot plot) {
        var items=new ArrayList<>(List.of("minecraft:chest","minecraft:chest","minecraft:oak_sign"));
        items.addAll(switch(site.id) {
            case "spawn" -> List.of("damaged_medical_cabinet","damaged_control_panel");
            case "agriculture" -> List.of("damaged_greenhouse_frame","damaged_hand_pump");
            case "mining" -> List.of("damaged_furnace","damaged_rail_controller");
            case "arid" -> List.of("damaged_control_panel");
            case "industry" -> List.of("damaged_thermal_generator","damaged_chemical_storage");
            case "coastal_industry" -> List.of("damaged_hand_pump","damaged_distillation_column");
            case "cold_north" -> List.of("damaged_archive_terminal");
            default -> throw new IllegalArgumentException("未承認施設 "+site.id);
        });
        var doors=site.walks.stream().filter(p->p.y==plot.y).map(p->new BlockPos(p.x,p.y,p.z)).toList();
        var sources=new ArrayList<>(doors);sources.addAll(plot.path);
        var placed=new ArrayList<BlockPos>();
        int count=0;
        outer: for(var door:sources) for(var delta:new int[][]{{2,0},{-1,0},{0,2},{0,-1}}) {
            int x=door.getX()+delta[0],z=door.getZ()+delta[1],y=plot.y+1;
            var pos=new BlockPos(x,y,z);
            if(!site.inside(x,z,1,1)||site.retained.contains(pos)||site.road.containsKey(site.key(x,z)))continue;
            if(site.paths.stream().anyMatch(b->x==b[0]&&z==b[2]))continue;
            if(placed.stream().anyMatch(p->p.distManhattan(pos)<2))continue;
            site.put(x,plot.y,z,"concrete_floor");site.put(x,y,z,items.get(count));
            site.put(x,y+1,z,"minecraft:air");
            if(count<2)site.loot.add(new FacilityManifest.Loot(new int[]{x,y,z},count==0?NS+"buildings/major/supplies":NS+"buildings/guaranteed/major_documents"));
            if(count==2) {
                var text=new ListTag();
                String ja=switch(site.id){case "spawn"->"初期都市";case "agriculture"->"農業施設";case "mining"->"鉱業施設";case "arid"->"塩田・太陽光";case "industry"->"工業施設";case "coastal_industry"->"港湾・造船";case "cold_north"->"北方観測所";default->throw new IllegalArgumentException();};
                String en=switch(site.id){case "spawn"->"Initial City";case "agriculture"->"Farm Works";case "mining"->"Mining Works";case "arid"->"Salt / Solar";case "industry"->"Industry";case "coastal_industry"->"Harbor / Yard";case "cold_north"->"Observatory";default->throw new IllegalArgumentException();};
                for(var label:List.of(ja,en,"非稼働 / Ruins","資料 / Archives")) {
                    var line=new JsonObject();line.addProperty("text",label);text.add(StringTag.valueOf(line.toString()));
                }
                var front=new CompoundTag();front.put("messages",text);
                var tag=new CompoundTag();tag.put("front_text",front);site.tags.put(pos,tag);
            }
            placed.add(pos);
            if(++count==items.size())break outer;
        }
        if(count!=items.size())throw new IllegalArgumentException(site.id+": 通行を塞がない資料/設備の置場がありません "+count+"/"+items.size());
    }

    private void materialExposures(Site site) throws IOException {
        var input=JsonParser.parseString(Files.readString(source.resolve("initial-deposits.json"))).getAsJsonObject();
        var placements=new JsonArray();
        for(var value:input.getAsJsonArray("proposal")) {
            var row=value.getAsJsonObject();
            for(var item:row.getAsJsonArray("cells_xyz")) {
                var p=item.getAsJsonArray();var at=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());
                String original=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(site.original.get(site.key(at.getX(),at.getZ())).state(at.getY()).getBlock()).toString();
                if(!Set.of(NS+"fertile_soil",NS+"poor_soil",NS+"degraded_soil").contains(original)||site.retained.contains(at)||site.cells.containsKey(at))
                    throw new IllegalArgumentException("材料露出が既存表土/保護へ適合しません: "+at);
                site.put(at.getX(),at.getY(),at.getZ(),row.get("block_id").getAsString());
                var record=new JsonObject();record.add("xyz",item.deepCopy());record.addProperty("block",row.get("block_id").getAsString());placements.add(record);
            }
        }
        var record=new JsonObject();record.addProperty("id","spawn_material_exposures");record.addProperty("owner","#59");
        record.addProperty("horizontal_margin_B",32);record.add("placements",placements);records.add(record);
    }

    private void initialGathering(Site site,JsonArray input) {
        for(var value:input) {
            var row=value.getAsJsonObject();
            var points=row.has("positions")?row.getAsJsonArray("positions"):row.getAsJsonArray("placements");
            for(var entry:points) {
                var p=row.has("positions")?entry.getAsJsonArray():entry.getAsJsonObject().getAsJsonArray("xyz");
                var at=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());
                if(site.retained.contains(at)||site.cells.containsKey(at)||!site.original.get(site.key(at.getX(),at.getZ())).state(at.getY()).isAir())
                    throw new IllegalArgumentException("既存採取物が保護/制作セルへ干渉: "+at);
                String block=row.has("positions")?row.get("block").getAsString():entry.getAsJsonObject().get("block").getAsString();
                site.put(at.getX(),at.getY(),at.getZ(),block);
            }
            records.add(row.deepCopy());
        }
    }

    private Plot vaultApproach(Site site) {
        int[][] controls={{-6580,-13832},{-6598,-13832},{-6598,-13850},{-6587,-13850},
                {-6587,-13845},{-6568,-13845},{-6568,-13850},{-6552,-13850},{-6552,-13831},
                {-6558,-13831},{-6558,-13812},{-6575,-13812},{-6575,-13818},{-6593,-13818},
                {-6593,-13812},{-6606,-13812},{-6606,-13826},{-6588,-13826},{-6588,-13838},
                {-6578,-13838},{-6578,-13822}};
        var line=new ArrayList<BlockPos>();
        var turns=new HashSet<Integer>();
        for(int i=1;i<controls.length;i++) {
            int x=controls[i-1][0],z=controls[i-1][1];
            int dx=Integer.signum(controls[i][0]-x),dz=Integer.signum(controls[i][1]-z);
            if(dx!=0&&dz!=0)throw new IllegalArgumentException("保管庫接続線は直交歩行で制作します");
            while(x!=controls[i][0]||z!=controls[i][1]){line.add(new BlockPos(x,0,z));x+=dx;z+=dz;}
            turns.add(line.size());
        }
        line.add(new BlockPos(controls[controls.length-1][0],0,controls[controls.length-1][1]));
        var floors=new LinkedHashMap<Long,List<Double>>();
        double y=143;int last=0;
        for(int i=0;i<line.size();i++) {
            final int index=i;
            if(y>123&&i-last>=4&&turns.stream().noneMatch(t->Math.abs(t-index)<=2)){y-=.5;last=i;}
            var p=line.get(i);
            site.walkPoints.add(new double[]{p.getX(),p.getZ(),y});
            if(y==Math.rint(y))site.walks.add(new Walk(p.getX(),p.getZ(),(int)y));
            for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++) {
                var column=floors.computeIfAbsent(site.key(p.getX()+dx,p.getZ()+dz),key->new ArrayList<>());
                int same=-1;
                for(int n=0;n<column.size();n++)if(Math.abs(column.get(n)-y)<3){same=n;break;}
                if(same<0)column.add(y);else column.set(same,Math.max(column.get(same),y));
            }
        }
        if(y!=123)throw new IllegalArgumentException("保管庫の斜路長が不足しています");
        for(var entry:floors.entrySet()) for(double h:entry.getValue()) {
            int x=(int)(entry.getKey()>>32),z=(int)(long)entry.getKey();
            int floor=(int)Math.ceil(h);
            site.put(x,floor,z,h==Math.rint(h)?"concrete_floor":"weathered_concrete_slab[type=bottom]");
            for(int yy=floor+1;yy<Math.ceil(h+4);yy++)site.put(x,yy,z,"minecraft:air");
            site.paths.add(new int[]{x,floor+1,z,x,(int)Math.ceil(h+3)-1,z});
        }
        for(int z=-13828;z<-13818;z++)for(int x=-6576;x<-6566;x++)
            if(site.ground(x,z)-129<12)throw new IllegalArgumentException("北方保管庫の覆い不足 "+x+","+z);
        var record=new JsonObject();record.addProperty("id","cold_vault_approach");
        record.addProperty("length_B",line.size()-1);record.addProperty("support_start_y",143);record.addProperty("support_end_y",123);
        records.add(record);
        return new Plot(-6576,123,-13828,10,10,List.of(new BlockPos(-6578,123,-13822)));
    }

    private void saltPan(Site site,Plot p) {
        site.floor(p,2);
        for(int z=0;z<p.depth;z++)for(int x=0;x<p.width;x++)
            if((x==0||z==0||x==p.width-1||z==p.depth-1)&&!(x>p.width/2&&z==0))
                site.put(p.x+x,p.y+1,p.z+z,"spalled_brickwork");
    }

    private void shipCradle(Site site,Plot p) {
        site.floor(p,6);
        for(int z:new int[]{0,p.depth/2,p.depth-1})for(int x=0;x<p.width;x++) {
            site.put(p.x+x,p.y+1,p.z+z,"weathered_steel_beam[axis=x]");
            if(x==0||x==p.width-1)for(int y=2;y<=4;y++)site.put(p.x+x,p.y+y,p.z+z,"pitted_steel_beam[axis=y]");
        }
    }

    private void quay(Site site) {
        for(int[] span:new int[][]{{-4042,-4035},{-4029,-4024},{-4014,-4007}})for(int x=span[0];x<=span[1];x++) {
            for(int z=site.z0+1;z<site.z0+site.depth-1;z++) {
                if(!site.wet[z-site.z0][x-site.x0]||site.wet[z-1-site.z0][x-site.x0])continue;
                if(site.ground(x,z-1)>66)continue;
                for(int dz=-1;dz<=0;dz++) {
                    site.put(x,64,z+dz,"concrete_floor");
                    site.put(x,65,z+dz,"minecraft:air");site.put(x,66,z+dz,"minecraft:air");
                }
                break;
            }
        }
    }

    private void greenhouse(Site site,Plot p) {
        site.floor(p,8);
        for(int z=0;z<12;z++)for(int x=0;x<12;x++) {
            if(x==0||z==0||x==11||z==11)for(int y=1;y<6;y++) {
                boolean frame=y==1 || x%4==0&&z%4==0;
                String glass=x==0||x==11?"clear_glass_window[facing=east]":"clear_glass_window[facing=north]";
                site.put(p.x+x,p.y+y,p.z+z,frame?"weathered_steel_beam":glass);
            }
            if(z==1||z==5||z==10) {
                int y=6+(5-Math.min(x,11-x))/3;
                site.put(p.x+x,p.y+y,p.z+z,"weathered_steel_beam[axis=x]");
            }
            if(x>=2&&x<10&&z>=2&&z<10)site.put(p.x+x,101,p.z+z,"fertile_soil");
        }
    }

    private void initialBed(Site site) {
        var p=new Plot(-6682,82,-8200,10,10,List.of());site.floor(p,6);
        for(int z=0;z<10;z++)for(int x=0;x<10;x++) {
            site.put(p.x+x,83,p.z+z,"concrete_floor");
            for(int y=1;y<=5;y++)if(x==0||x==9||z==0||z==9)site.put(p.x+x,82+y,p.z+z,"reinforced_concrete_wall");
            site.put(p.x+x,88,p.z+z,"reinforced_concrete_floor");
            if(x>=2&&x<6&&z>=2&&z<6)site.put(p.x+x,83,p.z+z,"fertile_soil");
        }
        for(int x=-6678;x<=-6677;x++)for(int y=84;y<=86;y++)site.put(x,y,-8200,"minecraft:air");
        var record=new JsonObject();record.addProperty("id","cultivation_p1");record.addProperty("connection_owner","#60");
        record.add("portal_x_y_z",StructureConverter.JSON.toJsonTree(new int[]{-6678,84,-8200}));
        record.addProperty("soil_y",83);record.addProperty("count",16);records.add(record);
    }

    private void shelter(Site site) throws IOException {
        var controls=JsonParser.parseString(Files.readString(source.resolve("../shelter/controls.json"))).getAsJsonObject();
        var routes=new JsonObject();
        // P1の16面・支持・開口を保持し、北側の通路を共有壁まで2B幅にする。
        for(int x=-6684;x<=-6668;x++)for(int z=-8211;z<=-8201;z++) {
            site.put(x,83,z,"concrete_floor");
            for(int y=84;y<=87;y++)site.put(x,y,z,x==-6684||x==-6668||z==-8211||z==-8201?"reinforced_concrete_wall":"minecraft:air");
            site.put(x,88,z,"reinforced_concrete_floor");
        }
        for(int x=-6678;x<=-6677;x++)for(int y=84;y<=86;y++)site.put(x,y,-8201,"minecraft:air");
        for(int x=-6681;x<=-6674;x++) {
            site.put(x,83,-8200,"concrete_floor");
            for(int y=84;y<=87;y++)site.put(x,y,-8200,"minecraft:air");
        }
        var cultivation=new ArrayList<double[]>();
        for(int x=-6676;x>=-6678;x--)cultivation.add(new double[]{x,-8205,83});
        for(int z=-8204;z<=-8200;z++)cultivation.add(new double[]{-6678,z,83});
        for(int x=-6677;x<=-6676;x++)cultivation.add(new double[]{x,-8200,83});
        for(int z=-8199;z<=-8194;z++)cultivation.add(new double[]{-6676,z,83});
        routes.add("cultivation_and_shared_water",StructureConverter.JSON.toJsonTree(cultivation));
        for(int x=-6681;x<=-6680;x++)for(int z=-8209;z<=-8205;z++)for(int y=84;y<=87;y++)site.put(x,y,z,"reinforced_concrete_wall");
        var entry=new ArrayList<double[]>();
        for(int z=-8205;z<=-8203;z++)entry.add(new double[]{-6676,z,83});
        for(int x=-6677;x>=-6683;x--)entry.add(new double[]{x,-8203,83});
        for(int z=-8204;z>=-8206;z--)entry.add(new double[]{-6683,z,83});
        routes.add("shelter_to_stairs",StructureConverter.JSON.toJsonTree(entry));
        var stairs=new ArrayList<double[]>();
        for(int xx=-6683;xx> -6686;xx--)stairs.add(new double[]{xx,-8206,83});
        int x=-6686,z=-8206,step=0;
        for(int lap=0;lap<6;lap++)for(var end:List.of(new int[]{-6694,-8206},new int[]{-6694,-8194},new int[]{-6686,-8194},new int[]{-6686,-8206})) {
            while(x!=end[0]||z!=end[1]) {
                stairs.add(new double[]{x,z,83+Math.floor(step/4.)*.5});
                x+=Integer.signum(end[0]-x);z+=Integer.signum(end[1]-z);step++;
            }
        }
        stairs.add(new double[]{x,z,113});
        for(var p:stairs)shelterTread(site,(int)p[0],(int)p[1],p[2]);
        // 地表の終端は既存の地面へ接続する。材料露出と既存施設のセルは避ける。
        routes.add("surface_stairs",StructureConverter.JSON.toJsonTree(stairs));
        var backup=new ArrayList<double[]>();
        for(int xx=-6678;xx>=-6685;xx--)backup.add(new double[]{xx,-8203,83});
        for(int zz=-8204;zz>=-8212;zz--)backup.add(new double[]{-6685,zz,83});
        for(int xx=-6686;xx>=-6689;xx--)backup.add(new double[]{xx,-8212,83});
        for(int zz=-8213;zz>=-8229;zz--)backup.add(new double[]{-6689,zz,83-Math.min(4,Math.ceil((-8212-zz)/4.))*.5});
        for(var p:backup)shelterTread(site,(int)p[0],(int)p[1],p[2]);
        for(var p:backup)if(p[1]>=-8212)for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)
            site.put((int)p[0]+dx,(int)Math.ceil(p[2]+3.5),(int)p[1]+dz,"reinforced_concrete_floor");
        for(var doorEntry:controls.getAsJsonArray("d5_airlock_doors_xyz")) {
            var dp=doorEntry.getAsJsonArray();
            int dx=dp.get(0).getAsInt(),dy=dp.get(1).getAsInt(),dz=dp.get(2).getAsInt();
            String hinge=dx==-6689?"left":"right";
            site.put(dx,dy,dz,"corroded_steel_door[facing=north,half=lower,hinge="+hinge+",open=false,powered=false]");
            site.put(dx,dy+1,dz,"corroded_steel_door[facing=north,half=upper,hinge="+hinge+",open=false,powered=false]");
            site.put(dx,dy+2,dz,"reinforced_concrete_wall");
        }
        for(var p:stairs)for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)
            site.put((int)p[0]+dx,(int)Math.ceil(p[2]+3.5),(int)p[1]+dz,"reinforced_concrete_floor");
        var passage=new HashSet<BlockPos>();
        for(var line:List.of(stairs,entry,backup,cultivation))for(var point:line) {
            int floor=(int)Math.ceil(point[2]);
            for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)for(int y=floor+1;y<=floor+3;y++)
                passage.add(new BlockPos((int)point[0]+dx,y,(int)point[1]+dz));
        }
        for(var point:stairs) {
            int floor=(int)Math.ceil(point[2]);
            for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var edge=new BlockPos((int)point[0]+dx,floor,(int)point[1]+dz).relative(direction);
                for(int y=floor+1;y<=floor+2;y++) {
                    var at=new BlockPos(edge.getX(),y,edge.getZ());
                    if(passage.contains(at) || y>=114&&at.getX()>=-6688&&at.getX()<=-6684&&at.getZ()>=-8206&&at.getZ()<=-8204)continue;
                    var block=site.cells.getOrDefault(at,site.original.computeIfAbsent(site.key(at.getX(),at.getZ()),k->terrain.column(at.getX(),at.getZ())).state(y));
                    if(block.isAir())site.put(at.getX(),y,at.getZ(),"reinforced_concrete_wall");
                }
            }
        }
        for(int i=0;i<stairs.size();i+=13)for(int next=i;next<Math.min(i+13,stairs.size());next++) {
            var point=stairs.get(next);int light=(int)Math.ceil(point[2])+3;
            if(!shelterLamp(site,new BlockPos((int)point[0],light,(int)point[1])))continue;
            break;
        }
        routes.add("d5_exit",StructureConverter.JSON.toJsonTree(backup));
        for(int xx=-6685;xx<=-6684;xx++)for(int zz=-8206;zz<=-8205;zz++)
            site.put(xx,86,zz,"reinforced_concrete_floor");
        for(int xx:new int[]{-6682,-6679,-6673,-6670}) {
            site.put(xx,84,-8210,"minecraft:white_bed[facing=south,part=foot]");
            site.put(xx,84,-8209,"minecraft:white_bed[facing=south,part=head]");
        }
        for(var p:List.of(new int[]{-6682,87,-8203},new int[]{-6670,87,-8203},new int[]{-6681,87,-8199},new int[]{-6674,87,-8192},
                new int[]{-6679,87,-8197},new int[]{-6677,87,-8195})) {
            boolean placed=false;
            for(int radius=0;radius<=2&&!placed;radius++)for(int dx=-radius;dx<=radius&&!placed;dx++)
                for(int dz=-radius;dz<=radius&&!placed;dz++) {
                    if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
                    placed=shelterLamp(site,new BlockPos(p[0]+dx,p[1],p[2]+dz));
                }
            if(!placed)throw new IllegalStateException("室内灯を既存の天井へ収められません");
        }
        var supplies=controls.getAsJsonArray("supplies_xyz");
        site.put(supplies.get(0).getAsInt(),supplies.get(1).getAsInt(),supplies.get(2).getAsInt(),"minecraft:chest[facing=south]");
        site.put(-6674,84,-8194,"minecraft:chest[facing=west]");
        site.put(-6669,84,-8203,"minecraft:chest[facing=west]");
        var docs=controls.getAsJsonArray("documents_xyz");
        site.put(docs.get(0).getAsInt(),docs.get(1).getAsInt(),docs.get(2).getAsInt(),"minecraft:oak_sign[rotation=8]");
        shelterSign(site,new BlockPos(docs.get(0).getAsInt(),docs.get(1).getAsInt(),docs.get(2).getAsInt()),
                List.of("資料 / Guide","右クリックで閲覧","Read: right click","階段 / D5 出口"));
        site.put(-6670,85,-8202,"minecraft:oak_wall_sign[facing=north]");
        shelterSign(site,new BlockPos(-6670,85,-8202),List.of("個人配布 / Supplies","未受領分のみ","Pending items only","水15kg・食50.8MJ"));
        site.put(-6674,85,-8194,"minecraft:oak_wall_sign[facing=west]");
        // 共有箱の看板を支える柱はP1の空き隅へ置き、16面には入れない。
        site.put(-6673,85,-8194,"reinforced_concrete_wall");
        shelterSign(site,new BlockPos(-6674,85,-8194),List.of("共有水 / Shared","有限336kg / finite","生活144・作業192","自動補充なし"));
        site.put(-6682,85,-8205,"minecraft:oak_wall_sign[facing=west]");
        shelterSign(site,new BlockPos(-6682,85,-8205),List.of("地表階段 / Surface","上へ / Go up","常設階段 / Stairs","F1"));
        site.put(-6685,85,-8201,"reinforced_concrete_wall");
        site.put(-6685,85,-8202,"minecraft:oak_wall_sign[facing=north]");
        shelterSign(site,new BlockPos(-6685,85,-8202),List.of("予備出口 / Backup","D5へ / To D5","北へ / North","淡水・鉱業への道"));
        site.put(-6676,85,-8202,"minecraft:oak_wall_sign[facing=north]");
        shelterSign(site,new BlockPos(-6676,85,-8202),List.of("栽培室 / Crops","16面 / 16 plots","共有水 / Shared","有限 / finite"));
        site.put(-6686,114,-8206,"minecraft:oak_sign[rotation=8]");
        shelterSign(site,new BlockPos(-6686,114,-8206),List.of("初期拠点 / Shelter","下へ / Downstairs","常設階段 / Stairs","D5側に予備出口"));
        var data=controls.deepCopy();data.add("routes_x_z_support_y",routes);
        json(output.resolve("data/ashen_frontier/structures/earth_002/shelter.json"),data);
        var record=new JsonObject();record.addProperty("id","shelter_initial");record.addProperty("owner","#60");
        record.addProperty("horizontal_margin_B",0);
        record.add("bounds",StructureConverter.JSON.toJsonTree(new int[]{-6695,81,-8229,-6668,118,-8191}));
        record.add("routes_x_z_support_y",routes);record.add("controls",controls);records.add(record);
    }

    private boolean shelterLamp(Site site,BlockPos at) {
        int light=at.getY();var roof=at.above();
        var block=site.cells.getOrDefault(at,site.original.computeIfAbsent(site.key(at.getX(),at.getZ()),k->terrain.column(at.getX(),at.getZ())).state(light));
        var support=site.cells.getOrDefault(roof,site.original.get(site.key(roof.getX(),roof.getZ())).state(roof.getY()));
        if(!block.isAir() || !support.isFaceSturdy(EmptyBlockGetter.INSTANCE,roof,net.minecraft.core.Direction.DOWN))return false;
        int open=0;
        for(var side:net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var beside=at.relative(side);
            var state=site.cells.getOrDefault(beside,site.original.computeIfAbsent(site.key(beside.getX(),beside.getZ()),
                    k->terrain.column(beside.getX(),beside.getZ())).state(light));
            if(state.getCollisionShape(EmptyBlockGetter.INSTANCE,beside).isEmpty())open++;
        }
        if(open<2)return false;
        double foot=Double.NEGATIVE_INFINITY;
        for(int y=light-4;y<light;y++) {
            var below=new BlockPos(at.getX(),y,at.getZ());
            var floor=site.cells.getOrDefault(below,site.original.get(site.key(at.getX(),at.getZ())).state(y));
            for(var box:floor.getCollisionShape(EmptyBlockGetter.INSTANCE,below).toAabbs())
                foot=Math.max(foot,y+box.maxY);
        }
        if(!Double.isFinite(foot)||light-foot<2)return false;
        site.put(at.getX(),light,at.getZ(),"minecraft:lantern[hanging=true]");
        return true;
    }

    private void shelterSign(Site site,BlockPos pos,List<String> text) {
        var tag=new CompoundTag();tag.putString("id","minecraft:sign");
        var front=new CompoundTag();var messages=new ListTag();
        for(var line:text)messages.add(StringTag.valueOf("{\"text\":"+StructureConverter.JSON.toJson(line)+"}"));
        front.put("messages",messages);tag.put("front_text",front);site.tags.put(pos,tag);
    }

    private void shelterTread(Site site,int x,int z,double h) {
        int y=(int)Math.ceil(h);
        for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++) {
            site.put(x+dx,y,z+dz,h==Math.rint(h)?"concrete_floor":"weathered_concrete_slab[type=bottom]");
            for(int air=y+1;air<=y+3;air++)site.put(x+dx,air,z+dz,"minecraft:air");
            site.paths.add(new int[]{x+dx,y+1,z+dz,x+dx,y+3,z+dz});
        }
    }

    private record Vertex(double x,double y,double z) {
        Vertex mix(Vertex b,double t){return new Vertex(x+(b.x-x)*t,y+(b.y-y)*t,z+(b.z-z)*t);}
        double distance(Vertex b){return Math.sqrt(Math.pow(x-b.x,2)+Math.pow(y-b.y,2)+Math.pow(z-b.z,2));}
    }
    private void kenney(Site site,Plot p,String name,int height) throws IOException {
        var lines=Files.readAllLines(source.resolve("sources/kenney/"+name+".obj"));
        var vertices=new ArrayList<Vertex>();var faces=new ArrayList<int[]>();
        for(var line:lines) {
            var words=line.strip().split("\\s+");
            if(words[0].equals("v"))vertices.add(new Vertex(Double.parseDouble(words[1]),Double.parseDouble(words[2]),Double.parseDouble(words[3])));
            if(words[0].equals("f")) {
                var face=new int[words.length-1];
                for(int i=1;i<words.length;i++)face[i-1]=Integer.parseInt(words[i].split("/")[0])-1;
                faces.add(face);
            }
        }
        double minX=vertices.stream().mapToDouble(Vertex::x).min().orElseThrow(),maxX=vertices.stream().mapToDouble(Vertex::x).max().orElseThrow();
        double minY=vertices.stream().mapToDouble(Vertex::y).min().orElseThrow(),maxY=vertices.stream().mapToDouble(Vertex::y).max().orElseThrow();
        double minZ=vertices.stream().mapToDouble(Vertex::z).min().orElseThrow(),maxZ=vertices.stream().mapToDouble(Vertex::z).max().orElseThrow();
        var scaled=vertices.stream().map(v->new Vertex((v.x-minX)/(maxX-minX)*(p.width-1),
                (v.y-minY)/(maxY-minY)*height,(v.z-minZ)/(maxZ-minZ)*(p.depth-1))).toList();
        site.floor(p,height+1);
        for(var face:faces)for(int n=1;n+1<face.length;n++) {
            var a=scaled.get(face[0]);var b=scaled.get(face[n]);var c=scaled.get(face[n+1]);
            int steps=Math.max(1,(int)Math.ceil(Math.max(a.distance(b),Math.max(b.distance(c),a.distance(c)))*3));
            for(int i=0;i<=steps;i++)for(int j=0;j<=steps-i;j++) {
                double t=(i+j)/(double)steps;
                var v=i+j==0?a:a.mix(b.mix(c,j/(double)(i+j)),t);
                int x=Math.clamp((int)Math.round(v.x),0,p.width-1),y=Math.clamp((int)Math.round(v.y),0,height),z=Math.clamp((int)Math.round(v.z),0,p.depth-1);
                if(x>p.width*3/4&&z<p.depth/3&&y>height/2)continue;
                String material=y==0?"concrete_floor":y>height*2/3?"weathered_reinforced_concrete":"weathered_brickwork";
                if(y>1&&y<5&&(x+z)%7>=2&&(x+z)%7<=4)material="clouded_glass_window";
                site.put(p.x+x,p.y+y,p.z+z,material);
            }
        }
    }

    private void lostCities(Site site,Plot p,String name) throws IOException {
        var raw=source.resolve("sources/lostcities/"+name+".json");
        var part=JsonParser.parseString(Files.readString(raw)).getAsJsonObject();
        var slices=part.getAsJsonArray("slices");
        site.floor(p,slices.size()+(name.equals("station_underground")?0:1));
        for(int y=0;y<slices.size();y++) for(int z=0;z<p.depth;z++)for(int x=0;x<p.width;x++) {
            var rows=slices.get(y).getAsJsonArray();
            char c=rows.get(z*rows.size()/p.depth).getAsString().charAt(x*part.get("xsize").getAsInt()/p.width);
            String block=switch(c) {
                case ' ','~' -> "minecraft:air";
                case '#','y' -> "weathered_reinforced_concrete";
                case 'a','S' -> "weathered_brickwork";
                case '@','w','g','h' -> "weathered_steel_beam";
                case 'Q',')','(' -> "clouded_glass_window";
                case '*','%',':','1','D','F','L','T','l','+','e','f' -> "concrete_wall";
                default -> throw new IllegalArgumentException("未対応の素材文字 "+name+":"+c);
            };
            site.put(p.x+x,p.y+y,p.z+z,y==0?"concrete_floor":block);
        }
        // 地上部の不足した屋根だけを補い、観測塔の上空は保持する。
        if(!name.equals("radiotower"))for(int z=0;z<p.depth;z++)for(int x=0;x<p.width;x++)
            if(x< p.width-3||z>3)site.put(p.x+x,p.y+slices.size(),p.z+z,"weathered_concrete_slab");
    }

    private void writeSite(Site site) throws IOException {
        preview.putAll(site.cells);
        if(site.id.equals("spawn"))for(var entry:site.cells.entrySet()) {
            String id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(entry.getValue().getBlock()).toString();
            if(Set.of(NS+"loose_pebble",NS+"loose_flint",NS+"fallen_branch",NS+"fiber_bundle",NS+"fallen_log").contains(id))looseMaterials.put(entry.getKey(),id);
        }
        if(site.id.equals("spawn"))materialApproaches.addAll(site.gatheringApproaches);
        int low=site.cells.keySet().stream().mapToInt(BlockPos::getY).min().orElseThrow();
        int high=site.cells.keySet().stream().mapToInt(BlockPos::getY).max().orElseThrow();
        int minX=site.x0;
        int minZ=Math.min(site.z0,site.cells.keySet().stream().mapToInt(BlockPos::getZ).min().orElseThrow());
        int maxX=site.x0+site.width-1;
        int maxZ=site.z0+site.depth-1;
        var origin=new BlockPos(minX,low,minZ);
        var cells=site.cells.entrySet().stream().map(e->new StructureInput.Cell(e.getKey().subtract(origin),e.getValue(),site.tags.get(e.getKey()))).toList();
        var work=output.resolve("work/"+site.id);Files.createDirectories(work);
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(maxX-minX+1,high-low+1,maxZ-minZ+1),cells),work.resolve("source.nbt"));
        json(work.resolve("cells.json"),site.cells.entrySet().stream().map(e->List.of(e.getKey().getX(),e.getKey().getY(),e.getKey().getZ(),BlockStateParser.serialize(e.getValue()))).toList());
        var palette=new LinkedHashMap<BlockState,Integer>();
        var before=new JsonArray();var heights=new JsonArray();
        int sourceLow=Math.min(low,site.retained.stream().mapToInt(BlockPos::getY).min().orElse(low))-4;
        int sourceHigh=Math.max(high,site.retained.stream().mapToInt(BlockPos::getY).max().orElse(high))+9;
        for(int z=minZ-4;z<=maxZ+4;z++)for(int x=minX-4;x<=maxX+4;x++) {
            var column=site.original.get(site.key(x,z));
            if(column==null)column=terrain.column(x,z);
            var runs=new ArrayList<Integer>();
            int from=sourceLow,last=-1;
            for(int y=sourceLow;y<=sourceHigh;y++) {
                var block=column.state(y);int at=palette.computeIfAbsent(block,key->palette.size());
                if(y>sourceLow&&at!=last){runs.add(from);runs.add(y-1);runs.add(last);from=y;}
                last=at;
            }
            runs.add(from);runs.add(sourceHigh);runs.add(last);
            var row=new JsonObject();row.addProperty("x",x);row.addProperty("z",z);row.add("runs",StructureConverter.JSON.toJsonTree(runs));before.add(row);
            heights.add(StructureConverter.JSON.toJsonTree(new int[]{x,z,Math.min(column.surfaceY(),column.topY())}));
        }
        var verification=new JsonObject();verification.add("columns",before);verification.add("ground",heights);
        verification.add("palette",StructureConverter.JSON.toJsonTree(palette.keySet().stream().map(BlockStateParser::serialize).toList()));
        var states=new java.util.LinkedHashSet<>(palette.keySet());states.addAll(site.cells.values());
        var shapes=new JsonObject();
        for(var block:states)shapes.add(BlockStateParser.serialize(block),StructureConverter.JSON.toJsonTree(
                block.getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).toAabbs().stream()
                .map(b->new double[]{b.minX,b.minY,b.minZ,b.maxX,b.maxY,b.maxZ}).toList()));
        verification.add("collision_shapes",shapes);
        verification.add("existing_walk_points",StructureConverter.JSON.toJsonTree(site.existingWalks));
        verification.add("retained",StructureConverter.JSON.toJsonTree(site.retained.stream().sorted(Comparator.<BlockPos>comparingInt(at->at.getX()).thenComparingInt(at->at.getZ()).thenComparingInt(at->at.getY()))
                .map(p->new int[]{p.getX(),p.getY(),p.getZ()}).toList()));
        json(work.resolve("before.json"),verification);
        var allowed=new HashSet<String>();
        cells.forEach(c->allowed.add(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(c.state().getBlock()).toString()));
        var rights=new FacilityManifest.Rights("McJtyMods contributors / Kenney / Ashen Frontier contributors",
                "https://github.com/McJtyMods/LostCities/tree/57714fc033958017276c77270e161488a2c47a52 ; https://kenney.nl/assets/city-kit-industrial", "MIT AND CC0-1.0",true,true,
                "同梱META-INF/licenses/major-facilitiesの著作権/許諾文/個別出典を保持。分棟/縮尺/建材/欠損/入口/屋根/基礎を改変。",null,null);
        var paths=site.paths.stream().map(b->new int[]{b[0]-origin.getX(),b[1]-low,b[2]-origin.getZ(),b[3]-origin.getX(),b[4]-low,b[5]-origin.getZ()}).toList();
        var config=new StructureConverter.Config("nbt","source.nbt","converted","minecraft:overworld",null,
                "earth_002",NS+"facilities/"+site.id,new int[]{origin.getX(),origin.getY(),origin.getZ()},"NONE","NONE",rights,Map.of(),allowed,paths,
                site.loot.stream().map(l->new FacilityManifest.Loot(new int[]{l.pos()[0]-origin.getX(),l.pos()[1]-low,l.pos()[2]-origin.getZ()},l.table())).toList(),List.of());
        json(work.resolve("convert.json"),config);
        var manifest=new StructureConverter(registries).convert(work.resolve("convert.json"));manifests.add(manifest);
        try(var files=Files.walk(work.resolve("converted/data"))) {
            for(var p:files.filter(Files::isRegularFile).toList()) {
                if(!p.toString().endsWith(".nbt"))continue;
                var target=output.resolve("data").resolve(work.resolve("converted/data").relativize(p));
                Files.createDirectories(target.getParent());Files.copy(p,target);
            }
        }
        var record=new JsonObject();record.addProperty("id",site.id);record.addProperty("owner","#59");
        record.add("reservation_xz",StructureConverter.JSON.toJsonTree(new int[]{site.x0,site.z0,site.x0+site.width,site.z0+site.depth}));
        record.addProperty("horizontal_margin_B",32);record.add("parts",site.parts);
        record.add("access_x_z_support_y",StructureConverter.JSON.toJsonTree(site.walkPoints));
        var columns=new ArrayList<int[]>();
        for(var p:site.cells.keySet().stream().sorted(Comparator.<BlockPos>comparingInt(at->at.getX()).thenComparingInt(at->at.getZ()).thenComparingInt(at->at.getY())).toList()) {
            // F1外の接続セルは#60の引継ぎ包絡で記録し、#59の32B余裕を外へ拡張しない。
            if(site.id.equals("spawn")&&!site.inside(p.getX(),p.getZ(),1,1))continue;
            var last=columns.isEmpty()?null:columns.getLast();
            if(last!=null&&last[0]==p.getX()&&last[1]==p.getZ()&&last[3]+1==p.getY())last[3]=p.getY();
            else columns.add(new int[]{p.getX(),p.getZ(),p.getY(),p.getY()});
        }
        record.add("columns",StructureConverter.JSON.toJsonTree(columns));records.add(record);
        System.getLogger(MajorFacilityAuthor.class.getName()).log(System.Logger.Level.INFO,"施設制作: "+site.id+" 実セル="+site.cells.size());
    }
}
