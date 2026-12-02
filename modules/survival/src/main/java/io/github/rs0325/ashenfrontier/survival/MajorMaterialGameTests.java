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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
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
        try(var fixture=new Fixture(h,true);var drops=new Drops(fixture.level)) {
            var level=fixture.level;var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"materials59"));
            player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            var tool=new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("digging_stick")));
            player.setItemInHand(InteractionHand.MAIN_HAND,tool);
            var axe=new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("hafted_axe")));
            var recovered=new HashMap<Item,Integer>();var representatives=new HashMap<Item,ItemStack>();
            var document=protection(level);int mined=0,gathered=0;
            for(var phase:List.of("gathering_access","resource_access"))for(var value:document.getAsJsonArray(phase)) {
                var row=value.getAsJsonObject();var p=row.getAsJsonArray("xyz");var at=new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());
                h.assertTrue(BuiltInRegistries.BLOCK.getKey(level.getBlockState(at).getBlock()).toString().equals(row.get("block").getAsString()),"FEATURESで承認セルに材料が存在: "+at);
                player.setItemInHand(InteractionHand.MAIN_HAND,phase.equals("resource_access")?tool:row.get("block").getAsString().endsWith(":fallen_log")?axe:ItemStack.EMPTY);
                var eye=row.getAsJsonArray("eye_xyz");player.setPos(eye.get(0).getAsDouble(),eye.get(1).getAsDouble()-player.getEyeHeight(),eye.get(2).getAsDouble());
                requireStanding(h,player);
                var aim=row.getAsJsonArray("aim_xyz");var end=new Vec3(aim.get(0).getAsDouble(),aim.get(1).getAsDouble(),aim.get(2).getAsDouble());
                h.assertTrue(player.getEyePosition().distanceTo(end)<=player.blockInteractionRange(),"通常の採取到達距離");
                var hit=level.clip(new ClipContext(player.getEyePosition(),end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
                h.assertTrue(hit.getBlockPos().equals(at)&&hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK,"実ワールドの採取rayが届く: "+at+" hit="+hit);
                drops.clear();
                h.assertTrue(player.gameMode.destroyBlock(at),"本番の適性工具で通常採掘: "+at);
                for(var entity:drops.items) {
                    var stack=entity.getItem();recovered.merge(stack.getItem(),stack.getCount(),Integer::sum);representatives.putIfAbsent(stack.getItem(),stack.copy());entity.discard();
                }
                h.assertTrue(level.getBlockState(at).isAir(),"採掘後に材料を再配置しない");if(phase.equals("resource_access"))mined++;else gathered++;
            }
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
            com.mojang.logging.LogUtils.getLogger().info("MAJOR_MATERIALS gathered={} mined={} drops={} loaded_recipes=5",gathered,mined,recovered);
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
