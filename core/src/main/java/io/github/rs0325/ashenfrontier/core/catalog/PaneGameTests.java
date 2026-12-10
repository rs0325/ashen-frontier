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
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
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
        var entityContext = CollisionContext.of(new FakePlayer(level, new GameProfile(UUID.randomUUID(), "pane-shape")));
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
                var emptyCollision = state.getCollisionShape(level, pos);
                helper.assertTrue(shape == emptyCollision && emptyCollision == state.getCollisionShape(level, pos, entityContext)
                        && !Shapes.joinIsNotEmpty(rendered, shape, BooleanOp.NOT_SAME),
                        "paneのmultipartと枠線/衝突が一致しない: " + state);
                var flipped = state.setValue(RuinPaneBlock.WATERLOGGED, !state.getValue(RuinPaneBlock.WATERLOGGED));
                helper.assertTrue(shape == flipped.getShape(level, pos) && emptyCollision == flipped.getCollisionShape(level, pos),
                        "水と形状キャッシュを共有しない");
                helper.assertTrue(!state.isCollisionShapeFullBlock(level, pos) && !state.canOcclude()
                        && state.getVisualShape(level, pos, entityContext).isEmpty()
                        && state.getShadeBrightness(level, pos) == 1.0F
                        && state.propagatesSkylightDown(level, pos) == !state.getValue(RuinPaneBlock.WATERLOGGED)
                        && !state.isSuffocating(level, pos) && !state.isViewBlocking(level, pos),
                        "paneのAO/視界/透過/明度/採光/非窒息が壊れた: " + state);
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
                    helper.assertTrue(!Shapes.joinIsNotEmpty(emptyCollision, hole, BooleanOp.AND), "破損モデル開口が消えた");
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
                RelicContent.block("clear_glass"), RelicContent.block("broken_glass"),
                Blocks.GLASS_PANE, Blocks.RED_STAINED_GLASS_PANE, Blocks.STONE, RelicContent.block("concrete_floor"),
                Blocks.IRON_BARS, RelicContent.block("exposed_rebar_mesh"), RelicContent.block("exposed_rebar"),
                RelicContent.block("broken_concrete"), RelicContent.block("intact_steel_beam"),
                RelicContent.block("corroded_steel_pipe_casing"), RelicContent.block("perforated_steel_sheet"),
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
                boolean expected = i < 14;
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
        AshenFrontierCore.LOGGER.info("V3 pane: 許可/拒否{}相手×4方向×4種={}件の設置/水/近傍破壊", candidates.length, cases);
        var windowAllowed = new BlockState[]{Blocks.STONE.defaultBlockState(),
                RelicContent.block("concrete_floor").defaultBlockState(),
                RelicContent.block("clear_glass").defaultBlockState(),
                Blocks.GLASS_PANE.defaultBlockState(), Blocks.IRON_BARS.defaultBlockState(),
                RelicContent.block("clear_glass_pane").defaultBlockState(),
                RelicContent.block("corroded_steel_window").defaultBlockState(),
                RelicContent.block("broken_concrete").defaultBlockState().setValue(DirectionalBlock.FACING, Direction.NORTH)};
        var windowDenied = new BlockState[]{RelicContent.block("exposed_rebar_mesh").defaultBlockState(),
                RelicContent.block("broken_concrete").defaultBlockState().setValue(DirectionalBlock.FACING, Direction.SOUTH),
                RelicContent.block("concrete_rubble").defaultBlockState(),
                RelicContent.block("perforated_steel_sheet").defaultBlockState(), Blocks.AIR.defaultBlockState()};
        for (String id : new String[]{"reinforced_concrete_window", "corroded_steel_window",
                "shielding_window", "composite_window"}) {
            var window = (IronBarsBlock) RelicContent.block(id);
            var defaultWindow = window.defaultBlockState();
            helper.assertTrue(!Shapes.joinIsNotEmpty(defaultWindow.getShape(level, pos),
                    defaultWindow.getCollisionShape(level, pos, CollisionContext.of(player)), BooleanOp.NOT_SAME)
                    && Shapes.joinIsNotEmpty(defaultWindow.getShape(level, pos), Shapes.block(), BooleanOp.NOT_SAME),
                    "旧窓の枠線/エンティティ衝突がバニラ板ガラス相当でない: " + id);
            for (var otherState : windowAllowed) {
                level.setBlock(pos.north(), otherState, Block.UPDATE_ALL);
                helper.assertTrue(window.attachsTo(otherState, otherState.isFaceSturdy(level, pos.north(), Direction.SOUTH)),
                        "旧窓の許可接続が壊れた: " + id + "/" + otherState);
            }
            for (var otherState : windowDenied) {
                level.setBlock(pos.north(), otherState, Block.UPDATE_ALL);
                helper.assertTrue(!window.attachsTo(otherState, otherState.isFaceSturdy(level, pos.north(), Direction.SOUTH)),
                        "旧窓が非支持面へ誤接続した: " + id + "/" + otherState);
            }
            level.removeBlock(pos.north(), false);
        }
        // バニラ側（glass_pane/iron_bars/fence/wall）からの接続が変わらないことを検証する。
        var nonSturdy = new Block[]{RelicContent.block("exposed_rebar_mesh"), RelicContent.block("concrete_rubble"),
                RelicContent.block("perforated_steel_sheet"), RelicContent.block("clear_glass_pane"),
                RelicContent.block("reinforced_concrete_window")};
        for (var neighborBlock : nonSturdy) {
            level.setBlock(pos.north(), neighborBlock.defaultBlockState(), Block.UPDATE_ALL);
            boolean paneNeighbor = neighborBlock instanceof IronBarsBlock;
            for (var vanilla : new Block[]{Blocks.GLASS_PANE, Blocks.IRON_BARS, Blocks.OAK_FENCE,
                    RelicContent.block("concrete_fence"), Blocks.COBBLESTONE_WALL}) {
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(vanilla));
                var placed = vanilla.getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND,
                        player.getMainHandItem(), new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, true)));
                boolean connected = vanilla instanceof WallBlock
                        ? placed.getValue(WallBlock.NORTH_WALL) != WallSide.NONE
                        : placed.getValue(PipeBlock.NORTH);
                boolean expected = (vanilla == Blocks.GLASS_PANE || vanilla == Blocks.IRON_BARS
                        || vanilla == Blocks.COBBLESTONE_WALL) && paneNeighbor;
                helper.assertTrue(connected == expected, "相手側からの接続が変化: " + vanilla + " -> " + neighborBlock);
            }
            level.removeBlock(pos.north(), false);
        }
        // 水没した板ガラス・旧窓から水が隣接の空気へ流れ出ること。
        var waterPos = helper.absolutePos(new BlockPos(2, 3, 2));
        level.setBlock(waterPos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(waterPos.north().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        for (var wall : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST})
            level.setBlock(waterPos.relative(wall), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        for (String id : new String[]{"clear_glass_pane", "reinforced_concrete_window"}) {
            level.setBlock(waterPos.north(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            var waterlogged = RelicContent.block(id).defaultBlockState().setValue(RuinPaneBlock.WATERLOGGED, true);
            level.setBlock(waterPos, waterlogged, Block.UPDATE_ALL);
            Fluids.WATER.tick(level, waterPos, waterlogged.getFluidState());
            helper.assertTrue(!level.getFluidState(waterPos.north()).isEmpty(),
                    "水没した窓から水が流れない: " + id);
            level.setBlock(waterPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(waterPos.north(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        helper.succeed();
    }
}
