package io.github.rs0325.ashenfrontier.world;

import com.google.gson.*;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.lang.management.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.gametest.*;

/** 実際のattachmentと保存Codecで、地形本体を除く利用依存量を測る。 */
@GameTestHolder("ashen_frontier_map_render")
@PrefixGameTestTemplate(false)
public final class IceRecordMemoryGameTest {
    @GameTest(template="empty",timeoutTicks=120000)
    public static void changedIceMemory(GameTestHelper h) throws Exception {
        var request=Path.of(System.getProperty("ashen.fixedMapRenderRequest"));
        var doc=JsonParser.parseString(Files.readString(request)).getAsJsonObject();
        if(!doc.has("water_ice_memory") || !doc.get("water_ice_memory").getAsBoolean()) {h.succeed();return;}
        var level=h.getLevel();
        var owner=level.getChunkAt(h.absolutePos(BlockPos.ZERO));
        var type=BlockWaterIce.CHANGES.get();
        var empty=new AttachmentHolder.AsField(owner);
        h.assertTrue(!empty.hasData(type) && empty.serializeAttachments(level.registryAccess())==null,"未改変なら位置保存を作らない");
        var result=new JsonObject();
        result.addProperty("unchanged_positions",0);
        result.addProperty("unchanged_additional_bytes",0);
        result.addProperty("unchanged_saved_bytes",0);
        var cases=new JsonArray();result.add("cases",cases);
        for(int perChunk:new int[]{512,1}) {
            String name=perChunk==1?"sparse":"dense";
            int count=10_000,chunks=(count+perChunk-1)/perChunk;
            var holders=new ArrayList<AttachmentHolder.AsField>(chunks);
            for(int i=0;i<chunks;i++)holders.add(new AttachmentHolder.AsField(owner));
            long baseline=WaterMemory.retained(holders,owner,type);
            var raw=ResourceLocation.fromNamespaceAndPath("ashen_frontier","raw_water");
            var sea=ResourceLocation.fromNamespaceAndPath("ashen_frontier","polluted_seawater");
            for(int i=0;i<count;i++) {
                int index=i/perChunk;
                var pos=new BlockPos(-14000+16*(index%100)+i%16,60+(i/256)%2,-14000+16*(index/100)+(i/16)%16);
                holders.get(index).getData(type).put(pos.asLong(),
                        new BlockWaterIce.Entry(i%2==0?0:1_000_000L,i%2==0?raw:sea,i%2==0));
            }
            long populated=WaterMemory.retained(holders,owner,type);
            var root=new CompoundTag();var tags=new ListTag();root.put("chunks",tags);
            for(int i=0;i<chunks;i++) {
                var row=new CompoundTag();row.putInt("chunk_index",i);
                row.put("attachments",holders.get(i).serializeAttachments(level.registryAccess()));tags.add(row);
            }
            var bytes=new ByteArrayOutputStream();
            try(var output=new DataOutputStream(bytes)) {NbtIo.write(root,output);}
            var file=request.getParent().resolve("ice-10000-"+name+".nbt");
            NbtIo.writeCompressed(root,file);
            var pools=ManagementFactory.getMemoryPoolMXBeans().stream().filter(v->v.getType()==MemoryType.HEAP).toList();
            long heapBefore=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            for(var pool:pools)pool.resetPeakUsage();
            var loading=new AtomicBoolean(true);var peak=new AtomicLong(heapBefore);
            Thread sampler=Thread.ofPlatform().daemon().start(()->{
                while(loading.get()) {
                    peak.accumulateAndGet(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),Math::max);
                    LockSupport.parkNanos(1_000_000);
                }
            });
            var loaded=new ArrayList<AttachmentHolder.AsField>(chunks);
            long started=System.nanoTime(),heapAfter,poolPeaks;
            try {
                var saved=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap()).getList("chunks",Tag.TAG_COMPOUND);
                for(var value:saved) {
                    var holder=new AttachmentHolder.AsField(owner);
                    holder.deserializeInternal(level.registryAccess(),((CompoundTag)value).getCompound("attachments"));
                    loaded.add(holder);
                }
                heapAfter=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
                peak.accumulateAndGet(heapAfter,Math::max);
                poolPeaks=pools.stream().mapToLong(v->v.getPeakUsage().getUsed()).sum();
            } finally {loading.set(false);LockSupport.unpark(sampler);sampler.join();}
            double milliseconds=(System.nanoTime()-started)/1e6;
            long restored=WaterMemory.retained(loaded,owner,type);
            long positions=0,quantity=0;
            for(int i=0;i<chunks;i++) {
                var actual=loaded.get(i).getData(type);
                h.assertTrue(actual.equals(holders.get(i).getData(type)),"一万位置の量・品質・印が復元される");
                positions+=actual.size();
                for(var entry:actual.values())quantity+=entry.mg();
            }
            h.assertTrue(positions==count && quantity==5_000_000_000L,"半分が搬出済み印、半分が運搬中1kg");
            var row=new JsonObject();
            row.addProperty("layout",name);row.addProperty("positions",positions);row.addProperty("chunks",chunks);
            row.addProperty("baseline_holder_bytes",baseline);
            row.addProperty("additional_retained_bytes",populated-baseline);
            row.addProperty("loaded_additional_retained_bytes",restored-baseline);
            row.addProperty("uncompressed_nbt_bytes",bytes.size());
            row.addProperty("compressed_nbt_bytes",Files.size(file));
            row.addProperty("load_ms",milliseconds);
            row.addProperty("heap_before_bytes",heapBefore);row.addProperty("heap_after_bytes",heapAfter);
            row.addProperty("observed_heap_peak_bytes",peak.get());row.addProperty("sampling_interval_ns",1_000_000);
            row.addProperty("heap_pool_peak_sum_bytes",poolPeaks);
            cases.add(row);
        }
        Files.writeString(request.getParent().resolve("ice-record-memory.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");
        h.succeed();
    }
}
