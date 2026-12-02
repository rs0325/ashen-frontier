package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.MiningRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RepresentativeMaterialGameTests {
    static final List<String> MATERIALS = List.of("concrete", "reinforced_concrete", "corroded_steel",
            "firebrick", "insulation", "chemical_tile", "shielding", "composite");

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID, batch = "representative_storage")
    public static void legacyWallsAndFloorsRecoverOnceAndReinstall(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var chunk = level.getChunkAt(helper.absolutePos(BlockPos.ZERO));
        int x = chunk.getPos().getMinBlockX(), z = chunk.getPos().getMinBlockZ();
        int y = level.getMaxBuildHeight() - 12;
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "material-builder"));
        var directory = Path.of(System.getProperty("ashen_frontier.materialRestartDirectory"));
        Files.createDirectories(directory);
        var previous = new LinkedHashMap<BlockPos, BlockState>();
        try {
            for (int i = 0; i < 16; i++) {
                var pos = new BlockPos(x + i % 4 * 3, y, z + i / 4 * 3);
                String id = MATERIALS.get(i / 2) + (i % 2 == 0 ? "_wall" : "_floor");
                var block = RelicContent.block(id);
                previous.put(pos, level.getBlockState(pos));
                previous.put(pos.below(), level.getBlockState(pos.below()));
                level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(block));
                var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, player.getMainHandItem(),
                        new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false));
                player.getMainHandItem().useOn(context);
                helper.assertTrue(level.getBlockState(pos).is(block), "旧壁/代表材を実設置できない: " + id);
            }
            var saved = ChunkSerializer.write(level, chunk);
            saved.putInt("MaterialTestY", y);
            NbtIo.writeCompressed(saved, directory.resolve("placed.nbt"));
            for (int i = 0; i < 16; i++) {
                var pos = new BlockPos(x + i % 4 * 3, y, z + i / 4 * 3);
                var state = level.getBlockState(pos);
                String floor = MATERIALS.get(i / 2) + "_floor";
                var pickaxe = new ItemStack(Items.IRON_PICKAXE);
                for (var wrong : List.of(ItemStack.EMPTY, new ItemStack(Items.IRON_AXE))) {
                    helper.assertTrue(!MiningRules.canMine(state, wrong), "不適正工具で採掘可能: " + state);
                    helper.assertTrue(Block.getDrops(state, level, pos, null, null, wrong).isEmpty(),
                            "不適正工具の回収がある: " + state);
                }
                helper.assertTrue(MiningRules.canMine(state, pickaxe), "pickaxeが不適正: " + state);
                player.setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
                helper.assertTrue(player.gameMode.destroyBlock(pos), "実破壊に失敗: " + state);
                var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.5));
                helper.assertTrue(drops.size() == 1 && drops.getFirst().getItem().is(RelicContent.item(floor))
                        && drops.getFirst().getItem().getCount() == 1, "代表材1個以外の回収: " + state);
                var stack = drops.getFirst().getItem().copy();
                drops.forEach(ItemEntity::discard);
                var loaded = ItemStack.parse(level.registryAccess(), stack.save(level.registryAccess())).orElseThrow();
                player.setItemInHand(InteractionHand.MAIN_HAND, loaded);
                loaded.useOn(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, loaded,
                        new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false)));
                helper.assertTrue(level.getBlockState(pos).is(RelicContent.block(floor)), "回収品の再設置失敗: " + floor);
            }
            saved = ChunkSerializer.write(level, chunk);
            saved.putInt("MaterialTestY", y);
            NbtIo.writeCompressed(saved, directory.resolve("reinstalled.nbt"));
            AshenFrontierCore.LOGGER.info("V1_MATERIALS placed=16 recovered=16 reinstalled=16 wrong_tools=32");
        } finally {
            previous.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_ALL));
        }
        helper.succeed();
    }
}
