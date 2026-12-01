package io.github.rs0325.ashenfrontier.world;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;

/** 制作データだけでなく、NOISE→FEATURESの実チャンクへ合成した結果を照合する。 */
@net.neoforged.neoforge.gametest.GameTestHolder("ashen_frontier_major_facilities")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class MajorFacilitiesGameTests {
    private static final String ROOT="/data/ashen_frontier/structures/earth_002/";

    private static <T> T read(String resource,Class<T> type) throws Exception {
        try(var stream=MajorFacilitiesGameTests.class.getResourceAsStream(resource)) {
            if(stream==null)throw new IllegalStateException("施設資産がありません: "+resource);
            try(var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)){return new Gson().fromJson(reader,type);}
        }
    }

    private static List<FacilityManifest> majors() throws Exception {
        var all=List.of(read(ROOT+"index.json",FacilityManifest[].class));
        new FacilityPlacement(all);
        var ids=List.of("spawn","agriculture","mining","arid","industry","coastal_industry","cold_north");
        return all.stream().filter(m->ids.stream().anyMatch(id->m.id().equals("ashen_frontier:facilities/"+id))).toList();
    }

    static Map<BlockPos,BlockState> cells(GameTestHelper helper,FacilityManifest manifest) throws Exception {
        var result=new LinkedHashMap<BlockPos,BlockState>();
        for(var piece:manifest.pieces()) {
            var id=ResourceLocation.parse(piece.template());
            try(var stream=MajorFacilitiesGameTests.class.getResourceAsStream("/data/"+id.getNamespace()+"/structure/"+id.getPath()+".nbt")) {
                var tag=NbtIo.readCompressed(stream,NbtAccounter.unlimitedHeap());
                helper.assertTrue(tag.getList("entities",Tag.TAG_COMPOUND).isEmpty(),"生きたEntityを含めない");
                var palette=tag.getList("palette",Tag.TAG_COMPOUND);
                for(var value:palette)helper.assertTrue(BuiltInRegistries.BLOCK.containsKey(
                        ResourceLocation.parse(((CompoundTag)value).getString("Name"))),"templateの全配置IDが登録済み");
                for(var value:tag.getList("blocks",Tag.TAG_COMPOUND)) {
                    var block=(CompoundTag)value;var xyz=block.getList("pos",Tag.TAG_INT);
                    var pos=new BlockPos(xyz.getInt(0),xyz.getInt(1),xyz.getInt(2)).offset(FacilityManifest.pos(piece.offset()));
                    var state=NbtUtils.readBlockState(helper.getLevel().holderLookup(Registries.BLOCK),palette.getCompound(block.getInt("state")));
                    state=state.mirror(net.minecraft.world.level.block.Mirror.valueOf(manifest.mirror()))
                            .rotate(net.minecraft.world.level.block.Rotation.valueOf(manifest.rotation()));
                    helper.assertTrue(result.put(manifest.transform(pos),state)==null,"断片が実セルを重複配置しない");
                }
            }
        }
        return result;
    }

    /** WorldGenRegionと同じく、書込みと参照を現在のProtoChunkに限定する。 */
    static WorldGenLevel region(GameTestHelper helper,ProtoChunk chunk,long seed) {
        return (WorldGenLevel)Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),new Class<?>[]{WorldGenLevel.class},(proxy,method,args)-> {
            if(args!=null)for(var arg:args)if(arg instanceof BlockPos p&&!new ChunkPos(p).equals(chunk.getPos()))
                throw new AssertionError("隣接チャンクへアクセス: "+method.getName()+" "+p);
            switch(method.getName()) {
                case "getSeed":return seed;
                case "getMinBuildHeight":return -128;
                case "getMaxBuildHeight":return 576;
                case "getHeight":if(args==null||args.length==0)return 704;break;
                case "ensureCanWrite":return true;
                case "getBlockState":return chunk.getBlockState((BlockPos)args[0]);
                case "getFluidState":return chunk.getBlockState((BlockPos)args[0]).getFluidState();
                case "getBlockEntity":return chunk.getBlockEntity((BlockPos)args[0]);
                case "removeBlockEntity":chunk.removeBlockEntity((BlockPos)args[0]);return null;
                case "setBlock": {
                    var p=(BlockPos)args[0];var state=(BlockState)args[1];chunk.setBlockState(p,state,false);
                    if(state.hasBlockEntity()) {
                        var be=((EntityBlock)state.getBlock()).newBlockEntity(p,state);
                        be.setLevel(helper.getLevel());chunk.setBlockEntity(be);
                    } else chunk.removeBlockEntity(p);
                    return true;
                }
            }
            try{return method.invoke(helper.getLevel(),args);}
            catch(InvocationTargetException e){throw e.getCause();}
        });
    }

    private static BlockState composed(Map<BlockPos,BlockState> cells,FixedTerrain terrain,Map<Long,FixedTerrain.Column> columns,BlockPos pos) {
        var state=cells.get(pos);
        return state!=null?state:columns.computeIfAbsent(ChunkPos.asLong(pos.getX(),pos.getZ()),key->terrain.column(pos.getX(),pos.getZ())).state(pos.getY());
    }

    @GameTest(template="empty",templateNamespace="ashen_frontier_major_facilities",timeoutTicks=2400)
    public static void majorFacilityAccessAndProtectedColumns(GameTestHelper helper) throws Exception {
        var manifests=majors();
        var all=new HashMap<BlockPos,BlockState>();
        for(var manifest:manifests)all.putAll(cells(helper,manifest));
        var terrain=TerrainBasisGameTests.generator(helper).terrain();
        var columns=new HashMap<Long,FixedTerrain.Column>();
        var protection=read(ROOT+"protection.json",JsonObject.class);
        int walked=0;
        for(var value:protection.getAsJsonArray("objects")) {
            var object=value.getAsJsonObject();
            if(!object.has("access_x_z_support_y"))continue;
            double previous=Double.NaN,lastChange=-1000;int distance=0;int px=0,pz=0;
            for(var point:object.getAsJsonArray("access_x_z_support_y")) {
                var p=point.getAsJsonArray();int x=p.get(0).getAsInt(),z=p.get(1).getAsInt();double h=p.get(2).getAsDouble();
                int step=Math.abs(px-x)+Math.abs(pz-z);
                if(step>1){previous=Double.NaN;distance=0;lastChange=-1000;}else distance+=step;
                double feet=h+1;
                for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++)for(int yy=(int)Math.floor(h);yy<=(int)Math.ceil(h+.5);yy++) {
                    var at=new BlockPos(x+dx,yy,z+dz);
                    var shape=composed(all,terrain,columns,at).getCollisionShape(EmptyBlockGetter.INSTANCE,at);
                    if(!shape.isEmpty()) {
                        double top=yy+shape.max(net.minecraft.core.Direction.Axis.Y);
                        if(top<=h+1.50001)feet=Math.max(feet,top);
                    }
                }
                for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++) {
                    boolean support=false;
                    for(int yy=(int)Math.floor(h)-1;yy<feet+2;yy++) {
                        var at=new BlockPos(x+dx,yy,z+dz);var block=composed(all,terrain,columns,at);
                        helper.assertTrue(block.getFluidState().isEmpty(),"取付け路に水を入れない: "+at);
                        var shape=block.getCollisionShape(EmptyBlockGetter.INSTANCE,at);
                        if(shape.isEmpty())continue;
                        if(yy+shape.max(net.minecraft.core.Direction.Axis.Y)>=feet-.50001 && yy+shape.max(net.minecraft.core.Direction.Axis.Y)<=feet+.00001)support=true;
                        helper.assertTrue(yy+shape.min(net.minecraft.core.Direction.Axis.Y)>=feet+2-.00001||yy+shape.max(net.minecraft.core.Direction.Axis.Y)<=feet+.00001,
                                "取付け路の2B幅/頭上2B: "+object.get("id")+" "+at);
                    }
                    helper.assertTrue(support,"取付け路の支持が途切れない: "+x+","+z);
                }
                if(!Double.isNaN(previous)&&feet!=previous) {
                    helper.assertTrue(Math.abs(feet-previous)<=.50001&&distance-lastChange>=4,"0.5B段差の間隔4B以上: "+object.get("id")+" "+x+","+z);
                    lastChange=distance;
                }
                previous=feet;px=x;pz=z;walked++;
            }
        }
        helper.assertTrue(walked>200,"施設取付けと北方斜路を完成実列で検査する");
        helper.assertTrue(!all.containsKey(new BlockPos(-6460,71,-8175)),"A1の自然母岩を貼替えない");
        long minerals=0;
        for(var entry:all.entrySet()) {
            var p=entry.getKey();var original=columns.computeIfAbsent(ChunkPos.asLong(p.getX(),p.getZ()),key->terrain.column(p.getX(),p.getZ())).state(p.getY());
            helper.assertTrue(original.getFluidState().isEmpty(),"水柱/油を置換しない");
            var id=BuiltInRegistries.BLOCK.getKey(original.getBlock());
            var definition=io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog.entries().stream().filter(e->id.toString().equals("ashen_frontier:"+e.id())).findFirst();
            if(definition.isPresent()&&List.of("ore","coal","oil","ice").contains(definition.get().kind()))minerals++;
            if(original.is(Blocks.ICE)||original.is(Blocks.PACKED_ICE)||original.is(Blocks.BLUE_ICE))minerals++;
        }
        helper.assertTrue(minerals==0,"D4の残鉱N/油とD3氷を削らない");
        helper.succeed();
    }

    @GameTest(template="empty",templateNamespace="ashen_frontier_major_facilities",timeoutTicks=2400)
    public static void majorFacilitiesProductionPlacementAndPreservation(GameTestHelper helper) throws Exception {
        var manifests=majors();
        helper.assertTrue(manifests.size()==7,"承認済み7施設だけを配置");
        new FacilityPlacement(manifests);
        var expected=new LinkedHashMap<BlockPos,BlockState>();
        for(var manifest:manifests) {
            for(var e:cells(helper,manifest).entrySet())helper.assertTrue(expected.put(e.getKey(),e.getValue())==null,"施設間の実セル重複なし");
            for(var marker:manifest.loot()) {
                var id=FacilityManifest.lootTable(marker.table());
                helper.assertTrue(helper.getLevel().getServer().getResourceManager().getResource(
                        ResourceLocation.fromNamespaceAndPath(id.getNamespace(),"loot_table/"+id.getPath()+".json")).isPresent(),"loot参照が存在する");
            }
        }
        var generator=TerrainBasisGameTests.generator(helper);
        var level=helper.getLevel();
        var settings=level.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var chunks=expected.keySet().stream().map(ChunkPos::new).distinct().sorted(java.util.Comparator.comparingLong(ChunkPos::toLong)).toList();
        var first=new HashMap<BlockPos,BlockState>();
        for(int pass=0;pass<2;pass++) {
            long seed=pass==0?591L:835L;
            var random=RandomState.create(settings,level.registryAccess().lookupOrThrow(Registries.NOISE),seed);
            var order=new ArrayList<>(chunks);if(pass==1)Collections.reverse(order);
            for(var pos:order) {
                var chunk=TerrainBasisGameTests.chunk(helper,generator,pos,random);
                chunk.setPersistedStatus(ChunkStatus.CARVERS);
                var before=new HashMap<BlockPos,BlockState>();
                for(var p:expected.keySet())if(new ChunkPos(p).equals(pos))before.put(p,chunk.getBlockState(p));
                var region=region(helper,chunk,seed);
                generator.applyBiomeDecoration(region,chunk,level.structureManager());
                for(var entry:before.entrySet()) {
                    var p=entry.getKey();var state=chunk.getBlockState(p);
                    helper.assertTrue(state.equals(expected.get(p)),"本番FEATURESが制作セルと一致: "+p);
                    helper.assertTrue(entry.getValue().getFluidState().isEmpty(),"水柱を置換しない: "+p);
                    helper.assertTrue(!entry.getValue().hasBlockEntity()||state.equals(entry.getValue()),"D5の既存設備を置換しない: "+p);
                    if(pass==0)first.put(p,state);else helper.assertTrue(state.equals(first.get(p)),"別seed/逆順でも同じ配置: "+p);
                }
                for(var manifest:manifests)for(var marker:manifest.loot()) {
                    var p=manifest.transform(FacilityManifest.pos(marker.pos()));
                    if(!new ChunkPos(p).equals(pos))continue;
                    var be=chunk.getBlockEntity(p);
                    helper.assertTrue(be!=null,"実容器BEを配置: "+p);
                    var saved=be.saveWithFullMetadata(level.registryAccess());
                    helper.assertTrue(saved.getString("LootTable").equals(marker.table())&&!saved.contains("Items"),"初回開封用lootのみ。初期水や個人配布は含めない");
                }
                var p=before.keySet().iterator().next();chunk.setBlockState(p,Blocks.AIR.defaultBlockState(),false);
                chunk.setPersistedStatus(ChunkStatus.FEATURES);generator.applyBiomeDecoration(region,chunk,level.structureManager());
                helper.assertTrue(chunk.getBlockState(p).isAir(),"保存済みFEATURESへ再配置しない");
            }
        }
        var protection=read(ROOT+"protection.json",JsonObject.class);
        helper.assertTrue(protection.getAsJsonArray("objects").size()>=12,"栽培床・取水・施設の保護目録を同梱");
        var layout=FixedWaterSources.initialPlacement(generator.mapVersion());
        helper.assertTrue(layout.getAsJsonObject("beds").getAsJsonObject("future64").get("soil_y").getAsInt()==101,"水源側へP2の確定高を引継ぐ");
        for(int[] bed:List.of(new int[]{-6680,-6676,-8198,-8194,83},new int[]{-5416,-5408,-8184,-8176,101})) {
            for(int x=bed[0];x<bed[1];x++)for(int z=bed[2];z<bed[3];z++) {
                var p=new BlockPos(x,bed[4],z);
                helper.assertTrue(expected.get(p).is(BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ashen_frontier:fertile_soil"))),"全80面の栽培土を保持: "+p);
                helper.assertTrue(!expected.get(p.below()).isAir(),"栽培土の支持: "+p);
                helper.assertTrue(expected.get(p.above()).isAir()&&expected.get(p.above(2)).isAir(),"栽培床の頭上2B: "+p);
                if(bed[4]==101) {
                    var column=generator.terrain().column(x,z);
                    var soil=BlockContamination.sampleFixed(generator,p,expected.get(p));
                    helper.assertTrue(soil.equals(column.contamination(Math.min(101,column.surfaceY()))),"P2のかさ上げで汚染を消さない: "+p);
                    helper.assertTrue(!soil.equals(io.github.rs0325.ashenfrontier.core.SoilContamination.CLEAN),"P2の元の成分を清浄値へ置換しない");
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template="empty",templateNamespace="ashen_frontier_major_facilities",timeoutTicks=2400)
    public static void collectedMajorFacilitySuppliesSurviveDiskReload(GameTestHelper helper) throws Exception {
        var manifests=majors();
        var spawn=manifests.stream().filter(m->m.id().endsWith("/spawn")).findFirst().orElseThrow();
        var data=read(ROOT+"protection.json",JsonObject.class);
        BlockPos material=null;
        for(var v:data.getAsJsonArray("objects")) {
            var row=v.getAsJsonObject();
            if(!row.get("id").getAsString().equals("spawn_initial_materials"))continue;
            var p=row.getAsJsonArray("placements").get(0).getAsJsonObject().getAsJsonArray("xyz");
            material=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());
        }
        if(material==null)throw new IllegalStateException("F1の採取物がありません");
        var collected=new ArrayList<BlockPos>();collected.add(material);
        for(var value:data.getAsJsonArray("resource_access")) {
            var p=value.getAsJsonObject().getAsJsonArray("xyz");collected.add(new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt()));
        }
        var points=new ArrayList<BlockPos>(collected);
        for(var marker:spawn.loot())points.add(spawn.transform(FacilityManifest.pos(marker.pos())));
        var level=helper.getLevel();var generator=TerrainBasisGameTests.generator(helper);
        var settings=level.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random=RandomState.create(settings,level.registryAccess().lookupOrThrow(Registries.NOISE),59);
        for(var pos:points.stream().map(ChunkPos::new).distinct().toList()) {
            var chunk=TerrainBasisGameTests.chunk(helper,generator,pos,random);chunk.setPersistedStatus(ChunkStatus.CARVERS);
            generator.applyBiomeDecoration(region(helper,chunk,59),chunk,level.structureManager());
            for(var item:collected)if(new ChunkPos(item).equals(pos)) {
                helper.assertTrue(!chunk.getBlockState(item).isAir(),"実配置の採取物/材料が存在");
                chunk.setBlockState(item,Blocks.AIR.defaultBlockState(),false);
            }
            for(var marker:spawn.loot()) {
                var p=spawn.transform(FacilityManifest.pos(marker.pos()));if(!new ChunkPos(p).equals(pos))continue;
                var container=(net.minecraft.world.Container)chunk.getBlockEntity(p);
                container.getItem(0);
                boolean present=false;for(int i=0;i<container.getContainerSize();i++)if(!container.getItem(i).isEmpty())present=true;
                helper.assertTrue(present,"実際の施設テーブルを初回開封する");container.clearContent();
            }
            chunk.setPersistedStatus(ChunkStatus.FEATURES);
            var file=Path.of("build","major-facility-save","claimed-"+pos.x+"-"+pos.z+".nbt");Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(ChunkSerializer.write(level,chunk),file);
            var saved=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());
            var loaded=ChunkSerializer.read(level,level.getPoiManager(),new RegionStorageInfo("major_facility",level.dimension(),"chunk"),pos,saved);
            var fresh=TerrainBasisGameTests.generator(helper);
            fresh.applyBiomeDecoration(region(helper,loaded,59),loaded,level.structureManager());
            helper.assertTrue(loaded.getPersistedStatus()==ChunkStatus.FEATURES,"標準の保存/復元で完了段階を保持");
            for(var item:collected)if(new ChunkPos(item).equals(pos))helper.assertTrue(loaded.getBlockState(item).isAir(),"回収済みの採取物/材料を復活させない");
            for(var marker:spawn.loot()) {
                var p=spawn.transform(FacilityManifest.pos(marker.pos()));if(!new ChunkPos(p).equals(pos))continue;
                var tag=loaded.getBlockEntityNbt(p);
                helper.assertTrue(tag!=null&&!tag.contains("LootTable")&&tag.getList("Items",Tag.TAG_COMPOUND).isEmpty(),"開封/消費済みの一般物資と保証資料を補充しない");
            }
        }
        helper.succeed();
    }
}
