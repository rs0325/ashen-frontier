package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.MiningRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.shapes.VoxelShape;

@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RuinGameTests {
    private RuinGameTests() {}

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void statesShapesAndPlacementSurviveSerialization(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ruin-builder"));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        int states = 0;
        for (var entry : RelicCatalog.entries()) {
            if (entry.shape() == null) continue;
            var block = RelicContent.block(entry.id());
            helper.assertTrue(!(block instanceof EntityBlock), "新建材にBEがある: " + entry.id());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(block));
            var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, player.getMainHandItem(),
                    new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false));
            var placed = block.getStateForPlacement(context);
            helper.assertTrue(placed != null && placed.is(block), "BlockItemの再設置状態が作れない: " + entry.id());
            for (var state : block.getStateDefinition().getPossibleStates()) {
                var saved = BlockState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
                var loaded = BlockState.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
                helper.assertTrue(state == loaded, "保存往復で向き/形状が変化: " + state);
                level.setBlock(pos, loaded, Block.UPDATE_CLIENTS);
                var selected = loaded.getShape(level, pos);
                var emptyCollision = loaded.getCollisionShape(level, pos);
                var entityCollision = loaded.getCollisionShape(level, pos, CollisionContext.of(player));
                boolean fullTarget = block instanceof RuinDirectionalBlock || block instanceof RuinBlock
                        || block instanceof RuinBeamBlock;
                if (fullTarget) {
                    helper.assertTrue(selected == Shapes.block() && entityCollision == Shapes.block(),
                            "対象廃墟ブロックの枠線/エンティティ衝突がフルブロックでない: " + state);
                } else {
                    helper.assertTrue(!selected.isEmpty() && !Shapes.joinIsNotEmpty(selected, emptyCollision, BooleanOp.NOT_SAME),
                            "選択と衝突が不一致: " + state);
                }
                helper.assertTrue(!loaded.isRandomlyTicking() && level.getBlockEntity(pos) == null,
                        "新建材に時間進行がある: " + entry.id());
                if (RuinGeometry.forCarvedStairOrSlab(entry) != null) {
                    helper.assertTrue(!loaded.canOcclude(), "立体欠損階段・ハーフにnoOcclusionがない: " + entry.id());
                }
                if (block instanceof RuinGlassBlock) {
                    var otherGlass = RelicContent.block(entry.id().equals("broken_glass") ? "clear_glass" : "broken_glass").defaultBlockState();
                    helper.assertTrue(!loaded.canOcclude() && loaded.propagatesSkylightDown(level, pos)
                            && loaded.getShadeBrightness(level, pos) == 1.0F
                            && loaded.getVisualShape(level, pos, CollisionContext.of(player)).isEmpty()
                            && !loaded.isSuffocating(level, pos) && !loaded.isViewBlocking(level, pos)
                            && !loaded.isRedstoneConductor(level, pos)
                            && !loaded.isValidSpawn(level, pos, net.minecraft.world.entity.EntityType.ZOMBIE),
                            "フルブロックガラスの透過/採光/非窒息/非導通/非スポーンが不正: " + entry.id());
                    for (var side : Direction.values()) {
                        helper.assertTrue(loaded.skipRendering(loaded, side) && loaded.skipRendering(otherGlass, side)
                                && !loaded.skipRendering(Blocks.STONE.defaultBlockState(), side),
                                "フルブロックガラスの相互カリングが不正: " + entry.id() + "/" + side);
                    }
                }
                var rotated = state;
                for (int i = 0; i < 4; i++) rotated = rotated.rotate(Rotation.CLOCKWISE_90);
                helper.assertTrue(rotated == state, "4回転後に形状が戻らない: " + state);
                String model = null;
                VoxelShape expectedModel = null;
                if (block instanceof RuinBlock ruin) {
                    var direction = state.getValue(HorizontalDirectionalBlock.FACING);
                    model = entry.id() + (direction == Direction.NORTH ? "" : "_" + direction.getName());
                    expectedModel = ruin.geometry.shape(ruin.geometry.oriented(direction));
                } else if (block instanceof RuinBeamBlock beam) {
                    var axis = state.getValue(RotatedPillarBlock.AXIS);
                    model = entry.id() + (axis == Direction.Axis.Y ? "" : "_" + axis.getName());
                    expectedModel = beam.geometry.shape(beam.geometry.along(axis));
                }
                if (model != null) {
                    var resource = RuinGameTests.class.getResourceAsStream("/assets/ashen_frontier/models/block/" + model + ".json");
                    helper.assertTrue(resource != null, "生成モデルがない: " + model);
                    VoxelShape rendered = Shapes.empty();
                    try (var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
                        var elements = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("elements");
                        helper.assertTrue(elements.size() <= 8, "モデルboxが制作予算を超えた: " + model);
                        for (var element : elements) {
                            var from = element.getAsJsonObject().getAsJsonArray("from");
                            var to = element.getAsJsonObject().getAsJsonArray("to");
                            rendered = Shapes.or(rendered, Block.box(from.get(0).getAsDouble(), from.get(1).getAsDouble(),
                                    from.get(2).getAsDouble(), to.get(0).getAsDouble(), to.get(1).getAsDouble(), to.get(2).getAsDouble()));
                        }
                    }
                    helper.assertTrue(!Shapes.joinIsNotEmpty(rendered, expectedModel, BooleanOp.NOT_SAME)
                            && !Shapes.joinIsNotEmpty(rendered, emptyCollision, BooleanOp.NOT_SAME)
                            && loaded.getVisualShape(level, pos, CollisionContext.of(player)) == emptyCollision,
                            "生成モデルと空文脈衝突/視界が不一致: " + state);
                }
                states++;
            }
            var good = new ItemStack(entry.material().equals("wood") ? Items.IRON_AXE : Items.IRON_PICKAXE);
            var bad = new ItemStack(entry.material().equals("wood") ? Items.IRON_PICKAXE : Items.IRON_AXE);
            helper.assertTrue(MiningRules.canMine(placed, good) && !MiningRules.canMine(placed, bad)
                    && !MiningRules.canMine(placed, ItemStack.EMPTY), "採掘適性が不正: " + entry.id());
            helper.assertTrue(Block.getDrops(placed, level, pos, null, null, bad).isEmpty()
                    && Block.getDrops(placed, level, pos, null, null, ItemStack.EMPTY).isEmpty(),
                    "不適正工具のlootがある: " + entry.id());
            var spalled = NatureDataProvider.spalledLoot(entry.id());
            var drops = Block.getDrops(placed, level, pos, null, null, good);
            if (spalled != null) {
                verifySpalledDrops(helper, entry, spalled, drops);
                if (spalled.minCount() != spalled.maxCount() || (spalled.steelScrapChance() > 0 && spalled.steelScrapChance() < 1.0)) {
                    for (int trial = 0; trial < 16; trial++)
                        verifySpalledDrops(helper, entry, spalled, Block.getDrops(placed, level, pos, null, null, good));
                }
            } else {
                helper.assertTrue(drops.size() == 1 && drops.getFirst().is(block.asItem()) && drops.getFirst().getCount() == 1,
                        "自身を1回回収できない: " + entry.id());
            }
            if (block instanceof SlabBlock && RuinGeometry.forCarvedStairOrSlab(entry) != null) {
                var doubleState = block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);
                helper.assertTrue(Block.getDrops(doubleState, level, pos, null, null, bad).isEmpty()
                        && Block.getDrops(doubleState, level, pos, null, null, ItemStack.EMPTY).isEmpty(),
                        "二重ハーフの不適正工具lootがある: " + entry.id());
                var doubleDrops = Block.getDrops(doubleState, level, pos, null, null, good);
                if (spalled != null) {
                    var doubleLoot = new NatureDataProvider.SpalledLoot(
                            spalled.doubleCount(), spalled.doubleCount(), spalled.doubleSteelScrapChance());
                    verifySpalledDrops(helper, entry, doubleLoot, doubleDrops);
                    if (doubleLoot.steelScrapChance() > 0 && doubleLoot.steelScrapChance() < 1.0) {
                        for (int trial = 0; trial < 16; trial++)
                            verifySpalledDrops(helper, entry, doubleLoot, Block.getDrops(doubleState, level, pos, null, null, good));
                    }
                } else {
                    helper.assertTrue(doubleDrops.size() == 1 && doubleDrops.getFirst().is(block.asItem())
                            && doubleDrops.getFirst().getCount() == 2, "腐朽木二重ハーフを2個回収できない: " + entry.id());
                }
            }
            level.removeBlock(pos, false);
            helper.assertTrue(level.getBlockState(pos).isAir(), "除去後の状態が残る: " + entry.id());
            player.setItemInHand(InteractionHand.MAIN_HAND, spalled != null ? new ItemStack(block) : drops.getFirst().copy());
            var recoveredContext = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, player.getMainHandItem(),
                    new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false));
            player.getMainHandItem().useOn(recoveredContext);
            helper.assertTrue(level.getBlockState(pos).is(block), "回収Itemの実再設置に失敗: " + entry.id());
            level.removeBlock(pos, false);
        }
        // 立体欠損階段の角接続（outer/inner）とハーフの二重ハーフ結合を確認
        var carvedStair = RelicContent.block("spalled_reinforced_concrete_stairs");
        var eastPos = pos.east();
        level.setBlock(eastPos, carvedStair.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        var placedCorner = carvedStair.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
        level.setBlock(pos, placedCorner, Block.UPDATE_ALL);
        var updatedOuter = placedCorner.updateShape(Direction.EAST, level.getBlockState(eastPos), level, pos, eastPos);
        helper.assertTrue(updatedOuter.getValue(StairBlock.SHAPE) == StairsShape.OUTER_RIGHT,
                "立体欠損階段の外角接続が不正: " + updatedOuter);
        level.removeBlock(eastPos, false);
        var westPos = pos.west();
        level.setBlock(westPos, carvedStair.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        var updatedInner = placedCorner.updateShape(Direction.WEST, level.getBlockState(westPos), level, pos, westPos);
        helper.assertTrue(updatedInner.getValue(StairBlock.SHAPE) == StairsShape.INNER_RIGHT,
                "立体欠損階段の内角接続が不正: " + updatedInner);
        level.removeBlock(pos, false);
        level.removeBlock(westPos, false);

        var carvedSlab = RelicContent.block("spalled_reinforced_concrete_slab");
        level.setBlock(pos, carvedSlab.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM), Block.UPDATE_ALL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(carvedSlab));
        var combineContext = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, player.getMainHandItem(),
                new BlockHitResult(new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5), Direction.UP, pos, false));
        player.getMainHandItem().useOn(combineContext);
        helper.assertTrue(level.getBlockState(pos).is(carvedSlab)
                && level.getBlockState(pos).getValue(SlabBlock.TYPE) == SlabType.DOUBLE,
                "立体欠損ハーフの二重ハーフ結合に失敗: " + level.getBlockState(pos));
        level.removeBlock(pos, false);

        AshenFrontierCore.LOGGER.info("R1新建材: Codec・形状{}状態、工具・回収・実再設置117 ID", states);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void steelFramesConnectInSixDirectionsCacheShapesAndSupportTransforms(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 3, 2));
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "steel-frame-builder"));
        var entityContext = CollisionContext.of(player);
        int checkedStates = 0;
        String[] frameIds = {
                "intact_medium_steel_beam", "weathered_medium_steel_beam",
                "pitted_medium_steel_beam", "section_loss_medium_steel_beam",
                "intact_small_steel_beam", "weathered_small_steel_beam",
                "pitted_small_steel_beam", "section_loss_small_steel_beam"
        };
        for (String id : frameIds) {
            var frame = (RuinSteelFrameBlock) RelicContent.block(id);
            helper.assertTrue(frame.getStateDefinition().getPossibleStates().size() == 128, "中小鉄骨の状態数: " + id);
            var coreBoxes = loadModelBoxes("/assets/ashen_frontier/models/block/" + id + "_core.json");
            var armBoxes = loadModelBoxes("/assets/ashen_frontier/models/block/" + id + "_arm.json");
            var armXBoxes = loadModelBoxes("/assets/ashen_frontier/models/block/" + id + "_arm_x.json");
            for (var state : frame.getStateDefinition().getPossibleStates()) {
                helper.assertTrue(BlockState.CODEC.parse(NbtOps.INSTANCE,
                        BlockState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow()).getOrThrow() == state,
                        "中小鉄骨の保存往復: " + state);
                var rendered = frame.core.shape(coreBoxes);
                for (var direction : Direction.values()) {
                    if (!state.getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction))) continue;
                    int[][] dirBoxes = switch (direction) {
                        case WEST -> armXBoxes;
                        case EAST -> rotateNorthBoxes(armXBoxes, Direction.SOUTH);
                        default -> rotateNorthBoxes(armBoxes, direction);
                    };
                    rendered = Shapes.or(rendered, frame.arm.shape(dirBoxes));
                }
                var shape = state.getShape(level, pos);
                var collision = state.getCollisionShape(level, pos);
                helper.assertTrue(shape == collision && collision == state.getCollisionShape(level, pos, entityContext)
                        && !Shapes.joinIsNotEmpty(rendered, shape, BooleanOp.NOT_SAME),
                        "中小鉄骨のmultipartと枠線/衝突が一致しない: " + state);
                var flipped = state.setValue(RuinSteelFrameBlock.WATERLOGGED, !state.getValue(RuinSteelFrameBlock.WATERLOGGED));
                helper.assertTrue(shape == flipped.getShape(level, pos) && collision == flipped.getCollisionShape(level, pos),
                        "中小鉄骨が水没と形状キャッシュを共有しない: " + state);
                helper.assertTrue(!state.canOcclude()
                        && state.propagatesSkylightDown(level, pos) == !state.getValue(RuinSteelFrameBlock.WATERLOGGED)
                        && state.getFluidState().isSource() == state.getValue(RuinSteelFrameBlock.WATERLOGGED)
                        && !state.isRandomlyTicking() && !state.hasBlockEntity(),
                        "中小鉄骨の透過/採光/水没/静的契約が不正: " + state);
                for (var rotation : Rotation.values()) for (var mirror : Mirror.values()) {
                    var transformed = state.mirror(mirror).rotate(rotation);
                    for (var direction : Direction.values()) {
                        var mapped = direction.getAxis().isHorizontal()
                                ? rotation.rotate(mirror.mirror(direction)) : direction;
                        helper.assertTrue(state.getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction))
                                == transformed.getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(mapped)),
                                "中小鉄骨の回転/鏡映が不正: " + state + " / " + rotation + " / " + mirror);
                    }
                    helper.assertTrue(state.getValue(RuinSteelFrameBlock.WATERLOGGED)
                            == transformed.getValue(RuinSteelFrameBlock.WATERLOGGED), "中小鉄骨の回転/鏡映で水が変化");
                }
                checkedStates++;
            }
        }
        helper.assertTrue(checkedStates == 1024, "中小鉄骨8種×128状態: " + checkedStates);

        // 6方向接続・近傍更新・破壊解除（中↔小・異段階・大鉄骨フランジ/同軸端面・支持面・非接続相手）
        var medium = (RuinSteelFrameBlock) RelicContent.block("intact_medium_steel_beam");
        var smallDamaged = (RuinSteelFrameBlock) RelicContent.block("section_loss_small_steel_beam");
        var largeBeam = RelicContent.block("intact_steel_beam").defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        var damagedLargeBeam = RelicContent.block("section_loss_steel_beam").defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);

        for (var direction : Direction.values()) {
            for (var side : Direction.values()) level.setBlock(pos.relative(side), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            var other = pos.relative(direction);
            // 中↔小（異段階）と支持面（STONE / clear_glass）は全6方向接続
            for (var neighbor : new BlockState[]{smallDamaged.defaultBlockState(), Blocks.STONE.defaultBlockState(),
                    RelicContent.block("clear_glass").defaultBlockState()}) {
                level.setBlock(other, neighbor, Block.UPDATE_ALL);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(medium));
                var placed = medium.getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND,
                        player.getMainHandItem(), new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, true)));
                helper.assertTrue(placed.getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction)),
                        "設置時に接続しない: " + direction + " -> " + neighbor);
                level.setBlock(pos, medium.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(other, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(other, neighbor, Block.UPDATE_ALL);
                helper.assertTrue(level.getBlockState(pos).getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction)),
                        "近傍設置で接続しない: " + direction + " -> " + neighbor);
                level.destroyBlock(other, false);
                helper.assertTrue(!level.getBlockState(pos).getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction)),
                        "近傍破壊で解除されない: " + direction);
                level.removeBlock(pos, false);
            }
            // 大鉄骨(axis=y): NORTH/SOUTH(フランジ)とUP/DOWN(同軸端面)に接続、EAST/WEST(ウェブ窪み)は非接続
            level.setBlock(other, largeBeam, Block.UPDATE_ALL);
            level.setBlock(pos, medium.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(other, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(other, largeBeam, Block.UPDATE_ALL);
            boolean expectedLarge = direction != Direction.EAST && direction != Direction.WEST;
            helper.assertTrue(level.getBlockState(pos).getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction)) == expectedLarge,
                    "大鉄骨接続が不正: " + direction);
            level.removeBlock(other, false);
            level.removeBlock(pos, false);

            // 欠損大鉄骨(axis=y): 同軸端面(UP/DOWN)に接続
            if (direction.getAxis() == Direction.Axis.Y) {
                level.setBlock(pos, smallDamaged.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(other, damagedLargeBeam, Block.UPDATE_ALL);
                helper.assertTrue(level.getBlockState(pos).getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction)),
                        "欠損大鉄骨の同軸端面へ接続しない: " + direction);
                level.removeBlock(other, false);
                level.removeBlock(pos, false);
            }

            // 板ガラス・空気には非接続
            for (var denied : new BlockState[]{RelicContent.block("clear_glass_pane").defaultBlockState(), Blocks.AIR.defaultBlockState()}) {
                level.setBlock(pos, medium.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(other, denied, Block.UPDATE_ALL);
                helper.assertTrue(!level.getBlockState(pos).getValue(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction)),
                        "非接続相手へ接続した: " + direction + " -> " + denied);
                level.removeBlock(other, false);
                level.removeBlock(pos, false);
            }
        }

        // 水没設置と水流出
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.north().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        for (var wall : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            level.setBlock(pos.relative(wall), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(medium));
        var waterPlaced = medium.getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND,
                player.getMainHandItem(), new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, true)));
        helper.assertTrue(waterPlaced.getValue(RuinSteelFrameBlock.WATERLOGGED), "水中で水没設置できない");
        level.setBlock(pos.north(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, waterPlaced, Block.UPDATE_ALL);
        Fluids.WATER.tick(level, pos, waterPlaced.getFluidState());
        helper.assertTrue(!level.getFluidState(pos.north()).isEmpty(), "水没した中小鉄骨から水が流れない");
        for (var side : Direction.values()) level.setBlock(pos.relative(side), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.north().below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        AshenFrontierCore.LOGGER.info("STEEL_FRAME states={} six_way=true waterlogged=true", checkedStates);
        helper.succeed();
    }

    private static int[][] loadModelBoxes(String path) throws Exception {
        try (var reader = new InputStreamReader(RuinGameTests.class.getResourceAsStream(path), StandardCharsets.UTF_8)) {
            var elements = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("elements");
            int[][] boxes = new int[elements.size()][6];
            for (int i = 0; i < elements.size(); i++) {
                var element = elements.get(i).getAsJsonObject();
                for (int a = 0; a < 3; a++) {
                    boxes[i][a] = element.getAsJsonArray("from").get(a).getAsInt();
                    boxes[i][a + 3] = element.getAsJsonArray("to").get(a).getAsInt();
                }
            }
            return boxes;
        }
    }

    private static int[][] rotateNorthBoxes(int[][] boxes, Direction direction) {
        int[][] result = new int[boxes.length][6];
        for (int i = 0; i < boxes.length; i++) {
            int[] b = boxes[i];
            int[] a = switch (direction) {
                case EAST -> new int[]{16 - b[2], b[1], b[0]};
                case SOUTH -> new int[]{16 - b[0], b[1], 16 - b[2]};
                case WEST -> new int[]{b[2], b[1], 16 - b[0]};
                case UP -> new int[]{b[0], 16 - b[2], b[1]};
                case DOWN -> new int[]{b[0], b[2], 16 - b[1]};
                default -> new int[]{b[0], b[1], b[2]};
            };
            int[] c = switch (direction) {
                case EAST -> new int[]{16 - b[5], b[4], b[3]};
                case SOUTH -> new int[]{16 - b[3], b[4], 16 - b[5]};
                case WEST -> new int[]{b[5], b[4], 16 - b[3]};
                case UP -> new int[]{b[3], 16 - b[5], b[4]};
                case DOWN -> new int[]{b[3], b[5], 16 - b[4]};
                default -> new int[]{b[3], b[4], b[5]};
            };
            result[i] = new int[]{Math.min(a[0], c[0]), Math.min(a[1], c[1]), Math.min(a[2], c[2]),
                    Math.max(a[0], c[0]), Math.max(a[1], c[1]), Math.max(a[2], c[2])};
        }
        return result;
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID, timeoutTicks = 1200,
            batch = "ruin_disk_storage")
    public static void placedAndRecoveredMaterialsSurviveStandardChunkStorage(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var entries = RelicCatalog.entries().stream().filter(entry -> entry.shape() != null
                || entry.id().endsWith("_floor") || RelicCatalog.isLegacyWall(entry.id())
                || entry.id().endsWith("_stairs") || entry.id().endsWith("_slab")).toList();
        var states = new ArrayList<BlockState>();
        for (var entry : entries) states.addAll(RelicContent.block(entry.id()).getStateDefinition().getPossibleStates());
        var chunk = level.getChunkAt(helper.absolutePos(BlockPos.ZERO));
        int x = chunk.getPos().getMinBlockX(), z = chunk.getPos().getMinBlockZ();
        int y = level.getMaxBuildHeight() - Math.max(16, (states.size() + 255) / 256);
        var positions = new ArrayList<BlockPos>();
        var previous = new ArrayList<BlockState>();
        var recovered = new ArrayList<BlockPos>();
        var harvestedChunk = level.getChunk(chunk.getPos().x + 2, chunk.getPos().z);
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ruin-storage"));
        var directory = Path.of("build", "ruin-save-test");
        Files.createDirectories(directory);
        try {
            for (int i = 0; i < states.size(); i++) {
                var pos = new BlockPos(x + i % 16, y + i / 256, z + i / 16 % 16);
                positions.add(pos);
                previous.add(chunk.getBlockState(pos));
                chunk.setBlockState(pos, states.get(i), false);
            }
            var file = directory.resolve("placed.nbt");
            NbtIo.writeCompressed(ChunkSerializer.write(level, chunk), file);
            var paneSnapshot = ChunkSerializer.write(level, chunk);
            var expectedPanes = new ListTag();
            for (int i = 0; i < states.size(); i++) {
                var state = states.get(i);
                var id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
                if (!(id.endsWith("_glass_pane") || id.endsWith("_glass_window"))) continue;
                var expected = new CompoundTag();
                expected.putInt("x", positions.get(i).getX());
                expected.putInt("y", positions.get(i).getY());
                expected.putInt("z", positions.get(i).getZ());
                expected.put("state", NbtUtils.writeBlockState(state));
                expectedPanes.add(expected);
            }
            paneSnapshot.put("ExpectedPanes", expectedPanes);
            var restartDirectory = Path.of(System.getProperty("ashen_frontier.materialRestartDirectory"));
            Files.createDirectories(restartDirectory);
            NbtIo.writeCompressed(paneSnapshot, restartDirectory.resolve("panes.nbt"));
            var expectedDirectional = new ListTag();
            for (int i = 0; i < states.size(); i++) {
                if (!(states.get(i).getBlock() instanceof RuinDirectionalBlock)) continue;
                var expected = new CompoundTag();
                expected.putInt("x", positions.get(i).getX());
                expected.putInt("y", positions.get(i).getY());
                expected.putInt("z", positions.get(i).getZ());
                expected.put("state", NbtUtils.writeBlockState(states.get(i)));
                expectedDirectional.add(expected);
            }
            paneSnapshot.put("ExpectedDirectional", expectedDirectional);
            NbtIo.writeCompressed(paneSnapshot, restartDirectory.resolve("directional-ruins.nbt"));
            var loaded = ChunkSerializer.read(level, level.getPoiManager(),
                    new RegionStorageInfo("ruin_test", level.dimension(), "chunk"), chunk.getPos(),
                    NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
            for (int i = 0; i < states.size(); i++)
                helper.assertTrue(loaded.getBlockState(positions.get(i)) == states.get(i), "標準チャンク保存で状態が変化: " + states.get(i));
            for (int i = 0; i < entries.size(); i++) {
                var pos = new BlockPos(harvestedChunk.getPos().getMinBlockX() + i % 16, y,
                        harvestedChunk.getPos().getMinBlockZ() + i / 16);
                helper.assertTrue(harvestedChunk.getBlockState(pos).isAir(), "回収試験の位置が空でない");
                recovered.add(pos);
                harvestedChunk.setBlockState(pos, RelicContent.block(entries.get(i).id()).defaultBlockState(), false);
            }
            file = directory.resolve("before-recovery.nbt");
            NbtIo.writeCompressed(ChunkSerializer.write(level, harvestedChunk), file);
            var before = ChunkSerializer.read(level, level.getPoiManager(),
                    new RegionStorageInfo("ruin_test", level.dimension(), "chunk"), harvestedChunk.getPos(),
                    NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i);
                var pos = recovered.get(i);
                helper.assertTrue(before.getBlockState(pos).is(RelicContent.block(entry.id())), "回収前の保存に建材がない");
                player.setItemInHand(InteractionHand.MAIN_HAND,
                        new ItemStack(entry.material().equals("wood") ? Items.IRON_AXE : Items.IRON_PICKAXE));
                helper.assertTrue(player.gameMode.destroyBlock(pos), "保存済み建材を採掘できない: " + entry.id());
                var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.5));
                var spalled = NatureDataProvider.spalledLoot(entry.id());
                if (spalled != null) {
                    verifySpalledDrops(helper, entry, spalled, drops.stream().map(ItemEntity::getItem).toList());
                } else {
                    helper.assertTrue(drops.size() == 1 && drops.getFirst().getItem().is(RelicContent.item(entry.recovery()))
                            && drops.getFirst().getItem().getCount() == 1, "保存済み建材の一回回収が不正: " + entry.id());
                }
                drops.forEach(ItemEntity::discard);
            }
            file = directory.resolve("after-recovery.nbt");
            NbtIo.writeCompressed(ChunkSerializer.write(level, harvestedChunk), file);
            var after = ChunkSerializer.read(level, level.getPoiManager(),
                    new RegionStorageInfo("ruin_test", level.dimension(), "chunk"), harvestedChunk.getPos(),
                    NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
            for (var pos : recovered) helper.assertTrue(after.getBlockState(pos).isAir(), "回収位置が標準チャンク再読込で復活: " + pos);
            AshenFrontierCore.LOGGER.info("R1_CHUNK_STORAGE retained_states={} recovered_ids={} standard_disk_files=3 server_restart=false",
                    states.size(), recovered.size());
        } finally {
            for (int i = 0; i < positions.size(); i++) chunk.setBlockState(positions.get(i), previous.get(i), false);
            for (var pos : recovered) {
                harvestedChunk.setBlockState(pos, Blocks.AIR.defaultBlockState(), false);
                level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1)).forEach(ItemEntity::discard);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void ruinBlocksUseFullBlockShapeWhileExclusionsKeepPartialShapes(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ruin-shape"));
        var entityContext = CollisionContext.of(player);
        int targets = 0, checkedStates = 0;
        for (var entry : RelicCatalog.entries()) {
            if (!entry.block()) continue;
            var block = RelicContent.block(entry.id());
            if (!(block instanceof RuinDirectionalBlock || block instanceof RuinBeamBlock
                    || block instanceof RelicCasingBlock || block instanceof RuinBlock)) continue;
            targets++;
            for (var state : block.getStateDefinition().getPossibleStates()) {
                var emptyCollision = state.getCollisionShape(level, pos);
                var visual = state.getVisualShape(level, pos, entityContext);
                helper.assertTrue(state.getShape(level, pos) == Shapes.block()
                        && state.getCollisionShape(level, pos, entityContext) == Shapes.block(),
                        "対象廃墟ブロックの枠線/エンティティ衝突がフルブロックでない: " + state);
                helper.assertTrue(!state.isCollisionShapeFullBlock(level, pos)
                        && Shapes.joinIsNotEmpty(emptyCollision, Shapes.block(), BooleanOp.NOT_SAME),
                        "空文脈衝突がフルブロック化している: " + state);
                helper.assertTrue(visual == emptyCollision,
                        "視界形状が変更前と一致しない: " + state);
                helper.assertTrue(!state.canOcclude() && state.getShadeBrightness(level, pos) == 1.0F
                        && state.propagatesSkylightDown(level, pos) == state.getFluidState().isEmpty()
                        && !state.isSuffocating(level, pos) && !state.isViewBlocking(level, pos),
                        "対象廃墟ブロックの透過/明度/採光/非窒息が壊れた: " + state);
                checkedStates++;
            }
        }
        helper.assertTrue(targets == 53, "対象廃墟ブロック種数: " + targets);
        for (String id : new String[]{"exposed_rebar_mesh", "concrete_rubble", "clear_glass_pane", "reinforced_concrete_window"}) {
            var state = RelicContent.block(id).defaultBlockState();
            for (var face : Direction.values())
                helper.assertTrue(!state.isFaceSturdy(level, pos, face), "非支持面がisFaceSturdyになった: " + id + "/" + face);
        }
        var brokenNorth = RelicContent.block("broken_concrete").defaultBlockState();
        helper.assertTrue(brokenNorth.isFaceSturdy(level, pos, Direction.SOUTH)
                && !brokenNorth.isFaceSturdy(level, pos, Direction.NORTH), "broken_concreteの健全面/欠損面支持");
        var beamY = RelicContent.block("intact_steel_beam").defaultBlockState();
        helper.assertTrue(beamY.isFaceSturdy(level, pos, Direction.NORTH)
                && !beamY.isFaceSturdy(level, pos, Direction.EAST), "intact_steel_beamのフランジ/側面支持");
        for (var state : NatureContent.block("decomposed_wood").getStateDefinition().getPossibleStates()) {
            var shape = state.getShape(level, pos);
            helper.assertTrue(Shapes.joinIsNotEmpty(shape, Shapes.block(), BooleanOp.NOT_SAME)
                    && shape.max(Direction.Axis.Y) == 0.5, "自然物decomposed_woodの部分形状が壊れた: " + state);
        }
        var eroded = NatureContent.block("eroded_wood").defaultBlockState();
        helper.assertTrue(eroded.canOcclude() && !eroded.propagatesSkylightDown(level, pos)
                && eroded.isCollisionShapeFullBlock(level, pos)
                && eroded.getShape(level, pos) == Shapes.block(), "自然物eroded_woodの不透明フルブロックが壊れた");
        AshenFrontierCore.LOGGER.info("RUIN_FULL_BLOCK targets={} states={} nature_preserved=true", targets, checkedStates);
        helper.succeed();
    }

    static void verifySpalledDrops(GameTestHelper helper, NatureCatalog.Entry entry,
                                   NatureDataProvider.SpalledLoot spalled, java.util.List<ItemStack> drops) {
        int rubble = 0, scrap = 0;
        var expectedRubble = RelicContent.item(entry.recovery());
        var expectedScrap = RelicContent.item("steel_scrap");
        for (var stack : drops) {
            if (stack.is(expectedRubble)) rubble += stack.getCount();
            else if (stack.is(expectedScrap)) scrap += stack.getCount();
            else helper.fail("想定外の剥落回収アイテム: " + entry.id() + " -> " + stack);
        }
        helper.assertTrue(rubble >= spalled.minCount() && rubble <= spalled.maxCount(),
                "剥落母材がれき個数が範囲外: " + entry.id() + " actual=" + rubble);
        if (spalled.steelScrapChance() == 0) helper.assertTrue(scrap == 0, "鉄筋なしの材から鉄くずが出た: " + entry.id());
        else if (spalled.steelScrapChance() >= 1.0) helper.assertTrue(scrap == 1, "重度RCの鉄くずが確定1個でない: " + entry.id());
        else helper.assertTrue(scrap == 0 || scrap == 1, "中度RCの鉄くずが0〜1個でない: " + entry.id());
    }
}
