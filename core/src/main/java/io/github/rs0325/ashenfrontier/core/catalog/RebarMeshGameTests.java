package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RebarMeshGameTests {
    static final List<String> IDS = List.of("exposed_rebar_mesh", "corroded_rebar_mesh",
            "thinned_rebar_mesh", "broken_rebar_mesh",
            "lightly_spalled_reinforced_concrete_mesh", "spalled_reinforced_concrete_mesh", "severely_spalled_reinforced_concrete_mesh",
            "lightly_broken_concrete", "broken_concrete", "severely_broken_concrete",
            "lightly_broken_hollow_concrete", "broken_hollow_concrete", "severely_broken_hollow_concrete",
            "lightly_spalled_brickwork", "spalled_brickwork", "severely_spalled_brickwork",
            "rotten_timber");
    private static final Map<String, Integer> VOLUMES = Map.ofEntries(
            Map.entry("exposed_rebar_mesh", 640), Map.entry("corroded_rebar_mesh", 640),
            Map.entry("thinned_rebar_mesh", 419), Map.entry("broken_rebar_mesh", 296),
            Map.entry("lightly_spalled_reinforced_concrete_mesh", 3840),
            Map.entry("spalled_reinforced_concrete_mesh", 3613),
            Map.entry("severely_spalled_reinforced_concrete_mesh", 2716),
            Map.entry("lightly_broken_concrete", 3744),
            Map.entry("broken_concrete", 3136),
            Map.entry("severely_broken_concrete", 2400),
            Map.entry("lightly_broken_hollow_concrete", 3760),
            Map.entry("broken_hollow_concrete", 3168),
            Map.entry("severely_broken_hollow_concrete", 2576),
            Map.entry("lightly_spalled_brickwork", 3776),
            Map.entry("spalled_brickwork", 3376),
            Map.entry("severely_spalled_brickwork", 2544),
            Map.entry("rotten_timber", 2992));

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void directionalMaterialsKeepTheirGeometryAndFullBlockShapes(GameTestHelper helper) {
        var level=helper.getLevel();var pos=helper.absolutePos(new BlockPos(2,2,2));
        var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"mesh-contact"));
        var entityContext=CollisionContext.of(player);
        int states=0;
        for(String id:IDS) {
            var block=(RuinDirectionalBlock)RelicContent.block(id);var geometry=block.geometry;
            int budget=id.equals("lightly_spalled_reinforced_concrete_mesh")?16:id.contains("reinforced_concrete")?28
                    :id.equals("thinned_rebar_mesh")?16:id.equals("broken_rebar_mesh")?14:geometry.mesh()?12:16;
            helper.assertTrue(geometry.boxes.length<=budget&&block.getStateDefinition().getPossibleStates().size()==6,"box/状態予算: "+id);
            for(var direction:Direction.values()) {
                var boxes=geometry.oriented(direction);
                helper.assertTrue(boxes==geometry.oriented(direction)&&geometry.faces(direction)==geometry.faces(direction),"回転キャッシュ: "+id);
                for(int[] b:boxes)for(int axis=0;axis<3;axis++)
                    helper.assertTrue(0<=b[axis]&&b[axis]<b[axis+3]&&b[axis+3]<=16,"包絡: "+id);
                var state=block.defaultBlockState().setValue(DirectionalBlock.FACING,direction);
                var selected=state.getShape(level,pos);
                var entityCollision=state.getCollisionShape(level,pos,entityContext);
                var emptyCollision=state.getCollisionShape(level,pos);
                var visual=state.getVisualShape(level,pos,entityContext);
                var modelShape=geometry.shape(boxes);
                helper.assertTrue(selected==Shapes.block()&&entityCollision==Shapes.block(),"フルブロック枠線/エンティティ衝突: "+state);
                helper.assertTrue(!Shapes.joinIsNotEmpty(emptyCollision,modelShape,BooleanOp.NOT_SAME)
                        && emptyCollision==state.getCollisionShape(level,pos) && visual==emptyCollision,"空文脈/視界のモデル形状キャッシュ: "+state);
                helper.assertTrue(!state.isCollisionShapeFullBlock(level,pos)&&!state.canOcclude()
                        &&state.getShadeBrightness(level,pos)==1.0F&&state.propagatesSkylightDown(level,pos)
                        &&!state.isSuffocating(level,pos)&&!state.isViewBlocking(level,pos),"AO/透過/採光/明度/非窒息: "+state);
                if(id.equals("broken_concrete")&&direction==Direction.DOWN) {
                    var northShape=geometry.shape(geometry.oriented(Direction.NORTH));
                    double northVolume=northShape.toAabbs().stream().mapToDouble(b->b.getXsize()*b.getYsize()*b.getZsize()).sum();
                    double downVolume=modelShape.toAabbs().stream().mapToDouble(b->b.getXsize()*b.getYsize()*b.getZsize()).sum();
                    helper.assertTrue(Math.abs(northVolume-downVolume)<1e-8
                            && Shapes.joinIsNotEmpty(northShape,modelShape,BooleanOp.NOT_SAME),
                            "負例: 同体積のdown取得先northを見逃す");
                }
                double volume=modelShape.toAabbs().stream().mapToDouble(b->b.getXsize()*b.getYsize()*b.getZsize()).sum();
                helper.assertTrue(Math.abs(volume*4096-VOLUMES.get(id))<1e-8,"モデル和集合体積: "+state);
                if(id.endsWith("_rebar_mesh"))
                    helper.assertTrue(!Shapes.joinIsNotEmpty(modelShape,Block.box(5,5,5,11,11,11),BooleanOp.AND),"格子中央の穴: "+state);
                for(var rotation:Rotation.values())for(var mirror:Mirror.values())
                    helper.assertTrue(state.mirror(mirror).rotate(rotation).getValue(DirectionalBlock.FACING)==rotation.rotate(mirror.mirror(direction)),
                            "法線の回転/鏡映: "+state);
                player.setHealth(20);state.entityInside(level,pos,player);
                helper.assertTrue(player.getHealth()==20&&!state.isRandomlyTicking(),"接触傷害/時間進行: "+state);
                states++;
            }
        }
        for(var entry:RelicCatalog.entries()) {
            var block=entry.block()?RelicContent.block(entry.id()):null;
            helper.assertTrue((block instanceof RuinDirectionalBlock)==IDS.contains(entry.id()),"対象外へ6方向を追加: "+entry.id());
        }
        AshenFrontierCore.LOGGER.info("MESH_GEOMETRY states={} cached_rotations=102 context_shapes=102 model_volumes=102 wrong_down_rejected=true",states);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void lookingDirectionPlacesSixFacesAndOldNbtKeepsItsValues(GameTestHelper helper) {
        var level=helper.getLevel();var pos=helper.absolutePos(new BlockPos(2,2,2));
        var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"mesh-builder"));
        player.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()-4);
        level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),Block.UPDATE_ALL);
        int placed=0,legacy=0;
        for(String id:IDS)for(var facing:Direction.values()) {
            var block=RelicContent.block(id);var looking=facing.getOpposite();
            player.setYRot(switch(looking){case NORTH->180;case EAST->-90;case WEST->90;default->0;});
            player.setXRot(looking==Direction.UP?-90:looking==Direction.DOWN?90:0);
            player.yRotO=player.getYRot();player.xRotO=player.getXRot();player.setYHeadRot(player.getYRot());
            player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(block));
            var hit=new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0,.5,0),Direction.UP,pos.below(),false);
            var context=new BlockPlaceContext(player,InteractionHand.MAIN_HAND,player.getMainHandItem(),hit);
            helper.assertTrue(context.getNearestLookingDirection()==looking,"試験視線: "+looking+"/"+context.getNearestLookingDirection());
            var result=player.getMainHandItem().useOn(context);
            var state=level.getBlockState(pos);
            helper.assertTrue(state.is(block)&&state.getValue(DirectionalBlock.FACING)==facing,"通常設置の露出法線: "+id+"/"+facing+" actual="+state+" result="+result);
            for(var clicked:Direction.values()) {
                var other=new BlockPlaceContext(player,InteractionHand.MAIN_HAND,new ItemStack(block),
                        new BlockHitResult(Vec3.atCenterOf(pos.relative(clicked.getOpposite())),clicked,pos.relative(clicked.getOpposite()),false));
                helper.assertTrue(block.getStateForPlacement(other).getValue(DirectionalBlock.FACING)==facing,"クリック面だけで向きを決めた");
            }
            var saved=new CompoundTag();saved.putString("Name","ashen_frontier:"+id);
            var properties=new CompoundTag();properties.putString("facing",facing.getName());saved.put("Properties",properties);
            var loaded=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),saved);
            helper.assertTrue(loaded==state&&NbtUtils.writeBlockState(loaded).getCompound("Properties").getString("facing").equals(facing.getName()),"既存文字列の保存: "+id);
            if(facing.getAxis().isHorizontal())legacy++;
            level.removeBlock(pos,false);placed++;
        }
        AshenFrontierCore.LOGGER.info("MESH_PLACEMENT states={} old_facing={} click_faces=6",placed,legacy);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void twoAndFourCellGridsKeepFullBlockHitAndTwoByTwoModelPitch(GameTestHelper helper) {
        var level=helper.getLevel();
        var anchor=helper.absolutePos(BlockPos.ZERO);
        var origin=new BlockPos(anchor.getX(),level.getMaxBuildHeight()-40,anchor.getZ());
        var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"mesh-ray"));
        var entityContext=CollisionContext.of(player);
        var block=(RuinDirectionalBlock)RelicContent.block("exposed_rebar_mesh");int rays=0;
        for(var facing:Direction.values())for(int size:new int[]{2,4}) {
            int axis=facing.getAxis().ordinal(),u=(axis+1)%3,v=(axis+2)%3;
            for(int a=0;a<size;a++)for(int b=0;b<size;b++) {
                int[] p={origin.getX(),origin.getY(),origin.getZ()};p[u]+=a;p[v]+=b;
                level.setBlock(new BlockPos(p[0],p[1],p[2]),block.defaultBlockState().setValue(DirectionalBlock.FACING,facing),Block.UPDATE_CLIENTS);
            }
            for(int i=0;i<size*16;i++) {
                double[] start={origin.getX(),origin.getY(),origin.getZ()};
                start[axis]-=1;start[u]+=6/16.0;start[v]+=(i+.5)/16.0;
                if(start[v]>=new double[]{origin.getX(),origin.getY(),origin.getZ()}[v]+size)continue;
                double[] end=start.clone();end[axis]+=3;
                var from=new Vec3(start[0],start[1],start[2]);
                var to=new Vec3(end[0],end[1],end[2]);
                for(var mode:new ClipContext.Block[]{ClipContext.Block.COLLIDER,ClipContext.Block.OUTLINE}) {
                    var hit=level.clip(new ClipContext(from,to,mode,ClipContext.Fluid.NONE,entityContext));
                    helper.assertTrue(hit.getType()==HitResult.Type.BLOCK&&level.getBlockState(hit.getBlockPos()).is(block),
                            "エンティティ文脈のフルブロック選択/衝突が隙間越しに抜けた: "+facing+"/"+size+"/"+i+"/"+mode);
                }
                int pixel=i%16;
                boolean bar=(pixel>=3&&pixel<5)||(pixel>=11&&pixel<13);
                var emptyHit=level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,CollisionContext.empty()));
                var visualHit=level.clip(new ClipContext(from,to,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,entityContext));
                helper.assertTrue((emptyHit.getType()!=HitResult.Type.MISS)==bar
                        &&(visualHit.getType()!=HitResult.Type.MISS)==bar,"空文脈/視界の2x2井桁間隔/境界: "+facing+"/"+size+"/"+i);
                rays++;
            }
            for(int a=0;a<size;a++)for(int b=0;b<size;b++) {
                int[] p={origin.getX(),origin.getY(),origin.getZ()};p[u]+=a;p[v]+=b;
                level.removeBlock(new BlockPos(p[0],p[1],p[2]),false);
            }
        }
        AshenFrontierCore.LOGGER.info("MESH_ADJACENCY facings=6 grids=2,4 rays={}",rays);
        helper.succeed();
    }
}
