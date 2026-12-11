package io.github.rs0325.ashenfrontier.core.catalog;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.data.PackOutput;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.neoforged.neoforge.client.model.generators.ConfiguredModel;
import net.neoforged.neoforge.client.model.generators.ModelFile;
import net.neoforged.neoforge.client.model.generators.ModelBuilder.FaceRotation;
import net.neoforged.neoforge.client.model.generators.loaders.CompositeModelBuilder;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.neoforged.neoforge.client.model.generators.BlockModelBuilder;
import net.neoforged.neoforge.client.model.generators.BlockStateProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import net.neoforged.neoforge.data.event.GatherDataEvent;

/** Vanillaの形状・状態モデル生成を使い、向きや接続の組合せを手書きしない。 */
public final class RelicModels extends BlockStateProvider {
    private static final Set<String> UNIFIED_FLOOR_MATERIALS = Set.of("concrete", "reinforced_concrete");
    private static final Set<String> VARIANT_CUBE_IDS = Set.of(
            "cracked_concrete", "cracked_reinforced_concrete", "cracked_brickwork",
            "weathered_concrete", "weathered_reinforced_concrete", "weathered_brickwork",
            "weathered_asphalt", "raveled_asphalt");
    private static final int[] VARIANT_WEIGHTS = {4, 3, 3, 2};

    private RelicModels(PackOutput output, ExistingFileHelper files) { super(output, AshenFrontierCore.NAMESPACE, files); }

    public static void gatherData(GatherDataEvent event) {
        event.getGenerator().addProvider(event.includeClient(), new RelicModels(event.getGenerator().getPackOutput(), event.getExistingFileHelper()));
    }

    private static String surfaceTexture(String id) {
        return switch (id) {
            case "lightly_spalled_reinforced_concrete_mesh",
                    "spalled_reinforced_concrete_mesh",
                    "severely_spalled_reinforced_concrete_mesh" -> "cracked_reinforced_concrete";
            case "lightly_broken_concrete", "broken_concrete", "severely_broken_concrete",
                    "lightly_broken_hollow_concrete", "broken_hollow_concrete", "severely_broken_hollow_concrete" -> "cracked_concrete";
            case "lightly_spalled_brickwork", "spalled_brickwork", "severely_spalled_brickwork" -> "cracked_brickwork";
            default -> null;
        };
    }

    private ModelFile ruinModel(String name, String id, RuinGeometry geometry, int[][] boxes, Direction.Axis axis) {
        var texture = modLoc("block/" + RelicCatalog.textureId(id));
        var model = models().getBuilder(name).texture("all", texture).texture("particle", texture);
        if (id.endsWith("_glass_window") || id.endsWith("_glass_pane") || geometry.mesh()) model.renderType("cutout");
        if (geometry == RuinGeometry.ERODED_WOOD) model.texture("end", modLoc("block/eroded_wood_top"));
        if (geometry.rebarFrom < boxes.length) model.texture("rebar",
                modLoc("block/" + (geometry == RuinGeometry.SEVERE_RC_MESH ? "corroded_rebar_mesh"
                        : geometry == RuinGeometry.SPALLED_RC_MESH ? "exposed_rebar_mesh"
                        : geometry == RuinGeometry.SEVERE_RC ? "corroded_exposed_rebar" : "exposed_rebar")));
        if (geometry.sixWay()) {
            String surface = surfaceTexture(id);
            if (surface != null) model.texture("surface", modLoc("block/" + surface));
            var direction = Stream.of(Direction.values()).filter(d -> geometry.oriented(d) == boxes).findFirst().orElseThrow();
            for (var face : geometry.faces(direction)) {
                int[] b = face.bounds();
                int plane = b[face.direction().getAxis().ordinal()];
                String faceTex = face.rebar() ? "#rebar"
                        : (surface != null && (plane == 0 || plane == 16) ? "#surface" : "#all");
                model.element().from(b[0],b[1],b[2]).to(b[3],b[4],b[5])
                        .face(face.direction()).texture(faceTex).end().end();
            }
            return model;
        }
        for (int i = 0; i < boxes.length; i++) {
            int[] b = boxes[i];
            String faceTexture = i >= geometry.rebarFrom ? "#rebar" : "#all";
            boolean window = id.endsWith("_glass_window") || id.endsWith("_glass_pane");
            var frontAxis = boxes[0][3] - boxes[0][0] == 2 ? Direction.Axis.X : Direction.Axis.Z;
            var element = model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5]);
            for (var direction : Direction.values()) {
                if (geometry == RuinGeometry.BROKEN_PANE_ARM
                        && ((i == 2 && direction == Direction.DOWN) || (i == 3 && direction == Direction.UP))) continue;
                var face = element.face(direction)
                        .texture(geometry == RuinGeometry.ERODED_WOOD && direction.getAxis() == axis ? "#end" : faceTexture);
                if (geometry == RuinGeometry.ERODED_WOOD && axis != Direction.Axis.Y && direction.getAxis() != axis)
                    face.rotation(direction.getAxis() == Direction.Axis.Y && axis == Direction.Axis.Z ? FaceRotation.ZERO : FaceRotation.CLOCKWISE_90);
                if (geometry == RuinGeometry.BROKEN_PANE_ARM) {
                    if (i < 2) face.uvs(0, 0, 1, 1);
                    else if (direction.getAxis() != frontAxis) face.uvs(2, 11, 3, 12);
                } else if (window && (direction.getAxis() != frontAxis || geometry == RuinGeometry.PANE_POST)) {
                    face.uvs(0, 0, 1, 1);
                }
                face.end();
            }
            element.end();
        }
        return model;
    }

    private ModelFile carvedModel(String name, String id, RuinGeometry geometry, RuinGeometry.CarvedPart part) {
        String baseId = RelicCatalog.textureId(id);
        var texture = modLoc("block/" + baseId);
        var model = models().getBuilder(name).texture("all", texture).texture("particle", texture).renderType("cutout");
        if (geometry.rebarFrom < geometry.boxes.length) {
            model.texture("rebar", modLoc("block/" + (geometry == RuinGeometry.SEVERE_RC_MESH
                    ? "corroded_rebar_mesh" : "exposed_rebar_mesh")));
        }
        String surface = surfaceTexture(baseId);
        if (surface != null) model.texture("surface", modLoc("block/" + surface));
        for (var face : geometry.carvedFaces(part)) {
            int[] b = face.bounds();
            int plane = b[face.direction().getAxis().ordinal()];
            String faceTex = face.rebar() ? "#rebar"
                    : (surface != null && (plane == 0 || plane == 16) ? "#surface" : "#all");
            model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5])
                    .face(face.direction()).texture(faceTex).end().end();
        }
        return model;
    }

    private ModelFile steelFrameCore(String name, String id, RuinGeometry core) {
        var texture = modLoc("block/" + RelicCatalog.textureId(id));
        var model = models().getBuilder(name).texture("all", texture).texture("particle", texture);
        for (int[] b : core.boxes) {
            model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5])
                    .allFaces((direction, face) -> face.texture("#all")).end();
        }
        return model;
    }

    private ModelFile steelFrameArm(String name, String id, RuinGeometry core, RuinGeometry arm) {
        var texture = modLoc("block/" + RelicCatalog.textureId(id));
        var model = models().getBuilder(name).texture("all", texture).texture("particle", texture);
        int coreMinZ = Stream.of(core.boxes).mapToInt(b -> b[2]).min().orElseThrow();
        for (int[] b : arm.boxes) {
            var element = model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5]);
            for (var direction : Direction.values()) {
                if (direction == Direction.SOUTH && b[5] == coreMinZ) continue;
                var face = element.face(direction).texture("#all");
                if (direction == Direction.NORTH && b[2] == 0) face.cullface(Direction.NORTH);
                face.end();
            }
            element.end();
        }
        return model;
    }

    private ModelFile steelFrameArmX(String name, String id, RuinGeometry core, RuinGeometry armX) {
        var texture = modLoc("block/" + RelicCatalog.textureId(id));
        var model = models().getBuilder(name).texture("all", texture).texture("particle", texture);
        int coreMinX = Stream.of(core.boxes).mapToInt(b -> b[0]).min().orElseThrow();
        int webMinX = core.boxes[1][0];
        for (int[] b : armX.boxes) {
            var element = model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5]);
            for (var direction : Direction.values()) {
                if (direction == Direction.EAST && (b[3] == coreMinX || b[3] == webMinX)) continue;
                var face = element.face(direction).texture("#all");
                if (direction == Direction.WEST && b[0] == 0) face.cullface(Direction.WEST);
                face.end();
            }
            element.end();
        }
        return model;
    }

    private ModelFile steelFrameInventory(String name, String id, RuinGeometry core, RuinGeometry arm) {
        var texture = modLoc("block/" + RelicCatalog.textureId(id));
        var model = models().getBuilder(name).texture("all", texture).texture("particle", texture);
        int coreMinY = Stream.of(core.boxes).mapToInt(b -> b[1]).min().orElseThrow();
        int coreMaxY = Stream.of(core.boxes).mapToInt(b -> b[4]).max().orElseThrow();
        for (int[] b : core.boxes) {
            model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5])
                    .allFaces((direction, face) -> face.texture("#all")).end();
        }
        for (int[] b : arm.oriented(Direction.UP)) {
            var element = model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5]);
            for (var direction : Direction.values()) {
                if (direction == Direction.DOWN && b[1] == coreMaxY) continue;
                element.face(direction).texture("#all").end();
            }
            element.end();
        }
        for (int[] b : arm.oriented(Direction.DOWN)) {
            var element = model.element().from(b[0], b[1], b[2]).to(b[3], b[4], b[5]);
            for (var direction : Direction.values()) {
                if (direction == Direction.UP && b[4] == coreMinY) continue;
                element.face(direction).texture("#all").end();
            }
            element.end();
        }
        return model;
    }

    private void addRcFencePostElement(BlockModelBuilder model,
                                       int zFrom, int zTo, boolean cullCaps) {
        var post = model.element().from(6, 0, zFrom).to(10, 16, zTo);
        var down = post.face(Direction.DOWN).texture("#texture").uvs(10, 1, 14, 5);
        if (cullCaps) down.cullface(Direction.DOWN);
        down.end();
        var up = post.face(Direction.UP).texture("#texture").uvs(10, 1, 14, 5);
        if (cullCaps) up.cullface(Direction.UP);
        up.end();
        for (var dir : Direction.Plane.HORIZONTAL) {
            post.face(dir).texture("#texture").uvs(6, 0, 10, 16).end();
        }
        post.end();
    }

    private void addRcFenceRailElement(BlockModelBuilder model,
                                       int yFrom, int yTo, int zFrom, int zTo, boolean includeNorth, boolean cullNorth) {
        var rail = model.element().from(7, yFrom, zFrom).to(9, yTo, zTo);
        if (includeNorth) {
            var north = rail.face(Direction.NORTH).texture("#texture").uvs(0, 0, 2, 3);
            if (cullNorth) north.cullface(Direction.NORTH);
            north.end();
        }
        rail.face(Direction.WEST).texture("#texture").uvs(0, 0, 6, 3).end();
        rail.face(Direction.EAST).texture("#texture").uvs(0, 0, 6, 3).end();
        rail.face(Direction.UP).texture("#texture").uvs(0, 0, 2, 6).end();
        rail.face(Direction.DOWN).texture("#texture").uvs(0, 0, 2, 6).end();
        rail.end();
    }

    private void addRcFenceStubElement(BlockModelBuilder model,
                                       int yFrom, int yTo, int zFrom, int zTo, Direction omittedFace) {
        var stub = model.element().from(7, yFrom, zFrom).to(9, yTo, zTo);
        for (var dir : Direction.values()) {
            if (dir == omittedFace) continue;
            var face = stub.face(dir).texture("#texture");
            if (dir == Direction.UP || dir == Direction.DOWN) face.uvs(0, 0, 2, 1);
            else if (dir == Direction.WEST || dir == Direction.EAST) face.uvs(0, 0, 1, 3);
            else face.uvs(0, 0, 2, 3);
            face.end();
        }
        stub.end();
    }

    private void reinforcedConcreteFence(FenceBlock fence, String id, ResourceLocation texture) {
        var post = models().getBuilder(id + "_post").texture("texture", texture).texture("particle", texture);
        addRcFencePostElement(post, 6, 10, true);

        var side = models().getBuilder(id + "_side").texture("texture", texture).texture("particle", texture);
        addRcFenceRailElement(side, 12, 15, 0, 6, true, true);
        addRcFenceRailElement(side, 6, 9, 0, 6, true, true);

        var multipart = getMultipartBuilder(fence);
        multipart.part().modelFile(post).addModel().end();
        for (var direction : Direction.Plane.HORIZONTAL) {
            var part = multipart.part().modelFile(side);
            int rotY = switch (direction) {
                case EAST -> 90;
                case SOUTH -> 180;
                case WEST -> 270;
                default -> 0;
            };
            if (rotY != 0) part.rotationY(rotY);
            part.addModel().condition(PipeBlock.PROPERTY_BY_DIRECTION.get(direction), true).end();
        }

        var inv = models().getBuilder(id + "_inventory").texture("texture", texture).texture("particle", texture);
        addRcFencePostElement(inv, 1, 5, false);
        addRcFencePostElement(inv, 11, 15, false);
        addRcFenceRailElement(inv, 12, 15, 5, 11, false, false);
        addRcFenceRailElement(inv, 6, 9, 5, 11, false, false);
        addRcFenceStubElement(inv, 12, 15, 0, 1, Direction.SOUTH);
        addRcFenceStubElement(inv, 12, 15, 15, 16, Direction.NORTH);
        addRcFenceStubElement(inv, 6, 9, 0, 1, Direction.SOUTH);
        addRcFenceStubElement(inv, 6, 9, 15, 16, Direction.NORTH);
    }

    private void blockItem(NatureCatalog.Entry entry, String model) {
        itemModels().getBuilder(entry.id()).parent(new ModelFile.UncheckedModelFile(ItemDisplay.of(entry).parent()))
                .texture("particle", modLoc("block/" + RelicCatalog.textureId(entry.id())))
                .customLoader(CompositeModelBuilder::begin)
                .child("block", itemModels().nested().parent(new ModelFile.UncheckedModelFile(modLoc("block/" + model)))).end();
    }

    private void flatItem(NatureCatalog.Entry entry) {
        itemModels().getBuilder(entry.id()).parent(new ModelFile.UncheckedModelFile(ItemDisplay.of(entry).parent()))
                .texture("layer0", modLoc("item/" + entry.id()));
    }

    @Override protected void registerStatesAndModels() {
        for (var entry : Stream.concat(RelicCatalog.entries().stream(), NatureCatalog.entries().stream().filter(e -> e.shape() != null)).toList()) {
            String id = entry.id();
            var texture = modLoc((entry.block() ? "block/" : "item/") + RelicCatalog.textureId(id));
            if (!entry.block()) {
                flatItem(entry);
                continue;
            }
            var block = entry.kind().equals("natural") ? NatureContent.block(id) : RelicContent.block(id);
            String material = id.replaceFirst("_(floor|wall|stairs|slab)$", "");
            boolean unifiedMaterial = UNIFIED_FLOOR_MATERIALS.contains(material);
            boolean shared = !unifiedMaterial && RelicCatalog.entries().stream().anyMatch(e -> e.id().equals(material + "_floor"));
            var unifiedTex = modLoc("block/" + material + "_floor");
            var top = modLoc("block/" + material + "_floor_top");
            var side = modLoc("block/" + material + "_floor_side");
            var carved = RuinGeometry.forCarvedStairOrSlab(entry);
            if (block instanceof StairBlock stairs && carved != null) {
                stairsBlock(stairs,
                        carvedModel(id, id, carved, RuinGeometry.CarvedPart.STAIR_STRAIGHT),
                        carvedModel(id + "_inner", id, carved, RuinGeometry.CarvedPart.STAIR_INNER),
                        carvedModel(id + "_outer", id, carved, RuinGeometry.CarvedPart.STAIR_OUTER));
            } else if (block instanceof SlabBlock slab && carved != null) {
                slabBlock(slab,
                        carvedModel(id, id, carved, RuinGeometry.CarvedPart.SLAB_BOTTOM),
                        carvedModel(id + "_top", id, carved, RuinGeometry.CarvedPart.SLAB_TOP),
                        new ModelFile.UncheckedModelFile(modLoc("block/" + RelicCatalog.textureId(id) + "_up")));
            } else if (block instanceof StairBlock stairs && unifiedMaterial) stairsBlock(stairs, unifiedTex);
            else if (block instanceof SlabBlock slab && unifiedMaterial) slabBlock(slab, unifiedTex, unifiedTex);
            else if (unifiedMaterial && (id.endsWith("_floor") || RelicCatalog.isLegacyWall(id)))
                simpleBlock(block, models().cubeAll(id, unifiedTex));
            else if (block instanceof StairBlock stairs && shared) stairsBlock(stairs, side, top, top);
            else if (block instanceof SlabBlock slab && shared) slabBlock(slab, modLoc("block/" + material + "_floor"), side, top, top);
            else if (shared && (id.endsWith("_floor") || RelicCatalog.isLegacyWall(id)))
                simpleBlock(block, models().cubeBottomTop(id, side, top, top));
            else if (block instanceof StairBlock stairs) stairsBlock(stairs, texture);
            else if (block instanceof SlabBlock slab) slabBlock(slab,
                    modLoc("block/" + id.replace("_slab", entry.shape() == null ? "_floor" : "")), texture);
            else if (block instanceof FenceBlock fence) {
                if (id.equals("reinforced_concrete_fence")) {
                    reinforcedConcreteFence(fence, id, texture);
                } else {
                    fenceBlock(fence, texture);
                    models().fenceInventory(id + "_inventory", texture);
                }
                blockItem(entry, id + "_inventory");
                continue;
            } else if (block instanceof DoorBlock door) {
                doorBlockWithRenderType(door, texture, texture, "cutout");
                itemModels().getBuilder(id).parent(new ModelFile.UncheckedModelFile(ItemDisplay.SMALL.parent())).texture("layer0", texture);
                continue;
            } else if (block instanceof RuinGlassBlock) {
                simpleBlock(block, models().cubeAll(id, texture).renderType("cutout"));
            } else if (block instanceof RuinPaneBlock pane) {
                var post = ruinModel(id + "_post", id, RuinGeometry.PANE_POST, RuinGeometry.PANE_POST.boxes, Direction.Axis.Y);
                var arm = ruinModel(id + "_arm", id, pane.arm, pane.arm.boxes, Direction.Axis.Y);
                var multipart = getMultipartBuilder(block);
                multipart.part().modelFile(post).addModel().end();
                for (var direction : Direction.Plane.HORIZONTAL)
                    multipart.part().modelFile(arm).rotationY(switch (direction) {
                        case EAST -> 90;
                        case SOUTH -> 180;
                        case WEST -> 270;
                        default -> 0;
                    }).addModel().condition(PipeBlock.PROPERTY_BY_DIRECTION.get(direction), true).end();
                flatItem(entry);
                continue;
            } else if (block instanceof RuinDirectionalBlock ruin) {
                getVariantBuilder(block).forAllStates(state -> {
                    var direction = state.getValue(DirectionalBlock.FACING);
                    String name = id + (direction == Direction.NORTH ? "" : "_" + direction.getName());
                    return ConfiguredModel.builder().modelFile(ruinModel(name, id, ruin.geometry,
                            ruin.geometry.oriented(direction), Direction.Axis.Y)).build();
                });
            } else if (block instanceof RuinBlock ruin) {
                getVariantBuilder(block).forAllStates(state -> {
                    var direction = state.getValue(HorizontalDirectionalBlock.FACING);
                    String name = id + (direction == Direction.NORTH ? "" : "_" + direction.getName());
                    return ConfiguredModel.builder().modelFile(ruinModel(name, id, ruin.geometry,
                            ruin.geometry.oriented(direction), Direction.Axis.Y)).build();
                });
            } else if (block instanceof RuinSteelFrameBlock frame) {
                var core = steelFrameCore(id + "_core", id, frame.core);
                var arm = steelFrameArm(id + "_arm", id, frame.core, frame.arm);
                var armX = steelFrameArmX(id + "_arm_x", id, frame.core, frame.armX);
                var multipart = getMultipartBuilder(block);
                multipart.part().modelFile(core).addModel().end();
                for (var direction : Direction.values()) {
                    var part = multipart.part()
                            .modelFile(direction.getAxis() == Direction.Axis.X ? armX : arm)
                            .uvLock(true);
                    switch (direction) {
                        case EAST, SOUTH -> part.rotationY(180);
                        case UP -> part.rotationX(270);
                        case DOWN -> part.rotationX(90);
                        default -> {}
                    }
                    part.addModel().condition(RuinSteelFrameBlock.PROPERTY_BY_DIRECTION.get(direction), true).end();
                }
                steelFrameInventory(id + "_inventory", id, frame.core, frame.arm);
                blockItem(entry, id + "_inventory");
                continue;
            } else if (block instanceof RuinBeamBlock beam) {
                getVariantBuilder(block).forAllStates(state -> {
                    var axis = state.getValue(RotatedPillarBlock.AXIS);
                    String name = id + (axis == Direction.Axis.Y ? "" : "_" + axis.getName());
                    return ConfiguredModel.builder().modelFile(ruinModel(name, id, beam.geometry,
                            beam.geometry.along(axis), axis)).build();
                });
            } else if (block instanceof IronBarsBlock pane) {
                paneBlockWithRenderType(pane, texture, texture, "cutout");
                flatItem(entry);
                continue;
            } else if (block instanceof RelicCasingBlock) {
                var model = models().getBuilder(id).texture("all", texture).texture("particle", texture);
                for (int[] box : new int[][]{{0,0,0,3,16,16}, {13,0,0,16,16,16}, {3,0,0,13,3,16}, {3,13,0,13,16,16}}) {
                    model.element().from(box[0],box[1],box[2]).to(box[3],box[4],box[5]).allFaces((direction, face) -> face.texture("#all")).end();
                }
                simpleBlock(block, model);
            } else if (block instanceof RelicEquipmentBlock) {
                horizontalBlock(block, models().orientable(id, modLoc("block/" + id + "_side"), texture,
                        modLoc("block/" + id + "_top")));
            } else if (VARIANT_CUBE_IDS.contains(id)) {
                var builder = ConfiguredModel.builder();
                for (int v = 0; v < VARIANT_WEIGHTS.length; v++) {
                    if (v > 0) builder = builder.nextModel();
                    String variantName = v == 0 ? id : id + "_v" + (v + 1);
                    builder = builder.modelFile(models().cubeAll(variantName, modLoc("block/" + variantName)))
                            .weight(VARIANT_WEIGHTS[v]);
                }
                getVariantBuilder(block).partialState().setModels(builder.build());
            } else simpleBlock(block);
            if (entry.kind().equals("natural")) continue;
            if (ItemDisplay.of(entry).flat) flatItem(entry);
            else blockItem(entry, id);
        }
    }
}
