package io.github.rs0325.ashenfrontier.world;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.catalog.*;
import io.github.rs0325.ashenfrontier.core.water.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("ashen_frontier_water_placement")
@PrefixGameTestTemplate(false)
public final class WaterPlacementGameTests {
    private static MapVersion version() throws Exception {
        String root="/data/ashen_frontier/fixed_map/earth_002/";
        try(var stream=WaterPlacementGameTests.class.getResourceAsStream(root+"manifest.json")) {
            return new MapVersion("earth_002",1,java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes())));
        }
    }
    private static FixedWaterSources fixture(GameTestHelper h) throws Exception {
        var version=version();var provider=new FixedWaterSources(version,new FixedTerrain(version));var level=h.getLevel();
        // 既知の試験worldだけの接続。本番の新規作成判定へ転用しない。
        var file=level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/"+WaterSources.ID+".dat");
        if(WaterSources.accessProvider(level).isEmpty() && Files.notExists(file))
            WaterSources.initializeNewWorld(level,provider.catalogue.map,provider.catalogue.definitions,provider);
        else WaterSources.bindDefinitions(level,provider.catalogue.map,provider.catalogue.definitions,provider);
        return provider;
    }
    private static void columnPatch(ServerLevel level,FixedTerrain terrain,int x,int z,int radius,int low,int high) {
        for(int dz=-radius;dz<=radius;dz++)for(int dx=-radius;dx<=radius;dx++) {
            var c=terrain.column(x+dx,z+dz);
            for(int y=low;y<=high;y++)level.setBlock(new BlockPos(x+dx,y,z+dz),c.state(y),Block.UPDATE_CLIENTS);
        }
    }

    @GameTest(batch="water_placement",template="empty",timeoutTicks=1200)
    public static void approvedIntakeTransfersAndRejectsLiftAndArtificialWall(GameTestHelper h) throws Exception {
        var p=fixture(h);var level=h.getLevel();var intake=new BlockPos(-6460,71,-8175);
        columnPatch(level,p.terrain,-6461,-8175,3,69,77);
        var c=p.terrain.column(intake.getX(),intake.getZ());
        h.assertTrue(c.state(71).is(BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("gneiss"))),"A1訂正どおり露出母岩は片麻岩");
        h.assertTrue(level.getBlockState(new BlockPos(-6461,70,-8175)).getCollisionShape(level,new BlockPos(-6461,70,-8175)).max(net.minecraft.core.Direction.Axis.Y)==1,"既存床の支持");
        var before=WaterTransfers.inspect(level,intake,WaterSourceKey.Kind.AQUIFER);
        h.assertTrue(before.status()==WaterTransfers.Status.SUCCESS,"承認されたA1面");
        var player=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"water-a1"));
        player.setPos(-6460.5,71,-8174.5);
        // core既存のGameTest専用4kg容器。primitive本体をworldへ依存追加しない。
        var pot=new ItemStack(net.minecraft.world.item.Items.BOWL);
        pot.set(RelicProperties.CONTENT_MASS,0.0);pot.set(NatureProperties.QUALITY,AshenFrontierCore.id("raw_water"));
        player.setItemInHand(InteractionHand.MAIN_HAND,pot);
        var moved=WaterTransfers.sourceToContainer(player,intake,WaterSourceKey.Kind.AQUIFER,InteractionHand.MAIN_HAND,4);
        h.assertTrue(moved.movedMg()==4_000_000L && player.getMainHandItem().get(NatureProperties.QUALITY).equals(AshenFrontierCore.id("clean_water")),"有限A1から清浄4kg");
        long remaining=WaterTransfers.inspect(level,intake,WaterSourceKey.Kind.AQUIFER).remainingMg().orElseThrow();
        h.assertTrue(remaining==before.remainingMg().orElseThrow()-4_000_000L,"台帳だけを実移送分減算");
        player.setPos(-6460.5,74,-8174.5);
        h.assertTrue(WaterTransfers.sourceToContainer(player,intake,WaterSourceKey.Kind.AQUIFER,InteractionHand.MAIN_HAND,1).status()==WaterTransfers.Status.ACCESS_DENIED,"容器が水頭より高い");
        level.setBlock(intake,BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("concrete_wall")).defaultBlockState(),Block.UPDATE_CLIENTS);
        h.assertTrue(WaterTransfers.inspect(level,intake,WaterSourceKey.Kind.AQUIFER).status()==WaterTransfers.Status.NO_SOURCE,"人工壁を取水面にしない");
        level.setBlock(intake,c.state(71),Block.UPDATE_CLIENTS);
        h.assertTrue(WaterTransfers.inspect(level,intake.above(3),WaterSourceKey.Kind.AQUIFER).status()==WaterTransfers.Status.NO_SOURCE,"水頭外");
        h.succeed();
    }

    @GameTest(batch="water_placement",template="empty",timeoutTicks=1200)
    public static void aquiferClickUsesOneHandIncludingPrediction(GameTestHelper h) throws Exception {
        var provider=fixture(h);var level=h.getLevel();var intake=new BlockPos(-6460,71,-8175);
        columnPatch(level,provider.terrain,-6461,-8175,3,69,77);
        var client=h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var server=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"aquifer-click"));
        server.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        for(var player:List.of(client,server)) {
            player.setPos(-6460.5,71,-8174.5);
            player.setYRot(-90);player.setYHeadRot(-90);player.setXRot(65);
        }
        for(boolean shift:new boolean[]{false,true})for(boolean full:new boolean[]{false,true}) {
            long before=WaterTransfers.inspect(level,intake,WaterSourceKey.Kind.AQUIFER).remainingMg().orElseThrow();
            for(var player:List.of(client,server)) {
                player.setShiftKeyDown(shift);
                for(var hand:InteractionHand.values()) {
                    var bowl=new ItemStack(net.minecraft.world.item.Items.BOWL);
                    bowl.set(RelicProperties.CONTENT_MASS,full&&hand==InteractionHand.MAIN_HAND?4.0:0.0);
                    bowl.set(NatureProperties.QUALITY,AshenFrontierCore.id("clean_water"));
                    player.setItemInHand(hand,bowl);
                }
            }
            h.assertTrue(server.getYRot()==-90 && server.getXRot()==65,"照準角 yaw="+server.getYRot()+" pitch="+server.getXRot());
            var eye=server.getEyePosition();
            var aim=level.clip(new net.minecraft.world.level.ClipContext(eye,eye.add(server.getViewVector(1).scale(server.blockInteractionRange())),net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.SOURCE_ONLY,server));
            h.assertTrue(aim.getBlockPos().equals(intake),"自然取水面を照準する");
            int packets=0;
            for(var hand:InteractionHand.values()) {
                var result=net.neoforged.neoforge.common.CommonHooks.onItemRightClick(client,hand);
                if(result==null)result=client.getItemInHand(hand).use(level,client,hand).getResult();
                packets++;
                server.gameMode.useItem(server,level,server.getItemInHand(hand),hand);
                if(result.consumesAction())break;
            }
            double expected=full?4:shift?4:1;
            h.assertTrue(packets==2,"地下水を予測で消費せず、両手の要求をサーバーが主手優先で処理する");
            h.assertTrue(server.getMainHandItem().get(RelicProperties.CONTENT_MASS)==expected
                    && server.getOffhandItem().get(RelicProperties.CONTENT_MASS)==0,"通常/Shift/満杯でも片手だけ shift="+shift+" full="+full+" main="+server.getMainHandItem().get(RelicProperties.CONTENT_MASS)+" off="+server.getOffhandItem().get(RelicProperties.CONTENT_MASS));
            h.assertTrue(client.getMainHandItem().get(RelicProperties.CONTENT_MASS)==(full?4.0:0.0)
                    && client.getOffhandItem().get(RelicProperties.CONTENT_MASS)==0,"予測側では水量を変更しない");
            long after=WaterTransfers.inspect(level,intake,WaterSourceKey.Kind.AQUIFER).remainingMg().orElseThrow();
            h.assertTrue(before-after==(full?0:shift?4_000_000:1_000_000),"台帳の減算も片手の実移送分だけ");
        }
        server.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        server.setShiftKeyDown(false);
        var offhand=new ItemStack(net.minecraft.world.item.Items.BOWL);
        offhand.set(RelicProperties.CONTENT_MASS,0.0);
        offhand.set(NatureProperties.QUALITY,AshenFrontierCore.id("clean_water"));
        server.setItemInHand(InteractionHand.OFF_HAND,offhand);
        long before=WaterTransfers.inspect(level,intake,WaterSourceKey.Kind.AQUIFER).remainingMg().orElseThrow();
        server.gameMode.useItem(server,level,server.getOffhandItem(),InteractionHand.OFF_HAND);
        h.assertTrue(server.getOffhandItem().get(RelicProperties.CONTENT_MASS)==1
                && before-WaterTransfers.inspect(level,intake,WaterSourceKey.Kind.AQUIFER).remainingMg().orElseThrow()==1_000_000,
                "主手が容器でなければ副手だけで取水できる");
        h.succeed();
    }

    @GameTest(batch="water_placement",template="empty",timeoutTicks=1200)
    public static void actualBasinsAndFrozenCatalogueStaySeparate(GameTestHelper h) throws Exception {
        var p=fixture(h);var level=h.getLevel();
        var layout=BundledMaps.hydrology(version());
        for(var name:List.of("S05","S06","S16","I10","O10","J15")) {
            var node=layout.nodes().get(name);var at=new BlockPos(node.x(),node.waterY(),node.z());
            var original=p.terrain.column(at.getX(),at.getZ()).state(at.getY());
            level.setBlock(at,original,Block.UPDATE_CLIENTS);
            var snapshot=WaterTransfers.inspect(level,at,WaterSourceKey.Kind.SURFACE);
            h.assertTrue(snapshot.status()==WaterTransfers.Status.SUCCESS,"実河道の位置解決 "+name);
            h.assertTrue(snapshot.definition().orElseThrow().quality().equals(AshenFrontierCore.id("raw_water")),"河道品質4");
            h.assertTrue(snapshot.remainingMg().isPresent(),"淡水は有限");
        }
        BlockPos ocean=null;
        for(int x=-15000;x< -8000;x+=32) {
            var column=p.terrain.column(x,-14992);
            if(p.terrain.map().waterInventoryId(x,-14992)==1 && column.state(62).getFluidState().isSource()) {
                ocean=new BlockPos(x,62,-14992);break;
            }
        }
        h.assertTrue(ocean!=null,"実海のsource列");
        level.setBlock(ocean,p.terrain.column(ocean.getX(),ocean.getZ()).state(ocean.getY()),Block.UPDATE_CLIENTS);
        var sea=WaterTransfers.inspect(level,ocean,WaterSourceKey.Kind.SURFACE);
        h.assertTrue(sea.status()==WaterTransfers.Status.SUCCESS && sea.remainingMg().isEmpty(),"海だけ無限");
        h.assertTrue(sea.definition().orElseThrow().quality().equals(AshenFrontierCore.id("polluted_seawater")),"海の品質8");
        h.assertTrue(p.catalogue.definitions.size()==12,"海＋三流域＋7帯水層＋G01。未使用の固体キーなし");
        var ice=p.catalogue.definitions.stream().filter(d->d.key().localKey().equals("ice_g01")).findFirst().orElseThrow();
        h.assertTrue(ice.stock().orElseThrow().initialMg()==314_663_000_000L,"G01実氷314663個×1kg");
        for(var a:p.catalogue.layout.aquifers) {
            var definition=p.catalogue.definitions.stream().filter(d->d.key().localKey().equals(a.id())).findFirst().orElseThrow();
            h.assertTrue(definition.stock().orElseThrow().initialMg()>0,"上限を流用せず実列の有効域を保持");
        }
        var handoff=FixedWaterSources.initialPlacement(version());
        h.assertTrue(handoff.getAsJsonObject("initial_stock").get("shared_living_clean_kg").getAsInt()
                +handoff.getAsJsonObject("initial_stock").get("cultivation_clean_kg").getAsInt()==336,"#60へ共有336kg");
        h.succeed();
    }

    @GameTest(batch="water_placement",template="empty",timeoutTicks=1200)
    public static void iceParcelPlacementAndNativeWithdrawalDoNotMintWater(GameTestHelper h) throws Exception {
        var provider=fixture(h);var level=h.getLevel();BlockPos nativePos=null,probe=null;
        var restartFile=level.getServer().getWorldPath(LevelResource.ROOT).resolve("water-ice-restart-probe.nbt");
        long jvm=java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();
        boolean restarted=Files.exists(restartFile);
        if(restarted) {
            var saved=net.minecraft.nbt.NbtIo.readCompressed(restartFile,net.minecraft.nbt.NbtAccounter.unlimitedHeap());
            h.assertTrue(saved.getLong("jvm_start")!=jvm,"別JVMからの復元");
            var oldPos=BlockPos.of(saved.getLong("native_pos"));var oldProbe=BlockPos.of(saved.getLong("probe_pos"));
            var oldEntry=level.getChunkAt(oldPos).getData(BlockWaterIce.CHANGES).get(oldPos.asLong());
            level.getChunkAt(oldProbe);
            h.assertTrue(oldEntry!=null && oldEntry.claimed() && oldEntry.mg()==0,"通常ロードしたAnvilに前JVMの搬出済み印");
            h.assertTrue(WaterTransfers.inspectIce(level,oldProbe,level.getBlockState(oldProbe)).remainingMg().orElseThrow()
                    ==saved.getLong("source_mg"),"別JVMでも固体台帳を補充しない");
            var parcel=ItemStack.parse(level.registryAccess(),saved.getCompound("parcel")).orElseThrow();
            h.assertTrue(parcel.getOrDefault(NatureProperties.ICE_WATER_MG,0L)==1_000_000L
                    && parcel.get(NatureProperties.QUALITY).equals(AshenFrontierCore.id("raw_water")),"実回収物の標準NBTも別JVMで復元");
        }
        LogUtils.getLogger().info("WATER_ICE_RESTART restored_previous_jvm={} current_jvm_start={}",restarted,jvm);
        outer:for(int z=-13090;z< -13070;z++)for(int x=-10215;x< -10185;x++) {
            var column=provider.terrain.column(x,z);
            for(int y=column.surfaceY()-7;y<=column.surfaceY();y++) {
                var pos=new BlockPos(x,y,z);
                if(y>=level.getMaxBuildHeight() || !FixedWaterSources.ice(column.state(y)) || BlockWaterIce.claimed(level,pos))continue;
                if(nativePos==null)nativePos=pos;
                else if(nativePos.distSqr(pos)>64) {probe=pos;break outer;}
            }
        }
        h.assertTrue(nativePos!=null && probe!=null,"実G01の未搬出氷と残量照合面");
        var original=provider.terrain.column(nativePos.getX(),nativePos.getZ()).state(nativePos.getY());
        for(var pos:List.of(nativePos,probe)) {
            var c=provider.terrain.column(pos.getX(),pos.getZ());
            level.setBlock(pos,c.state(pos.getY()),Block.UPDATE_CLIENTS);
            h.assertTrue(level.getBlockState(pos).equals(c.state(pos.getY())),"高さ内の実氷");
        }
        level.setBlock(nativePos.below(),provider.terrain.column(nativePos.getX(),nativePos.getZ()).state(nativePos.getY()-1),Block.UPDATE_CLIENTS);
        var probeState=level.getBlockState(probe);
        long before=WaterTransfers.inspectIce(level,probe,probeState).remainingMg().orElseThrow();
        var player=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ice-hooks"));
        player.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(nativePos.getX()-.5,nativePos.getY(),nativePos.getZ()+.5);
        var tool=new ItemStack(net.minecraft.world.item.Items.DIAMOND_PICKAXE);
        tool.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH),1);
        var drops=new ArrayList<net.minecraft.world.entity.item.ItemEntity>();
        var watched=Set.of(nativePos,nativePos.east());
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockDropsEvent> capture=event->{
            if(event.getLevel()==level && watched.contains(event.getPos()))drops.addAll(event.getDrops());
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,capture);
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND,tool);
            h.assertTrue(player.gameMode.destroyBlock(nativePos),"通常の採掘経路で自然氷を破壊");
            h.assertTrue(level.getBlockState(nativePos).isAir() && drops.size()==1,"自然氷を一個回収");
            var stack=drops.getFirst().getItem().copy();drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);drops.clear();
            h.assertTrue(stack.getOrDefault(NatureProperties.ICE_WATER_MG,0L)==1_000_000L,"自然分岐の本番フックが1kgを搬出");
            h.assertTrue(stack.get(NatureProperties.QUALITY).equals(AshenFrontierCore.id("raw_water")),"G01の品質4");
            h.assertTrue(BlockWaterIce.claimed(level,nativePos),"採取フックが自然位置を回収済みにする");
            h.assertTrue(WaterTransfers.inspectIce(level,probe,probeState).remainingMg().orElseThrow()==before-1_000_000L,"固体予算を一度だけ減算");
            var ops=level.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            stack=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,stack).getOrThrow()).getOrThrow();
            player.setItemInHand(InteractionHand.MAIN_HAND,stack);
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(nativePos.below()),
                    net.minecraft.core.Direction.UP,nativePos.below(),false);
            var placed=player.gameMode.useItemOn(player,level,player.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            h.assertTrue(placed.consumesAction() && player.getMainHandItem().isEmpty(),"最後の一個を通常設置");
            var chunk=level.getChunkAt(nativePos);
            var entry=chunk.getData(BlockWaterIce.CHANGES).get(nativePos.asLong());
            h.assertTrue(entry!=null && entry.mg()==1_000_000L && entry.claimed(),"設置フックが量と元位置の印を保持");
            var saved=net.minecraft.world.level.chunk.storage.ChunkSerializer.write(level,chunk);
            var file=Files.createTempFile(level.getServer().getWorldPath(LevelResource.ROOT),"water-ice-",".nbt");
            try {
                net.minecraft.nbt.NbtIo.writeCompressed(saved,file);
                var loaded=net.minecraft.nbt.NbtIo.readCompressed(file,net.minecraft.nbt.NbtAccounter.unlimitedHeap());
                var restored=net.minecraft.world.level.chunk.storage.ChunkSerializer.read(level,level.getPoiManager(),
                        new net.minecraft.world.level.chunk.storage.RegionStorageInfo("water_ice_test",level.dimension(),"chunk"),chunk.getPos(),loaded);
                h.assertTrue(restored.getData(BlockWaterIce.CHANGES).get(nativePos.asLong()).equals(entry)
                        && restored.getBlockState(nativePos).equals(original),"実チャンクの圧縮保存・再読込");
                chunk.removeData(BlockWaterIce.CHANGES);
                chunk.readAttachmentsFromNBT(level.registryAccess(),loaded.getCompound(net.neoforged.neoforge.attachment.AttachmentHolder.ATTACHMENTS_NBT_KEY));
            } finally {Files.deleteIfExists(file);}
            level.getDataStorage().save();
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            WaterSources.bindDefinitions(level,provider.catalogue.map,provider.catalogue.definitions,provider);
            h.assertTrue(WaterTransfers.inspectIce(level,probe,probeState).remainingMg().orElseThrow()==before-1_000_000L,"台帳の保存・再接続でも補充しない（実ファイルの読込は次JVMで照合）");
            var base=nativePos.west();var destination=nativePos.east();
            level.setBlockAndUpdate(destination,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base,Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING,net.minecraft.core.Direction.EAST));
            level.setBlockAndUpdate(base.below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
            h.assertTrue(level.getBlockState(base).triggerEvent(level,base,0,net.minecraft.core.Direction.EAST.get3DDataValue()),"実ピストンが伸長");
            if(level.getBlockEntity(destination) instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity moving)moving.finalTick();
            h.assertTrue(BlockWaterIce.claimed(level,nativePos),"移動後も自然位置の印を保持");
            player.setItemInHand(InteractionHand.MAIN_HAND,tool);
            h.assertTrue(player.gameMode.destroyBlock(destination) && drops.size()==1,"復元後の実移動・再採掘");
            var recovered=drops.getFirst().getItem();
            h.assertTrue(recovered.getOrDefault(NatureProperties.ICE_WATER_MG,0L)==1_000_000L
                    && recovered.get(NatureProperties.QUALITY).equals(AshenFrontierCore.id("raw_water")),"再採掘後も1kgと品質4");
            h.assertTrue(WaterTransfers.inspectIce(level,probe,probeState).remainingMg().orElseThrow()==before-1_000_000L,"置き直し・保存・移動で自然予算を二度使わない");
            var marker=new net.minecraft.nbt.CompoundTag();
            marker.putLong("jvm_start",jvm);marker.putLong("native_pos",nativePos.asLong());marker.putLong("probe_pos",probe.asLong());
            marker.putLong("source_mg",before-1_000_000L);marker.put("parcel",recovered.save(level.registryAccess()));
            net.minecraft.nbt.NbtIo.writeCompressed(marker,restartFile);
            drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);
            h.succeed();
        } finally {net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(capture);}
    }

    @GameTest(batch="water_placement",template="empty",timeoutTicks=1200)
    public static void newSoilsHaveIndependentPollutionAndDepth(GameTestHelper h) throws Exception {
        var p=fixture(h);var terrain=p.terrain;var level=h.getLevel();
        var initial=new BlockPos(-6678,83,-8196);
        level.setBlock(initial,NatureContent.block("fertile_soil").defaultBlockState(),Block.UPDATE_CLIENTS);
        h.assertTrue(BlockContamination.get(level,initial).orElseThrow().equals(SoilContamination.CLEAN),"P1の清浄値");
        var sample=terrain.column(-5572,-6100);var top=sample.contamination(sample.surfaceY());
        h.assertTrue(top.stage(SoilContamination.Kind.METALS)>0 && top.stage(SoilContamination.Kind.ORGANICS)>0,"新版F5に金属/有機の分布");
        h.assertTrue(sample.contamination(sample.surfaceY()-4).stages().equals(SoilContamination.Stages.CLEAN),"深層まで貫通しない");
        h.assertTrue(terrain.map().soilQuality(-5400,-8168)>0,"旧農業域の土の質");
        h.assertTrue(terrain.map().soilQuality(-8152,-5416)==3,"乾燥盆地の劣化土");
        var kinds=SoilContamination.Kind.values();
        int[][] sources={{-7900,-9400},{-5572,-6100},{-8152,-5416},{-7900,-9400},{-7000,-6200},{-6816,-8464}};
        for(int i=0;i<kinds.length;i++) {
            var column=terrain.column(sources[i][0],sources[i][1]);
            h.assertTrue(column.contamination(column.surfaceY()).stage(kinds[i])>0,"新版の汚染源 "+kinds[i]);
            h.assertTrue(column.contamination(column.surfaceY()-4).stage(kinds[i])==0,"汚染を深部へ貫通させない "+kinds[i]);
        }
        h.succeed();
    }

    private record IsolatedWorld(
            ServerLevel level,
            net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess access,
            Path tempDir,
            net.minecraft.world.level.storage.PrimaryLevelData clock
    ) implements AutoCloseable {
        @Override
        public void close() throws Exception {
            level.close();
            access.close();
            try(var walk=Files.walk(tempDir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path->{ try { Files.deleteIfExists(path); } catch(Exception ignored) {} });
            }
        }
    }

    private static IsolatedWorld openIsolatedWorld(GameTestHelper h, String prefix, String dimPrefix) throws Exception {
        var level=h.getLevel();
        var server=level.getServer();
        var tempDir=Files.createTempDirectory(Path.of("."),prefix);
        var preset=net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.WORLD_PRESET,AshenFrontierCore.id("fixed_map"));
        var generator=(FixedMapChunkGenerator)level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET)
                .getHolderOrThrow(preset).value().createWorldDimensions().overworld();
        var type=level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DIMENSION_TYPE)
                .getHolderOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION_TYPE,AshenFrontierCore.id("fixed_map")));
        var clock=new net.minecraft.world.level.storage.PrimaryLevelData(server.getWorldData().getLevelSettings(),
                new net.minecraft.world.level.levelgen.WorldOptions(47,false,false),
                net.minecraft.world.level.storage.PrimaryLevelData.SpecialWorldProperty.NONE,com.mojang.serialization.Lifecycle.stable());
        clock.setGameTime(0);
        var access=net.minecraft.world.level.storage.LevelStorageSource.createDefault(tempDir).createAccess(dimPrefix);
        // WaterSources.dataFileはserverのROOT+dimension()を参照するため、メインOVERWORLDの保存ファイルと衝突しない独立ディメンションキーを使う。
        var isolatedDim=net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                AshenFrontierCore.id(dimPrefix+"_"+UUID.randomUUID().toString().replace("-","")));
        var iso=new ServerLevel(server,net.minecraft.Util.backgroundExecutor(),access,clock,isolatedDim,
                new net.minecraft.world.level.dimension.LevelStem(type,generator),
                net.minecraft.server.level.progress.LoggerChunkProgressListener.createCompleted(),false,47,List.of(),false,null);
        return new IsolatedWorld(iso,access,tempDir,clock);
    }

    @GameTest(batch="water_placement",template="empty",timeoutTicks=1200)
    public static void dynamicWaterSourcesRejectDriedHighIntakeAndAllowRaisedHead(GameTestHelper h) throws Exception {
        var ver=version();
        var terrain=new FixedTerrain(ver);
        var base=new FixedWaterSources(ver,terrain);
        var dynamic=new DynamicWaterSources(ver,base);
        try(var world=openIsolatedWorld(h,"dynamic-water-136-","dynamic_water_test")) {
            var iso=world.level();
            var clock=world.clock();
            // A1の初期残量を低水位(headY=69 < 71)で初期化し、高所取水面が拒否されること・涵養回復で再開・満水上昇帯の解決を検証
            var a1Key=base.catalogue.key(WaterSourceKey.Kind.AQUIFER,"a01_central");
            var a1Def=base.catalogue.definitions.stream().filter(d->d.key().equals(a1Key)).findFirst().orElseThrow();
            long a1Cap=a1Def.stock().orElseThrow().capacityMg();
            long lowRem=a1Cap/2; // h = 60 + 18 * 0.5 = 69.0 (< 71)
            var customDefs=new ArrayList<WaterSourceDefinition>();
            for(var d:base.catalogue.definitions) {
                if(d.key().equals(a1Key)) customDefs.add(new WaterSourceDefinition(a1Key,d.quality(),Optional.of(new WaterSourceDefinition.Stock(a1Cap,lowRem))));
                else customDefs.add(d);
            }
            WaterSources.initializeNewWorld(iso,base.catalogue.map,customDefs,dynamic);
            var intake=new BlockPos(-6460,71,-8175);
            columnPatch(iso,terrain,-6461,-8175,3,69,78);

            // 1) 低下時(h=69.0): y=71の高所取水面はNO_SOURCEで停止する
            h.assertTrue(dynamic.resolve(iso,intake,WaterSourceKey.Kind.AQUIFER).isEmpty(),"動的水位69ではy=71の高所取水面を解決しない");
            h.assertTrue(WaterTransfers.inspect(iso,intake,WaterSourceKey.Kind.AQUIFER).status()==WaterTransfers.Status.NO_SOURCE,"WaterTransfers.inspectもNO_SOURCE");

            // 2) 初期水準へ回復(h=72.0): y=71が再び解決され、AQUIFERは常にflowing=false
            clock.setGameTime(600);
            WaterSources.applyRecharge(iso,a1Key,a1Def.quality(),0,600,a1Def.stock().orElseThrow().initialMg()-lowRem);
            var atInit=dynamic.resolve(iso,intake,WaterSourceKey.Kind.AQUIFER);
            h.assertTrue(atInit.isPresent() && atInit.get().headY()==72 && !atInit.get().flowing(),"初期水準回復でy=71がheadY=72かつflowing=falseで解決");
            var aqInitSnap=WaterTransfers.inspect(iso,intake,WaterSourceKey.Kind.AQUIFER);
            h.assertTrue(aqInitSnap.status()==WaterTransfers.Status.SUCCESS && !aqInitSnap.flowing(),"AQUIFERのWaterTransfers.inspectは常にflowing=false");

            // 3) 満水側へ上昇(h=78.0): 初期水頭以上(y=72..77)の自然透水母岩が解決される
            var raised=new BlockPos(-6460,72,-8175);
            if(terrain.column(raised.getX(),raised.getZ()).state(raised.getY()).equals(terrain.column(intake.getX(),intake.getZ()).state(intake.getY()))) {
                // y=72の隣接列(-6461, -8175)に足場(y=71)と2B空気(y=72,73)を用意する
                iso.setBlock(new BlockPos(-6461,71,-8175),Blocks.STONE.defaultBlockState(),Block.UPDATE_CLIENTS);
                iso.setBlock(new BlockPos(-6461,72,-8175),Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
                iso.setBlock(new BlockPos(-6461,73,-8175),Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
                h.assertTrue(dynamic.resolve(iso,raised,WaterSourceKey.Kind.AQUIFER).isEmpty(),"初期水頭72ではy=72は水頭外");
                clock.setGameTime(1200);
                WaterSources.applyRecharge(iso,a1Key,a1Def.quality(),600,1200,a1Cap-a1Def.stock().orElseThrow().initialMg());
                var atFull=dynamic.resolve(iso,raised,WaterSourceKey.Kind.AQUIFER);
                h.assertTrue(atFull.isPresent() && atFull.get().headY()==78 && !atFull.get().flowing(),"満水上昇後はy=72がheadY=78かつflowing=falseで解決");
            }
        }
        h.succeed();
    }

    @GameTest(batch="water_placement",template="empty",timeoutTicks=1200)
    public static void dynamicWaterSourcesDistinguishFlowingRiversFromLakeAndOcean(GameTestHelper h) throws Exception {
        var ver=version();
        var terrain=new FixedTerrain(ver);
        var base=new FixedWaterSources(ver,terrain);
        var dynamic=new DynamicWaterSources(ver,base);
        var layout=BundledMaps.hydrology(ver);

        // 湖 L10 の所有列を hydrology().owner(x, z) == 9 で直接選出（waterMask による事前除外をしない）
        var lake=layout.lakes().get("L10");
        double sumX=0,sumZ=0;
        for(var pt:lake.outline()) { sumX+=pt.x(); sumZ+=pt.z(); }
        int cx=(int)Math.round(sumX/lake.outline().size());
        int cz=(int)Math.round(sumZ/lake.outline().size());
        BlockPos lakePos=null;
        outerLake:for(int r=0;r<=32;r+=4)for(int dz=-r;dz<=r;dz+=4)for(int dx=-r;dx<=r;dx+=4) {
            int x=cx+dx,z=cz+dz;
            if(terrain.map().hydrology().owner(x,z)==9) {
                var state=terrain.column(x,z).state(lake.surfaceY());
                if(state.getFluidState().isSource()) { lakePos=new BlockPos(x,lake.surfaceY(),z); break outerLake; }
            }
        }
        h.assertTrue(lakePos!=null,"湖L10(owner=9)の内部source列が見つかること");

        try(var world=openIsolatedWorld(h,"dynamic-water-297-","dynamic_water_flowing")) {
            var iso=world.level();
            WaterSources.initializeNewWorld(iso,base.catalogue.map,base.catalogue.definitions,dynamic);

            // 1) 実座標の主要河道ノード (S05, S06, S16, J15) および全8河道区間が flowing == true を返す
            for(var name:List.of("S05","S06","S16","J15")) {
                var node=layout.nodes().get(name);
                var at=new BlockPos(node.x(),node.waterY(),node.z());
                iso.setBlock(at,terrain.column(at.getX(),at.getZ()).state(at.getY()),Block.UPDATE_CLIENTS);
                var snap=WaterTransfers.inspect(iso,at,WaterSourceKey.Kind.SURFACE);
                h.assertTrue(snap.status()==WaterTransfers.Status.SUCCESS && snap.flowing(),
                        "実河道ノードはflowing=true: "+name);
            }
            h.assertTrue(layout.reaches().size()==8,"earth_002は8河道区間を持つ");
            for(var reach:layout.reaches().values()) {
                var mid=reach.profile().get(reach.profile().size()/2);
                var at=new BlockPos(mid.x(),mid.waterY(),mid.z());
                iso.setBlock(at,terrain.column(at.getX(),at.getZ()).state(at.getY()),Block.UPDATE_CLIENTS);
                var snap=WaterTransfers.inspect(iso,at,WaterSourceKey.Kind.SURFACE);
                h.assertTrue(snap.status()==WaterTransfers.Status.SUCCESS && snap.flowing(),
                        "全河道区間の中点はflowing=true: "+reach.id());
            }

            // 2) 湖 L10 の内部水面は flowing == false
            iso.setBlock(lakePos,terrain.column(lakePos.getX(),lakePos.getZ()).state(lakePos.getY()),Block.UPDATE_CLIENTS);
            var lakeSnap=WaterTransfers.inspect(iso,lakePos,WaterSourceKey.Kind.SURFACE);
            h.assertTrue(lakeSnap.status()==WaterTransfers.Status.SUCCESS && !lakeSnap.flowing(),
                    "湖L10は静水のためflowing=false");

            // 3) 凍結しない海域の海面 (y=63) は flowing == false
            BlockPos oceanSurfacePos=null;
            outerSea:for(int z=-8000;z<=8000;z+=256)for(int x=-15000;x<=15000;x+=256) {
                if(terrain.map().waterInventoryId(x,z)==1 && terrain.column(x,z).state(63).getFluidState().isSource()) {
                    oceanSurfacePos=new BlockPos(x,63,z); break outerSea;
                }
            }
            h.assertTrue(oceanSurfacePos!=null,"凍結しない海域の海面(y=63)source列が見つかること");
            iso.setBlock(oceanSurfacePos,terrain.column(oceanSurfacePos.getX(),oceanSurfacePos.getZ()).state(63),Block.UPDATE_CLIENTS);
            var oceanSnap=WaterTransfers.inspect(iso,oceanSurfacePos,WaterSourceKey.Kind.SURFACE);
            h.assertTrue(oceanSnap.status()==WaterTransfers.Status.SUCCESS && oceanSnap.remainingMg().isEmpty() && !oceanSnap.flowing(),
                    "凍結しない海域の海面(y=63)は静水のためflowing=false");

            // 3b) 湖 L10 と流入河道 R05U (owner=4)・流出河道 R05A (owner=1) の境界で、湖側は false・河道側は true
            int[][] dirs={{1,0},{-1,0},{0,1},{0,-1}};
            for(var pair:List.of(Map.entry("R05U",4),Map.entry("R05A",1))) {
                String reachId=pair.getKey();
                int expectedOwner=pair.getValue();
                BlockPos bRiver=null,bLake=null;
                var profile=layout.reaches().get(reachId).profile();
                outerBoundary:for(var pt:profile) {
                    int x=pt.x(),z=pt.z(),wy=pt.waterY();
                    for(int dz=-16;dz<=16;dz++)for(int dx=-16;dx<=16;dx++) {
                        int rx=x+dx,rz=z+dz;
                        if(terrain.map().hydrology().owner(rx,rz)!=expectedOwner)continue;
                        for(var d:dirs) {
                            int lx=rx+d[0],lz=rz+d[1];
                            if(terrain.map().hydrology().owner(lx,lz)==9
                                    && terrain.column(rx,rz).state(wy).getFluidState().isSource()
                                    && terrain.column(lx,lz).state(lake.surfaceY()).getFluidState().isSource()) {
                                bRiver=new BlockPos(rx,wy,rz);
                                bLake=new BlockPos(lx,lake.surfaceY(),lz);
                                break outerBoundary;
                            }
                        }
                    }
                }
                h.assertTrue(bRiver!=null && bLake!=null,"湖L10と"+reachId+"の隣接境界が見つかること");
                iso.setBlock(bRiver,terrain.column(bRiver.getX(),bRiver.getZ()).state(bRiver.getY()),Block.UPDATE_CLIENTS);
                iso.setBlock(bLake,terrain.column(bLake.getX(),bLake.getZ()).state(bLake.getY()),Block.UPDATE_CLIENTS);
                var rSnap=WaterTransfers.inspect(iso,bRiver,WaterSourceKey.Kind.SURFACE);
                var lSnap=WaterTransfers.inspect(iso,bLake,WaterSourceKey.Kind.SURFACE);
                h.assertTrue(rSnap.status()==WaterTransfers.Status.SUCCESS && rSnap.flowing(),
                        "L10境界の河道側("+reachId+")はflowing=true");
                h.assertTrue(lSnap.status()==WaterTransfers.Status.SUCCESS && !lSnap.flowing(),
                        "L10境界の湖側("+reachId+"隣接)はflowing=false");
            }

            // 3c) 河口で、河道側は true・海側は false
            BlockPos estuaryRiver=null,estuarySea=null;
            outerEstuary:for(var reachId:List.of("R05C","R06","R16")) {
                var profile=layout.reaches().get(reachId).profile();
                for(int i=profile.size()-1;i>=Math.max(0,profile.size()-80);i--) {
                    var pt=profile.get(i);
                    for(int dz=-16;dz<=16;dz++)for(int dx=-16;dx<=16;dx++) {
                        int rx=pt.x()+dx,rz=pt.z()+dz;
                        int own=terrain.map().hydrology().owner(rx,rz);
                        if(own<1 || own>8 || terrain.map().coastDistance(rx,rz)<0)continue;
                        for(var d:dirs) {
                            int sx=rx+d[0],sz=rz+d[1];
                            if(terrain.map().coastDistance(sx,sz)<0
                                    && terrain.column(rx,rz).state(63).getFluidState().isSource()
                                    && terrain.column(sx,sz).state(63).getFluidState().isSource()) {
                                estuaryRiver=new BlockPos(rx,63,rz);
                                estuarySea=new BlockPos(sx,63,sz);
                                break outerEstuary;
                            }
                        }
                    }
                }
            }
            h.assertTrue(estuaryRiver!=null && estuarySea!=null,"河口の河道側/海側の隣接境界(y=63)が見つかること");
            iso.setBlock(estuaryRiver,terrain.column(estuaryRiver.getX(),estuaryRiver.getZ()).state(63),Block.UPDATE_CLIENTS);
            iso.setBlock(estuarySea,terrain.column(estuarySea.getX(),estuarySea.getZ()).state(63),Block.UPDATE_CLIENTS);
            var estRiverSnap=WaterTransfers.inspect(iso,estuaryRiver,WaterSourceKey.Kind.SURFACE);
            var estSeaSnap=WaterTransfers.inspect(iso,estuarySea,WaterSourceKey.Kind.SURFACE);
            h.assertTrue(estRiverSnap.status()==WaterTransfers.Status.SUCCESS && estRiverSnap.remainingMg().isPresent() && estRiverSnap.flowing(),
                    "河口の河道側はflowing=true");
            h.assertTrue(estSeaSnap.status()==WaterTransfers.Status.SUCCESS && estSeaSnap.remainingMg().isEmpty() && !estSeaSnap.flowing(),
                    "河口の海側はflowing=false");

            // 3d) AQUIFER の照会では常に flowing == false
            var aqPos=new BlockPos(-6460,71,-8175);
            columnPatch(iso,terrain,-6461,-8175,3,69,78);
            var aqSnap=WaterTransfers.inspect(iso,aqPos,WaterSourceKey.Kind.AQUIFER);
            h.assertTrue(aqSnap.status()==WaterTransfers.Status.SUCCESS && !aqSnap.flowing(),
                    "AQUIFER照会は常にflowing=false");
        }

        // 4) 流域 nw05 枯渇時（DEPLETED）でも河道は flowing=true、同一台帳共有の湖 L10 は flowing=false を維持
        var nw05Key=base.catalogue.key(WaterSourceKey.Kind.SURFACE,"nw05");
        var depletedDefs=new ArrayList<WaterSourceDefinition>();
        for(var d:base.catalogue.definitions) {
            if(d.key().equals(nw05Key)) {
                depletedDefs.add(new WaterSourceDefinition(nw05Key,d.quality(),
                        Optional.of(new WaterSourceDefinition.Stock(d.stock().orElseThrow().capacityMg(),0L))));
            } else {
                depletedDefs.add(d);
            }
        }
        try(var world=openIsolatedWorld(h,"dynamic-water-297-dep-","dynamic_water_depleted")) {
            var iso=world.level();
            WaterSources.initializeNewWorld(iso,base.catalogue.map,depletedDefs,dynamic);
            var s05=layout.nodes().get("S05");
            var riverPos=new BlockPos(s05.x(),s05.waterY(),s05.z());
            iso.setBlock(riverPos,terrain.column(riverPos.getX(),riverPos.getZ()).state(riverPos.getY()),Block.UPDATE_CLIENTS);
            var depletedRiver=WaterTransfers.inspect(iso,riverPos,WaterSourceKey.Kind.SURFACE);
            h.assertTrue(depletedRiver.status()==WaterTransfers.Status.DEPLETED && depletedRiver.flowing(),
                    "nw05枯渇時の河道S05はDEPLETEDかつflowing=true");

            iso.setBlock(lakePos,terrain.column(lakePos.getX(),lakePos.getZ()).state(lakePos.getY()),Block.UPDATE_CLIENTS);
            var depletedLake=WaterTransfers.inspect(iso,lakePos,WaterSourceKey.Kind.SURFACE);
            h.assertTrue(depletedLake.status()==WaterTransfers.Status.DEPLETED && !depletedLake.flowing(),
                    "nw05枯渇時の湖L10はDEPLETEDかつflowing=false");
        }
        h.succeed();
    }
}
