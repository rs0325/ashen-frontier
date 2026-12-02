package io.github.rs0325.ashenfrontier.world;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryType;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.WorldGenLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** 施設索引と実際の標準templateの追加保持量を、共有レジストリを除いて直接測る。 */
@GameTestHolder("ashen_frontier_map_render")
@PrefixGameTestTemplate(false)
public final class MajorFacilityMemoryGameTest {
    @GameTest(template="empty",templateNamespace="ashen_frontier_map_render",timeoutTicks=12000)
    public static void majorFacilityCatalogueMemory(GameTestHelper helper) throws Exception {
        var path=Path.of(System.getProperty("ashen.fixedMapRenderRequest"));
        var request=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        if(!request.has("major_facility_memory")){helper.succeed();return;}
        var pools=ManagementFactory.getMemoryPoolMXBeans().stream().filter(p->p.getType()==MemoryType.HEAP).toList();
        long[] startupPeaks=pools.stream().mapToLong(pool->pool.getPeakUsage().getUsed()).toArray();
        long before=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        var allocations=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        if(!allocations.isThreadAllocatedMemoryEnabled())allocations.setThreadAllocatedMemoryEnabled(true);
        long allocatedBefore=allocations.getCurrentThreadAllocatedBytes();
        for(var pool:pools)pool.resetPeakUsage();
        var region=(WorldGenLevel)Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),new Class<?>[]{WorldGenLevel.class},
                (proxy,method,args)-> {if(method.getName().equals("getLevel"))return helper.getLevel();throw new AssertionError(method.getName());});
        var placement=FacilityPlacement.load(region,"earth_002");
        FacilityManifest[] manifests;
        try(var stream=MajorFacilityMemoryGameTest.class.getResourceAsStream("/data/ashen_frontier/structures/earth_002/index.json");
                var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)) {
            manifests=new Gson().fromJson(reader,FacilityManifest[].class);
        }
        var templates=new ArrayList<Object>();
        for(var manifest:manifests)for(var piece:manifest.pieces())
            templates.add(helper.getLevel().getStructureManager().get(ResourceLocation.parse(piece.template())).orElseThrow());
        var ruins=java.util.Arrays.stream(manifests).filter(FacilityPlacement::isRuin).toList();
        var ruinTemplates=ruins.stream().flatMap(m->m.pieces().stream()).map(FacilityManifest.Piece::template).distinct()
                .map(id->helper.getLevel().getStructureManager().get(ResourceLocation.parse(id)).orElseThrow()).toList();
        var recoveryType=Class.forName("io.github.rs0325.ashenfrontier.world.FixedInitialMaterials$Gravel");
        var field=recoveryType.getDeclaredField("POSITIONS");field.setAccessible(true);var recovery=field.get(null);
        String terrainHash;
        try(var stream=MajorFacilityMemoryGameTest.class.getResourceAsStream("/data/ashen_frontier/structures/earth_002/protection.json");
            var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)) {
            terrainHash=JsonParser.parseReader(reader).getAsJsonObject().get("terrain_manifest_sha256").getAsString();
        }
        var terrain=new FixedTerrain(new MapVersion("earth_002",1,terrainHash));
        long after=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        long peak=pools.stream().mapToLong(pool->pool.getPeakUsage().getUsed()).sum();
        long decodeAllocated=allocations.getCurrentThreadAllocatedBytes()-allocatedBefore;
        var shared=new ArrayList<Object>();
        for(var block:BuiltInRegistries.BLOCK){shared.add(block);shared.addAll(block.getStateDefinition().getPossibleStates());}
        long retained=WaterMemory.retained(List.of(placement,templates,recovery),shared.toArray());
        long ruinRetained=WaterMemory.retained(List.of(new FacilityPlacement(ruins),ruinTemplates),shared.toArray());
        long totalRetained=WaterMemory.retained(List.of(terrain,placement,templates,recovery),shared.toArray());
        long terrainRetained=WaterMemory.retained(terrain,shared.toArray());
        var majorManifests=java.util.Arrays.stream(manifests).filter(m->!FacilityPlacement.isRuin(m)).toList();
        var majorTemplates=majorManifests.stream().flatMap(m->m.pieces().stream()).map(FacilityManifest.Piece::template).distinct()
                .map(id->helper.getLevel().getStructureManager().get(ResourceLocation.parse(id)).orElseThrow()).toList();
        long baselineRetained=WaterMemory.retained(List.of(terrain,new FacilityPlacement(majorManifests),majorTemplates,recovery),shared.toArray());
        var data=new JsonObject();data.addProperty("facility_count",manifests.length);data.addProperty("template_count",templates.size());
        data.addProperty("retained_bytes_excluding_shared_registry",retained);
        data.addProperty("ruin_count",ruins.size());data.addProperty("ruin_unique_templates",ruinTemplates.size());
        data.addProperty("ruin_retained_bytes_excluding_shared_registry",ruinRetained);
        data.addProperty("terrain_and_all_facilities_retained_bytes_excluding_shared_registry",totalRetained);
        data.addProperty("terrain_only_retained_bytes_excluding_shared_registry",terrainRetained);
        data.addProperty("without_ruins_retained_bytes_excluding_shared_registry",baselineRetained);
        data.addProperty("decode_thread_allocated_bytes",decodeAllocated);
        helper.assertTrue(ruinRetained<=8*1024*1024,"一般棟template/索引の追加保持量≤8MiB");
        data.addProperty("heap_before_bytes",before);data.addProperty("heap_after_bytes",after);
        data.addProperty("heap_pool_peak_sum_bytes",peak);
        data.addProperty("heap_pool_startup_peak_sum_bytes",java.util.Arrays.stream(startupPeaks).sum());
        long wholeRunPeak=0;
        for(int i=0;i<pools.size();i++)wholeRunPeak+=Math.max(startupPeaks[i],pools.get(i).getPeakUsage().getUsed());
        data.addProperty("heap_pool_whole_run_peak_sum_bytes",wholeRunPeak);
        data.addProperty("additional_peak_over_before_bytes",Math.max(0,peak-before));
        Files.writeString(path.getParent().resolve("major-facility-memory.json"),data+"\n",StandardCharsets.UTF_8);
        LogUtils.getLogger().info("MAJOR_FACILITY_MEMORY {}",data);
        helper.succeed();
    }
}
