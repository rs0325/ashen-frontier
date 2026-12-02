package io.github.rs0325.ashenfrontier.world;

import com.mojang.serialization.Lifecycle;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("ashen_frontier_shelter")
@PrefixGameTestTemplate(false)
public final class ShelterGameTests {
    private static final class Fixture implements AutoCloseable {
        final ServerLevel level;
        final LevelStorageSource.LevelStorageAccess access;
        Fixture(GameTestHelper h) throws Exception {
            var server=h.getLevel().getServer();var registry=h.getLevel().registryAccess();
            var preset=registry.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(
                    ResourceKey.create(Registries.WORLD_PRESET,AshenFrontierCore.id("fixed_map"))).value();
            var initial=(FixedMapChunkGenerator)preset.createWorldDimensions().overworld();
            byte[] manifest;
            try(var stream=ShelterGameTests.class.getResourceAsStream("/data/ashen_frontier/fixed_map/earth_002/manifest.json")) {manifest=stream.readAllBytes();}
            var version=new MapVersion("earth_002",1,java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(manifest)));
            var generator=new FixedMapChunkGenerator(((FixedMapBiomeSource)initial.getBiomeSource()).withMapVersion(version),version);
            var type=registry.registryOrThrow(Registries.DIMENSION_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE,AshenFrontierCore.id("fixed_map")));
            var data=new PrimaryLevelData(server.getWorldData().getLevelSettings(),new WorldOptions(60,false,false),PrimaryLevelData.SpecialWorldProperty.NONE,Lifecycle.stable());
            access=LevelStorageSource.createDefault(Files.createTempDirectory(Path.of("."),"shelter-60-")).createAccess("fixture");
            level=new ServerLevel(server,Util.backgroundExecutor(),access,data,Level.OVERWORLD,new LevelStem(type,generator),
                    LoggerChunkProgressListener.createCompleted(),false,60,List.of(),false,null);
        }
        @Override public void close() throws Exception {
            var drained=new java.util.concurrent.atomic.AtomicBoolean();
            var server=level.getServer();
            // 寝台のPOI登録を、保存先のI/Oを閉じる前に処理する。
            server.tell(new net.minecraft.server.TickTask(server.getTickCount(),()->drained.set(true)));
            server.managedBlock(drained::get);
            level.close();access.close();
        }
    }

    @GameTest(batch="shelter",template="empty",timeoutTicks=2400)
    public static void generatedShelterRoutesWaterAndOrigins(GameTestHelper h) throws Exception {
        try(var fixture=new Fixture(h)) {
            var level=fixture.level;
            FixedShelter.initialize(level);
            var data=FixedShelter.data();
            var place=FixedShelter.location(level);
            var delivery=FixedWaterSources.initialPlacement(((FixedMapChunkGenerator)level.getChunkSource().getGenerator()).mapVersion()).getAsJsonObject("initial_stock");
            h.assertTrue(data.get("shared_water_kg").getAsInt()==delivery.get("shared_living_clean_kg").getAsInt()+delivery.get("cultivation_clean_kg").getAsInt()
                    &&FixedShelter.position(data,"shared_water_xyz").equals(FixedShelter.position(delivery,"proposed_handoff_x_y_z")),"#123の共有在庫/受渡し座標が不一致です");
            h.assertTrue(place!=null&&place.spawn().equals(AshenFrontierWorld.initialSpawn((FixedMapChunkGenerator)level.getChunkSource().getGenerator())),"位置の引渡しと固定spawnが不一致です");
            requireStanding(h,level,place.spawn().getX()+.5,place.spawn().getZ()+.5,place.spawn().getY());
            int checked=0;
            for(var value:data.getAsJsonObject("routes_x_z_support_y").entrySet())for(var row:value.getValue().getAsJsonArray()) {
                var point=row.getAsJsonArray();double x=point.get(0).getAsDouble(),z=point.get(1).getAsDouble(),y=point.get(2).getAsDouble()+1;
                for(double dx:new double[]{.3,1,1.7})for(double dz:new double[]{.3,1,1.7}) {
                    double actual=supportY(level,x+dx,z+dz,y);
                    boolean supported=Double.isFinite(actual)&&standing(level,x+dx,z+dz,actual);
                    h.assertTrue(supported,"完成2B幅の支持/頭上/水域が未達: "+value.getKey()+" "+x+","+y+","+z+" offset="+dx+","+dz);
                }
                checked++;
            }
            visibility(h,level,data);
            lightingAndSides(h,level,data);
            var surface=FixedShelter.position(data,"surface_entrance_xyz");
            for(double dx:new double[]{.3,1,1.7})for(double dz:new double[]{.3,1,1.7})
                requireStanding(h,level,surface.getX()-2+dx,surface.getZ()+dz,surface.getY());
            // 新施工で既存のD5接続を埋めない。近傍の全踏面を実列で照合する。
            var resource=level.getServer().getResourceManager().getResource(AshenFrontierCore.id("fixed_map/earth_002/index.json")).orElseThrow();
            try(var reader=resource.openAsReader()) {
                var index=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                for(var value:index.getAsJsonArray("walkways"))for(var entry:value.getAsJsonObject().getAsJsonArray("points_x_z_y")) {
                    var point=entry.getAsJsonArray();double x=point.get(0).getAsDouble(),z=point.get(1).getAsDouble(),y=point.get(2).getAsDouble();
                    if(x< -6700||x> -6660||z< -8240||z> -8170)continue;
                    requireStanding(h,level,x+1,z+1,y+1);
                }
            }
            for(int x=-6680;x< -6676;x++)for(int z=-8198;z< -8194;z++) {
                var p=new BlockPos(x,83,z);
                h.assertTrue(level.getBlockState(p).is(io.github.rs0325.ashenfrontier.core.catalog.NatureContent.block("fertile_soil")),"16面が欠損しています");
                h.assertTrue(ShelterSoil.origin(level,p)!=null&&ShelterSoil.origin(level,p).profile().equals("shelter_food_soil"),"初期床の根由来がありません");
                h.assertTrue(level.getMaxLocalRawBrightness(p.above())>=9,"栽培床の照明が不足しています");
            }
            var at=FixedShelter.position(data,"shared_water_xyz");
            var chest=(Container)level.getBlockEntity(at);
            h.assertTrue(water(chest)==336,"共有水の初期量が不正です");
            var waterOrigin=chest.getItem(0).get(FoodProperties.ORIGIN);
            var soilOrigin=ShelterSoil.origin(level,new BlockPos(-6680,83,-8198));
            h.assertTrue(io.github.rs0325.ashenfrontier.core.food.CultivationRules.waterOrigin(soilOrigin.mapVersion(),soilOrigin.manifest(),"clean_water",
                    waterOrigin.mapVersion(),waterOrigin.manifest(),waterOrigin.profile(),waterOrigin.state().name()).accepted(),"初期床と共有水の根由来が接続しません");
            for(var species:List.of("barley","soybean","leafy_greens"))
                h.assertTrue(io.github.rs0325.ashenfrontier.core.food.CultivationRules.check(soilOrigin.profile(),soilOrigin.state().name(),species,"fertile_soil","clean_water",true,true).accepted(),"承認種と初期床が不適合です: "+species);
            chest.getItem(0).shrink(1);chest.setChanged();
            var containerTag=level.getBlockEntity(at).saveWithFullMetadata(level.registryAccess());
            var restoredContainer=net.minecraft.world.level.block.entity.BlockEntity.loadStatic(at,level.getBlockState(at),containerTag,level.registryAccess());
            h.assertTrue(restoredContainer instanceof Container&&water((Container)restoredContainer)==335,"標準BE保存で共有水の量/由来が変わりました");
            level.getDataStorage().save();
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            var storage=new net.minecraft.world.level.storage.DimensionDataStorage(fixture.access.getDimensionPath(Level.OVERWORLD).resolve("data").toFile(),
                    net.minecraft.util.datafix.DataFixers.getDataFixer(),level.registryAccess());
            var restored=storage.get(new net.minecraft.world.level.saveddata.SavedData.Factory<>(
                    ()->{throw new AssertionError("共有物資を再初期化しません");},ShelterSoil::load,null),ShelterSoil.ID);
            h.assertTrue(restored!=null&&restored.initialized(),"標準ストレージから共有物資の発行記録を復元できません");
            level.getDataStorage().set(ShelterSoil.ID,restored);
            FixedShelter.initialize(level);
            h.assertTrue(water(chest)==335,"再訪/発行記録の復元で共有水を補充しました");
            var soil=new BlockPos(-6680,83,-8198);
            var origin=ShelterSoil.origin(level,soil);
            normalSoilRecoveryAndPlacement(h,level,soil);
            h.assertTrue(origin.equals(ShelterSoil.origin(level,soil)),"回収土の根由来を再設置で失いました");
            BlockContamination.set(level,soil,new io.github.rs0325.ashenfrontier.core.SoilContamination(.01,0,.05,6.5,20,0));
            h.assertTrue(ShelterSoil.origin(level,soil).state()==io.github.rs0325.ashenfrontier.core.food.FoodOrigin.State.INVALIDATED,"確認された汚染で由来を無効化しません");
            BlockContamination.set(level,soil,io.github.rs0325.ashenfrontier.core.SoilContamination.CLEAN);
            h.assertTrue(ShelterSoil.origin(level,soil).state()==io.github.rs0325.ashenfrontier.core.food.FoodOrigin.State.INVALIDATED,"清浄値の上書きだけで無効化を解除しました");
            com.mojang.logging.LogUtils.getLogger().info("SHELTER_60 routes={} crop_cells=16 shared_water_kg=336 after_revisit=335",checked);
        }
        h.succeed();
    }

    private static boolean exposedLamp(ServerLevel level,BlockPos pos) {
        if(!level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.LANTERN))return false;
        if(!level.getBlockState(pos.above()).isFaceSturdy(level,pos.above(),net.minecraft.core.Direction.DOWN))return false;
        int clear=0;
        for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL)
            if(level.getBlockState(pos.relative(direction)).getCollisionShape(level,pos.relative(direction)).isEmpty())clear++;
        return clear>=2;
    }

    private static void lightingAndSides(GameTestHelper h,ServerLevel level,com.google.gson.JsonObject data) {
        var negative=h.absolutePos(new BlockPos(1,4,1));var sandbox=h.getLevel();
        sandbox.setBlock(negative,net.minecraft.world.level.block.Blocks.LANTERN.defaultBlockState(),2);
        sandbox.setBlock(negative.above(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
        for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL)
            sandbox.setBlock(negative.relative(direction),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
        h.assertTrue(!exposedLamp(sandbox,negative),"負例の天井に埋まる灯りを拒否しません");
        int lights=0;
        for(int x=-6695;x<=-6668;x++)for(int z=-8211;z<=-8191;z++)for(int y=84;y<=118;y++) {
            var at=new BlockPos(x,y,z);
            if(!level.getBlockState(at).is(net.minecraft.world.level.block.Blocks.LANTERN))continue;
            h.assertTrue(exposedLamp(level,at),"灯りの支持/側方の空きが不足: "+at);lights++;
        }
        h.assertTrue(lights>=12,"階段と室内の静的照明を失っています");
        var passage=new java.util.HashSet<BlockPos>();
        for(var entry:data.getAsJsonObject("routes_x_z_support_y").entrySet())for(var row:entry.getValue().getAsJsonArray()) {
            var p=row.getAsJsonArray();int floor=(int)Math.ceil(p.get(2).getAsDouble());
            for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)for(int y=floor+1;y<=floor+3;y++)
                passage.add(new BlockPos(p.get(0).getAsInt()+dx,y,p.get(1).getAsInt()+dz));
        }
        for(var row:data.getAsJsonObject("routes_x_z_support_y").getAsJsonArray("surface_stairs")) {
            var p=row.getAsJsonArray();int floor=(int)Math.ceil(p.get(2).getAsDouble());
            for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL)
                for(int y=floor+1;y<=floor+2;y++) {
                    var at=new BlockPos(p.get(0).getAsInt()+dx,y,p.get(1).getAsInt()+dz).relative(direction);
                    if(passage.contains(at)||y>=114&&at.getX()>=-6688&&at.getX()<=-6684&&at.getZ()>=-8206&&at.getZ()<=-8204)continue;
                    h.assertTrue(!level.getBlockState(at).getCollisionShape(level,at).isEmpty(),"正規開口以外の側面が開放: "+at);
                }
        }
    }

    private static void visibility(GameTestHelper h,ServerLevel level,com.google.gson.JsonObject data) throws Exception {
        var authored=new java.util.HashSet<BlockPos>();
        var resource=level.getServer().getResourceManager().getResource(AshenFrontierCore.id("structures/earth_002/index.json")).orElseThrow();
        io.github.rs0325.ashenfrontier.world.structure.FacilityManifest facility;
        try(var reader=resource.openAsReader()) {
            facility=java.util.Arrays.stream(new com.google.gson.Gson().fromJson(reader,
                    io.github.rs0325.ashenfrontier.world.structure.FacilityManifest[].class)).filter(f->f.id().equals("ashen_frontier:facilities/spawn")).findFirst().orElseThrow();
        }
        for(var piece:facility.pieces()) {
            var template=level.getStructureManager().get(net.minecraft.resources.ResourceLocation.parse(piece.template())).orElseThrow();
            var tag=template.save(new net.minecraft.nbt.CompoundTag());
            var palette=tag.getList("palette",net.minecraft.nbt.Tag.TAG_COMPOUND);
            for(var value:tag.getList("blocks",net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                var block=(net.minecraft.nbt.CompoundTag)value;
                if(palette.getCompound(block.getInt("state")).getString("Name").equals("minecraft:structure_void"))continue;
                var pos=block.getList("pos",net.minecraft.nbt.Tag.TAG_INT);
                authored.add(facility.transform(new BlockPos(pos.getInt(0)+piece.offset()[0],pos.getInt(1)+piece.offset()[1],pos.getInt(2)+piece.offset()[2])));
            }
        }
        double maximum=0;
        for(var entry:data.getAsJsonObject("routes_x_z_support_y").entrySet())for(var value:entry.getValue().getAsJsonArray()) {
            var point=value.getAsJsonArray();double x=point.get(0).getAsDouble()+1,z=point.get(1).getAsDouble()+1,y=point.get(2).getAsDouble()+1;
            y=supportY(level,x,z,y);
            var eye=new net.minecraft.world.phys.Vec3(x,y+1.62,z);
            for(int angle=0;angle<360;angle+=3)for(double slope:new double[]{-.125,0,.125}) {
                double dx=angle%90==0?(angle==0?1:angle==180?-1:0):Math.cos(Math.toRadians(angle));
                double dz=angle%90==0?(angle==90?1:angle==270?-1:0):Math.sin(Math.toRadians(angle));
                var direction=new net.minecraft.world.phys.Vec3(dx,slope,dz).normalize();
                var end=eye.add(direction.scale(24.5));
                var hit=level.clip(new net.minecraft.world.level.ClipContext(eye,end,net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,net.minecraft.world.phys.shapes.CollisionContext.empty()));
                double limit=eye.distanceTo(hit.getLocation()),distance=0;
                while(distance<limit) {
                    var p=BlockPos.containing(eye.add(direction.scale(distance+1e-7)));
                    if(!authored.contains(p))break;
                    double boundary=Double.POSITIVE_INFINITY;
                    if(direction.x!=0)boundary=Math.min(boundary,((direction.x>0?p.getX()+1:p.getX())-eye.x)/direction.x);
                    if(direction.y!=0)boundary=Math.min(boundary,((direction.y>0?p.getY()+1:p.getY())-eye.y)/direction.y);
                    if(direction.z!=0)boundary=Math.min(boundary,((direction.z>0?p.getZ()+1:p.getZ())-eye.z)/direction.z);
                    distance=Math.min(limit,boundary);
                    h.assertTrue(distance<=24+1e-6,"完成ワールドの人工見通しが24B超: "+entry.getKey()+" eye="+eye+" direction="+direction+" length="+distance);
                }
                maximum=Math.max(maximum,distance);
            }
        }
        com.mojang.logging.LogUtils.getLogger().info("SHELTER_60 actual_visibility_max_B={}",maximum);
    }

    private static void normalSoilRecoveryAndPlacement(GameTestHelper h,ServerLevel level,BlockPos soil) {
        var p=new net.neoforged.neoforge.common.util.FakePlayer(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"shelter-soil"));
        p.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        p.setPos(soil.getX()-.5,soil.getY()+1,soil.getZ()-.5);
        var drops=new java.util.ArrayList<net.minecraft.world.entity.item.ItemEntity>();
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockDropsEvent> listener=e->{if(e.getLevel()==level&&e.getPos().equals(soil))drops.addAll(e.getDrops());};
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,listener);
        try {
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_SHOVEL));
            h.assertTrue(p.gameMode.destroyBlock(soil),"通常採掘で初期栽培土を回収できません");
            var stack=drops.stream().map(net.minecraft.world.entity.item.ItemEntity::getItem).filter(s->s.has(FoodProperties.ORIGIN)).findFirst().orElseThrow().copy();
            h.assertTrue(ShelterSoil.origin(level,soil)==null,"採掘後の空いた位置に由来が残りました");
            drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);drops.clear();
            var unknown=new net.minecraft.world.item.ItemStack(stack.getItem());
            placeSoil(p,soil,unknown);
            h.assertTrue(ShelterSoil.origin(level,soil)==null,"未知土を同じ座標へ置くと確認済みになりました");
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_SHOVEL));
            h.assertTrue(p.gameMode.destroyBlock(soil),"交換した未知土を回収できません");
            h.assertTrue(drops.stream().noneMatch(e->e.getItem().has(FoodProperties.ORIGIN)),"未知土の回収物へ根由来を発行しました");
            placeSoil(p,soil,stack);
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(listener);
            drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);
        }
    }

    private static void placeSoil(net.minecraft.server.level.ServerPlayer p,BlockPos soil,net.minecraft.world.item.ItemStack stack) {
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,stack);
        var hit=new net.minecraft.world.phys.BlockHitResult(new net.minecraft.world.phys.Vec3(soil.getX()+.5,soil.getY(),soil.getZ()+.5),net.minecraft.core.Direction.UP,soil.below(),false);
        p.gameMode.useItemOn(p,p.serverLevel(),stack,net.minecraft.world.InteractionHand.MAIN_HAND,hit);
    }

    private static int water(Container container) {
        int count=0;
        for(int i=0;i<container.getContainerSize();i++) {
            var stack=container.getItem(i);
            if(!stack.isEmpty()) {
                if(stack.getOrDefault(RelicProperties.CONTENT_MASS,0.)!=1||!stack.has(FoodProperties.EVIDENCE))throw new AssertionError("共有水の内容量/由来が不正です");
                count+=stack.getCount();
            }
        }
        return count;
    }
    private static double supportY(ServerLevel level,double x,double z,double nominal) {
        double highest=Double.NEGATIVE_INFINITY;
        for(int bx=(int)Math.floor(x-.2999);bx<=Math.floor(x+.2999);bx++)for(int bz=(int)Math.floor(z-.2999);bz<=Math.floor(z+.2999);bz++)
            for(int by=(int)Math.floor(nominal)-2;by<=Math.floor(nominal);by++) {
                var p=new BlockPos(bx,by,bz);
                for(var box:level.getBlockState(p).getCollisionShape(level,p).toAabbs()) {
                    double top=by+box.maxY;
                    if(Math.abs(top-nominal)<=.50001&&bx+box.minX<x+.2999&&bx+box.maxX>x-.2999
                            &&bz+box.minZ<z+.2999&&bz+box.maxZ>z-.2999)highest=Math.max(highest,top);
                }
            }
        return highest;
    }
    private static boolean standing(ServerLevel level,double x,double z,double y) {
        var body=new AABB(x-.2999,y,z-.2999,x+.2999,y+2,z+.2999);
        if(!level.noCollision(body))return false;
        boolean support=false;
        for(int bx=(int)Math.floor(body.minX);bx<=Math.floor(body.maxX);bx++)for(int bz=(int)Math.floor(body.minZ);bz<=Math.floor(body.maxZ);bz++) {
            var feet=BlockPos.containing(bx,y,bz);
            if(!level.getFluidState(feet).isEmpty()||!level.getFluidState(feet.above()).isEmpty())return false;
            for(int by=(int)Math.floor(y)-1;by<=Math.floor(y);by++) {
                var p=new BlockPos(bx,by,bz);
                for(var box:level.getBlockState(p).getCollisionShape(level,p).toAabbs())
                    if(Math.abs(by+box.maxY-y)<1e-5&&bx+box.minX<body.maxX&&bx+box.maxX>body.minX&&bz+box.minZ<body.maxZ&&bz+box.maxZ>body.minZ)support=true;
            }
        }
        return support;
    }
    private static void requireStanding(GameTestHelper h,ServerLevel level,double x,double z,double y) {
        h.assertTrue(standing(level,x,z,y),"完成列の支持/頭上2Bがありません: "+x+","+y+","+z);
    }
}
