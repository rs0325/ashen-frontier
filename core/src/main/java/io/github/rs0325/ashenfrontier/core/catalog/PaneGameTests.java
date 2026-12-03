package io.github.rs0325.ashenfrontier.core.catalog;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PaneGameTests {
    private PaneGameTests() {}

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void allConnectionsWaterModelsAndTransforms(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        int checked = 0;
        for (String kind : new String[]{"clear", "clouded", "cracked", "broken"}) {
            String id = kind + "_glass_pane";
            var pane = (RuinPaneBlock) RelicContent.block(id);
            helper.assertTrue(pane.getStateDefinition().getPossibleStates().size() == 32, "paneの状態数");
            var models = new int[2][][];
            for (int part = 0; part < 2; part++) {
                try (var reader = new InputStreamReader(PaneGameTests.class.getResourceAsStream(
                        "/assets/ashen_frontier/models/block/" + id + (part == 0 ? "_post" : "_arm") + ".json"),
                        StandardCharsets.UTF_8)) {
                    var elements = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("elements");
                    models[part] = new int[elements.size()][6];
                    for (int i = 0; i < elements.size(); i++) {
                        var element = elements.get(i).getAsJsonObject();
                        for (int a = 0; a < 3; a++) {
                            models[part][i][a] = element.getAsJsonArray("from").get(a).getAsInt();
                            models[part][i][a+3] = element.getAsJsonArray("to").get(a).getAsInt();
                        }
                    }
                }
            }
            for (var state : pane.getStateDefinition().getPossibleStates()) {
                helper.assertTrue(BlockState.CODEC.parse(NbtOps.INSTANCE,
                        BlockState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow()).getOrThrow() == state,
                        "paneの四方接続/水の保存");
                var rendered = RuinGeometry.PANE_POST.shape(models[0]);
                for (var direction : Direction.Plane.HORIZONTAL) {
                    if (!state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction))) continue;
                    int turns = switch (direction) { case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0; };
                    for (int[] raw : models[1]) {
                        int[] b = raw.clone();
                        for (int i = 0; i < turns; i++)
                            b = new int[]{16-b[5],b[1],b[0],16-b[2],b[4],b[3]};
                        rendered = Shapes.or(rendered, Block.box(b[0],b[1],b[2],b[3],b[4],b[5]));
                    }
                }
                var shape = state.getShape(level, pos);
                helper.assertTrue(!Shapes.joinIsNotEmpty(rendered, shape, BooleanOp.NOT_SAME)
                        && shape == state.getCollisionShape(level, pos), "multipartと選択/衝突が一致しない: " + state);
                helper.assertTrue(shape == state.setValue(RuinPaneBlock.WATERLOGGED,
                        !state.getValue(RuinPaneBlock.WATERLOGGED)).getShape(level, pos), "水と形状キャッシュを共有しない");
                helper.assertTrue(state.getFluidState().isSource() == state.getValue(RuinPaneBlock.WATERLOGGED)
                        && !state.isRandomlyTicking() && !state.hasBlockEntity(), "標準水状態と静的窓");
                for (var rotation : Rotation.values()) for (var mirror : Mirror.values()) {
                    var transformed = state.mirror(mirror).rotate(rotation);
                    for (var direction : Direction.Plane.HORIZONTAL)
                        helper.assertTrue(state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction))
                                == transformed.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(rotation.rotate(mirror.mirror(direction)))),
                                "回転/鏡映で方向が失われた: " + state);
                    helper.assertTrue(state.getValue(RuinPaneBlock.WATERLOGGED)
                            == transformed.getValue(RuinPaneBlock.WATERLOGGED), "回転/鏡映で水が変化");
                }
                if (kind.equals("broken")) for (var direction : Direction.Plane.HORIZONTAL) {
                    var hole = switch (direction) {
                        case NORTH -> Block.box(7, 6, 2, 9, 10, 5);
                        case EAST -> Block.box(11, 6, 7, 14, 10, 9);
                        case SOUTH -> Block.box(7, 6, 11, 9, 10, 14);
                        default -> Block.box(2, 6, 7, 5, 10, 9);
                    };
                    helper.assertTrue(!Shapes.joinIsNotEmpty(shape, hole, BooleanOp.AND), "破損開口の不可視衝突");
                }
                checked++;
            }
        }
        helper.assertTrue(checked == 128, "全16接続×2水×4種");
        AshenFrontierCore.LOGGER.info("V3 pane: 128状態、モデル/衝突/選択、キャッシュ、水、1536回転鏡映を照合");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void placementAllowedNeighborsAndRemoval(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "pane-builder"));
        int cases = 0;
        var candidates = new Block[]{RelicContent.block("clear_glass_pane"), RelicContent.block("clouded_glass_pane"),
                RelicContent.block("cracked_glass_pane"), RelicContent.block("broken_glass_pane"),
                RelicContent.block("clear_glass_window"), RelicContent.block("clouded_glass_window"),
                RelicContent.block("cracked_glass_window"), RelicContent.block("broken_glass_window"),
                Blocks.GLASS_PANE, Blocks.RED_STAINED_GLASS_PANE, Blocks.STONE, RelicContent.block("concrete_floor"),
                Blocks.IRON_BARS, RelicContent.block("exposed_rebar_mesh"), RelicContent.block("exposed_rebar"),
                Blocks.COBBLESTONE_WALL, Blocks.OAK_FENCE, Blocks.OAK_SLAB, Blocks.AIR,
                RelicContent.block("reinforced_concrete_window")};
        for (String kind : new String[]{"clear", "clouded", "cracked", "broken"}) {
            var pane = (RuinPaneBlock) RelicContent.block(kind + "_glass_pane");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(pane));
            for (var direction : Direction.Plane.HORIZONTAL) for (int i = 0; i < candidates.length; i++) {
                for (var side : Direction.Plane.HORIZONTAL)
                    level.setBlock(pos.relative(side), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                var other = pos.relative(direction);
                level.setBlock(other, candidates[i].defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, player.getMainHandItem(),
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, true));
                var placed = pane.getStateForPlacement(context);
                var property = PipeBlock.PROPERTY_BY_DIRECTION.get(direction);
                boolean expected = i < 12;
                helper.assertTrue(placed.getValue(property) == expected && placed.getValue(RuinPaneBlock.WATERLOGGED),
                        "設置時の許可接続/水: " + kind + "/" + i + "/" + direction);
                // 乾いた状態で実近傍更新を検査し、標準水tickとの干渉を避ける。
                level.setBlock(pos, pane.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(other, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(other, candidates[i].defaultBlockState(), Block.UPDATE_ALL);
                helper.assertTrue(level.getBlockState(pos).getValue(property) == expected, "設置後の近傍接続");
                level.destroyBlock(other, false);
                helper.assertTrue(!level.getBlockState(pos).getValue(property), "相手の破壊後も接続が残る");
                level.removeBlock(pos, false);
                cases++;
            }
        }
        AshenFrontierCore.LOGGER.info("V3 pane: 許可/拒否20相手×4方向×4種={}件の設置/水/近傍破壊", cases);
        helper.succeed();
    }
}
