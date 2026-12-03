package io.github.rs0325.ashenfrontier.survival;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Lifecycle;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.world.FixedMapBiomeSource;
import io.github.rs0325.ashenfrontier.world.FixedMapChunkGenerator;
import io.github.rs0325.ashenfrontier.world.MapVersion;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.core.Direction;
import io.github.rs0325.ashenfrontier.core.MiningRules;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import java.util.HashSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** worldの実配置/採掘と、M4が読み込んだ製法の接続。製法・配布物は変更しない。 */
@GameTestHolder("ashen_frontier_major_materials")
@PrefixGameTestTemplate(false)
public final class MajorMaterialGameTests {
    private static final BlockPos EARTH_002_PEBBLE_GAP = new BlockPos(-6656,102,-8191);

    private static JsonObject protection(ServerLevel level) throws Exception {
        try(var stream=level.getServer().getResourceManager().getResource(AshenFrontierCore.id("structures/earth_002/protection.json")).orElseThrow().open();
                var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)) {return JsonParser.parseReader(reader).getAsJsonObject();}
    }

    private static final class Drops implements AutoCloseable {
        final List<ItemEntity> items=new ArrayList<>();
        final java.util.function.Consumer<BlockDropsEvent> listener;
        Drops(ServerLevel level) {
            listener=e->{if(e.getLevel()==level)items.addAll(e.getDrops());};
            NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,listener);
        }
        void clear() {items.forEach(ItemEntity::discard);items.clear();}
        @Override public void close() {NeoForge.EVENT_BUS.unregister(listener);clear();}
    }

    private static final class Fixture implements AutoCloseable {
        final ServerLevel level;
        final LevelStorageSource.LevelStorageAccess access;
        Fixture(GameTestHelper h,boolean preview) throws Exception {
            var server=h.getLevel().getServer();var registry=h.getLevel().registryAccess();
            var preset=registry.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(
                    ResourceKey.create(Registries.WORLD_PRESET,AshenFrontierCore.id("fixed_map"))).value();
            var generator=(FixedMapChunkGenerator)preset.createWorldDimensions().overworld();
            String selectedVersion=preview?"earth_002":"earth_001";
            try(var stream=server.getResourceManager().getResource(AshenFrontierCore.id("fixed_map/"+selectedVersion+"/manifest.json")).orElseThrow().open()) {
                var version=new MapVersion(selectedVersion,1,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes())));
                generator=new FixedMapChunkGenerator(((FixedMapBiomeSource)generator.getBiomeSource()).withMapVersion(version),version);
            }
            var type=registry.registryOrThrow(Registries.DIMENSION_TYPE).getHolderOrThrow(
                    ResourceKey.create(Registries.DIMENSION_TYPE,AshenFrontierCore.id("fixed_map")));
            var data=new PrimaryLevelData(server.getWorldData().getLevelSettings(),new WorldOptions(59,false,false),PrimaryLevelData.SpecialWorldProperty.NONE,Lifecycle.stable());
            access=LevelStorageSource.createDefault(Files.createTempDirectory(Path.of("."),"materials-59-")).createAccess("fixture");
            level=new ServerLevel(server,Util.backgroundExecutor(),access,data,Level.OVERWORLD,new LevelStem(type,generator),
                    LoggerChunkProgressListener.createCompleted(),false,59,List.of(),false,null);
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

    @GameTest(template="empty",templateNamespace="ashen_frontier_major_materials",timeoutTicks=2400)
    public static void approvedMaterialRaysNormalMiningAndLoadedRecipes(GameTestHelper h) throws Exception {
        for(boolean future:new boolean[]{false,true})try(var fixture=new Fixture(h,true);var drops=new Drops(fixture.level)) {
            var level=fixture.level;var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"materials59"));
            player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            var tool=new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("digging_stick")));
            player.setItemInHand(InteractionHand.MAIN_HAND,tool);
            var axe=new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("hafted_axe")));
            var recovered=new HashMap<Item,Integer>();var representatives=new HashMap<Item,ItemStack>();
            var document=protection(level);int mined=0,gathered=0,supportedPebbles=0,knownPebbleGaps=0;
            if(future) {
                var plan=JsonParser.parseString(Files.readString(Path.of(System.getProperty("ashen_frontier.naturalWoodInput")))).getAsJsonObject();
                for(boolean missing:new boolean[]{false,true}) {
                    var changed=plan.deepCopy();
                    if(missing)changed.getAsJsonArray("gathering_access").remove(0);
                    else changed.getAsJsonArray("replacements").get(0).getAsJsonObject().addProperty("to","minecraft:oak_log[axis=y]");
                    boolean rejected=false;
                    try {requireWoodInput(h,document,changed);}catch(GameTestAssertException expected){rejected=true;}
                    h.assertTrue(rejected,missing?"初期1セル欠落の負例を拒否":"横幹の軸を1値変えた負例を拒否");
                }
                requireWoodInput(h,document,plan);
                for(String key:List.of("replacements","context_replacements"))for(var value:plan.getAsJsonArray(key)) {
                    var row=value.getAsJsonObject();var xyz=row.getAsJsonArray("xyz");
                    var at=new BlockPos(xyz.get(0).getAsInt(),xyz.get(1).getAsInt(),xyz.get(2).getAsInt());
                    var from=BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(),row.get("from").getAsString(),false).blockState();
                    var to=BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(),row.get("to").getAsString(),false).blockState();
                    h.assertTrue(level.getBlockState(at).equals(from),"003入力の置換前実セル: "+at);
                    level.setBlock(at,to,Block.UPDATE_CLIENTS);
                }
                document.add("gathering_access",plan.getAsJsonArray("gathering_access"));
                var floating=new ArrayList<String>();
                for(var value:plan.getAsJsonArray("gathering_access")) {
                    var xyz=value.getAsJsonObject().getAsJsonArray("xyz");
                    var at=new BlockPos(xyz.get(0).getAsInt(),xyz.get(1).getAsInt(),xyz.get(2).getAsInt());
                    var base=level.getBlockState(at).getShape(level,at).bounds();
                    var contact=Shapes.create(new AABB(base.minX,base.minY-.00001,base.minZ,base.maxX,base.minY,base.maxZ));
                    var below=level.getBlockState(at.below());
                    if(!Shapes.joinIsNotEmpty(contact,below.getCollisionShape(level,at.below()).move(0,-1,0),BooleanOp.AND))
                        floating.add(at+" below="+below);
                }
                h.assertTrue(floating.isEmpty(),"003初期67セルの浮遊"+floating.size()+"件: "+floating);

            }
            var collected=new ArrayList<BlockPos>();
            for(var phase:List.of("gathering_access","resource_access"))for(var value:document.getAsJsonArray(phase)) {
                var row=value.getAsJsonObject();var p=row.getAsJsonArray("xyz");var at=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());
                h.assertTrue(BuiltInRegistries.BLOCK.getKey(level.getBlockState(at).getBlock()).toString().equals(row.get("block").getAsString()),"FEATURESで承認セルに材料が存在: "+at);
                player.setItemInHand(InteractionHand.MAIN_HAND,phase.equals("resource_access")?tool:(row.get("block").getAsString().endsWith(":fallen_log")||row.get("block").getAsString().equals("minecraft:oak_log"))?axe:ItemStack.EMPTY);
                var eye=row.getAsJsonArray("eye_xyz");player.setPos(eye.get(0).getAsDouble(),eye.get(1).getAsDouble()-player.getEyeHeight(),eye.get(2).getAsDouble());
                requireStanding(h,player);
                var aim=row.getAsJsonArray("aim_xyz");var end=new Vec3(aim.get(0).getAsDouble(),aim.get(1).getAsDouble(),aim.get(2).getAsDouble());
                if(row.get("block").getAsString().equals("ashen_frontier:loose_pebble")) {
                    if(requirePebbleSupport(h,level,at))supportedPebbles++;else knownPebbleGaps++;
                    end=Vec3.atBottomCenterOf(at).add(0,1/16.0,0);
                    boolean reachable=false;
                    // 低い輪郭を、近傍の支持と頭上空間がある実際の足場から選ぶ。
                    search: for(double dy:new double[]{0,-.5,.5,-1,1})
                        for(double dx:new double[]{0,-.5,.5,-1,1})for(double dz:new double[]{0,-.5,.5,-1,1}) {
                            player.setPos(at.getX()+.5+dx,at.getY()+dy,at.getZ()+.5+dz);
                            try {requireStanding(h,player);}catch(GameTestAssertException rejected){continue;}
                            if(player.getEyePosition().distanceTo(end)>player.blockInteractionRange())continue;
                            var ray=level.clip(new ClipContext(player.getEyePosition(),end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
                            if(ray.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK&&ray.getBlockPos().equals(at)) {reachable=true;break search;}
                        }
                    h.assertTrue(reachable,"初期小石の輪郭へ通常の支持足場から到達: "+at);
                }
                h.assertTrue(player.getEyePosition().distanceTo(end)<=player.blockInteractionRange(),"通常の採取到達距離");
                var hit=level.clip(new ClipContext(player.getEyePosition(),end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
                h.assertTrue(hit.getBlockPos().equals(at)&&hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK,"実ワールドの採取rayが届く: "+at+" hit="+hit.getBlockPos()+" location="+hit.getLocation());
                if(future&&phase.equals("gathering_access")) {
                    var state=level.getBlockState(at);
                    boolean wood=state.is(Blocks.OAK_LOG);
                    h.assertTrue(MiningRules.canMine(state,ItemStack.EMPTY)!=wood,"幹は斧、初期小物は素手: "+at);
                    h.assertTrue(MiningRules.canMine(state,new ItemStack(Items.IRON_PICKAXE))!=wood,"不適正な工具で幹を採らない: "+at);
                    if(wood) {
                        h.assertTrue(state.getValue(RotatedPillarBlock.AXIS)!=Direction.Axis.Y,"横幹");
                        h.assertTrue(MaterialData.get(Items.OAK_LOG).orElseThrow().massKg()==1,"通常回収原木1個1kg");
                    }
                }
                drops.clear();
                collected.add(at);
                h.assertTrue(player.gameMode.destroyBlock(at),"本番の適性工具で通常採掘: "+at);
                if(future&&phase.equals("gathering_access"))h.assertTrue(drops.items.stream().mapToInt(e->e.getItem().getCount()).sum()==1,"初期1セル1個の通常回収: "+at);
                for(var entity:drops.items) {
                    var stack=entity.getItem();recovered.merge(stack.getItem(),stack.getCount(),Integer::sum);representatives.putIfAbsent(stack.getItem(),stack.copy());entity.discard();
                }
                if(future) {
                    drops.clear();
                    player.gameMode.destroyBlock(at);
                    h.assertTrue(drops.items.isEmpty()&&level.getBlockState(at).isAir(),"同じセルの2回目は回収0: "+at);
                }
                h.assertTrue(level.getBlockState(at).isAir(),"採掘後に材料を再配置しない");if(phase.equals("resource_access"))mined++;else gathered++;
            }
            h.assertTrue(supportedPebbles==(future?16:15)&&knownPebbleGaps==(future?0:1),"003入力では小石16セルとも接地し、例外を持たない");
            h.assertTrue(gathered==67&&mined==56&&recovered.getOrDefault(Items.CLAY_BALL,0)==64&&recovered.getOrDefault(Items.SAND,0)==32
                    &&recovered.getOrDefault(Items.GRAVEL,0)==8&&!recovered.containsKey(Items.FLINT),"通常採掘で粘土玉64/砂32/砂利8を確保: "+recovered);
            var clay=representatives.get(Items.CLAY_BALL).copyWithCount(2);var sand=representatives.get(Items.SAND).copyWithCount(1);
            for(var form:List.of("pot","lid","tube")) {
                var recipe=(CommonRecipe)level.getRecipeManager().byKey(AshenFrontierCore.id("primitive/form_"+form+"_raw")).orElseThrow().value();
                h.assertTrue(recipe.matches(CraftingInput.of(2,1,List.of(clay,sand)),level),"通常回収品が現行の土器製法に適合: "+form);
            }
            for(var entry:java.util.Map.of("pebble",16,"flint",8,"dry_branch",16,"plant_fiber",20).entrySet())
                h.assertTrue(recovered.getOrDefault(BuiltInRegistries.ITEM.get(AshenFrontierCore.id(entry.getKey())),0).equals(entry.getValue()),"初期4素材の通常回収: "+entry.getKey());
            h.assertTrue(recovered.getOrDefault(Items.OAK_LOG,0)==7,"適性工具で倒木7Bから木材を回収");
            var pebble=representatives.get(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("pebble"))).copyWithCount(1);
            matches(h,level,"hearth",CraftingInput.of(2,2,List.of(pebble,pebble,clay.copyWithCount(1),ItemStack.EMPTY)));
            var pot=new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("ceramic_pot")));pot.set(RelicProperties.CONTENT_MASS,0.0);
            matches(h,level,"water_filter",CraftingInput.of(2,2,List.of(pot,sand,representatives.get(Items.GRAVEL).copyWithCount(1),ItemStack.EMPTY)));
            var generator=(FixedMapChunkGenerator)level.getChunkSource().getGenerator();
            var fresh=new FixedMapChunkGenerator(((FixedMapBiomeSource)generator.getBiomeSource())
                    .withMapVersion(generator.mapVersion()),generator.mapVersion());
            var directory=fixture.access.getLevelPath(LevelResource.ROOT).resolve("collected");
            Files.createDirectories(directory);
            int savedChunks=0;
            for(var pos:collected.stream().map(ChunkPos::new).distinct().toList()) {
                var chunk=level.getChunk(pos.x,pos.z);
                fresh.applyBiomeDecoration(level,chunk,level.structureManager());
                for(var at:collected)h.assertTrue(level.getBlockState(at).isAir(),"再訪の実書込み先でも非復活: "+at);
                var file=directory.resolve(pos.x+"-"+pos.z+".nbt");
                NbtIo.writeCompressed(ChunkSerializer.write(level,chunk),file);
                var saved=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());
                var loaded=ChunkSerializer.read(level,level.getPoiManager(),
                        new RegionStorageInfo("major_material",level.dimension(),"chunk"),pos,saved);
                h.assertTrue(loaded.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES),"保存した生成段階を維持");
                fresh.applyBiomeDecoration(level,loaded,level.structureManager());
                for(boolean restored:pos.equals(new ChunkPos(EARTH_002_PEBBLE_GAP))?new boolean[]{false,true}:new boolean[]{false}) {
                    if(restored) {
                        level.setBlock(EARTH_002_PEBBLE_GAP,BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("loose_pebble")).defaultBlockState(),Block.UPDATE_CLIENTS);
                        h.assertTrue(loaded.getBlockState(EARTH_002_PEBBLE_GAP).isAir(),"負例は保存読込側を変更しない");
                    }
                    boolean rejected=false;
                    try {
                        for(var at:collected) {
                            if(new ChunkPos(at).equals(pos))
                                h.assertTrue(loaded.getBlockState(at).isAir(),"保存読込側の採取物を復活させない: "+at);
                            h.assertTrue(level.getBlockState(at).isAir(),"生成器の書込み先で採取物を復活させない: "+at);
                        }
                    } catch(GameTestAssertException failure) {
                        if(!restored)throw failure;
                        rejected=failure.getMessage().contains("書込み先")&&failure.getMessage().contains(EARTH_002_PEBBLE_GAP.toString());
                    } finally {
                        if(restored)level.setBlock(EARTH_002_PEBBLE_GAP,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
                    }
                    if(restored)h.assertTrue(rejected,"level側へ小石1セルを戻した負例を拒否する");
                }
                savedChunks++;
            }
            com.mojang.logging.LogUtils.getLogger().info(
                    "MAJOR_MATERIALS future_input={} gathered={} mined={} drops={} loaded_recipes=5 supported_pebbles={} known_pebble_gaps={} saved_chunks={} nonreviving_cells={}",
                    future,gathered,mined,recovered,supportedPebbles,knownPebbleGaps,savedChunks,collected.size());
        }
        h.succeed();
    }

    private static void requireWoodInput(GameTestHelper h,JsonObject source,JsonObject plan) {
        var expected=java.util.Map.of("ashen_frontier:loose_pebble",16,"ashen_frontier:loose_flint",8,
                "ashen_frontier:fallen_branch",16,"ashen_frontier:fiber_bundle",20,"minecraft:oak_log",7);
        var counts=new HashMap<String,Integer>();var positions=new HashSet<String>();var original=new HashSet<String>();
        for(var value:source.getAsJsonArray("gathering_access"))original.add(value.getAsJsonObject().get("xyz").toString());
        for(var value:plan.getAsJsonArray("gathering_access")) {
            var row=value.getAsJsonObject();
            h.assertTrue(positions.add(row.get("xyz").toString()),"初期セルは重複しない");
            counts.merge(row.get("block").getAsString(),1,Integer::sum);
        }
        h.assertTrue(counts.equals(expected)&&positions.equals(original),"初期60+7セルと数量を増減しない");
        var logs=new HashSet<String>();
        for(var value:source.getAsJsonArray("gathering_access")) {
            var row=value.getAsJsonObject();
            if(row.get("block").getAsString().equals("ashen_frontier:fallen_log"))logs.add(row.get("xyz").toString());
        }
        var patched=new HashSet<String>();
        for(var value:plan.getAsJsonArray("replacements")) {
            var row=value.getAsJsonObject();
            h.assertTrue(patched.add(row.get("xyz").toString())&&row.get("from").getAsString().equals("ashen_frontier:fallen_log")
                    &&List.of("minecraft:oak_log[axis=x]","minecraft:oak_log[axis=z]").contains(row.get("to").getAsString()),"初期倒木だけを横向きバニラ原木へ1対1置換");
        }
        h.assertTrue(patched.equals(logs),"初期7セルの置換に欠落・追加がない");
        var contexts=plan.getAsJsonArray("context_replacements");
        var supports=java.util.Set.of("[-6656,101,-8191]","[-6651,100,-8181]","[-6650,100,-8182]",
                "[-6652,100,-8181]","[-6655,101,-8191]","[-6670,103,-8190]","[-6650,100,-8181]");
        var changed=new HashSet<String>();
        for(var value:contexts) {
            var support=value.getAsJsonObject();
            h.assertTrue(changed.add(support.get("xyz").toString())
                    &&support.get("from").getAsString().equals("ashen_frontier:concrete_slab[type=bottom,waterlogged=false]")
                    &&support.get("to").getAsString().equals("ashen_frontier:concrete_slab[type=top,waterlogged=false]"),"003支持差分は同じ半段1個の向きだけ変える");
        }
        h.assertTrue(changed.equals(supports),"実測した7支持セルだけを003入力で変更");

    }

    private static boolean requirePebbleSupport(GameTestHelper h,ServerLevel level,BlockPos at) {
        var base=level.getBlockState(at).getShape(level,at).bounds();
        var contact=Shapes.create(new AABB(base.minX,base.minY-.00001,base.minZ,base.maxX,base.minY,base.maxZ));
        var below=level.getBlockState(at.below());
        var support=below.getCollisionShape(level,at.below()).move(0,-1,0);
        boolean touches=Shapes.joinIsNotEmpty(contact,support,BooleanOp.AND);
        var expected=BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("concrete_slab")).defaultBlockState()
                .setValue(SlabBlock.TYPE,SlabType.BOTTOM).setValue(SlabBlock.WATERLOGGED,false);
        // 旧crossでも0.5B浮くこの1セルは、V9（#177）のearth_003で修正する。
        boolean known=level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator generator
                &&generator.mapVersion().mapVersion().equals("earth_002")
                &&at.equals(EARTH_002_PEBBLE_GAP)&&below.equals(expected);
        h.assertTrue(touches||known,"初期小石が支持面に接する（既知の1セルを除く）: "+at+" below="+below);
        return touches;
    }

    @GameTest(template="empty",templateNamespace="ashen_frontier_major_materials",timeoutTicks=2400)
    public static void pebbleSupportGapIsLimitedToKnownEarth002Cell(GameTestHelper h) throws Exception {
        try(var fixture=new Fixture(h,true)) {
            var level=fixture.level;
            var knownBelow=level.getBlockState(EARTH_002_PEBBLE_GAP.below());
            h.assertTrue(!requirePebbleSupport(h,level,EARTH_002_PEBBLE_GAP),"指定の1セルだけを既知の差とする");
            var other=new BlockPos(-6669,105,-8192);
            var original=level.getBlockState(other.below());
            h.assertTrue(requirePebbleSupport(h,level,other),"負例を作る前は接地している");
            level.setBlock(other.below(),knownBelow,Block.UPDATE_CLIENTS);
            boolean rejected=false;
            try {requirePebbleSupport(h,level,other);}catch(GameTestAssertException expected){rejected=true;}
            h.assertTrue(rejected,"別セルの同じ下半段による浮きを拒否");
            level.setBlock(other.below(),original,Block.UPDATE_CLIENTS);
            for(var changed:List.of(Blocks.STONE_SLAB.defaultBlockState(),knownBelow.setValue(SlabBlock.WATERLOGGED,true))) {
                level.setBlock(EARTH_002_PEBBLE_GAP.below(),changed,Block.UPDATE_CLIENTS);
                rejected=false;
                try {requirePebbleSupport(h,level,EARTH_002_PEBBLE_GAP);}catch(GameTestAssertException expected){rejected=true;}
                h.assertTrue(rejected,"指定座標でも異なる直下状態を例外にしない: "+changed);
            }
            level.setBlock(EARTH_002_PEBBLE_GAP.below(),knownBelow,Block.UPDATE_CLIENTS);
        }
        h.succeed();
    }

    private static void requireStanding(GameTestHelper h,FakePlayer player) {
        var level=player.serverLevel();var body=player.getBoundingBox();
        var support=Shapes.empty();
        for(int x=(int)Math.floor(body.minX);x<=Math.floor(body.maxX);x++)for(int z=(int)Math.floor(body.minZ);z<=Math.floor(body.maxZ);z++)
            for(int y=(int)Math.floor(body.minY)-1;y<=Math.floor(body.minY);y++) {
                var p=new BlockPos(x,y,z);
                support=Shapes.or(support,level.getBlockState(p).getCollisionShape(level,p).move(x,y,z));
            }
        var sole=Shapes.create(new AABB(body.minX,body.minY-.00001,body.minZ,body.maxX,body.minY,body.maxZ));
        h.assertTrue(!Shapes.joinIsNotEmpty(sole,support,BooleanOp.ONLY_FIRST),"採取者の足裏を完成実列の支持上面が支える: "+player.position());
        h.assertTrue(level.noCollision(player,body.deflate(0,.00001,0)),"採取者の幅0.6B/高さ1.8Bの空間がある: "+player.position());
    }

    @GameTest(template="empty",templateNamespace="ashen_frontier_major_materials",timeoutTicks=2400)
    public static void floatingHalfSlabMiningPositionIsRejected(GameTestHelper h) throws Exception {
        try(var fixture=new Fixture(h,true)) {
            var player=new FakePlayer(fixture.level,new GameProfile(UUID.randomUUID(),"standing59"));
            var slab=new BlockPos(-6666,103,-8192);
            h.assertTrue(fixture.level.getBlockState(slab).getCollisionShape(fixture.level,slab).max(net.minecraft.core.Direction.Axis.Y)==.5,"負例の支持は実際にY103.5の半段上面");
            player.setPos(-6665.65,104,-8191.35);
            boolean rejected=false;
            try {requireStanding(h,player);}catch(GameTestAssertException expected){rejected=expected.getMessage().contains("足裏");}
            h.assertTrue(rejected,"旧採取証明の目Y105.62/足Y104を負例として拒否する");
            player.setPos(-6665.65,103.5,-8191.35);
            requireStanding(h,player);
        }
        h.succeed();
    }

    @SuppressWarnings("unchecked")
    private static void matches(GameTestHelper h,ServerLevel level,String name,CraftingInput input) {
        var recipe=(Recipe<CraftingInput>)level.getRecipeManager().byKey(AshenFrontierCore.id("primitive/"+name)).orElseThrow().value();
        h.assertTrue(recipe.matches(input,level)&&!recipe.assemble(input,level.registryAccess()).isEmpty(),"通常回収品で現行の組立が成立: "+name);
    }

    @GameTest(template="empty",templateNamespace="ashen_frontier_major_materials",timeoutTicks=2400)
    public static void gravelGuaranteeIsLimitedToApprovedEightCells(GameTestHelper h) throws Exception {
        for(boolean preview:new boolean[]{false,true})try(var fixture=new Fixture(h,preview);var captured=new Drops(fixture.level)) {
            var level=fixture.level;var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"gravel59"));
            player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            var tool=new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("digging_stick")));
            tool.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.FORTUNE),3);
            player.setItemInHand(InteractionHand.MAIN_HAND,tool);
            for(var at:List.of(new BlockPos(-6668,104,-8191),new BlockPos(-6666,104,-8191))) {
                captured.clear();
                level.setBlock(at,Blocks.GRAVEL.defaultBlockState(),Block.UPDATE_CLIENTS);
                h.assertTrue(player.gameMode.destroyBlock(at),"砂利の実採掘");
                var drops=captured.items;
                var expected=preview&&at.getX()==-6668?Items.GRAVEL:Items.FLINT;
                h.assertTrue(drops.size()==1&&drops.getFirst().getItem().is(expected),"幸運IIIの火打石抽選を承認8セルだけ固定。earth_001と対象外は不変 preview="+preview+" at="+at+" drops="+drops.stream().map(e->e.getItem().toString()).toList());
                drops.forEach(ItemEntity::discard);
            }
        }
        h.succeed();
    }
}
