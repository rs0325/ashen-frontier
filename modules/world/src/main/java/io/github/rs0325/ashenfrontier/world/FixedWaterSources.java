package io.github.rs0325.ashenfrontier.world;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.water.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** earth_002の位置と固定初期量。現在量はcoreの台帳だけに保持する。 */
public final class FixedWaterSources implements WaterSourceAccessProvider {
    private record Mask(WaterLayout.Aquifer aquifer, byte[] bits) {
        boolean contains(int x,int z) {
            var a=aquifer;
            if(x<a.x0() || z<a.z0() || x>=a.x0()+a.width() || z>=a.z0()+a.depth())return false;
            int at=(z-a.z0())*a.width()+x-a.x0();
            return (bits[at>>3]&(1<<(at&7)))!=0;
        }
    }
    private static final Map<MapVersion,Catalogue> LOADED=new HashMap<>();
    private static final Set<ServerLevel> NEW=Collections.newSetFromMap(new IdentityHashMap<>());
    static final class Catalogue {
        final WaterSourceKey.MapRef map;
        final WaterLayout layout;
        final List<Mask> masks;
        final List<WaterSourceDefinition> definitions;
        final long retainedMaskBytes;
        Catalogue(MapVersion version,JsonObject doc) {
            map=new WaterSourceKey.MapRef(version.mapVersion(),version.formatVersion(),version.manifestHash());
            layout=new WaterLayout(doc.getAsJsonObject("layout"));
            var masks=new ArrayList<Mask>();var defs=new ArrayList<WaterSourceDefinition>();
            defs.add(new WaterSourceDefinition(key(WaterSourceKey.Kind.SURFACE,"ocean"),
                    AshenFrontierCore.id("polluted_seawater"),Optional.empty()));
            for(String id:List.of("nw05","nw06","nw16")) {
                var row=doc.getAsJsonObject("surface").getAsJsonObject(id);
                add(defs,id,WaterSourceKey.Kind.SURFACE,4,row.get("initial_mg").getAsLong(),row.get("initial_mg").getAsLong());
                long ice=row.get("ice_blocks").getAsLong();
                if(ice>0)add(defs,id+"_ice",WaterSourceKey.Kind.SURFACE,4,Math.multiplyExact(ice,1_000_000L),Math.multiplyExact(ice,1_000_000L));
            }
            long ice=doc.get("glacier_ice_blocks").getAsLong();
            if(ice>0)add(defs,"ice_g01",WaterSourceKey.Kind.SURFACE,4,Math.multiplyExact(ice,1_000_000L),Math.multiplyExact(ice,1_000_000L));
            long bytes=0;
            var rows=doc.getAsJsonArray("aquifers");
            if(rows.size()!=7)throw new IllegalArgumentException("帯水層カタログの不足");
            for(int i=0;i<rows.size();i++) {
                var row=rows.get(i).getAsJsonObject();var a=layout.aquifers.get(i);
                byte[] bits=Base64.getDecoder().decode(row.get("eligible_bits").getAsString());
                if(!row.get("id").getAsString().equals(a.id()) || bits.length!=(a.width()*a.depth()+7)/8)
                    throw new IllegalArgumentException("帯水層のキー/bit数が不一致");
                long count=0;for(byte b:bits)count+=Integer.bitCount(b&255);
                if(count!=row.get("effective_area_B2").getAsLong() || count==0
                        || a.mass(count,false)!=row.get("initial_mg").getAsLong()
                        || a.mass(count,true)!=row.get("capacity_mg").getAsLong())
                    throw new IllegalArgumentException("帯水層の実面積/量が不一致");
                masks.add(new Mask(a,bits));bytes+=bits.length;
                add(defs,a.id(),WaterSourceKey.Kind.AQUIFER,a.quality(),a.mass(count,false),a.mass(count,true));
            }
            this.masks=List.copyOf(masks);definitions=List.copyOf(defs);retainedMaskBytes=bytes;
        }
        WaterSourceKey key(WaterSourceKey.Kind kind,String id) {return new WaterSourceKey(map,kind,id);}
        private void add(List<WaterSourceDefinition> defs,String id,WaterSourceKey.Kind kind,int quality,long initial,long cap) {
            String[] q={"","","","clean_water","raw_water","","contaminated_water","","polluted_seawater"};
            defs.add(new WaterSourceDefinition(key(kind,id),AshenFrontierCore.id(q[quality]),
                    Optional.of(new WaterSourceDefinition.Stock(cap,initial))));
        }
    }

    static synchronized Catalogue catalogue(MapVersion version) {
        if(!version.isPreview())throw new IllegalArgumentException("本番配置の接続はearth_002だけです");
        return LOADED.computeIfAbsent(version,v->{
            BundledMaps.require(v);
            String path="/data/ashen_frontier/fixed_map/"+v.mapVersion()+"/water_sources.json";
            try(var stream=FixedWaterSources.class.getResourceAsStream(path)) {
                if(stream==null)throw new IllegalStateException("水源配置がありません");
                return new Catalogue(v,JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject());
            } catch(java.io.IOException e) {throw new IllegalStateException("水源配置を読めません",e);}
        });
    }

    final FixedTerrain terrain;
    final Catalogue catalogue;
    FixedWaterSources(MapVersion version,FixedTerrain terrain) {this.terrain=terrain;catalogue=catalogue(version);}

    static void newWorld(ServerLevel level) {NEW.add(level);}
    static void connect(ServerLevel level,FixedMapChunkGenerator generator) {
        if(!generator.mapVersion().isPreview())return;
        var provider=new FixedWaterSources(generator.mapVersion(),generator.terrain());
        if(NEW.remove(level))WaterSources.initializeNewWorld(level,provider.catalogue.map,provider.catalogue.definitions,provider);
        else WaterSources.bindDefinitions(level,provider.catalogue.map,provider.catalogue.definitions,provider);
    }
    static Optional<FixedWaterSources> bound(ServerLevel level) {
        return WaterSources.accessProvider(level).filter(FixedWaterSources.class::isInstance).map(FixedWaterSources.class::cast);
    }

    /** #59/#60の一回配置へ渡す候補位置/数量。アイテムを発行せず現在量も変更しない。 */
    public static JsonObject initialPlacement(MapVersion version) {
        var data=catalogue(version).layout.document;
        var result=new JsonObject();
        result.add("initial_stock",data.get("initial_stock").deepCopy());
        result.add("beds",data.get("beds").deepCopy());
        return result;
    }

    @Override public Optional<Access> resolve(ServerLevel level,BlockPos pos,WaterSourceKey.Kind kind) {
        if(!level.hasChunkAt(pos))return Optional.empty();
        int x=pos.getX(),z=pos.getZ(),y=pos.getY();
        if(!MapCoordinates.contains(x,z))return Optional.empty();
        var map=terrain.map();
        if(kind==WaterSourceKey.Kind.SURFACE) {
            int id=map.waterInventoryId(x,z);
            if(id<1 || id>4 || y>map.waterSurface(x,z))return Optional.empty();
            var original=terrain.column(x,z).state(y);
            if(original.getFluidState().isEmpty() || !original.getFluidState().isSource())return Optional.empty();
            return Optional.of(new Access(catalogue.key(kind,List.of("","ocean","nw05","nw06","nw16").get(id)),id==1));
        }
        for(var mask:catalogue.masks) {
            var a=mask.aquifer;
            if(!mask.contains(x,z) || y<a.low() || y>=a.head())continue;
            var original=terrain.column(x,z);
            if(original.waterProtected(y) || !a.permeable(original.state(y))
                    || !level.getBlockState(pos).equals(original.state(y)))return Optional.empty();
            for(var direction:Direction.Plane.HORIZONTAL) {
                var air=pos.relative(direction);
                if(!level.hasChunkAt(air) || !level.getBlockState(air).isAir()
                        || !level.getBlockState(air.above()).isAir())continue;
                var support=level.getBlockState(air.below());
                if(!support.getCollisionShape(level,air.below()).isEmpty())
                    return Optional.of(new Access(catalogue.key(kind,a.id()),false,a.head()));
            }
        }
        return Optional.empty();
    }

    String nativeIce(BlockPos pos,BlockState removed) {
        if(!ice(removed) || !MapCoordinates.contains(pos.getX(),pos.getZ()))return null;
        var original=terrain.column(pos.getX(),pos.getZ()).state(pos.getY());
        if(!original.equals(removed))return null;
        int inventory=terrain.map().waterInventoryId(pos.getX(),pos.getZ());
        if(inventory==1)return "ocean";
        if(inventory>1)return List.of("","","nw05_ice","nw06_ice","nw16_ice").get(inventory);
        return terrain.map().details().ice(pos.getX(),pos.getZ())>0?"ice_g01":null;
    }
    @Override public Optional<Access> resolveIce(ServerLevel level,BlockPos pos,BlockState removed) {
        if(!level.hasChunkAt(pos) || BlockWaterIce.claimed(level,pos))return Optional.empty();
        String id=nativeIce(pos,removed);
        return id==null?Optional.empty():Optional.of(new Access(catalogue.key(WaterSourceKey.Kind.SURFACE,id),id.equals("ocean")));
    }
    static boolean ice(BlockState state) {
        if(state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE))return true;
        var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("ashen_frontier") && id.getPath().endsWith("_ice");
    }
}
