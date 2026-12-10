package io.github.rs0325.ashenfrontier.structures;

import io.github.rs0325.ashenfrontier.core.catalog.RuinPaneBlock;
import io.github.rs0325.ashenfrontier.core.catalog.RuinSteelFrameBlock;
import io.github.rs0325.ashenfrontier.world.FixedTerrain;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.RuinEntrance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.material.FluidState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 直立モジュラー廃墟に対し、1階床中心ピボットのRodrigues 3D回転逆写像で傾斜を施す。
 * 下部基礎スカート延長・向き丸め・板ガラス/柵接続解決・地表下2Bクリップ・上空AIR疎化・フォールバックを担う。
 */
final class ModularRuinTilter {
    static final double MAX_PRODUCTION_TILT_DEG = 30.0;

    record TiltAngle(double thetaXDeg, double thetaZDeg) {
        static final TiltAngle UPRIGHT = new TiltAngle(0.0, 0.0);

        TiltAngle {
            if (!Double.isFinite(thetaXDeg) || !Double.isFinite(thetaZDeg)) {
                throw new IllegalArgumentException("傾斜角は有限値です: " + thetaXDeg + ", " + thetaZDeg);
            }
        }

        double totalDeg() { return StrictMath.hypot(thetaXDeg, thetaZDeg); }
        boolean isUpright() { return totalDeg() < 1e-9; }
    }

    /** 3x3 直交回転行列 R ∈ SO(3) (行優先)。 */
    record Matrix3d(double m00, double m01, double m02,
                    double m10, double m11, double m12,
                    double m20, double m21, double m22) {
        static final Matrix3d IDENTITY = new Matrix3d(1, 0, 0, 0, 1, 0, 0, 0, 1);

        double[] apply(double x, double y, double z) {
            return new double[]{
                    m00 * x + m01 * y + m02 * z,
                    m10 * x + m11 * y + m12 * z,
                    m20 * x + m21 * y + m22 * z
            };
        }

        double[] applyTranspose(double x, double y, double z) {
            return new double[]{
                    m00 * x + m10 * y + m20 * z,
                    m01 * x + m11 * y + m21 * z,
                    m02 * x + m12 * y + m22 * z
            };
        }
    }

    /** 現地地形の地表Yと最上ブロックYを提供するサンプラー。 */
    interface ColumnHeights {
        int surfaceY(int worldX, int worldZ);
        int topY(int worldX, int worldZ);

        static ColumnHeights fromTerrain(FixedTerrain terrain) {
            return new ColumnHeights() {
                @Override public int surfaceY(int worldX, int worldZ) { return terrain.column(worldX, worldZ).surfaceY(); }
                @Override public int topY(int worldX, int worldZ) { return terrain.column(worldX, worldZ).topY(); }
            };
        }

        static ColumnHeights flat(int y) {
            return new ColumnHeights() {
                @Override public int surfaceY(int worldX, int worldZ) { return y; }
                @Override public int topY(int worldX, int worldZ) { return y; }
            };
        }
    }

    record Result(BlockPos size, BlockPos sourceOffset, Map<BlockPos, StructureInput.Cell> cells,
                  BlockPos entranceLocal, TiltAngle appliedTilt, int skirtDepth) {}

    record SiteConstraint(int maxWidth, int maxDepth, int maxHeight,
                          BlockPos siteOriginXZ, Rotation rotation,
                          ColumnHeights heights, Function<BlockPos, BlockState> terrainBlocks) {}

    record FallbackOutcome(ModularRuinAssembler.Spec spec, ModularRuinAssembler.Result assembled,
                           Result tilted, BlockPos origin, String fallbackReason, boolean satisfied) {}

    private ModularRuinTilter() {}

    /** 標準分布（直立40% / 5〜12° 25% / 13〜21° 20% / 22〜30° 15%）に従い固定IDハッシュで傾斜角を選ぶ。 */
    static TiltAngle selectTilt(String buildingId) {
        double band = ModularRuinParts.hashUnit(buildingId, "tilt/band");
        if (band < 0.40) return TiltAngle.UPRIGHT;
        double magUnit = ModularRuinParts.hashUnit(buildingId, "tilt/mag");
        double mag;
        if (band < 0.65) mag = 5.0 + 7.0 * magUnit;
        else if (band < 0.85) mag = 13.0 + 8.0 * magUnit;
        else mag = 22.0 + 8.0 * magUnit;
        mag = Math.min(MAX_PRODUCTION_TILT_DEG, mag);
        double azimuth = ModularRuinParts.hashUnit(buildingId, "tilt/azimuth") * 2.0 * Math.PI;
        return new TiltAngle(mag * StrictMath.cos(azimuth), mag * StrictMath.sin(azimuth));
    }

    /** 鉛直軸を (+thetaXDeg, +thetaZDeg) へ倒す Rodrigues 直交回転行列 R ∈ SO(3) を構成する。 */
    static Matrix3d rotationMatrix(TiltAngle angle) {
        double rx = StrictMath.toRadians(angle.thetaXDeg());
        double rz = StrictMath.toRadians(angle.thetaZDeg());
        double theta = StrictMath.hypot(rx, rz);
        if (theta < 1e-12) return Matrix3d.IDENTITY;
        double dx = rx / theta;
        double dz = rz / theta;
        // 回転軸 k = e_y × d = (dz, 0, -dx)
        double kx = dz;
        double kz = -dx;
        double c = StrictMath.cos(theta);
        double s = StrictMath.sin(theta);
        double t = 1.0 - c;
        // R = I + s*K + (1-c)*K^2  (ky = 0)
        return new Matrix3d(
                c + t * kx * kx,   s * dx,          t * kx * kz,
                -s * dx,           c,               -s * dz,
                t * kx * kz,       s * dz,          c + t * kz * kz
        );
    }

    static int skirtDepth(int width, int depth, TiltAngle angle) {
        double thetaRad = StrictMath.toRadians(Math.min(90.0, angle.totalDeg()));
        return (int) Math.ceil(Math.max(width, depth) * StrictMath.sin(thetaRad)) + 3;
    }

    /** 下部基礎スカートを追加し、Rodrigues逆写像による最近傍サンプリング・向き丸め・接続解決を行う。 */
    static Result tilt(ModularRuinAssembler.Result assembled, TiltAngle angle, boolean addSkirt) {
        int width = assembled.size().getX();
        int height = assembled.size().getY();
        int depth = assembled.size().getZ();
        int skirt = addSkirt ? skirtDepth(width, depth, angle) : 0;

        // 直立モデル下部 (Y < 0) へ外周基礎スカートを延長
        var source = new HashMap<BlockPos, StructureInput.Cell>(assembled.cells());
        if (skirt > 0) {
            BlockState skirtState = StructureInput.state(
                    assembled.primaryStructureBlock() != null ? assembled.primaryStructureBlock() : assembled.primaryFloorBlock());
            for (int z = 0; z < depth; z++) {
                for (int x = 0; x < width; x++) {
                    boolean perimeter = x < ModularRuinAssembler.WALL_D || x >= width - ModularRuinAssembler.WALL_D
                            || z < ModularRuinAssembler.WALL_D || z >= depth - ModularRuinAssembler.WALL_D;
                    if (!perimeter) continue;
                    var base = source.get(new BlockPos(x, 0, z));
                    if (base == null || base.state().isAir() || base.state().is(Blocks.STRUCTURE_VOID)) continue;
                    for (int y = -1; y >= -skirt; y--) {
                        var p = new BlockPos(x, y, z);
                        source.put(p, new StructureInput.Cell(p, skirtState, null));
                    }
                }
            }
        }

        boolean tilted = !angle.isUpright();
        Matrix3d r = rotationMatrix(angle);
        double px = width / 2.0;
        double py = 0.5;
        double pz = depth / 2.0;

        int minX, minY, minZ, maxX, maxY, maxZ;
        if (!tilted) {
            minX = 0; minY = -skirt; minZ = 0;
            maxX = width - 1; maxY = height - 1; maxZ = depth - 1;
        } else {
            double fMinX = Double.POSITIVE_INFINITY, fMinY = Double.POSITIVE_INFINITY, fMinZ = Double.POSITIVE_INFINITY;
            double fMaxX = Double.NEGATIVE_INFINITY, fMaxY = Double.NEGATIVE_INFINITY, fMaxZ = Double.NEGATIVE_INFINITY;
            double[] xs = {0.0, width};
            double[] ys = {-skirt, height};
            double[] zs = {0.0, depth};
            for (double cx : xs) for (double cy : ys) for (double cz : zs) {
                double[] tr = r.apply(cx - px, cy - py, cz - pz);
                fMinX = Math.min(fMinX, tr[0] + px); fMaxX = Math.max(fMaxX, tr[0] + px);
                fMinY = Math.min(fMinY, tr[1] + py); fMaxY = Math.max(fMaxY, tr[1] + py);
                fMinZ = Math.min(fMinZ, tr[2] + pz); fMaxZ = Math.max(fMaxZ, tr[2] + pz);
            }
            minX = (int) Math.floor(fMinX) - 1;
            minY = (int) Math.floor(fMinY) - 1;
            minZ = (int) Math.floor(fMinZ) - 1;
            maxX = (int) Math.ceil(fMaxX) + 1;
            maxY = (int) Math.ceil(fMaxY) + 1;
            maxZ = (int) Math.ceil(fMaxZ) + 1;
        }

        // 逆写像サンプリング
        var rawOut = new LinkedHashMap<BlockPos, StructureInput.Cell>();
        int actualMinX = Integer.MAX_VALUE, actualMinY = Integer.MAX_VALUE, actualMinZ = Integer.MAX_VALUE;
        int actualMaxX = Integer.MIN_VALUE, actualMaxY = Integer.MIN_VALUE, actualMaxZ = Integer.MIN_VALUE;

        for (int oy = minY; oy <= maxY; oy++) {
            for (int oz = minZ; oz <= maxZ; oz++) {
                for (int ox = minX; ox <= maxX; ox++) {
                    StructureInput.Cell src;
                    if (!tilted) {
                        src = source.get(new BlockPos(ox, oy, oz));
                    } else {
                        double[] inv = r.applyTranspose((ox + 0.5) - px, (oy + 0.5) - py, (oz + 0.5) - pz);
                        int sx = (int) Math.floor(inv[0] + px);
                        int sy = (int) Math.floor(inv[1] + py);
                        int sz = (int) Math.floor(inv[2] + pz);
                        src = source.get(new BlockPos(sx, sy, sz));
                    }
                    if (src == null) continue;
                    BlockState state = tilted ? orientState(src.state(), r) : src.state();
                    var nbt = (tilted && state.isAir()) || src.nbt() == null ? null : src.nbt().copy();
                    var outPos = new BlockPos(ox, oy, oz);
                    rawOut.put(outPos, new StructureInput.Cell(outPos, state, nbt));
                    if (ox < actualMinX) actualMinX = ox;
                    if (oy < actualMinY) actualMinY = oy;
                    if (oz < actualMinZ) actualMinZ = oz;
                    if (ox > actualMaxX) actualMaxX = ox;
                    if (oy > actualMaxY) actualMaxY = oy;
                    if (oz > actualMaxZ) actualMaxZ = oz;
                }
            }
        }

        if (rawOut.isEmpty()) {
            throw new IllegalStateException("逆写像出力が空です");
        }

        // 最小角を (0, 0, 0) へ正規化
        var shift = new BlockPos(actualMinX, actualMinY, actualMinZ);
        var size = new BlockPos(actualMaxX - actualMinX + 1, actualMaxY - actualMinY + 1, actualMaxZ - actualMinZ + 1);
        var normalized = new LinkedHashMap<BlockPos, StructureInput.Cell>(rawOut.size());
        for (var entry : rawOut.entrySet()) {
            var local = entry.getKey().subtract(shift);
            var cell = entry.getValue();
            var nbt = cell.nbt();
            if (nbt != null) {
                nbt.putInt("x", local.getX());
                nbt.putInt("y", local.getY());
                nbt.putInt("z", local.getZ());
            }
            normalized.put(local, new StructureInput.Cell(local, cell.state(), nbt));
        }

        // 最終座標上で RuinPaneBlock (#195) と柵・鉄格子の四方接続を一括解決
        resolveConnections(normalized, size.getY());

        // 入口座標を傾斜後ローカル座標へ写像
        BlockPos entranceLocal = mapEntrance(assembled.entranceLocal(), r, px, py, pz, shift, tilted, normalized);

        return new Result(size, shift, normalized, entranceLocal, angle, skirt);
    }

    /** 向き付きブロックを回転行列 R による内積最大方向へ決定的に丸める。 */
    static BlockState orientState(BlockState state, Matrix3d r) {
        var block = state.getBlock();
        // 非ゼロ傾斜棟の扉はペア不整合防止のため air 化
        if (block instanceof DoorBlock || block instanceof BedBlock) {
            return Blocks.AIR.defaultBlockState();
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        if (block instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            state = state.setValue(ChestBlock.TYPE, ChestType.SINGLE);
        }
        // 階段: L字充実8姿勢の最大内積
        if (block instanceof StairBlock) {
            var facing = state.getValue(StairBlock.FACING);
            var half = state.getValue(StairBlock.HALF);
            double vy = half == Half.TOP ? 1.0 : -1.0;
            double[] rot = r.apply(facing.getStepX(), vy, facing.getStepZ());
            Direction bestDir = facing;
            Half bestHalf = half;
            double bestDot = Double.NEGATIVE_INFINITY;
            for (var dir : Direction.Plane.HORIZONTAL) {
                for (var h : new Half[]{Half.BOTTOM, Half.TOP}) {
                    double hy = h == Half.TOP ? 1.0 : -1.0;
                    double dot = rot[0] * dir.getStepX() + rot[1] * hy + rot[2] * dir.getStepZ();
                    if (dot > bestDot) {
                        bestDot = dot;
                        bestDir = dir;
                        bestHalf = h;
                    }
                }
            }
            return state.setValue(StairBlock.FACING, bestDir)
                    .setValue(StairBlock.HALF, bestHalf)
                    .setValue(StairBlock.SHAPE, StairsShape.STRAIGHT);
        }
        // ハーフ: Y符号
        if (block instanceof SlabBlock) {
            var type = state.getValue(SlabBlock.TYPE);
            if (type == SlabType.DOUBLE) return state;
            double vy = type == SlabType.TOP ? 1.0 : -1.0;
            double[] rot = r.apply(0.0, vy, 0.0);
            return state.setValue(SlabBlock.TYPE, rot[1] >= 0.0 ? SlabType.TOP : SlabType.BOTTOM);
        }
        // 6方向 (RuinDirectionalBlock 15種を含む DirectionalBlock)
        if (state.hasProperty(BlockStateProperties.FACING)) {
            var facing = state.getValue(BlockStateProperties.FACING);
            double[] rot = r.apply(facing.getStepX(), facing.getStepY(), facing.getStepZ());
            Direction best = facing;
            double bestDot = Double.NEGATIVE_INFINITY;
            for (var dir : Direction.values()) {
                double dot = rot[0] * dir.getStepX() + rot[1] * dir.getStepY() + rot[2] * dir.getStepZ();
                if (dot > bestDot) {
                    bestDot = dot;
                    best = dir;
                }
            }
            return state.setValue(BlockStateProperties.FACING, best);
        }
        // 水平4方向 (RuinBlock 等)
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            double[] rot = r.apply(facing.getStepX(), 0.0, facing.getStepZ());
            Direction best = facing;
            double bestDot = Double.NEGATIVE_INFINITY;
            for (var dir : Direction.Plane.HORIZONTAL) {
                double dot = rot[0] * dir.getStepX() + rot[2] * dir.getStepZ();
                if (dot > bestDot) {
                    bestDot = dot;
                    best = dir;
                }
            }
            return state.setValue(BlockStateProperties.HORIZONTAL_FACING, best);
        }
        // 3軸 (RuinBeamBlock 等)
        if (state.hasProperty(BlockStateProperties.AXIS)) {
            var axis = state.getValue(BlockStateProperties.AXIS);
            double ax = axis == Direction.Axis.X ? 1.0 : 0.0;
            double ay = axis == Direction.Axis.Y ? 1.0 : 0.0;
            double az = axis == Direction.Axis.Z ? 1.0 : 0.0;
            double[] rot = r.apply(ax, ay, az);
            double absX = Math.abs(rot[0]), absY = Math.abs(rot[1]), absZ = Math.abs(rot[2]);
            Direction.Axis best = absX >= absY && absX >= absZ ? Direction.Axis.X
                    : (absY >= absZ ? Direction.Axis.Y : Direction.Axis.Z);
            return state.setValue(BlockStateProperties.AXIS, best);
        }
        return state;
    }

    static void resolveConnections(Map<BlockPos, StructureInput.Cell> cells, int height) {
        var snapshot = Map.copyOf(cells);
        var view = new BlockGetter() {
            @Override public BlockState getBlockState(BlockPos pos) {
                var cell = snapshot.get(pos);
                return cell == null ? Blocks.AIR.defaultBlockState() : cell.state();
            }
            @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public int getHeight() { return height; }
            @Override public int getMinBuildHeight() { return 0; }
        };
        cells.replaceAll((pos, cell) -> {
            var state = cell.state();
            var block = state.getBlock();
            if (block instanceof RuinPaneBlock pane) {
                var resolved = pane.resolveConnections(state, view, pos).setValue(RuinPaneBlock.WATERLOGGED, false);
                return new StructureInput.Cell(pos, resolved, cell.nbt());
            }
            if (block instanceof RuinSteelFrameBlock frame) {
                var resolved = frame.resolveConnections(state, view, pos).setValue(RuinSteelFrameBlock.WATERLOGGED, false);
                return new StructureInput.Cell(pos, resolved, cell.nbt());
            }
            if (block instanceof FenceBlock fence) {
                var resolved = state.setValue(FenceBlock.WATERLOGGED, false);
                for (var dir : Direction.Plane.HORIZONTAL) {
                    var other = pos.relative(dir);
                    var neighbor = view.getBlockState(other);
                    boolean solid = neighbor.isFaceSturdy(view, other, dir.getOpposite());
                    resolved = resolved.setValue(horizontalProp(dir),
                            fence.connectsTo(neighbor, solid, dir.getOpposite()) || neighbor.is(fence));
                }
                return new StructureInput.Cell(pos, resolved, cell.nbt());
            }
            if (block instanceof IronBarsBlock bars) {
                var resolved = state.setValue(IronBarsBlock.WATERLOGGED, false);
                for (var dir : Direction.Plane.HORIZONTAL) {
                    var other = pos.relative(dir);
                    var neighbor = view.getBlockState(other);
                    boolean solid = neighbor.isFaceSturdy(view, other, dir.getOpposite());
                    resolved = resolved.setValue(horizontalProp(dir),
                            bars.attachsTo(neighbor, solid));
                }
                return new StructureInput.Cell(pos, resolved, cell.nbt());
            }
            return cell;
        });
    }

    private static BooleanProperty horizontalProp(Direction dir) {
        return switch (dir) {
            case NORTH -> BlockStateProperties.NORTH;
            case EAST -> BlockStateProperties.EAST;
            case SOUTH -> BlockStateProperties.SOUTH;
            default -> BlockStateProperties.WEST;
        };
    }

    private static BlockPos mapEntrance(BlockPos uprightEntrance, Matrix3d r, double px, double py, double pz,
                                        BlockPos shift, boolean tilted, Map<BlockPos, StructureInput.Cell> cells) {
        if (uprightEntrance == null) return null;
        if (!tilted) return uprightEntrance.subtract(shift);
        double[] tr = r.apply(uprightEntrance.getX() + 0.5 - px, uprightEntrance.getY() + 0.5 - py,
                uprightEntrance.getZ() + 0.5 - pz);
        int ex = (int) Math.floor(tr[0] + px) - shift.getX();
        int ey = (int) Math.floor(tr[1] + py) - shift.getY();
        int ez = (int) Math.floor(tr[2] + pz) - shift.getZ();
        var nominal = new BlockPos(ex, ey, ez);
        if (isOpenEntranceCell(cells, nominal)) return nominal;
        for (int dz : new int[]{0, -1, 1}) {
            for (int dx : new int[]{0, -1, 1}) {
                for (int dy : new int[]{0, 1, -1}) {
                    var candidate = new BlockPos(ex + dx, ey + dy, ez + dz);
                    if (isOpenEntranceCell(cells, candidate)) return candidate;
                }
            }
        }
        return nominal;
    }

    private static boolean isOpenEntranceCell(Map<BlockPos, StructureInput.Cell> cells, BlockPos base) {
        for (int dx = 0; dx < 2; dx++) {
            boolean supported = false;
            for (int sy = -1; sy >= -2; sy--) {
                var below = cells.get(base.offset(dx, sy, 0));
                if (below != null && hasCollision(below.state(), below.pos())) {
                    supported = true;
                    break;
                }
            }
            if (!supported) return false;
            for (int dy = 0; dy < 2; dy++) {
                var body = cells.get(base.offset(dx, dy, 0));
                if (body != null && hasCollision(body.state(), body.pos())) return false;
                var outside = cells.get(base.offset(dx, dy, -1));
                if (outside != null && hasCollision(outside.state(), outside.pos())) return false;
            }
        }
        return true;
    }

    private static boolean hasCollision(BlockState state, BlockPos pos) {
        return !state.getFluidState().isEmpty()
                || !state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos).isEmpty();
    }

    /**
     * 現地配置時の地表追従クリッピングと上空余剰AIR疎化を行う。
     * worldY < surfaceY(x, z) - 2 を structure_void（出力除外）へクリップし、
     * worldY > topY(x, z) の余剰 AIR を NBT の blocks から省く。
     */
    static Result clipToTerrain(Result input, BlockPos origin, Rotation rotation, ColumnHeights heights) {
        var filtered = new LinkedHashMap<BlockPos, StructureInput.Cell>();
        for (var entry : input.cells().entrySet()) {
            var local = entry.getKey();
            var worldPos = StructureTemplate.transform(local, Mirror.NONE, rotation, BlockPos.ZERO).offset(origin);
            int surfY = heights.surfaceY(worldPos.getX(), worldPos.getZ());
            if (worldPos.getY() < surfY - 2) continue;
            var cell = entry.getValue();
            if (cell.state().isAir() && worldPos.getY() > heights.topY(worldPos.getX(), worldPos.getZ())) continue;
            filtered.put(local, cell);
        }
        return new Result(input.size(), input.sourceOffset(), filtered,
                input.entranceLocal(), input.appliedTilt(), input.skirtDepth());
    }

    /** 汎用プール向けの上空余剰AIR疎化。localY > maxExcavationLocalY の AIR セルを省く。 */
    static Result sparsifyUpperAir(Result input, int maxExcavationLocalY) {
        var filtered = new LinkedHashMap<BlockPos, StructureInput.Cell>();
        for (var entry : input.cells().entrySet()) {
            var cell = entry.getValue();
            if (cell.state().isAir() && entry.getKey().getY() > maxExcavationLocalY) continue;
            filtered.put(entry.getKey(), cell);
        }
        return new Result(input.size(), input.sourceOffset(), filtered,
                input.entranceLocal(), input.appliedTilt(), input.skirtDepth());
    }

    /** 正面入口が現地地表段差 <= 1B になる配置 originY を算出する。 */
    static int alignedOriginY(Result tilted, int originX, int originZ, Rotation rotation, ColumnHeights heights) {
        var entry = tilted.entranceLocal();
        if (entry == null) {
            return heights.surfaceY(originX, originZ) + tilted.sourceOffset().getY();
        }
        var outsideRel = StructureTemplate.transform(entry.offset(0, 0, -1), Mirror.NONE, rotation, BlockPos.ZERO);
        var outsideRel2 = StructureTemplate.transform(entry.offset(1, 0, -1), Mirror.NONE, rotation, BlockPos.ZERO);
        int s1 = heights.surfaceY(originX + outsideRel.getX(), originZ + outsideRel.getZ());
        int s2 = heights.surfaceY(originX + outsideRel2.getX(), originZ + outsideRel2.getZ());
        int targetFloorY = Math.max(s1, s2);
        // entry.getY() は入口の下側AIRセルなので、その直下 (entry.getY() - 1) の上面が targetFloorY + 1 になるよう合わせる
        return (targetFloorY + 1) - entry.getY();
    }

    /** 現地地形と合成結果を重ねて RuinEntrance.accessible を検査する。 */
    static boolean isEntranceAccessible(Result tilted, BlockPos origin, Rotation rotation,
                                        Function<BlockPos, BlockState> terrainBlocks) {
        if (tilted.entranceLocal() == null) return false;
        var manifest = new FacilityManifest(1, "ashen_frontier_world:modular/check",
                new int[]{origin.getX(), origin.getY(), origin.getZ()}, rotation.name(), "NONE",
                new int[]{0, 0, 0}, null, List.of(), List.of(), List.of(), List.of(), Map.of());
        var placed = new HashMap<BlockPos, BlockState>(tilted.cells().size());
        for (var entry : tilted.cells().entrySet()) {
            placed.put(manifest.transform(entry.getKey()), entry.getValue().state().rotate(rotation));
        }
        return RuinEntrance.accessible(manifest, tilted.entranceLocal(),
                pos -> placed.containsKey(pos) ? placed.get(pos) : terrainBlocks.apply(pos));
    }

    /**
     * 離隔超過または入口不適合時に「1スパン縮小 → 角度縮小 → 直立」の順で決定的にフォールバックする。
     */
    static FallbackOutcome assembleAndTiltWithFallback(ModularRuinParts parts, ModularRuinAssembler.Spec initialSpec,
                                                       TiltAngle initialTilt, SiteConstraint constraint,
                                                       Map<String, Integer> partUsage) {
        record Candidate(int spansX, int spansZ, TiltAngle tilt, String reason) {}
        var spanChain = new ArrayList<int[]>();
        int sx = initialSpec.spansX();
        int sz = initialSpec.spansZ();
        spanChain.add(new int[]{sx, sz});
        while (sx > 1 || sz > 1) {
            if (sx >= sz && sx > 1) sx--;
            else if (sz > 1) sz--;
            spanChain.add(new int[]{sx, sz});
        }

        var candidates = new ArrayList<Candidate>();
        // 1. 初期 -> 1スパン縮小
        for (int i = 0; i < spanChain.size(); i++) {
            int[] sp = spanChain.get(i);
            candidates.add(new Candidate(sp[0], sp[1], initialTilt,
                    i == 0 ? "initial" : "shrink_span:" + sp[0] + "x" + sp[1]));
        }
        // 2. 角度縮小 (全スパン段に対して適用)
        if (!initialTilt.isUpright()) {
            for (double scale : new double[]{0.5, 0.25}) {
                var reduced = new TiltAngle(initialTilt.thetaXDeg() * scale, initialTilt.thetaZDeg() * scale);
                for (int i = 0; i < spanChain.size(); i++) {
                    int[] sp = spanChain.get(i);
                    candidates.add(new Candidate(sp[0], sp[1], reduced,
                            i == 0 ? "shrink_angle:" + scale : "shrink_span_and_angle:" + sp[0] + "x" + sp[1] + "@" + scale));
                }
            }
            // 3. 直立 (全スパン段に対して適用)
            for (int i = 0; i < spanChain.size(); i++) {
                int[] sp = spanChain.get(i);
                candidates.add(new Candidate(sp[0], sp[1], TiltAngle.UPRIGHT,
                        i == 0 ? "upright" : "shrink_span_and_upright:" + sp[0] + "x" + sp[1]));
            }
        }

        FallbackOutcome last = null;
        Map<String, Integer> lastUsage = null;
        for (var cand : candidates) {
            var spec = new ModularRuinAssembler.Spec(initialSpec.buildingId(), cand.spansX(), cand.spansZ(),
                    initialSpec.floors(), initialSpec.damageProbability());
            var trialUsage = partUsage == null ? null : new HashMap<>(partUsage);
            var assembled = ModularRuinAssembler.assemble(parts, spec, trialUsage);
            var tilted = tilt(assembled, cand.tilt(), true);

            BlockPos origin = null;
            if (constraint.siteOriginXZ() != null && constraint.heights() != null) {
                int oy = alignedOriginY(tilted, constraint.siteOriginXZ().getX(), constraint.siteOriginXZ().getZ(),
                        constraint.rotation(), constraint.heights());
                origin = new BlockPos(constraint.siteOriginXZ().getX(), oy, constraint.siteOriginXZ().getZ());
                tilted = clipToTerrain(tilted, origin, constraint.rotation(), constraint.heights());
            }

            // クリップ後の実セル境界で離隔適合を判定
            var boundsSize = actualBoundsSize(tilted.cells());
            boolean swap = constraint.rotation() == Rotation.CLOCKWISE_90
                    || constraint.rotation() == Rotation.COUNTERCLOCKWISE_90;
            int rotW = swap ? boundsSize.getZ() : boundsSize.getX();
            int rotD = swap ? boundsSize.getX() : boundsSize.getZ();
            int rotH = boundsSize.getY();

            boolean fitsBox = !tilted.cells().isEmpty()
                    && rotW <= constraint.maxWidth() && rotD <= constraint.maxDepth() && rotH <= constraint.maxHeight();
            boolean accessible = constraint.terrainBlocks() == null || origin == null
                    || isEntranceAccessible(tilted, origin, constraint.rotation(), constraint.terrainBlocks());
            boolean satisfied = fitsBox && accessible;

            last = new FallbackOutcome(spec, assembled, tilted, origin, cand.reason(), satisfied);
            lastUsage = trialUsage;
            if (satisfied) {
                if (partUsage != null) { partUsage.clear(); partUsage.putAll(trialUsage); }
                return last;
            }
        }
        if (partUsage != null && lastUsage != null) { partUsage.clear(); partUsage.putAll(lastUsage); }
        return last;
    }

    private static BlockPos actualBoundsSize(Map<BlockPos, StructureInput.Cell> cells) {
        if (cells.isEmpty()) return BlockPos.ZERO;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (var pos : cells.keySet()) {
            if (pos.getX() < minX) minX = pos.getX();
            if (pos.getY() < minY) minY = pos.getY();
            if (pos.getZ() < minZ) minZ = pos.getZ();
            if (pos.getX() > maxX) maxX = pos.getX();
            if (pos.getY() > maxY) maxY = pos.getY();
            if (pos.getZ() > maxZ) maxZ = pos.getZ();
        }
        return new BlockPos(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
    }

    /** セル座標を Y -> Z -> X 昇順の List へ変換する。 */
    static List<StructureInput.Cell> orderedCells(Map<BlockPos, StructureInput.Cell> cells) {
        var list = new ArrayList<>(cells.values());
        list.sort(Comparator.<StructureInput.Cell>comparingInt(c -> c.pos().getY())
                .thenComparingInt(c -> c.pos().getZ())
                .thenComparingInt(c -> c.pos().getX()));
        return list;
    }
}
