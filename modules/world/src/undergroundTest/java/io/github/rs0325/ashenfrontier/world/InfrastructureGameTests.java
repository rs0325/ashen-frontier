package io.github.rs0325.ashenfrontier.world;

import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** D5の固定区間を、地表だけでなく全高の実列と生成チャンクで照合する。 */
@GameTestHolder(AshenFrontierWorld.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InfrastructureGameTests {
    @GameTest(template="empty", templateNamespace=AshenFrontierWorld.MOD_ID)
    public static void initialEarth002SpawnUsesTheApprovedF1(GameTestHelper helper) throws Exception {
        var generator=TerrainBasisGameTests.generator(helper);
        var spawn=AshenFrontierWorld.initialSpawn(generator);
        helper.assertTrue(spawn.equals(FixedShelter.spawn())&&spawn.getX()>=-6696&&spawn.getX()< -6648
                &&spawn.getZ()>=-8212&&spawn.getZ()< -8172,"earth_002の初期位置はF1内のシェルター契約を使います");
        // 支持と頭上は、施設を配置するFEATURES後のShelterGameTestsで検査する。
        helper.succeed();
    }

    private static JsonObject index() throws Exception {
        try(var stream=InfrastructureGameTests.class.getResourceAsStream(
                "/data/ashen_frontier/fixed_map/earth_002/index.json")) {
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @GameTest(template="empty", templateNamespace=AshenFrontierWorld.MOD_ID, timeoutTicks=1200)
    public static void infrastructureIntervalsReachActualColumnsAndChunks(GameTestHelper helper) throws Exception {
        var generator=TerrainBasisGameTests.generator(helper);
        var layout=UndergroundLayout.read(generator.mapVersion());
        helper.assertTrue(layout.d5()!=null && !layout.d5().columns().isEmpty(),"D5の制作列が存在する");
        var palette=layout.d5().palette().stream().map(id->BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse(id)).defaultBlockState()).toList();
        var terrain=generator.terrain();
        var second=TerrainBasisGameTests.generator(helper);
        helper.assertTrue(terrain.underground()==second.terrain().underground(),
                "同じ固定版の不変な制作区間を共有する");
        var index=index();
        for(var value:index.getAsJsonObject("infrastructure").getAsJsonArray("closed_columns")) {
            var span=value.getAsJsonArray();
            int x=span.get(0).getAsInt(),z=span.get(1).getAsInt();
            var column=terrain.column(x,z);
            var original=FixedUnderground.voxels(terrain.underground().cell(x,z),x,z);
            for(int y=span.get(2).getAsInt();y<=span.get(3).getAsInt();y++) {
                var before=original==null?null:original.state(y,0);
                if(before==null || !before.isAir())
                    helper.assertTrue(!column.state(y).isAir(),"M14未開放部を維持 "+x+","+y+","+z);
            }
        }
        var equipment=new LinkedHashSet<BlockPos>();
        for(var data:layout.d5().columns()) {
            var column=terrain.column(data.x(),data.z());
            helper.assertTrue(!column.state(column.topY()).isAir(),"D5の最上段が実ブロック "+data.x()+","+data.z());
            var runs=data.runs();
            for(int i=0;i<runs.size();i+=3) {
                var expected=palette.get(runs.get(i+2));
                for(int y=runs.get(i);y<=runs.get(i+1);y++) {
                    helper.assertTrue(column.state(y).equals(expected),"D5実列 "+data.x()+","+y+","+data.z());
                    if(expected.hasBlockEntity())equipment.add(new BlockPos(data.x(),y,data.z()));
                }
            }
        }
        var beam=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ashen_frontier:corroded_steel_floor"));
        var concrete=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ashen_frontier:concrete_floor"));
        var slab=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ashen_frontier:concrete_slab"));
        String[] waterIds={"ultrapure_water","pure_water","clean_water","raw_water",
                "turbid_water","contaminated_water","toxic_water","polluted_seawater"};
        for(int x=-5350;x<=-5349;x++)for(int z=-11305;z<=-11294;z++) {
            var bridge=terrain.column(x,z);
            int quality=terrain.map().waterQuality(x,z);
            helper.assertTrue(quality>=1 && quality<=8 && terrain.map().waterSurface(x,z)==162,
                    "C-4の既存水位と品質 "+x+","+z);
            var expectedWater=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ashen_frontier:"+waterIds[quality-1]));
            helper.assertTrue(bridge.state(162).is(expectedWater),"C-4の全幅の既存水面 "+x+","+z+" "+bridge.state(162));
            helper.assertTrue(bridge.state(168).is(beam) && bridge.state(169).is(slab),"C-4の連続する水上桁と床 "+x+","+z);
            for(int y=163;y<168;y++)
                helper.assertTrue(bridge.state(y).isAir(),"C-4の水面上へ支持柱を延ばさない "+x+","+y+","+z);
        }
        for(int z:new int[]{-11306,-11292})for(int x=-5350;x<=-5349;x++)
            for(int y=164;y<=168;y++)
                helper.assertTrue(terrain.column(x,z).state(y).is(concrete),"C-4の両岸の橋台 "+x+","+y+","+z);
        var positions=new LinkedHashSet<ChunkPos>();
        for(int[] point:new int[][]{{-6672,-8192},{-5350,-11300},{-7900,-9200},
                {-6600,-9600},{-12320,-10880},{-12005,-10940},{-6688,-8228},{-4112,-4829}})
            positions.add(new ChunkPos(point[0]>>4,point[1]>>4));
        helper.assertTrue(equipment.size()>=9,"採掘3群の承認済み非稼働設備が存在する");
        for(var point:equipment)positions.add(new ChunkPos(point));
        var settings=helper.getLevel().registryAccess().registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random=RandomState.create(settings,helper.getLevel().registryAccess().lookupOrThrow(Registries.NOISE),1);
        var at=new BlockPos.MutableBlockPos();
        for(var pos:positions) {
            var chunk=TerrainBasisGameTests.chunk(helper,generator,pos,random);
            var fixtures=equipment.stream().filter(point->new ChunkPos(point).equals(pos)).toList();
            if(!fixtures.isEmpty()) {
                var saved=ChunkSerializer.write(helper.getLevel(),chunk).getList("block_entities",10);
                for(var point:fixtures) {
                    helper.assertTrue(chunk.getBlockEntity(point)!=null,"D5設備の初期BlockEntity "+point);
                    helper.assertTrue(saved.stream().anyMatch(value-> {
                        var tag=(CompoundTag)value;
                        return tag.getInt("x")==point.getX() && tag.getInt("y")==point.getY()
                                && tag.getInt("z")==point.getZ() && tag.getString("id").equals("ashen_frontier:relic_equipment");
                    }),"D5設備が標準NBTへ保存される "+point);
                }
            }
            for(int x=pos.getMinBlockX();x<=pos.getMaxBlockX();x++)
                for(int z=pos.getMinBlockZ();z<=pos.getMaxBlockZ();z++) {
                    var column=terrain.column(x,z);
                    for(int y=-128;y<576;y++)
                        helper.assertTrue(chunk.getBlockState(at.set(x,y,z)).equals(column.state(y)),
                                "D5チャンクの全高一致 "+x+","+y+","+z);
                }
        }
        var otherSeed=RandomState.create(settings,helper.getLevel().registryAccess().lookupOrThrow(Registries.NOISE),246813579);
        var seedPosition=new ChunkPos(-7900>>4,-9200>>4);
        var seeded=TerrainBasisGameTests.chunk(helper,generator,seedPosition,otherSeed);
        for(int x=seedPosition.getMinBlockX();x<=seedPosition.getMaxBlockX();x++)
            for(int z=seedPosition.getMinBlockZ();z<=seedPosition.getMaxBlockZ();z++) {
                var column=terrain.column(x,z);
                for(int y=-128;y<576;y++)
                    helper.assertTrue(seeded.getBlockState(at.set(x,y,z)).equals(column.state(y)),
                            "異なるworld seedでもD5の全高一致 "+x+","+y+","+z);
            }
        helper.succeed();
    }

    private static FixedTerrain.Column column(FixedTerrain terrain, Map<Long,FixedTerrain.Column> cache, int x, int z) {
        long key=((long)x<<32)^(z&0xffffffffL);
        var value=cache.get(key);
        if(value==null) {
            if(cache.size()>=256)cache.clear();
            value=terrain.column(x,z);cache.put(key,value);
        }
        return value;
    }

    @GameTest(template="empty", templateNamespace=AshenFrontierWorld.MOD_ID, timeoutTicks=1200)
    public static void removedInfrastructureEquipmentSurvivesDiskReload(GameTestHelper helper) throws Exception {
        var generator=TerrainBasisGameTests.generator(helper);
        var fixture=index().getAsJsonObject("infrastructure").getAsJsonArray("fixtures").get(0).getAsJsonObject();
        var point=new BlockPos(fixture.get("x").getAsInt(),fixture.get("y").getAsInt(),fixture.get("z").getAsInt());
        var level=helper.getLevel();
        var settings=level.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random=RandomState.create(settings,level.registryAccess().lookupOrThrow(Registries.NOISE),1);
        var chunk=TerrainBasisGameTests.chunk(helper,generator,new ChunkPos(point),random);
        helper.assertTrue(chunk.getBlockEntity(point)!=null,"初期設備は実BlockEntityを持つ");
        chunk.removeBlockEntity(point);
        chunk.setBlockState(point,Blocks.AIR.defaultBlockState(),false);
        chunk.setPersistedStatus(ChunkStatus.FEATURES);
        var file=Path.of("build","d5-save-test","removed-equipment.nbt");
        Files.createDirectories(file.getParent());
        NbtIo.writeCompressed(ChunkSerializer.write(level,chunk),file);
        var saved=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());
        var loaded=ChunkSerializer.read(level,level.getPoiManager(),
                new RegionStorageInfo("d5_storage",level.dimension(),"chunk"),chunk.getPos(),saved);
        helper.assertTrue(loaded.getPersistedStatus()==ChunkStatus.FEATURES,"生成済み段階を保存して初期配置を繰り返さない");
        helper.assertTrue(loaded.getBlockState(point).isAir() && loaded.getBlockEntity(point)==null,
                "回収済み設備を標準のディスク保存・再読込で補充しない");
        helper.succeed();
    }

    private static double support(GameTestHelper helper, FixedTerrain.Column column, int x, int z,
                                  double expected, String message) {
        double highest=Double.NEGATIVE_INFINITY;
        var at=new BlockPos.MutableBlockPos();
        for(int y=(int)Math.floor(expected)-2;y<=(int)Math.ceil(expected);y++) {
            var state=column.state(y);
            if(!state.getFluidState().isEmpty())continue;
            var shape=state.getCollisionShape(EmptyBlockGetter.INSTANCE,at.set(x,y,z));
            if(shape.isEmpty() || shape.min(Direction.Axis.X)>0 || shape.max(Direction.Axis.X)<1
                    || shape.min(Direction.Axis.Z)>0 || shape.max(Direction.Axis.Z)<1)continue;
            double top=y+shape.max(Direction.Axis.Y);
            if(top>=expected-.5-1e-7 && top<=expected+.5+1e-7)highest=Math.max(highest,top);
        }
        helper.assertTrue(Double.isFinite(highest),message+" 支持面が存在する");
        return highest;
    }

    private static void clearHead(GameTestHelper helper, FixedTerrain.Column column, int x, int z,
                                  double standing, String message) {
        var at=new BlockPos.MutableBlockPos();
        for(int y=(int)Math.floor(standing);y<(int)Math.ceil(standing+2);y++) {
            var state=column.state(y);
            helper.assertTrue(state.getFluidState().isEmpty(),message+" 乾いた頭上");
            var shape=state.getCollisionShape(EmptyBlockGetter.INSTANCE,at.set(x,y,z));
            helper.assertTrue(shape.isEmpty() || Math.min(standing+2,y+shape.max(Direction.Axis.Y))
                    <=Math.max(standing,y+shape.min(Direction.Axis.Y))+1e-7,message+" 頭上2B");
        }
    }

    @GameTest(template="empty", templateNamespace=AshenFrontierWorld.MOD_ID, timeoutTicks=2400)
    public static void infrastructureWalkwaysUseActualCollisionColumns(GameTestHelper helper) throws Exception {
        var terrain=TerrainBasisGameTests.generator(helper).terrain();
        var cache=new HashMap<Long,FixedTerrain.Column>();
        var walkways=index().getAsJsonArray("walkways");
        helper.assertTrue(!walkways.isEmpty(),"D5の実歩行線が存在する");
        for(var value:walkways) {
            var path=value.getAsJsonObject();String id=path.get("id").getAsString();
            var seen=new HashSet<Long>();
            double distance=0,lastChange=Double.NEGATIVE_INFINITY,previousHeight=0;
            int previousX=0,previousZ=0,count=0;
            for(var sample:path.getAsJsonArray("points_x_z_y")) {
                var point=sample.getAsJsonArray();
                int x=point.get(0).getAsInt(),z=point.get(1).getAsInt();
                double height=point.get(2).getAsDouble()+1;
                String message=id+" "+x+","+z;
                if(path.has("corridors"))
                    helper.assertTrue(insideCorridors(path.getAsJsonArray("corridors"),x,z),message+" 実踏面全幅が承認回廊内");
                double high=Double.NEGATIVE_INFINITY,low=Double.POSITIVE_INFINITY;
                for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++) {
                    var column=column(terrain,cache,x+dx,z+dz);
                    double floor=support(helper,column,x+dx,z+dz,height,message);
                    high=Math.max(high,floor);low=Math.min(low,floor);
                    clearHead(helper,column,x+dx,z+dz,height,message);
                }
                helper.assertTrue(Math.abs(high-height)<1e-7 && height-low<=.5+1e-7,message+" 実踏面の高さと全幅");
                long key=((long)(x+16384)<<32)|((long)(z+16384)<<16)|((long)Math.round(height*2)&65535);
                helper.assertTrue(seen.add(key),message+" 同じ踏面の再訪なし");
                if(count++>0) {
                    int dx=Math.abs(x-previousX),dz=Math.abs(z-previousZ);
                    double movement=Math.hypot(dx,dz),delta=Math.abs(height-previousHeight);
                    helper.assertTrue(movement>0 && dx<=1 && dz<=1,message+" 1B実列の連続移動");
                    distance+=movement;
                    if(delta>1e-7) {
                        helper.assertTrue(delta<=.5+1e-7 && distance-lastChange>=4-1e-7,message+" 勾配1/8と段差間隔");
                        lastChange=distance;
                    }
                    double sweepHeight=Math.max(height,previousHeight);
                    for(int sx=Math.min(x,previousX);sx<=Math.max(x,previousX)+1;sx++)
                        for(int sz=Math.min(z,previousZ);sz<=Math.max(z,previousZ)+1;sz++) {
                            var column=column(terrain,cache,sx,sz);
                            double floor=support(helper,column,sx,sz,sweepHeight,message);
                            helper.assertTrue(floor<=sweepHeight+1e-7 && floor>=sweepHeight-.5-1e-7,message+" 掃引中の支持面");
                            clearHead(helper,column,sx,sz,sweepHeight,message);
                        }
                }
                previousX=x;previousZ=z;previousHeight=height;
            }
            helper.assertTrue(count>0,"空でない実歩行線 "+id);
        }
        helper.succeed();
    }

    @GameTest(template="empty", templateNamespace=AshenFrontierWorld.MOD_ID, timeoutTicks=1200)
    public static void earth003MiningRockSurfaceMatchesGeologyAndBlocks(GameTestHelper helper) throws Exception {
        String configured=System.getProperty("ashen_frontier.miningRockSurface","");
        helper.assertTrue(!configured.isBlank(),"003鉱業岩床入力パスが設定されている");
        var input=JsonParser.parseString(Files.readString(Path.of(configured),StandardCharsets.UTF_8)).getAsJsonObject();
        var metrics=input.getAsJsonObject("metrics");
        helper.assertTrue(metrics.get("d5_column_delta").getAsInt()==0,"D5施工列数の増分は0");
        helper.assertTrue(metrics.get("features_delta").getAsInt()==0,"FEATURES増分は0");
        helper.assertTrue(!metrics.get("extra_global_search").getAsBoolean(),"追加の全域探索なし");
        helper.assertTrue(metrics.get("non_r3_changed_cells").getAsInt()==0,"R3以外の舗装を変更しない");
        helper.assertTrue(metrics.get("facility_changed_cells").getAsInt()==0,"施設内部の構造床を変更しない");
        var rockToSlab=input.getAsJsonObject("rock_to_slab");
        var allowedHosts=new HashSet<String>();
        for(var entry:rockToSlab.entrySet()) {
            var rockId=ResourceLocation.parse(entry.getKey());
            var slabId=ResourceLocation.parse(entry.getValue().getAsString());
            helper.assertTrue(BuiltInRegistries.BLOCK.containsKey(rockId),"母岩が登録済み "+rockId);
            helper.assertTrue(BuiltInRegistries.BLOCK.containsKey(slabId),"許可岩半段が登録済み "+slabId);
            var rockState=BuiltInRegistries.BLOCK.get(rockId).defaultBlockState();
            var slabState=BuiltInRegistries.BLOCK.get(slabId).defaultBlockState();
            helper.assertTrue(Math.abs(rockState.getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).max(Direction.Axis.Y)-1.0)<1e-7,
                    "母岩はフルブロック支持面 "+rockId);
            helper.assertTrue(slabState.getBlock() instanceof SlabBlock
                    && Math.abs(slabState.getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).max(Direction.Axis.Y)-0.5)<1e-7,
                    "許可岩半段は下半段支持面 "+slabId);
            allowedHosts.add(entry.getKey());
        }
        var generator=TerrainBasisGameTests.generator(helper);
        var terrain=generator.terrain();
        var map=terrain.map();
        var geology=map.geology();
        var profiles=geology.getAsJsonObject("profiles");
        String saltPrefix=geology.get("thickness_salt").getAsString();
        long seed=map.seed();
        var settings=helper.getLevel().registryAccess().registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random=RandomState.create(settings,helper.getLevel().registryAccess().lookupOrThrow(Registries.NOISE),1);
        var chunkCache=new HashMap<ChunkPos,net.minecraft.world.level.chunk.ChunkAccess>();
        var samples=input.getAsJsonArray("boundary_samples");
        helper.assertTrue(!samples.isEmpty(),"境界・岩半段標本が存在する");
        for(var value:samples) {
            var sample=value.getAsJsonObject();
            var xyz=sample.getAsJsonArray("xyz");
            int x=xyz.get(0).getAsInt(),y=xyz.get(1).getAsInt(),z=xyz.get(2).getAsInt();
            String label=sample.get("category").getAsString()+" "+sample.get("segment_id").getAsString()+" "+x+","+y+","+z;
            helper.assertTrue(map.region(x,z)==sample.get("region").getAsInt(),"地域一致 "+label);
            int gid=map.geologyProfile(x,z);
            helper.assertTrue(gid==sample.get("geology_profile").getAsInt(),"地質プロファイル一致 "+label);
            var original=FixedUnderground.voxels(terrain.underground().cell(x,z),x,z);
            String host=null;
            if(original!=null) {
                var hostState=original.state(y,1);
                if(hostState!=null) {
                    String id=BuiltInRegistries.BLOCK.getKey(hostState.getBlock()).toString();
                    if(allowedHosts.contains(id))host=id;
                }
            }
            if(host==null) {
                var profile=profiles.getAsJsonObject(Integer.toString(gid));
                var dip=profile.getAsJsonObject("dip");
                var anchor=dip.getAsJsonArray("anchor_xz");
                var grad=dip.getAsJsonArray("gradient_xz");
                double top=profile.get("reference_y").getAsDouble()
                        +(x-anchor.get(0).getAsDouble())*grad.get(0).getAsDouble()
                        +(z-anchor.get(1).getAsDouble())*grad.get(1).getAsDouble()
                        +TerrainMath.fbm(seed,"d4_fold",x,z,840)*18.0
                        +TerrainMath.fbm(seed,"d4_fold_local",x,z,310)*6.0;
                host=profile.get("basement").getAsString();
                var layers=profile.getAsJsonArray("layers_top_to_bottom");
                for(int i=0;i<layers.size();i++) {
                    var layer=layers.get(i).getAsJsonObject();
                    var range=layer.getAsJsonArray("thickness_blocks");
                    String salt=saltPrefix+":"+gid+":"+layer.get("id").getAsString();
                    top-=range.get(0).getAsInt()+(range.get(1).getAsInt()-range.get(0).getAsInt())
                            *TerrainMath.noise(seed,salt,x,z,570+i*137);
                    if(y>Math.round(top)) {host=layer.get("rock").getAsString();break;}
                }
            }
            helper.assertTrue(host.equals(sample.get("native_rock").getAsString()),
                    "Java/Pythonの地質母岩一致 "+label+" java="+host);
            var column=terrain.column(x,z);
            var block002=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(sample.get("earth_002_block").getAsString())).defaultBlockState();
            var block003=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(sample.get("earth_003_block").getAsString())).defaultBlockState();
            helper.assertTrue(column.state(y).equals(block002),"earth_002の実列は未上書き "+label);
            double max002=block002.getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).max(Direction.Axis.Y);
            double max003=block003.getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).max(Direction.Axis.Y);
            helper.assertTrue(Math.abs(max002-max003)<1e-7,"置換前後で支持面高さ不変 "+label);
            var pos=new ChunkPos(x>>4,z>>4);
            var chunk=chunkCache.computeIfAbsent(pos,p-> {
                try {return TerrainBasisGameTests.chunk(helper,generator,p,random);}
                catch(Exception e) {throw new RuntimeException(e);}
            });
            helper.assertTrue(chunk.getBlockState(new BlockPos(x,y,z)).equals(block002),"実チャンクのearth_002一致 "+label);
            helper.assertTrue(chunk.getBlockState(new BlockPos(x,y+1,z)).isAir()
                    && chunk.getBlockState(new BlockPos(x,y+2,z)).isAir(),"実チャンクの頭上2B確保 "+label);
        }
        helper.succeed();
    }

    private static boolean insideCorridors(JsonArray corridors,int x,int z) {
        for(var value:corridors) {
            var p=value.getAsJsonArray();
            double ax=p.get(0).getAsDouble(),az=p.get(1).getAsDouble();
            double vx=p.get(2).getAsDouble()-ax,vz=p.get(3).getAsDouble()-az;
            double half=p.get(4).getAsDouble(),length=vx*vx+vz*vz;
            boolean inside=true;
            for(int dx=0;dx<=2;dx+=2)for(int dz=0;dz<=2;dz+=2) {
                double t=length==0?0:Math.clamp(((x+dx-ax)*vx+(z+dz-az)*vz)/length,0,1);
                double ox=x+dx-ax-t*vx,oz=z+dz-az-t*vz;
                if(ox*ox+oz*oz>half*half+1e-7)inside=false;
            }
            if(inside)return true;
        }
        return false;
    }
}
