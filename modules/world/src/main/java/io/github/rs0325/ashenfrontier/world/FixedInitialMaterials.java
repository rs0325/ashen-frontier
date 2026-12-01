package io.github.rs0325.ashenfrontier.world;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/** Q2-Aの有限な初期砂利を、火打石抽選によって失わないための局所回収規則。 */
final class FixedInitialMaterials {
    private static final class Gravel {
        static final Set<BlockPos> POSITIONS=read();
        private static Set<BlockPos> read() {
            try(var input=FixedInitialMaterials.class.getResourceAsStream("/data/ashen_frontier/structures/earth_002/protection.json");
                    var reader=new InputStreamReader(input,StandardCharsets.UTF_8)) {
                var result=new HashSet<BlockPos>();
                var root=JsonParser.parseReader(reader).getAsJsonObject();
                for(var value:root.getAsJsonArray("objects")) {
                    var row=value.getAsJsonObject();
                    if(!row.get("id").getAsString().equals("spawn_material_exposures"))continue;
                    for(var entry:row.getAsJsonArray("placements")) {
                        var item=entry.getAsJsonObject();
                        if(!item.get("block").getAsString().equals("minecraft:gravel"))continue;
                        var p=item.getAsJsonArray("xyz");result.add(new BlockPos(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt()));
                    }
                }
                return Set.copyOf(result);
            } catch(java.io.IOException e) {throw new IllegalStateException("初期材料の回収位置を読めません",e);}
        }
    }

    static void recover(BlockState state,LootParams.Builder params,List<ItemStack> stacks) {
        if(!state.is(Blocks.GRAVEL)||!(params.getOptionalParameter(LootContextParams.THIS_ENTITY) instanceof net.minecraft.server.level.ServerPlayer)||!(params.getLevel().getChunkSource().getGenerator() instanceof FixedMapChunkGenerator generator)
                ||!generator.mapVersion().isPreview())return;
        var p=BlockPos.containing(params.getParameter(LootContextParams.ORIGIN));
        if(p.getX() < -6669||p.getX() > -6667||p.getZ() < -8192||p.getZ() > -8190||!Gravel.POSITIONS.contains(p))return;
        for(int i=0;i<stacks.size();i++)if(stacks.get(i).is(Items.FLINT))stacks.set(i,stacks.get(i).transmuteCopy(Items.GRAVEL));
    }
}
