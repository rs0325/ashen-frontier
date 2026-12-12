package io.github.rs0325.ashenfrontier.world;

import io.github.rs0325.ashenfrontier.core.SoilContamination;
import java.util.Objects;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 初期床の根由来。空いた元位置に由来を復活させず、実体の移動にだけ追従する。 */
public final class ShelterSoil extends SavedData {
    static final String ID="ashen_frontier_shelter";
    private boolean initialized;
    private final Map<Long,FoodOrigin> origins = new HashMap<>();
    /** 対象ディメンションに紐づく初期栽培床の根由来台帳を取得（未作成なら生成）する。 */
    public static ShelterSoil get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(ShelterSoil::new,ShelterSoil::load,null),ID);
    }
    /** {@link FixedShelter#initialize(ServerLevel)} による初回初期化が完了済みかを返す。 */
    public boolean initialized() { return initialized; }
    void initialize() { initialized=true;setDirty(); }
    void put(BlockPos pos, FoodOrigin origin) {
        if(Objects.equals(origin,origins.get(pos.asLong())))return;
        if (origin == null) origins.remove(pos.asLong()); else origins.put(pos.asLong(),origin);
        setDirty();
    }
    /** 不明な土壌にはnullを返す。清浄な汚染段階だけを根由来へ昇格させない。 */
    public static FoodOrigin origin(ServerLevel level,BlockPos pos) {
        return BlockContamination.isTarget(level.getBlockState(pos))?stored(level,pos):null;
    }
    static FoodOrigin stored(ServerLevel level,BlockPos pos) {return get(level).origins.get(pos.asLong());}
    static void clear(ServerLevel level,BlockPos pos) { get(level).put(pos,null); }
    static void contaminated(ServerLevel level,BlockPos pos,SoilContamination value) {
        var origin=stored(level,pos);
        if(origin!=null&&origin.state()!=FoodOrigin.State.INVALIDATED&&!value.stages().equals(SoilContamination.Stages.CLEAN))
            get(level).put(pos,new FoodOrigin(origin.mapVersion(),origin.manifest(),origin.profile(),origin.batch(),FoodOrigin.State.INVALIDATED));
    }
    static void invalidate(ServerLevel level,BlockPos pos) {
        var origin=stored(level,pos);
        if(origin!=null&&origin.state()!=FoodOrigin.State.INVALIDATED)
            get(level).put(pos,new FoodOrigin(origin.mapVersion(),origin.manifest(),origin.profile(),origin.batch(),FoodOrigin.State.INVALIDATED));
    }
    static void placed(ServerLevel level,BlockPos pos,ItemStack stack) { get(level).put(pos,stack.get(FoodProperties.ORIGIN)); }
    static void moved(ServerLevel level,List<BlockPos> positions,Direction direction) {
        var values = new HashMap<BlockPos,FoodOrigin>();
        for (var pos:positions) {
            var value=stored(level,pos);
            if(value!=null)values.put(pos,value);
        }
        for(var pos:positions) {clear(level,pos);clear(level,pos.relative(direction));}
        values.forEach((pos,value)->get(level).put(pos.relative(direction),value));
    }
    static void carried(ServerLevel level,BlockPos pos,Entity entity) {
        var origin=stored(level,pos);
        if(origin!=null) entity.getPersistentData().put("ashen_frontier_food_origin",FoodOrigin.CODEC.encodeStart(NbtOps.INSTANCE,origin).getOrThrow());
        else entity.getPersistentData().remove("ashen_frontier_food_origin");
        clear(level,pos);
    }
    static void landed(ServerLevel level,BlockPos pos,Entity entity) {
        var tag=entity.getPersistentData().get("ashen_frontier_food_origin");
        if(tag!=null)get(level).put(pos,FoodOrigin.CODEC.parse(NbtOps.INSTANCE,tag).getOrThrow());
        else clear(level,pos);
        entity.getPersistentData().remove("ashen_frontier_food_origin");
    }
    static void drop(Entity entity,ItemStack stack) {
        var tag=entity.getPersistentData().get("ashen_frontier_food_origin");
        if(tag!=null)stack.set(FoodProperties.ORIGIN,FoodOrigin.CODEC.parse(NbtOps.INSTANCE,tag).getOrThrow());
    }
    public static ShelterSoil load(CompoundTag tag,HolderLookup.Provider registries) {
        if(tag.getInt("schema")!=1||!tag.contains("initialized",net.minecraft.nbt.Tag.TAG_BYTE)
                ||!tag.contains("origins",net.minecraft.nbt.Tag.TAG_COMPOUND))throw new IllegalStateException("シェルター由来の保存形式が不正です");
        var result=new ShelterSoil();result.initialized=tag.getBoolean("initialized");
        var values=tag.getCompound("origins");
        for(var key:values.getAllKeys())result.origins.put(Long.parseLong(key),FoodOrigin.CODEC.parse(NbtOps.INSTANCE,values.get(key)).getOrThrow());
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        tag.putInt("schema",1);tag.putBoolean("initialized",initialized);
        var values=new CompoundTag();
        origins.forEach((key,value)->values.put(key.toString(),FoodOrigin.CODEC.encodeStart(NbtOps.INSTANCE,value).getOrThrow()));
        tag.put("origins",values);return tag;
    }
}
