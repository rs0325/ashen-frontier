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
            var airlock=verifyAirlockDoors(h,level,data);
            for(var value:data.getAsJsonObject("routes_x_z_support_y").entrySet()) {
                var routeAirlock=value.getKey().equals("d5_exit")?airlock:AirlockDoors.EMPTY;
                for(var row:value.getValue().getAsJsonArray()) {
                    var point=row.getAsJsonArray();double x=point.get(0).getAsDouble(),z=point.get(1).getAsDouble(),y=point.get(2).getAsDouble()+1;
                    for(double dx:new double[]{.3,1,1.7})for(double dz:new double[]{.3,1,1.7}) {
                        double actual=supportY(level,x+dx,z+dz,y);
                        boolean supported=Double.isFinite(actual)&&standingWithHeight(level,x+dx,z+dz,actual,2.0,routeAirlock);
                        h.assertTrue(supported,"完成2B幅の支持/頭上/水域が未達: "+value.getKey()+" "+x+","+y+","+z+" offset="+dx+","+dz);
                    }
                    checked++;
                }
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

    @GameTest(batch="shelter",template="empty",timeoutTicks=2400)
    public static void earth003ShelterHeadroomLiningAndProtection(GameTestHelper h) throws Exception {
        var inputPath=Path.of(System.getProperty("ashen_frontier.shelter003Input"));
        var plan=com.google.gson.JsonParser.parseString(Files.readString(inputPath)).getAsJsonObject();
        var sb=plan.getAsJsonArray("shelter_bounds");
        var d5b=plan.getAsJsonArray("d5_connection_bounds");
        var preserved=java.util.stream.Stream.concat(
                io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog.entries().stream()
                        .filter(e->java.util.Set.of("ore","coal","oil","ice").contains(e.kind()))
                        .map(e->"ashen_frontier:"+e.id()),
                java.util.stream.Stream.of("minecraft:ice","minecraft:packed_ice","minecraft:blue_ice"))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var allowedInterior=java.util.Set.of(
                "minecraft:air","minecraft:lantern","minecraft:chest","minecraft:white_bed",
                "minecraft:oak_sign","minecraft:oak_wall_sign",
                "ashen_frontier:concrete_floor","ashen_frontier:concrete_slab",
                "ashen_frontier:reinforced_concrete_floor","ashen_frontier:reinforced_concrete_wall",
                "ashen_frontier:corroded_steel_door","ashen_frontier:fertile_soil");
        try(var fixture=new Fixture(h)) {
            var level=fixture.level;
            FixedShelter.initialize(level);
            var data=FixedShelter.data();
            var addedAuthored=new java.util.HashSet<BlockPos>();
            var lookup=net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup();
            for(var value:plan.getAsJsonArray("replacements")) {
                var row=value.getAsJsonObject();var xyz=row.getAsJsonArray("xyz");
                var pos=new BlockPos(xyz.get(0).getAsInt(),xyz.get(1).getAsInt(),xyz.get(2).getAsInt());
                assertInsideVolume(h,pos,sb,d5b);
                level.getChunkAt(pos);
                var expectedFrom=net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(lookup,row.get("from").getAsString(),false).blockState();
                h.assertTrue(level.getBlockState(pos).equals(expectedFrom),"003置換前の実チャンク状態が不一致: "+pos+" actual="+level.getBlockState(pos)+" expected="+expectedFrom);
            }
            for(var value:plan.getAsJsonArray("context_replacements")) {
                var row=value.getAsJsonObject();var xyz=row.getAsJsonArray("xyz");
                var pos=new BlockPos(xyz.get(0).getAsInt(),xyz.get(1).getAsInt(),xyz.get(2).getAsInt());
                assertInsideVolume(h,pos,sb,d5b);
                level.getChunkAt(pos);
                var before=level.getBlockState(pos);
                h.assertTrue(before.getFluidState().isEmpty(),"003内装が水柱へ干渉: "+pos);
                var beforeId=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(before.getBlock()).toString();
                h.assertTrue(!preserved.contains(beforeId),"003内装がD4保護対象(鉱床/油/氷)へ干渉: "+pos+" "+beforeId);
                addedAuthored.add(pos);
            }
            for(String key:List.of("replacements","context_replacements")) {
                for(var value:plan.getAsJsonArray(key)) {
                    var row=value.getAsJsonObject();var xyz=row.getAsJsonArray("xyz");
                    var pos=new BlockPos(xyz.get(0).getAsInt(),xyz.get(1).getAsInt(),xyz.get(2).getAsInt());
                    var toState=net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(lookup,row.get("to").getAsString(),false).blockState();
                    level.setBlock(pos,toState,net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
                }
            }
            // 1. 全4経路・端の半段・灯りを含め、支持面から有効頭上3.0B以上を実チャンクで検証（d5_exit気密扉は素手開閉可能・頭上2.0B例外）
            int checked=0;
            var airlock=verifyAirlockDoors(h,level,data);
            for(var value:data.getAsJsonObject("routes_x_z_support_y").entrySet()) {
                var routeAirlock=value.getKey().equals("d5_exit")?airlock:AirlockDoors.EMPTY;
                for(var row:value.getValue().getAsJsonArray()) {
                    var point=row.getAsJsonArray();double x=point.get(0).getAsDouble(),z=point.get(1).getAsDouble(),y=point.get(2).getAsDouble()+1;
                    for(double dx:new double[]{.3,1,1.7})for(double dz:new double[]{.3,1,1.7}) {
                        double actual=supportY(level,x+dx,z+dz,y);
                        boolean ok=Double.isFinite(actual)&&standingWithHeight(level,x+dx,z+dz,actual,3.0,routeAirlock);
                        h.assertTrue(ok,"003完成2B幅の支持/頭上3Bが未達: "+value.getKey()+" "+x+","+y+","+z+" offset="+dx+","+dz+" sup="+actual);
                    }
                    checked++;
                }
            }
            // 2. 地上入口(幅2B/頭上3B)と外側接続踏面
            var surface=FixedShelter.position(data,"surface_entrance_xyz");
            for(double dx:new double[]{.3,1,1.7})for(double dz:new double[]{.3,1,1.7})
                h.assertTrue(standingWithHeight(level,surface.getX()-2+dx,surface.getZ()+dz,surface.getY(),3.0),"003地上入口の接続が未達");
            // 3. 照明: 全灯体が天井支持・2面以上開放・通過空間外(3.0B超)
            int lights=0;
            for(int x=sb.get(0).getAsInt();x<=sb.get(3).getAsInt();x++)
                for(int z=sb.get(2).getAsInt();z<=sb.get(5).getAsInt();z++)
                    for(int y=84;y<=117;y++) {
                        var at=new BlockPos(x,y,z);
                        if(!level.getBlockState(at).is(net.minecraft.world.level.block.Blocks.LANTERN))continue;
                        h.assertTrue(exposedLamp(level,at),"003灯りの支持/側方空き不足: "+at);
                        lights++;
                    }
            h.assertTrue(lights==plan.getAsJsonObject("headroom_policy").get("total_shelter_lanterns").getAsInt(),"003照明数が記録と不一致: "+lights);
            // 4. 全面内装: 正規開口を除き自然岩露出0
            var openings=new java.util.HashSet<BlockPos>();
            for(var entry:plan.getAsJsonArray("official_openings")) {
                var b=entry.getAsJsonObject().getAsJsonArray("bounds");
                for(int x=b.get(0).getAsInt();x<=b.get(3).getAsInt();x++)
                    for(int y=b.get(1).getAsInt();y<=b.get(4).getAsInt();y++)
                        for(int z=b.get(2).getAsInt();z<=b.get(5).getAsInt();z++)openings.add(new BlockPos(x,y,z));
            }
            var interiorAir=new java.util.HashSet<BlockPos>();
            for(var entry:data.getAsJsonObject("routes_x_z_support_y").entrySet())for(var row:entry.getValue().getAsJsonArray()) {
                var pt=row.getAsJsonArray();int rx=pt.get(0).getAsInt(),rz=pt.get(1).getAsInt(),fy=(int)Math.ceil(pt.get(2).getAsDouble());
                for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)for(int yy=fy+1;yy<=fy+4;yy++) {
                    var p=new BlockPos(rx+dx,yy,rz+dz);
                    var st=level.getBlockState(p);
                    if(st.isAir()||st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)interiorAir.add(p);
                }
            }
            for(int x=-6683;x<=-6669;x++)for(int z=-8210;z<=-8192;z++)for(int y=84;y<=87;y++) {
                var p=new BlockPos(x,y,z);
                var st=level.getBlockState(p);
                if(st.isAir()||st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)interiorAir.add(p);
            }
            for(var air:interiorAir)for(var dir:net.minecraft.core.Direction.values()) {
                var nb=air.relative(dir);
                if(openings.contains(nb))continue;
                String id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(nb).getBlock()).toString();
                h.assertTrue(allowedInterior.contains(id),"003全面内装に自然岩/対象外材が露出: "+nb+" ("+id+") from "+air);
            }
            // 5. 24B人工見通し（最終AIR込み合成列）
            visibilityWithExtra(h,level,data,addedAuthored);
            // 6. D5 walkways・P1 16面・共有水336kg・初期60+7・材料56の維持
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
                h.assertTrue(level.getBlockState(p).is(io.github.rs0325.ashenfrontier.core.catalog.NatureContent.block("fertile_soil")),"003でP1 16面が欠損");
                h.assertTrue(level.getMaxLocalRawBrightness(p.above())>=9,"003でP1栽培床の照明不足: "+p);
            }
            var waterChest=(Container)level.getBlockEntity(FixedShelter.position(data,"shared_water_xyz"));
            h.assertTrue(water(waterChest)==336,"003で共有水336kgが変化");
            var protRes=level.getServer().getResourceManager().getResource(AshenFrontierCore.id("structures/earth_002/protection.json")).orElseThrow();
            try(var reader=protRes.openAsReader()) {
                var prot=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                for(String key:List.of("gathering_access","resource_access"))for(var row:prot.getAsJsonArray(key)) {
                    var item=row.getAsJsonObject();var xyz=item.getAsJsonArray("xyz");
                    var pos=new BlockPos(xyz.get(0).getAsInt(),xyz.get(1).getAsInt(),xyz.get(2).getAsInt());
                    level.getChunkAt(pos);
                    String actualId=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
                    h.assertTrue(actualId.equals(item.get("block").getAsString()),"003で初期採取/材料露出が変化: "+pos+" "+actualId);
                }
            }
            // 7. 内装材の通常回収と非復活
            verifyInteriorRecovery(h,level,new BlockPos(-6695,86,-8204),"ashen_frontier:reinforced_concrete_floor");
            verifyInteriorRecovery(h,level,new BlockPos(-6690,84,-8206),"ashen_frontier:concrete_slab");
            com.mojang.logging.LogUtils.getLogger().info("SHELTER_176_003 routes={} lanterns={} interior_air={} recoverable_items={}",
                    checked,lights,interiorAir.size(),plan.getAsJsonObject("recoverable_interior_materials").get("total_earth_003_items").getAsInt());
        }
        h.succeed();
    }

    private static void assertInsideVolume(GameTestHelper h,BlockPos pos,com.google.gson.JsonArray sb,com.google.gson.JsonArray d5b) {
        h.assertTrue(pos.getX()>=sb.get(0).getAsInt()&&pos.getX()<=sb.get(3).getAsInt()
                &&pos.getY()>=sb.get(1).getAsInt()&&pos.getY()<=Math.min(sb.get(4).getAsInt(),117)
                &&pos.getZ()>=sb.get(2).getAsInt()&&pos.getZ()<=sb.get(5).getAsInt(),"003保護体積外: "+pos);
        if(pos.getZ()< -8212) {
            h.assertTrue(pos.getX()>=d5b.get(0).getAsInt()&&pos.getX()<=d5b.get(3).getAsInt()
                    &&pos.getY()>=d5b.get(1).getAsInt()&&pos.getY()<=d5b.get(4).getAsInt(),"003 D5接続域外: "+pos);
        }
    }

    private static void verifyInteriorRecovery(GameTestHelper h,ServerLevel level,BlockPos target,String expectedItemId) {
        var player=new net.neoforged.neoforge.common.util.FakePlayer(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"shelter-176"));
        player.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(target.getX()+1.5,target.getY(),target.getZ()+.5);
        var drops=new java.util.ArrayList<net.minecraft.world.entity.item.ItemEntity>();
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockDropsEvent> listener=e->{if(e.getLevel()==level&&e.getPos().equals(target))drops.addAll(e.getDrops());};
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,listener);
        try {
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
            h.assertTrue(player.gameMode.destroyBlock(target),"003内装材を通常採掘できません: "+target);
            h.assertTrue(drops.size()==1&&net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(drops.getFirst().getItem().getItem()).toString().equals(expectedItemId),
                    "003内装材の回収品が不一致: "+target+" drops="+drops.stream().map(e->e.getItem().toString()).toList());
            h.assertTrue(level.getBlockState(target).isAir(),"003内装材の採掘後に空になりません: "+target);
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(listener);
            drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);
        }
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
        visibilityWithExtra(h,level,data,java.util.Set.of());
    }

    private static void visibilityWithExtra(GameTestHelper h,ServerLevel level,com.google.gson.JsonObject data,java.util.Set<BlockPos> extraAuthored) throws Exception {
        var authored=new java.util.HashSet<BlockPos>(extraAuthored);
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
    private record AirlockDoors(java.util.Set<BlockPos> doors,java.util.Set<BlockPos> lintels) {
        static final AirlockDoors EMPTY=new AirlockDoors(java.util.Set.of(),java.util.Set.of());
    }
    private static AirlockDoors verifyAirlockDoors(GameTestHelper h,ServerLevel level,com.google.gson.JsonObject data) {
        var entries=data.getAsJsonArray("d5_airlock_doors_xyz");
        h.assertTrue(entries!=null&&entries.size()==4,"d5_exitの気密扉座標が2か所4枚構成ではありません");
        var doors=new java.util.HashSet<BlockPos>();
        var lintels=new java.util.HashSet<BlockPos>();
        var byZ=new java.util.TreeMap<Integer,java.util.List<BlockPos>>();
        for(var entry:entries) {
            var p=entry.getAsJsonArray();
            var pos=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());
            byZ.computeIfAbsent(pos.getZ(),k->new java.util.ArrayList<>()).add(pos);
        }
        h.assertTrue(byZ.size()==2,"d5_exitの気密扉が2か所エアロック構成ではありません: "+byZ.keySet());
        for(var group:byZ.values()) {
            group.sort(java.util.Comparator.comparingInt(BlockPos::getX));
            h.assertTrue(group.size()==2&&group.get(1).getX()==group.get(0).getX()+1&&group.get(1).getY()==group.get(0).getY(),
                    "d5_exit気密扉が2B幅の両開き対になっていません: "+group);
            net.minecraft.core.Direction pairFacing=null;
            net.minecraft.world.level.block.state.properties.DoorHingeSide firstHinge=null;
            for(int i=0;i<group.size();i++) {
                var lowerPos=group.get(i);
                var upperPos=lowerPos.above();
                var lintelPos=lowerPos.above(2);
                level.getChunkAt(lowerPos);
                var lower=level.getBlockState(lowerPos);
                var upper=level.getBlockState(upperPos);
                var lintel=level.getBlockState(lintelPos);
                h.assertTrue(lower.getBlock() instanceof net.minecraft.world.level.block.DoorBlock door&&door.type().canOpenByHand()
                        &&net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(lower.getBlock()).toString().equals("ashen_frontier:corroded_steel_door"),
                        "d5_exit気密扉が素手開閉可能なcorroded_steel_doorではありません: "+lowerPos+" "+lower);
                h.assertTrue(!lower.getValue(net.minecraft.world.level.block.DoorBlock.OPEN)
                        &&lower.getValue(net.minecraft.world.level.block.DoorBlock.HALF)==net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER,
                        "d5_exit気密扉の下段が閉状態ではありません: "+lowerPos+" "+lower);
                var facing=lower.getValue(net.minecraft.world.level.block.DoorBlock.FACING);
                h.assertTrue(facing.getAxis()==net.minecraft.core.Direction.Axis.Z,
                        "d5_exit気密扉の向きが南北通路を塞ぐ方向ではありません: "+lowerPos+" facing="+facing);
                var hinge=lower.getValue(net.minecraft.world.level.block.DoorBlock.HINGE);
                if(i==0) { pairFacing=facing;firstHinge=hinge; }
                else {
                    h.assertTrue(facing==pairFacing&&hinge!=firstHinge,
                            "d5_exit気密扉が同一FACINGの対向HINGE(両開き)ではありません: "+group);
                }
                h.assertTrue(upper.getBlock()==lower.getBlock()
                        &&!upper.getValue(net.minecraft.world.level.block.DoorBlock.OPEN)
                        &&upper.getValue(net.minecraft.world.level.block.DoorBlock.HALF)==net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER
                        &&upper.getValue(net.minecraft.world.level.block.DoorBlock.FACING)==facing
                        &&upper.getValue(net.minecraft.world.level.block.DoorBlock.HINGE)==hinge,
                        "d5_exit気密扉の上段が不一致です: "+upperPos+" "+upper);
                h.assertTrue(lintel.isCollisionShapeFullBlock(level,lintelPos),
                        "d5_exit気密扉の上部隙間がフルブロックで閉塞されていません: "+lintelPos+" "+lintel);
                doors.add(lowerPos);doors.add(upperPos);lintels.add(lintelPos);
            }
        }
        return new AirlockDoors(doors,lintels);
    }
    private static boolean standing(ServerLevel level,double x,double z,double y) {
        return standingWithHeight(level,x,z,y,2.0,AirlockDoors.EMPTY);
    }
    private static boolean standingWithHeight(ServerLevel level,double x,double z,double y,double height) {
        return standingWithHeight(level,x,z,y,height,AirlockDoors.EMPTY);
    }
    private static boolean standingWithHeight(ServerLevel level,double x,double z,double y,double height,AirlockDoors airlock) {
        var body=new AABB(x-.2999,y,z-.2999,x+.2999,y+height,z+.2999);
        if(airlock.doors().isEmpty()&&airlock.lintels().isEmpty()) {
            if(!level.noCollision(body))return false;
        } else {
            for(int bx=(int)Math.floor(body.minX);bx<=Math.floor(body.maxX);bx++)
                for(int bz=(int)Math.floor(body.minZ);bz<=Math.floor(body.maxZ);bz++)
                    for(int by=(int)Math.floor(body.minY);by<=Math.floor(body.maxY);by++) {
                        var bp=new BlockPos(bx,by,bz);
                        var st=level.getBlockState(bp);
                        if(airlock.doors().contains(bp)&&st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock door&&door.type().canOpenByHand())continue;
                        if(airlock.lintels().contains(bp)&&height>2.0&&by>=y+2.0-1e-5)continue;
                        for(var box:st.getCollisionShape(level,bp).toAabbs())
                            if(box.move(bx,by,bz).intersects(body))return false;
                    }
        }
        boolean support=false;
        for(int bx=(int)Math.floor(body.minX);bx<=Math.floor(body.maxX);bx++)for(int bz=(int)Math.floor(body.minZ);bz<=Math.floor(body.maxZ);bz++) {
            for(int yy=(int)Math.floor(y);yy<Math.ceil(y+height);yy++) {
                if(!level.getFluidState(new BlockPos(bx,yy,bz)).isEmpty())return false;
            }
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
