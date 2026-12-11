package io.github.rs0325.ashenfrontier.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.registries.*;

/** 氷の搬出済み位置と運搬物の由来。残水量はcore台帳だけが所有する。 */
public final class BlockWaterIce {
    record Entry(long mg,ResourceLocation quality,boolean claimed) {
        static final Codec<Entry> CODEC=RecordCodecBuilder.create(i->i.group(
                Codec.LONG.validate(v -> v >= 0 && v <= 1_000_000L ? com.mojang.serialization.DataResult.success(v) : com.mojang.serialization.DataResult.error(() -> "氷の記録量が範囲外です")).fieldOf("water_mg").forGetter(Entry::mg),
                ResourceLocation.CODEC.fieldOf("quality").forGetter(Entry::quality),
                Codec.BOOL.fieldOf("native_claimed").forGetter(Entry::claimed)).apply(i,Entry::new));
    }
    public record Moving(BlockState state,long mg,ResourceLocation quality,boolean nativeIce) {}
    private static final DeferredRegister<AttachmentType<?>> TYPES=DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES,AshenFrontierWorld.MOD_ID);
    private static final Codec<Map<Long,Entry>> CODEC=Codec.unboundedMap(Codec.STRING.xmap(Long::parseLong,Object::toString),Entry.CODEC)
            .<Map<Long,Entry>>xmap(HashMap::new,v->v);
    static final Supplier<AttachmentType<Map<Long,Entry>>> CHANGES=TYPES.register("water_ice",
            ()->AttachmentType.<Map<Long,Entry>>builder(() -> new HashMap<>()).serialize(CODEC).build());
    private BlockWaterIce() {}
    public static boolean isIce(BlockState state) {return FixedWaterSources.ice(state);}

    static void register(IEventBus bus) {TYPES.register(bus);NeoForge.EVENT_BUS.addListener(BlockWaterIce::drops);}
    private static Entry get(ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkAt(pos);
        return chunk.hasData(CHANGES)?chunk.getData(CHANGES).get(pos.asLong()):null;
    }
    static boolean claimed(ServerLevel level,BlockPos pos) {return get(level,pos)!=null;}
    private static void put(ServerLevel level,BlockPos pos,Entry value) {
        var chunk=level.getChunkAt(pos);chunk.getData(CHANGES).put(pos.asLong(),value);chunk.setUnsaved(true);
    }
    private static void clear(ServerLevel level,BlockPos pos) {
        var old=get(level,pos);if(old==null)return;
        if(old.claimed)put(level,pos,new Entry(0,old.quality,true));
        else {var chunk=level.getChunkAt(pos);chunk.getData(CHANGES).remove(pos.asLong());if(chunk.getData(CHANGES).isEmpty())chunk.removeData(CHANGES);chunk.setUnsaved(true);}
    }
    private static ResourceLocation raw() {return ResourceLocation.fromNamespaceAndPath("ashen_frontier","raw_water");}
    static void markClaimed(ServerLevel level,BlockPos pos,ResourceLocation quality) {put(level,pos,new Entry(0,quality,true));}

    private static void drops(BlockDropsEvent event) {
        var level=event.getLevel();var pos=event.getPos();var state=event.getState();
        var stored=get(level,pos);
        if(!FixedWaterSources.ice(state) && !(state.is(Blocks.MOVING_PISTON)&&stored!=null))return;
        var context=DynamicWaterSources.boundFixed(level);
        if(context.isEmpty())return;
        ItemStack recovery=ItemStack.EMPTY;
        for(var entity:event.getDrops()) {
            var stack=entity.getItem();
            if(stack.getItem() instanceof net.minecraft.world.item.BlockItem item && FixedWaterSources.ice(item.getBlock().defaultBlockState())) {
                if(recovery.isEmpty()) {stack.setCount(1);recovery=stack;}
                else stack.setCount(0);
            }
        }
        if(stored!=null) {
            if(!recovery.isEmpty()) {
                recovery.remove(NatureProperties.ICE_WATER_MG);
                if(stored.mg>0) {recovery.set(NatureProperties.ICE_WATER_MG,stored.mg);recovery.set(NatureProperties.QUALITY,stored.quality);}
            }
            clear(level,pos);return;
        }
        if(context.get().nativeIce(pos,state)==null)return;
        var result=WaterTransfers.sourceToIce(level,pos,state,recovery);
        if(result.status()==WaterTransfers.Status.SUCCESS)markClaimed(level,pos,result.quality().orElseThrow());
        else if(!recovery.isEmpty())recovery.remove(NatureProperties.ICE_WATER_MG);
    }

    /** 設置の取消し/消費が完了してから呼ぶ。タグなし氷は自然源へ格上げしない。 */
    public static void placed(ServerLevel level,BlockPos pos,ItemStack stack) {
        if(DynamicWaterSources.boundFixed(level).isEmpty() || !FixedWaterSources.ice(level.getBlockState(pos)))return;
        var old=get(level,pos);
        boolean nativePosition=DynamicWaterSources.boundFixed(level).orElseThrow().nativeIce(pos,level.getBlockState(pos))!=null;
        long mg=stack.getOrDefault(NatureProperties.ICE_WATER_MG,0L);
        var quality=stack.getOrDefault(NatureProperties.QUALITY,raw());
        put(level,pos,new Entry(mg,quality,old!=null&&old.claimed || nativePosition));
    }

    /** ピストン成功前の読取り。自然氷をここでは減算しない。 */
    public static Map<BlockPos,Moving> moving(ServerLevel level,List<BlockPos> positions) {
        var result=new HashMap<BlockPos,Moving>();var context=DynamicWaterSources.boundFixed(level);
        if(context.isEmpty())return result;
        for(var pos:positions) {
            var state=level.getBlockState(pos);if(!FixedWaterSources.ice(state))continue;
            var stored=get(level,pos);
            if(stored!=null)result.put(pos,new Moving(state,stored.mg,stored.quality,false));
            else {
                String id=context.get().nativeIce(pos,state);
                result.put(pos,new Moving(state,0,id!=null&&id.equals("ocean")?ResourceLocation.fromNamespaceAndPath("ashen_frontier","polluted_seawater"):raw(),id!=null));
            }
        }
        return result;
    }

    /** 実移動成功後だけ、自然源の搬出と設置物の移動を確定する。 */
    public static void moved(ServerLevel level,Map<BlockPos,Moving> values,Direction direction) {
        var moved=new HashMap<BlockPos,Entry>();
        values.forEach((pos,value)->{
            long mg=value.mg;
            if(value.nativeIce) {
                var result=WaterTransfers.sourceToIce(level,pos,value.state,ItemStack.EMPTY);
                if(result.status()==WaterTransfers.Status.SUCCESS) {mg=1_000_000L;markClaimed(level,pos,result.quality().orElseThrow());}
            }
            moved.put(pos.relative(direction),new Entry(mg,value.quality,false));
        });
        for(var pos:values.keySet())clear(level,pos);
        moved.forEach((pos,value)->{
            var old=get(level,pos);
            boolean original=DynamicWaterSources.boundFixed(level).orElseThrow().nativeIce(pos,
                    DynamicWaterSources.boundFixed(level).orElseThrow().terrain.column(pos.getX(),pos.getZ()).state(pos.getY()))!=null;
            put(level,pos,new Entry(value.mg,value.quality,old!=null&&old.claimed || original));
        });
    }
}
