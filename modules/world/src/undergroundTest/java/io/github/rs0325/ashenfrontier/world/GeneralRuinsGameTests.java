package io.github.rs0325.ashenfrontier.world;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import io.github.rs0325.ashenfrontier.core.testing.ThreadCpuClock;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import io.github.rs0325.ashenfrontier.world.structure.RuinProtection;
import io.github.rs0325.ashenfrontier.world.structure.RuinEntrance;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.RegistryOps;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

@net.neoforged.neoforge.gametest.GameTestHolder("ashen_frontier_general_ruins")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class GeneralRuinsGameTests {
    private static final String ROOT="/data/ashen_frontier/structures/earth_002/";
    private static <T> T read(String path,Class<T> type) throws Exception {
        try(var stream=GeneralRuinsGameTests.class.getResourceAsStream(ROOT+path);
            var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)){return new Gson().fromJson(reader,type);}
    }
    private static List<FacilityManifest> all() throws Exception {return List.of(read("index.json",FacilityManifest[].class));}
    static List<FacilityManifest> ruins() throws Exception {return all().stream().filter(FacilityPlacement::isRuin).toList();}
    private static Map<BlockPos,BlockState> expected(GameTestHelper helper) throws Exception {
        var result=new HashMap<BlockPos,BlockState>();
        for(var m:ruins())for(var e:MajorFacilitiesGameTests.cells(helper,m).entrySet())
            helper.assertTrue(result.put(e.getKey(),e.getValue())==null,"一般棟の実セルが重複しない");
        return result;
    }
    private static int[] ints(com.google.gson.JsonElement value) {
        var a=value.getAsJsonArray();int[] result=new int[a.size()];
        for(int i=0;i<result.length;i++)result[i]=a.get(i).getAsInt();return result;
    }
    private static void requireProtected(List<FacilityManifest> buildings,JsonObject input) {
        var boxes=RuinProtection.read(input);
        for(var m:buildings)for(var piece:m.pieces())if(RuinProtection.intersects(m.box(piece.bounds()),boxes))
            throw new IllegalArgumentException("確定保護への侵入: "+m.id());
    }
    @GameTest(template="empty",templateNamespace="ashen_frontier_general_ruins",timeoutTicks=2400)
    public static void protectedVolumesAndFinalSpacing(GameTestHelper helper) throws Exception {
        var protection=read("protection.json",JsonObject.class);
        requireProtected(ruins(),protection);
        var altered=protection.deepCopy();
        for(var value:altered.getAsJsonArray("objects")) {
            var o=value.getAsJsonObject();if(!o.get("id").getAsString().equals("spawn_material_exposures"))continue;
            o.getAsJsonArray("placements").get(0).getAsJsonObject().add("xyz",new Gson().toJsonTree(new int[]{-7267,129,-8431}));
        }
        boolean rejected=false;
        try{requireProtected(ruins(),altered);}catch(IllegalArgumentException expected){rejected=true;}
        helper.assertTrue(rejected,"placements由来の実施工1セルへの侵入を拒否（レビュー反例）");
        var rows=read("ruins-report.json",JsonObject.class).getAsJsonArray("buildings");
        int[] min={0,12,32,24,80,24,24,96},max={0,36,96,80,160,64,80,192};
        var clusters=new HashMap<String,Integer>();
        for(var value:rows) {
            var a=value.getAsJsonObject();int[] ab=ints(a.get("bounds"));int r=a.get("region").getAsInt();double nearest=Double.POSITIVE_INFINITY;
            String group=a.get("window").getAsString()+":"+a.get("cluster").getAsInt();if(r==1)clusters.merge(group,1,Integer::sum);
            helper.assertTrue(Math.hypot(ab[3]-ab[0]+1,ab[5]-ab[2]+1)<=24,"各外殻の連続人工見通しを24B内に制限");
            for(var other:rows)if(other!=value) {
                var c=other.getAsJsonObject();int[] cb=ints(c.get("bounds"));
                double d=Math.hypot(Math.max(0,Math.max(ab[0]-cb[3]-1,cb[0]-ab[3]-1)),Math.max(0,Math.max(ab[2]-cb[5]-1,cb[2]-ab[5]-1)));
                boolean same=a.get("window").equals(c.get("window"))&&a.get("cluster").equals(c.get("cluster"));
                helper.assertTrue(d>=(r==1&&!same?80:min[r]),"最終棟の最小外壁間隔");
                if(same)nearest=Math.min(nearest,d);
            }
            if(Double.isFinite(nearest))helper.assertTrue(nearest<=max[r],"近接棟までの最大外壁間隔");
        }
        for(int n:clusters.values())helper.assertTrue(n>=4&&n<=8,"都市の不整形群は4〜8棟");
        for(var av:rows)for(var bv:rows)for(var cv:rows) {
            if(av==bv||bv==cv||av==cv)continue;
            var a=av.getAsJsonObject();var c=cv.getAsJsonObject();var middle=bv.getAsJsonObject();
            if(!a.get("window").equals(c.get("window"))||!a.get("window").equals(middle.get("window"))
                    ||!a.get("rotation").equals(c.get("rotation"))||!a.get("rotation").equals(middle.get("rotation")))continue;
            int[] x=ints(a.get("bounds")),y=ints(middle.get("bounds")),z=ints(c.get("bounds"));
            helper.assertTrue(Math.abs(x[0]+x[3]+z[0]+z[3]-2*(y[0]+y[3]))>2
                    ||Math.abs(x[2]+x[5]+z[2]+z[5]-2*(y[2]+y[5]))>2,"同一向きの3棟等間隔点列を作らない");
        }
        helper.succeed();
    }
    @GameTest(template="empty",templateNamespace="ashen_frontier_general_ruins",timeoutTicks=2400)
    public static void entrancesHaveSupportedOneBlockApproaches(GameTestHelper helper) throws Exception {
        var terrain=TerrainBasisGameTests.generator(helper).terrain();
        var manifests=ruins();int count=0;
        for(var value:read("ruins-report.json",JsonObject.class).getAsJsonArray("buildings")) {
            var row=value.getAsJsonObject();var m=manifests.stream().filter(f->f.id().equals(row.get("id").getAsString())).findFirst().orElseThrow();
            var cells=MajorFacilitiesGameTests.cells(helper,m);int[] local=ints(row.get("entrance_local"));
            helper.assertTrue(RuinEntrance.accessible(m,new BlockPos(local[0],local[1],local[2]),p->cells.containsKey(p)?cells.get(p):terrain.column(p.getX(),p.getZ()).state(p.getY())),"入口の支持/頭上/1B段差: "+m.id());count++;
        }
        var m=manifests.getFirst();
        var local=new BlockPos(0,3,0);
        java.util.function.Function<BlockPos,BlockState> good=p->{
            for(int x=0;x<2;x++) {
                if(p.equals(m.transform(new BlockPos(x,2,0))))return Blocks.STONE_SLAB.defaultBlockState();
                if(p.equals(m.transform(new BlockPos(x,1,-1))))return Blocks.STONE.defaultBlockState();
            }
            return Blocks.AIR.defaultBlockState();
        };
        helper.assertTrue(RuinEntrance.accessible(m,local,good),"半段は0.5Bとして支持面差を判定");
        java.util.function.Function<BlockPos,BlockState> bad=p->{
            for(int x=0;x<2;x++) {
                if(p.equals(m.transform(new BlockPos(x,2,0))))return Blocks.STONE_SLAB.defaultBlockState();
                if(p.equals(m.transform(new BlockPos(x,0,-1))))return Blocks.STONE.defaultBlockState();
            }
            return Blocks.AIR.defaultBlockState();
        };
        helper.assertTrue(!RuinEntrance.accessible(m,local,bad),"1.5Bの入口段差を負例で拒否");
        for(var rotation:net.minecraft.world.level.block.Rotation.values()) {
            var rotated=new FacilityManifest(m.format(),m.id(),m.origin(),rotation.name(),m.mirror(),m.sourceOffset(),m.rights(),m.pieces(),m.protectedPaths(),m.loot(),m.decay(),m.chunks());
            java.util.function.Function<BlockPos,BlockState> ceiling=p->{
                for(int x=0;x<2;x++)for(int z=-1;z<=0;z++)
                    for(int y:new int[]{2,4})if(p.equals(rotated.transform(new BlockPos(x,y,z))))return Blocks.STONE.defaultBlockState();
                return Blocks.AIR.defaultBlockState();
            };
            helper.assertTrue(!RuinEntrance.accessible(rotated,local,ceiling),"頭上1Bの指定入口を拒否し、天井上端へ読み替えない: "+rotation);
        }
        LogUtils.getLogger().info("R2_ENTRANCES checked={} half_step=0.5 max_difference=1",count);
        helper.succeed();
    }
    @GameTest(template="empty",templateNamespace="ashen_frontier_general_ruins",timeoutTicks=2400)
    public static void densityAndOldCodecRemainFixed(GameTestHelper helper) throws Exception {
        var all=all();var report=read("ruins-report.json",JsonObject.class);
        helper.assertTrue(report.getAsJsonArray("windows").size()==14,"14窓の採否/除外を記録");
        var regions=new HashSet<Integer>();int count=0;
        for(var value:report.getAsJsonArray("windows")) {
            var w=value.getAsJsonObject();int n=w.get("placed").getAsInt();
            helper.assertTrue(n<=w.get("approved_max").getAsInt(),"窓上限");if(n>0)regions.add(w.get("region").getAsInt());count+=n;
        }
        helper.assertTrue(regions.size()==7&&count==ruins().size()&&count<=176,"全7地域の標準配置");
        new FacilityPlacement(all);
        int[] numbers=new int[3];
        for(int density=0;density<3;density++) {
            var selected=FacilityPlacement.selectDensity(all,density);numbers[density]=(int)selected.stream().filter(FacilityPlacement::isRuin).count();
            helper.assertTrue(selected.stream().filter(m->!FacilityPlacement.isRuin(m)).count()==7,"全密度で主要施設7件を維持");
            var base=TerrainBasisGameTests.generator(helper);
            var generator=new FixedMapChunkGenerator((FixedMapBiomeSource)base.getBiomeSource(),base.mapVersion(),density);
            var ops=RegistryOps.create(NbtOps.INSTANCE,helper.getLevel().registryAccess());
            var tag=FixedMapChunkGenerator.CODEC.codec().encodeStart(ops,generator).getOrThrow();
            var loaded=FixedMapChunkGenerator.CODEC.codec().parse(ops,tag).getOrThrow();
            helper.assertTrue(loaded.ruinDensity()==density&&loaded.mapVersion().equals(generator.mapVersion()),"密度と版をCodec保存");
            if(density==2) {
                ((net.minecraft.nbt.CompoundTag)tag).remove("ruin_density");
                helper.assertTrue(FixedMapChunkGenerator.CODEC.codec().parse(ops,tag).getOrThrow().ruinDensity()==0,"欄のない旧worldへ新一般棟を注入しない");
            }
        }
        helper.assertTrue(numbers[0]==0&&numbers[1]>0&&numbers[1]<numbers[2],"0/半分/標準は固定した部分集合");
        var templates=ruins().stream().flatMap(m->m.pieces().stream()).map(FacilityManifest.Piece::template).collect(java.util.stream.Collectors.toSet());
        helper.assertTrue(templates.size()==18,"最終索引の参照は18template");
        var signatures=read("protection.json",JsonObject.class).getAsJsonObject("templates_sha256");
        var signed=signatures.keySet().stream().filter(k->k.startsWith("ashen_frontier_world/structure/ruins/")).collect(java.util.stream.Collectors.toSet());
        var expectedSignatures=templates.stream().map(k->k.replace(':','/').replace("/ruins/","/structure/ruins/")+".nbt").collect(java.util.stream.Collectors.toSet());
        helper.assertTrue(signed.equals(expectedSignatures),"署名は最終参照集合だけ");
        var types=new HashSet<String>();report.getAsJsonArray("buildings").forEach(v->types.add(v.getAsJsonObject().get("type").getAsString()));
        for(String type:types)for(String damage:List.of("side_collapse","roof_floor_break")) {
            String id="ashen_frontier_world:ruins/"+type+"/"+damage+"/0_0_0";
            try(var resource=GeneralRuinsGameTests.class.getResourceAsStream("/data/ashen_frontier_world/structure/ruins/"+type+"/"+damage+"/0_0_0.nbt")) {
                helper.assertTrue((resource!=null)==templates.contains(id),"未参照NBTを同梱しない: "+id);
            }
        }
        for(var m:ruins()) {
            helper.assertTrue(m.loot().isEmpty()&&m.decay().isEmpty(),"初回loot・任意のランダム損傷なし");
            for(var state:MajorFacilitiesGameTests.cells(helper,m).values())helper.assertTrue(!state.hasBlockEntity()&&!state.isRandomlyTicking(),"一般棟は静的な外殻");
        }
        LogUtils.getLogger().info("R2_DENSITY off={} half={} standard={} regions=7",numbers[0],numbers[1],numbers[2]);
        var views=new com.google.gson.JsonArray();
        for(String type:List.of("apartment","warehouse","cold_dormitory"))for(var value:report.getAsJsonArray("buildings")) {
            var row=value.getAsJsonObject();if(!row.get("type").getAsString().equals(type))continue;
            var manifest=all.stream().filter(m->m.id().equals(row.get("id").getAsString())).findFirst().orElseThrow();
            var cells=new com.google.gson.JsonArray();int[] b=ints(row.get("bounds"));
            for(var entry:MajorFacilitiesGameTests.cells(helper,manifest).entrySet())if(!entry.getValue().isAir()) {
                var p=entry.getKey();var cell=new com.google.gson.JsonArray();cell.add(p.getX()-b[0]);cell.add(p.getY()-b[1]);cell.add(p.getZ()-b[2]);
                cell.add(BuiltInRegistries.BLOCK.getKey(entry.getValue().getBlock()).toString());cells.add(cell);
            }
            var view=new JsonObject();view.addProperty("id",manifest.id());view.addProperty("type",type);view.add("cells",cells);views.add(view);break;
        }
        var viewFile=Path.of(System.getProperty("ashen_frontier.ruinRestartFile")).getParent().resolve("ruin-views.json");
        Files.createDirectories(viewFile.getParent());Files.writeString(viewFile,new Gson().toJson(views)+"\n",StandardCharsets.UTF_8);
        helper.succeed();
    }
    @GameTest(template="empty",templateNamespace="ashen_frontier_general_ruins",timeoutTicks=12000)
    public static void productionChunksAreSeedOrderAndParallelIndependent(GameTestHelper helper) throws Exception {
        var expected=expected(helper);var generator=TerrainBasisGameTests.generator(helper);var level=helper.getLevel();
        var settings=level.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var positions=expected.keySet().stream().map(ChunkPos::new).distinct().sorted(java.util.Comparator.comparingLong(ChunkPos::toLong)).toList();
        var perChunk=new HashMap<ChunkPos,Map<BlockPos,BlockState>>();
        expected.forEach((p,s)->perChunk.computeIfAbsent(new ChunkPos(p),k->new HashMap<>()).put(p,s));
        var protectedIds=new HashSet<String>();
        for(var e:NatureCatalog.entries())if(List.of("ore","coal","oil","ice").contains(e.kind()))protectedIds.add("ashen_frontier:"+e.id());
        for(var e:RelicCatalog.entries())protectedIds.add("ashen_frontier:"+e.id());
        int tested=0;
        for(int pass=0;pass<2;pass++) {
            long seed=pass==0?157:9381;var order=new ArrayList<>(positions);if(pass==1)Collections.reverse(order);
            var random=RandomState.create(settings,level.registryAccess().lookupOrThrow(Registries.NOISE),seed);
            for(var pos:order) {
                var chunk=TerrainBasisGameTests.chunk(helper,generator,pos,random);chunk.setPersistedStatus(ChunkStatus.CARVERS);
                var local=perChunk.get(pos);
                for(var p:local.keySet()) {
                    var state=chunk.getBlockState(p);String id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                    helper.assertTrue(state.getFluidState().isEmpty()&&!state.hasBlockEntity()&&!protectedIds.contains(id),"D4資源/D5構成物/水/設備を置換しない: "+p);
                }
                var before=unchanged(chunk,local);
                generator.applyBiomeDecoration(MajorFacilitiesGameTests.region(helper,chunk,seed),chunk,level.structureManager());
                for(var e:local.entrySet())helper.assertTrue(chunk.getBlockState(e.getKey())==e.getValue(),"実FEATURESが全制作セルと一致: "+e.getKey()+" expected="+e.getValue()+" actual="+chunk.getBlockState(e.getKey()));
                helper.assertTrue(before==unchanged(chunk,local),"制作外セルを変更しない");
                var p=local.entrySet().stream().filter(e->!e.getValue().isAir()).findFirst().orElseThrow().getKey();
                chunk.setBlockState(p,Blocks.AIR.defaultBlockState(),false);chunk.setPersistedStatus(ChunkStatus.FEATURES);
                generator.applyBiomeDecoration(MajorFacilitiesGameTests.region(helper,chunk,seed),chunk,level.structureManager());
                helper.assertTrue(chunk.getBlockState(p).isAir(),"再訪で回収位置を補充しない");tested++;
            }
        }
        // 標準templateのキャッシュを上の逐次検査で読み込んでから並列合成する。
        positions.stream().limit(12).parallel().forEach(pos->{
            var random=RandomState.create(settings,level.registryAccess().lookupOrThrow(Registries.NOISE),721);
            var chunk=TerrainBasisGameTests.chunk(helper,generator,pos,random);
            chunk.setPersistedStatus(ChunkStatus.CARVERS);
            generator.applyBiomeDecoration(MajorFacilitiesGameTests.region(helper,chunk,721),chunk,level.structureManager());
            for(var e:perChunk.get(pos).entrySet())helper.assertTrue(chunk.getBlockState(e.getKey())==e.getValue(),"並列NOISE→FEATURESの実配置一致");
        });
        LogUtils.getLogger().info("R2_PRODUCTION_CHECK chunks={} passes=2 cells={} parallel_features_chunks=12",tested,expected.size());
        helper.succeed();
    }
    private static long unchanged(net.minecraft.world.level.chunk.ChunkAccess chunk,Map<BlockPos,BlockState> excluded) {
        long hash=1;var p=new BlockPos.MutableBlockPos();
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=-128;y<576;y++) {
            p.set(chunk.getPos().getMinBlockX()+x,y,chunk.getPos().getMinBlockZ()+z);
            if(!excluded.containsKey(p))hash=hash*31+Block.getId(chunk.getBlockState(p));
        }
        return hash;
    }
    @GameTest(template="empty",templateNamespace="ashen_frontier_general_ruins",timeoutTicks=12000)
    public static void productionPerformance(GameTestHelper helper) throws Exception {
        if(!Boolean.getBoolean("ashen_frontier.generalRuinPerformance")){helper.succeed();return;}
        var level=helper.getLevel();var base=TerrainBasisGameTests.generator(helper);
        var settings=level.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random=RandomState.create(settings,level.registryAccess().lookupOrThrow(Registries.NOISE),157);
        var report=read("ruins-report.json",JsonObject.class);
        var groups=new java.util.LinkedHashMap<String,List<ChunkPos>>();
        for(String group:List.of("urban","warehouse","apartment","cold","boundary"))groups.put(group,new ArrayList<>());
        for(var value:report.getAsJsonArray("buildings")) {
            var row=value.getAsJsonObject();String type=row.get("type").getAsString();var b=row.getAsJsonArray("bounds");
            for(int x=b.get(0).getAsInt()>>4;x<=b.get(3).getAsInt()>>4;x++)for(int z=b.get(2).getAsInt()>>4;z<=b.get(5).getAsInt()>>4;z++) {
                var pos=new ChunkPos(x,z);
                if(row.get("region").getAsInt()==1)groups.get("urban").add(pos);
                if(type.equals("warehouse"))groups.get("warehouse").add(pos);
                if(type.equals("apartment"))groups.get("apartment").add(pos);
                if(row.get("region").getAsInt()==7)groups.get("cold").add(pos);
            }
        }
        var majors=all().stream().filter(m->!FacilityPlacement.isRuin(m)).toList();
        for(var major:majors) {
            var positions=new ArrayList<ChunkPos>();
            for(var key:major.index().keySet()) {
                String[] xz=key.split(",");
                positions.add(new ChunkPos(Integer.parseInt(xz[0]),Integer.parseInt(xz[1])));
            }
            groups.put("major_"+major.id().substring(major.id().lastIndexOf('/')+1),positions);
        }
        var boundaryRows=new ArrayList<JsonObject>();report.getAsJsonArray("buildings").forEach(v->boundaryRows.add(v.getAsJsonObject()));
        boundaryRows.sort(java.util.Comparator.comparingDouble(row->{
            int[] b=ints(row.get("bounds"));return majors.stream().mapToDouble(m->Math.hypot(b[0]-m.origin()[0],b[2]-m.origin()[2])).min().orElseThrow();
        }));
        for(var row:boundaryRows.subList(0,4)){int[] b=ints(row.get("bounds"));groups.get("boundary").add(new ChunkPos(new BlockPos(b[0],0,b[2])));}
        var clock=new ThreadCpuClock();boolean cpu=clock.useCpu("r2-production",25_000_000);
        var allocations=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        if(!allocations.isThreadAllocatedMemoryEnabled())allocations.setThreadAllocatedMemoryEnabled(true);
        var failures=new ArrayList<String>();
        for(var group:groups.entrySet())for(int density:new int[]{0,2}) {
            var generator=new FixedMapChunkGenerator((FixedMapBiomeSource)base.getBiomeSource(),base.mapVersion(),density);
            long[] noise=new long[500],features=new long[500],wallNoise=new long[500],wallFeatures=new long[500];long allocated=0;
            for(int i=-100;i<500;i++) {
                var pos=group.getValue().get(Math.floorMod(i,group.getValue().size()));
                long bytes=allocations.getCurrentThreadAllocatedBytes(),c=clock.now(),w=System.nanoTime();
                var chunk=TerrainBasisGameTests.chunk(helper,generator,pos,random);
                long n=clock.now()-c,nw=System.nanoTime()-w;
                chunk.setPersistedStatus(ChunkStatus.CARVERS);c=clock.now();w=System.nanoTime();
                generator.applyBiomeDecoration(MajorFacilitiesGameTests.region(helper,chunk,157),chunk,level.structureManager());
                long f=clock.now()-c,fw=System.nanoTime()-w;
                if(i>=0){noise[i]=n;features[i]=f;wallNoise[i]=nw;wallFeatures[i]=fw;allocated+=allocations.getCurrentThreadAllocatedBytes()-bytes;}
            }
            for(var a:List.of(noise,features,wallNoise,wallFeatures))java.util.Arrays.sort(a);
            LogUtils.getLogger().info("R2_PERFORMANCE group={} density={} chunks={} samples=500 warmup=100 cpu_noise_p95_ns={} cpu_noise_p99_ns={} cpu_noise_max_ns={} cpu_features_p95_ns={} cpu_features_p99_ns={} cpu_features_max_ns={} wall_noise_p95_ns={} wall_noise_p99_ns={} wall_noise_max_ns={} wall_features_p95_ns={} wall_features_p99_ns={} wall_features_max_ns={} allocated_bytes_per_sample={}",
                    group.getKey(),density,group.getValue().stream().distinct().count(),noise[474],noise[494],noise[499],features[474],features[494],features[499],wallNoise[474],wallNoise[494],wallNoise[499],wallFeatures[474],wallFeatures[494],wallFeatures[499],allocated/500);
            if((cpu?noise:wallNoise)[474]>25_000_000)failures.add("地形p95>25ms: "+group.getKey()+"/"+density);
            if((cpu?features:wallFeatures)[474]>75_000_000)failures.add("施設p95>75ms: "+group.getKey()+"/"+density);
        }
        helper.assertTrue(failures.isEmpty(),"R2性能: "+failures);
        helper.succeed();
    }
    @GameTest(template="empty",templateNamespace="ashen_frontier_general_ruins",timeoutTicks=1200)
    public static void collectedRuinRemainsAbsentAfterStandardDiskRead(GameTestHelper helper) throws Exception {
        var building=ruins().getFirst();var cells=MajorFacilitiesGameTests.cells(helper,building);
        var p=cells.entrySet().stream().filter(e->e.getValue().is(BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("ashen_frontier:weathered_concrete"))))
                .findFirst().orElseThrow().getKey();
        var level=helper.getLevel();var generator=TerrainBasisGameTests.generator(helper);
        var settings=level.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random=RandomState.create(settings,level.registryAccess().lookupOrThrow(Registries.NOISE),157);
        var chunk=TerrainBasisGameTests.chunk(helper,generator,new ChunkPos(p),random);chunk.setPersistedStatus(ChunkStatus.CARVERS);
        generator.applyBiomeDecoration(MajorFacilitiesGameTests.region(helper,chunk,157),chunk,level.structureManager());
        var drops=Block.getDrops(chunk.getBlockState(p),level,p,null,null,new ItemStack(Items.IRON_PICKAXE));
        helper.assertTrue(drops.size()==1&&drops.getFirst().getCount()==1,"一般棟の実配置材は自身を一回回収");
        chunk.setBlockState(p,Blocks.AIR.defaultBlockState(),false);chunk.setPersistedStatus(ChunkStatus.FEATURES);
        var file=Path.of(System.getProperty("ashen_frontier.ruinRestartFile"));Files.createDirectories(file.getParent());
        var saved=ChunkSerializer.write(level,chunk);saved.putIntArray("R2Collected",new int[]{p.getX(),p.getY(),p.getZ()});
        NbtIo.writeCompressed(saved,file);
        var loaded=ChunkSerializer.read(level,level.getPoiManager(),new RegionStorageInfo("ruin",level.dimension(),"chunk"),chunk.getPos(),NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap()));
        helper.assertTrue(loaded.getBlockState(p).isAir()&&loaded.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES),"標準ディスク読込で回収位置/FEATURESを保持");
        for(var entry:cells.entrySet())if(new ChunkPos(entry.getKey()).equals(chunk.getPos())&&!entry.getKey().equals(p))
            helper.assertTrue(loaded.getBlockState(entry.getKey())==entry.getValue(),"保存読込後も同棟の残存状態を保持");
        helper.succeed();
    }
}
