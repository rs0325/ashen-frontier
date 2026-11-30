package io.github.rs0325.ashenfrontier.world;

import com.google.gson.*;
import com.mojang.logging.LogUtils;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

/** 実列から数量を固定する制作専用処理。ゲーム起動時に全域走査しない。 */
@GameTestHolder("ashen_frontier_map_render")
@PrefixGameTestTemplate(false)
public final class WaterCatalogGameTest {
    @GameTest(template="empty", timeoutTicks=120000)
    public static void compileWaterCatalogue(GameTestHelper h) throws Exception {
        var requestPath=Path.of(System.getProperty("ashen.fixedMapRenderRequest"));
        var request=JsonParser.parseString(Files.readString(requestPath)).getAsJsonObject();
        if(request.has("water_memory") && request.get("water_memory").getAsBoolean()) {
            var version=new MapVersion("earth_002",1,request.get("manifest_sha256").getAsString());
            var pools=java.lang.management.ManagementFactory.getMemoryPoolMXBeans().stream()
                    .filter(pool->pool.getType()==java.lang.management.MemoryType.HEAP).toList();
            long beforeHeap=java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            for(var pool:pools)pool.resetPeakUsage();
            var catalogue=FixedWaterSources.catalogue(version);
            long afterHeap=java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            long poolPeaks=pools.stream().mapToLong(pool->pool.getPeakUsage().getUsed()).sum();
            long retained=WaterMemory.retained(catalogue);
            var memory=new JsonObject();memory.addProperty("retained_bytes",retained);memory.addProperty("mask_bytes",catalogue.retainedMaskBytes);
            memory.addProperty("heap_before_bytes",beforeHeap);
            memory.addProperty("heap_after_bytes",afterHeap);
            memory.addProperty("heap_pool_peak_sum_bytes",poolPeaks);
            memory.addProperty("isolated_catalogue_load",request.has("water_memory_only") && request.get("water_memory_only").getAsBoolean());
            Files.writeString(requestPath.getParent().resolve("water-memory.json"),memory.toString()+"\n");
            LogUtils.getLogger().info("WATER_CATALOGUE_MEMORY retained_bytes={} mask_bytes={}",retained,catalogue.retainedMaskBytes);
            h.assertTrue(retained<=2L*1024*1024,"カタログ追加保持量2MiB以内");
            if(!request.has("water_layout")) {h.succeed();return;}
        }
        if(!request.has("water_layout")) { h.succeed();return; }
        var layout=new WaterLayout(JsonParser.parseString(Files.readString(Path.of(request.get("water_layout").getAsString()))).getAsJsonObject());
        var version=new MapVersion("earth_002",1,request.get("manifest_sha256").getAsString());
        var terrain=new FixedTerrain(version);
        var result=new JsonObject();result.addProperty("schema_version",1);
        result.add("layout",layout.document.deepCopy());
        var aquifers=new JsonArray();result.add("aquifers",aquifers);
        int[] next={0};
        h.onEachTick(() -> {
            try {
                if(next[0]<layout.aquifers.size()) {
                    var a=layout.aquifers.get(next[0]++);
                    byte[] bits=new byte[(a.width()*a.depth()+7)/8];long area=0;
                    for(int z=a.z0();z<a.z0()+a.depth();z++)for(int x=a.x0();x<a.x0()+a.width();x++) {
                        if(!a.eligible(terrain,x,z))continue;
                        int at=(z-a.z0())*a.width()+x-a.x0();bits[at>>3]|=(byte)(1<<(at&7));area++;
                    }
                    var row=new JsonObject();row.addProperty("id",a.id());row.addProperty("effective_area_B2",area);
                    row.addProperty("initial_mg",a.mass(area,false));row.addProperty("capacity_mg",a.mass(area,true));
                    row.addProperty("eligible_bits",Base64.getEncoder().encodeToString(bits));aquifers.add(row);
                    LogUtils.getLogger().info("WATER_CENSUS {} area={} initial_mg={} bytes={}",a.id(),area,a.mass(area,false),bits.length);
                    if(area==0)throw new IllegalStateException("有効な帯水層がありません: "+a.id());
                    return;
                }
                if(next[0]++==layout.aquifers.size()) {
                    long[] liquid=new long[5];long[] frozen=new long[5];
                    var index=BundledMaps.index(version,Set.of("hydrology_tiles")).getAsJsonObject("hydrology_tiles");
                    String root="/data/ashen_frontier/fixed_map/earth_002/";
                    var owners=ImageIO.read(WaterCatalogGameTest.class.getResourceAsStream(root+"hydrology_owner.png"));
                    int n=0,cols=index.get("atlas_columns").getAsInt();
                    for(var v:index.getAsJsonArray("tiles")) {
                        int tx=v.getAsJsonArray().get(0).getAsInt(),tz=v.getAsJsonArray().get(1).getAsInt();
                        for(int dz=0;dz<128;dz++)for(int dx=0;dx<128;dx++) {
                            if(owners.getRaster().getSample(n%cols*128+dx,n/cols*128+dz,0)==0)continue;
                            int x=tx*128+dx,z=tz*128+dz,id=terrain.map().waterInventoryId(x,z);
                            if(id<2 || id>4)continue;
                            var c=terrain.column(x,z);
                            for(int y=c.surfaceY()+1;y<=terrain.map().waterSurface(x,z);y++) {
                                var state=c.state(y);
                                if(!state.getFluidState().isEmpty())liquid[id]++;
                                else if(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().endsWith("_ice"))frozen[id]++;
                            }
                        }
                        n++;
                    }
                    owners.flush();
                    var water=new JsonObject();
                    for(int id=2;id<=4;id++) {
                        var row=new JsonObject();row.addProperty("liquid_blocks",liquid[id]);row.addProperty("ice_blocks",frozen[id]);
                        row.addProperty("initial_mg",Math.multiplyExact(liquid[id],1_000_000_000L));
                        water.add(List.of("","","nw05","nw06","nw16").get(id),row);
                    }
                    result.add("surface",water);
                    long ice=0;
                    for(int z=-13340;z<=-12610;z++)for(int x=-10520;x<=-9940;x++) {
                        if(terrain.map().details().ice(x,z)==0 || terrain.map().waterInventoryId(x,z)!=0)continue;
                        var c=terrain.column(x,z);
                        for(int y=c.surfaceY()-7;y<=c.surfaceY();y++)if(c.state(y).is(Blocks.PACKED_ICE) || c.state(y).is(Blocks.BLUE_ICE))ice++;
                    }
                    result.addProperty("glacier_ice_blocks",ice);
                    var gson=new GsonBuilder().serializeNulls().setPrettyPrinting().disableHtmlEscaping().create();
                    Files.writeString(requestPath.getParent().resolve("water-census.json"),gson.toJson(result)+"\n");
                    LogUtils.getLogger().info("WATER_CENSUS surface={} glacier_ice_blocks={}",water,ice);
                    h.succeed();
                }
            } catch(Exception e) {throw new IllegalStateException("水源カタログの実列確定に失敗",e);}
        });
    }
}
