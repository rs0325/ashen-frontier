package io.github.rs0325.ashenfrontier.core.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** モデルと衝突で共有する16分割の固定形状。基準面は北、梁の基準軸はY。 */
enum RuinGeometry {
    SPALLED_RC(new int[][]{{0,0,5,16,16,16},{0,0,0,6,10,5},{3,1,2,5,16,4},{11,0,2,13,16,4},{1,4,1,15,6,3},{1,12,1,15,14,3}}, 2),
    SEVERE_RC(new int[][]{{0,0,7,7,11,16},{0,0,0,5,7,7},{3,2,2,6,15,4},{11,0,2,13,8,4},{2,4,1,15,6,3},{2,12,1,8,14,3}}, 2),
    REBAR(new int[][]{{3,0,7,5,16,9},{11,0,7,13,16,9},{0,3,8,16,5,10},{0,11,8,16,13,10}}),
    CORRODED_REBAR(new int[][]{{3,0,7,5,9,9},{3,12,7,5,16,9},{11,0,7,14,14,9},{0,3,8,13,5,10},{5,11,8,16,13,10}}),
    REBAR_MESH(new int[][]{{0,3,3,16,5,5},{0,3,11,16,5,13},{0,11,3,16,13,5},{0,11,11,16,13,13},{3,0,3,5,16,5},{11,0,3,13,16,5},{3,0,11,5,16,13},{11,0,11,13,16,13},{3,3,0,5,5,16},{3,11,0,5,13,16},{11,3,0,13,5,16},{11,11,0,13,13,16}}),
    CORRODED_REBAR_MESH(new int[][]{{0,3,3,16,5,5},{0,3,11,16,5,13},{0,11,3,16,13,5},{0,11,11,16,13,13},{3,0,3,5,16,5},{11,0,3,13,16,5},{3,0,11,5,16,13},{11,0,11,13,16,13},{3,3,0,5,5,16},{3,11,0,5,13,16},{11,3,0,13,5,16},{11,11,0,13,13,16}}),
    THINNED_REBAR_MESH(new int[][]{{0,3,11,16,5,13},{0,11,11,16,13,13},{3,0,11,5,16,13},{11,0,11,13,16,13},{3,3,11,5,5,16},{3,11,11,5,13,16},{11,3,11,13,5,16},{11,11,11,13,13,16},{0,3,3,16,4,5},{0,12,4,16,13,5},{3,0,4,4,16,5},{11,0,3,12,16,5},{3,3,0,4,5,11},{3,12,0,4,13,11},{11,3,0,12,4,11},{11,11,0,12,13,11}}),
    BROKEN_REBAR_MESH(new int[][]{{0,3,11,16,5,13},{0,11,11,10,13,13},{3,0,11,5,16,13},{11,0,11,13,9,13},{3,3,4,5,5,16},{3,11,7,5,13,16},{11,3,6,13,5,16},{0,3,4,6,4,5},{3,0,4,4,7,5},{3,3,1,4,4,4},{11,0,6,12,6,7}}),
    LIGHTLY_SPALLED_RC_MESH(new int[][]{{0,0,0,4,4,16},{4,0,0,8,4,16},{8,0,2,12,4,16},{12,0,0,16,4,16},{0,4,1,4,8,16},{4,4,2,8,8,16},{8,4,3,12,8,16},{12,4,1,16,8,16},{0,8,0,4,12,16},{4,8,3,8,12,16},{8,8,1,12,12,16},{12,8,2,16,12,16},{0,12,0,4,16,16},{4,12,1,8,16,16},{8,12,0,12,16,16},{12,12,0,16,16,16}}),
    SPALLED_RC_MESH(new int[][]{{0,0,0,4,4,16},{4,0,1,8,4,16},{8,0,3,12,4,16},{12,0,0,16,4,16},{0,4,2,4,8,16},{4,4,5,8,8,16},{8,4,6,12,8,16},{12,4,2,16,8,16},{0,8,1,4,12,16},{4,8,4,8,12,16},{8,8,5,12,12,16},{12,8,3,16,12,16},{0,12,0,4,16,16},{4,12,2,8,16,16},{8,12,1,12,16,16},{12,12,0,16,16,16},{0,3,3,16,5,5},{0,3,11,16,5,13},{0,11,3,16,13,5},{0,11,11,16,13,13},{3,0,3,5,16,5},{11,0,3,13,16,5},{3,0,11,5,16,13},{11,0,11,13,16,13},{3,3,0,5,5,16},{3,11,0,5,13,16},{11,3,0,13,5,16},{11,11,0,13,13,16}}, 16),
    SEVERE_RC_MESH(new int[][]{{0,0,2,4,4,16},{4,0,5,8,4,16},{8,0,8,12,4,16},{12,0,3,16,4,16},{0,4,6,4,8,16},{4,4,10,8,8,16},{8,4,13,12,8,16},{12,4,7,16,8,16},{0,8,4,4,12,16},{4,8,11,8,12,16},{8,8,12,12,12,16},{12,8,8,16,12,16},{0,12,1,4,16,16},{4,12,6,8,16,16},{8,12,4,12,16,16},{12,12,2,16,16,16},{0,3,3,16,5,5},{0,3,11,16,5,13},{0,11,3,16,13,5},{0,11,11,16,13,13},{3,0,3,5,16,5},{11,0,3,13,16,5},{3,0,11,5,16,13},{11,0,11,13,16,13},{3,3,0,5,5,16},{3,11,0,5,13,16},{11,3,0,13,5,16},{11,11,0,13,13,16}}, 16),
    LIGHTLY_BROKEN_CONCRETE(new int[][]{{0,0,0,4,4,16},{4,0,1,8,4,16},{8,0,2,12,4,16},{12,0,0,16,4,16},{0,4,1,4,8,16},{4,4,3,8,8,16},{8,4,4,12,8,16},{12,4,2,16,8,16},{0,8,0,4,12,16},{4,8,2,8,12,16},{8,8,3,12,12,16},{12,8,1,16,12,16},{0,12,0,4,16,16},{4,12,1,8,16,16},{8,12,2,12,16,16},{12,12,0,16,16,16}}),
    BROKEN_CONCRETE(new int[][]{{0,0,0,4,4,16},{4,0,2,8,4,16},{8,0,4,12,4,16},{12,0,1,16,4,16},{0,4,3,4,8,16},{4,4,6,8,8,16},{8,4,9,12,8,16},{12,4,4,16,8,16},{0,8,1,4,12,16},{4,8,7,8,12,16},{8,8,8,12,12,16},{12,8,5,16,12,16},{0,12,0,4,16,16},{4,12,3,8,16,16},{8,12,5,12,16,16},{12,12,2,16,16,16}}),
    SEVERELY_BROKEN_CONCRETE(new int[][]{{0,0,2,4,4,16},{4,0,5,8,4,16},{8,0,7,12,4,16},{12,0,3,16,4,16},{0,4,5,4,8,16},{4,4,11,8,8,16},{8,4,14,12,8,16},{12,4,8,16,8,16},{0,8,3,4,12,16},{4,8,10,8,12,16},{8,8,12,12,12,16},{12,8,7,16,12,16},{0,12,1,4,16,16},{4,12,6,8,16,16},{8,12,8,12,16,16},{12,12,4,16,16,16}}),
    LIGHTLY_HOLLOW_CONCRETE(new int[][]{{0,0,0,4,4,16},{4,0,0,8,4,16},{8,0,0,12,4,16},{12,0,1,16,4,16},{0,4,1,4,8,16},{4,4,3,8,8,16},{8,4,4,12,8,16},{12,4,0,16,8,16},{0,8,0,4,12,16},{4,8,4,8,12,16},{8,8,3,12,12,16},{12,8,2,16,12,16},{0,12,0,4,16,16},{4,12,2,8,16,16},{8,12,1,12,16,16},{12,12,0,16,16,16}}),
    HOLLOW_CONCRETE(new int[][]{{0,0,0,4,4,16},{4,0,1,8,4,16},{8,0,0,12,4,16},{12,0,2,16,4,16},{0,4,2,4,8,16},{4,4,10,8,8,16},{8,4,12,12,8,16},{12,4,1,16,8,16},{0,8,0,4,12,16},{4,8,11,8,12,16},{8,8,10,12,12,16},{12,8,3,16,12,16},{0,12,1,4,16,16},{4,12,3,8,16,16},{8,12,2,12,16,16},{12,12,0,16,16,16}}),
    SEVERELY_HOLLOW_CONCRETE(new int[][]{{0,0,1,4,4,16},{4,0,3,8,4,16},{8,0,2,12,4,16},{12,0,4,16,4,16},{0,4,4,4,8,16},{4,4,13,8,8,16},{8,4,14,12,8,16},{12,4,5,16,8,16},{0,8,2,4,12,16},{4,8,14,8,12,16},{8,8,13,12,12,16},{12,8,6,16,12,16},{0,12,3,4,16,16},{4,12,5,8,16,16},{8,12,4,12,16,16},{12,12,2,16,16,16}}),
    LIGHTLY_BROKEN_BRICK(new int[][]{{0,0,0,4,4,16},{4,0,0,8,4,16},{8,0,0,12,4,16},{12,0,1,16,4,16},{0,4,1,4,8,16},{4,4,2,8,8,16},{8,4,3,12,8,16},{12,4,2,16,8,16},{0,8,0,4,12,16},{4,8,3,8,12,16},{8,8,4,12,12,16},{12,8,1,16,12,16},{0,12,0,4,16,16},{4,12,1,8,16,16},{8,12,2,12,16,16},{12,12,0,16,16,16}}),
    BROKEN_BRICK(new int[][]{{0,0,0,4,4,16},{4,0,1,8,4,16},{8,0,0,12,4,16},{12,0,2,16,4,16},{0,4,2,4,8,16},{4,4,5,8,8,16},{8,4,7,12,8,16},{12,4,3,16,8,16},{0,8,1,4,12,16},{4,8,6,8,12,16},{8,8,8,12,12,16},{12,8,4,16,12,16},{0,12,0,4,16,16},{4,12,2,8,16,16},{8,12,3,12,16,16},{12,12,1,16,16,16}}),
    SEVERELY_BROKEN_BRICK(new int[][]{{0,0,1,4,4,16},{4,0,4,8,4,16},{8,0,3,12,4,16},{12,0,5,16,4,16},{0,4,4,4,8,16},{4,4,10,8,8,16},{8,4,12,12,8,16},{12,4,7,16,8,16},{0,8,3,4,12,16},{4,8,11,8,12,16},{8,8,13,12,12,16},{12,8,8,16,12,16},{0,12,2,4,16,16},{4,12,5,8,16,16},{8,12,6,12,16,16},{12,12,3,16,16,16}}),
    RUBBLE(new int[][]{{0,0,2,9,4,12},{8,1,5,16,6,16},{2,4,6,8,8,13},{4,1,0,13,3,5}}),
    RC_RUBBLE(new int[][]{{0,0,2,9,4,12},{8,1,5,16,6,16},{2,4,6,8,8,13},{4,1,0,13,3,5},{3,7,7,15,9,9},{11,0,6,13,12,10}}, 4),
    STEEL_RUBBLE(new int[][]{{0,0,2,13,2,6},{3,2,3,15,4,5},{5,0,8,16,3,15},{2,0,9,4,7,14}}),
    WOOD_RUBBLE(new int[][]{{0,0,1,13,3,5},{4,0,7,16,2,11},{2,3,2,5,6,14},{7,2,9,14,5,14}}),
    ASPHALT_FRAGMENT(new int[][]{{0,0,2,12,2,14},{4,2,4,10,4,11},{12,0,5,16,1,12}}),
    BEAM(new int[][]{{0,0,0,16,16,3},{7,0,3,9,16,13},{0,0,13,16,16,16}}),
    DAMAGED_BEAM(new int[][]{{0,0,0,16,7,3},{0,7,0,10,16,3},{7,0,3,9,12,13},{0,0,13,16,9,16},{4,9,13,16,16,16}}),
    MEDIUM_BEAM_CORE(new int[][]{{4,4,4,12,12,6},{7,4,6,9,12,10},{4,4,10,12,12,12}}),
    MEDIUM_BEAM_ARM(new int[][]{{4,10,0,12,12,4},{4,4,0,12,6,4},{7,6,0,9,10,4}}),
    DAMAGED_MEDIUM_BEAM_ARM(new int[][]{{4,10,0,10,12,2},{4,10,2,12,12,4},{6,4,0,12,6,4},{7,6,0,9,10,4}}),
    MEDIUM_BEAM_ARM_X(new int[][]{{0,4,4,4,12,6},{0,4,10,4,12,12},{0,7,6,7,9,10}}),
    DAMAGED_MEDIUM_BEAM_ARM_X(new int[][]{{0,4,4,2,10,6},{2,4,4,4,12,6},{0,6,10,4,12,12},{0,7,6,7,9,10}}),
    SMALL_BEAM_CORE(new int[][]{{6,6,6,10,10,7},{7,6,7,9,10,9},{6,6,9,10,10,10}}),
    SMALL_BEAM_ARM(new int[][]{{6,9,0,10,10,6},{6,6,0,10,7,6},{7,7,0,9,9,6}}),
    DAMAGED_SMALL_BEAM_ARM(new int[][]{{6,9,0,9,10,3},{6,9,3,10,10,6},{7,6,0,10,7,6},{7,7,0,9,9,6}}),
    SMALL_BEAM_ARM_X(new int[][]{{0,6,6,6,10,7},{0,6,9,6,10,10},{0,7,7,7,9,9}}),
    DAMAGED_SMALL_BEAM_ARM_X(new int[][]{{0,6,6,3,9,7},{3,6,6,6,10,7},{0,7,9,6,10,10},{0,7,7,7,9,9}}),
    ERODED_WOOD(new int[][]{{0,0,0,16,16,16}}),
    DECOMPOSED_WOOD(new int[][]{{1,0,1,7,6,13},{7,0,3,15,4,15},{2,0,13,7,8,16}}),
    PEBBLE(new int[][]{{5,0,5,11,1,11},{6,1,6,10,2,10}}),
    PANE_POST(new int[][]{{7,0,7,9,16,9}}),
    PANE_ARM(new int[][]{{7,0,0,9,16,7}}),
    BROKEN_PANE_ARM(new int[][]{{7,0,0,9,2,7},{7,14,0,9,16,7},{7,2,0,9,6,3},{7,10,4,9,14,7}}),
    WINDOW(new int[][]{{0,0,7,16,16,9}}),
    BROKEN_WINDOW(new int[][]{{0,0,7,16,2,9},{0,2,7,2,16,9},{14,2,7,16,16,9},{2,14,7,14,16,9},{2,2,7,7,6,9},{11,10,7,14,14,9}}),
    BROKEN_TIMBER(new int[][]{{0,0,0,4,4,16},{4,0,2,8,4,16},{8,0,5,12,4,16},{12,0,1,16,4,16},{0,4,1,4,8,16},{4,4,6,8,8,16},{8,4,10,12,8,16},{12,4,4,16,8,16},{0,8,0,4,12,16},{4,8,8,8,12,16},{8,8,12,12,12,16},{12,8,6,16,12,16},{0,12,1,4,16,16},{4,12,4,8,16,16},{8,12,7,12,16,16},{12,12,2,16,16,16}}),
    SPLIT_BOARD(new int[][]{{0,0,7,7,16,9},{8,0,7,16,11,9},{9,11,7,16,16,9}}),
    ROTTEN_BOARD(new int[][]{{0,0,7,6,12,9},{8,0,7,16,7,9},{2,12,7,6,16,9}}),
    SHEET(new int[][]{{0,0,7,16,16,9}}),
    CORRUGATED(new int[][]{{0,0,6,4,16,8},{4,0,8,8,16,10},{8,0,6,12,16,8},{12,0,8,16,16,10}}),
    PERFORATED_SHEET(new int[][]{{0,0,7,16,3,9},{0,3,7,3,16,9},{13,3,7,16,13,9},{3,13,7,16,16,9},{3,7,7,8,10,9},{10,3,7,13,8,9}}),
    PERFORATED_CORRUGATED(new int[][]{{0,0,6,4,16,8},{4,0,8,8,3,10},{4,13,8,8,16,10},{8,0,6,12,7,8},{8,10,6,12,16,8},{12,0,8,16,16,10}}),
    REMNANT_CORRUGATED(new int[][]{{0,0,6,4,12,8},{4,0,8,8,7,10},{8,0,6,12,4,8},{12,0,8,16,2,10}}),
    REMNANT_SHEET(new int[][]{{0,0,7,6,9,9},{0,9,7,3,16,9},{6,0,7,13,4,9},{13,0,7,16,2,9}});

    final int[][] boxes;
    final int rebarFrom;
    private final int[][][] rotations;
    private final List<Face>[] faces;

    record Face(int[] bounds, Direction direction, boolean rebar) {}
    enum CarvedPart { SLAB_BOTTOM, SLAB_TOP, STAIR_STRAIGHT, STAIR_INNER, STAIR_OUTER }

    static RuinGeometry forCarvedStairOrSlab(NatureCatalog.Entry entry) {
        if (!"stairs".equals(entry.shape()) && !"slab".equals(entry.shape())) return null;
        String baseId = RelicCatalog.textureId(entry.id());
        if (baseId.equals(entry.id())) return null;
        var base = RelicCatalog.require(baseId);
        if (base.shape() == null || base.shape().equals("cube")) return null;
        var geometry = RuinGeometry.valueOf(base.shape().toUpperCase(Locale.ROOT));
        return geometry.sixWay() ? geometry : null;
    }

    RuinGeometry(int[][] boxes) { this(boxes, boxes.length); }

    @SuppressWarnings("unchecked")
    RuinGeometry(int[][] boxes, int rebarFrom) {
        this.boxes = boxes;
        this.rebarFrom = rebarFrom;
        rotations = new int[6][][];
        faces = (List<Face>[]) new List<?>[6];
        for (var direction : Direction.values()) {
            rotations[direction.get3DDataValue()] = new int[boxes.length][];
            for (int i = 0; i < boxes.length; i++)
                rotations[direction.get3DDataValue()][i] = rotate(boxes[i], direction);
        }
        if (sixWay()) {
            var north = surface();
            for (var direction : Direction.values()) {
                var oriented = new ArrayList<Face>();
                for (var face : north) {
                    var normal = face.direction().getNormal();
                    int[] origin = point(0, 0, 0, direction);
                    int[] tip = point(normal.getX(), normal.getY(), normal.getZ(), direction);
                    var facing = Direction.fromDelta(tip[0]-origin[0], tip[1]-origin[1], tip[2]-origin[2]);
                    oriented.add(new Face(rotate(face.bounds(), direction), facing, face.rebar()));
                }
                faces[direction.get3DDataValue()] = List.copyOf(oriented);
            }
        }
    }

    boolean sixWay() {
        return switch (name()) {
            case "REBAR_MESH", "CORRODED_REBAR_MESH", "THINNED_REBAR_MESH", "BROKEN_REBAR_MESH",
                    "LIGHTLY_SPALLED_RC_MESH", "SPALLED_RC_MESH", "SEVERE_RC_MESH",
                    "LIGHTLY_BROKEN_CONCRETE", "BROKEN_CONCRETE", "SEVERELY_BROKEN_CONCRETE",
                    "LIGHTLY_HOLLOW_CONCRETE", "HOLLOW_CONCRETE", "SEVERELY_HOLLOW_CONCRETE",
                    "LIGHTLY_BROKEN_BRICK", "BROKEN_BRICK", "SEVERELY_BROKEN_BRICK",
                    "BROKEN_TIMBER" -> true;
            default -> false;
        };
    }

    int[][] oriented(Direction direction) { return rotations[direction.get3DDataValue()]; }
    List<Face> faces(Direction direction) { return faces[direction.get3DDataValue()]; }

    private static int[] point(int x, int y, int z, Direction direction) {
        return switch (direction) {
            case EAST -> new int[]{16-z,y,x};
            case SOUTH -> new int[]{16-x,y,16-z};
            case WEST -> new int[]{z,y,16-x};
            case UP -> new int[]{x,16-z,y};
            case DOWN -> new int[]{x,z,16-y};
            default -> new int[]{x,y,z};
        };
    }

    private static int[] rotate(int[] box, Direction direction) {
        int[] a=point(box[0],box[1],box[2],direction), b=point(box[3],box[4],box[5],direction);
        return new int[]{Math.min(a[0],b[0]),Math.min(a[1],b[1]),Math.min(a[2],b[2]),
                Math.max(a[0],b[0]),Math.max(a[1],b[1]),Math.max(a[2],b[2])};
    }

    // 交点と半埋まりの内部面を除き、同じ材の外面だけを長方形にまとめる。
    private List<Face> surface() {
        int[][][] material = new int[16][16][16];
        for (int i=0;i<boxes.length;i++) {
            int[] b=boxes[i];
            for(int x=b[0];x<b[3];x++)for(int y=b[1];y<b[4];y++)for(int z=b[2];z<b[5];z++)
                if(material[x][y][z]==0)material[x][y][z]=i<rebarFrom?1:2;
        }
        return extractFaces(material);
    }

    List<Face> carvedFaces(CarvedPart part) {
        int[][][] material = new int[16][16][16];
        boolean hasRebar = rebarFrom < boxes.length;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int d = Math.min(boxes[(z / 4) * 4 + (x / 4)][2], 6);
                int yMin, yMax, rebarMin, rebarMax;
                if (part == CarvedPart.SLAB_BOTTOM) {
                    yMin = 0; yMax = 8 - d; rebarMin = 0; rebarMax = 5;
                } else if (part == CarvedPart.SLAB_TOP) {
                    yMin = 8 + d; yMax = 16; rebarMin = 11; rebarMax = 16;
                } else {
                    boolean upper = switch (part) {
                        case STAIR_STRAIGHT -> x >= 8;
                        case STAIR_INNER -> x >= 8 || z >= 8;
                        case STAIR_OUTER -> x >= 8 && z >= 8;
                        default -> false;
                    };
                    yMin = 0; yMax = (upper ? 16 : 8) - d;
                    rebarMin = 0; rebarMax = upper ? 13 : 5;
                }
                for (int y = yMin; y < yMax; y++) material[x][y][z] = 1;
                if (hasRebar) {
                    for (int y = rebarMin; y < rebarMax; y++) {
                        if (material[x][y][z] == 0 && inRebarLattice(x, y, z)) material[x][y][z] = 2;
                    }
                }
            }
        }
        return extractFaces(material);
    }

    private static boolean inRebarLattice(int x, int y, int z) {
        return (inRebarBand(x) ? 1 : 0) + (inRebarBand(y) ? 1 : 0) + (inRebarBand(z) ? 1 : 0) >= 2;
    }

    private static boolean inRebarBand(int c) {
        return (c >= 3 && c < 5) || (c >= 11 && c < 13);
    }

    private static List<Face> extractFaces(int[][][] material) {
        var result=new ArrayList<Face>();
        for(var direction:Direction.values()) {
            int axis=direction.getAxis().ordinal(),u=(axis+1)%3,v=(axis+2)%3;
            int sign=direction.getAxisDirection()==Direction.AxisDirection.POSITIVE?1:-1;
            for(int plane=0;plane<=16;plane++) {
                int[][] mask=new int[16][16];
                int inside=plane-(sign>0?1:0),outside=inside+sign;
                if(inside<0||inside>=16)continue;
                for(int a=0;a<16;a++)for(int b=0;b<16;b++) {
                    int[] pos=new int[3];pos[axis]=inside;pos[u]=a;pos[v]=b;
                    int value=material[pos[0]][pos[1]][pos[2]];
                    pos[axis]=outside;
                    if(value!=0&&(outside<0||outside>=16||material[pos[0]][pos[1]][pos[2]]==0))mask[a][b]=value;
                }
                for(int b=0;b<16;b++)for(int a=0;a<16;a++) {
                    int value=mask[a][b];if(value==0)continue;
                    int width=1,height=1;
                    while(a+width<16&&mask[a+width][b]==value)width++;
                    boolean extend=true;
                    while(b+height<16&&extend) {
                        for(int i=a;i<a+width;i++)if(mask[i][b+height]!=value){extend=false;break;}
                        if(extend)height++;
                    }
                    int[] bounds=new int[6];bounds[axis]=bounds[axis+3]=plane;
                    bounds[u]=a;bounds[u+3]=a+width;bounds[v]=b;bounds[v+3]=b+height;
                    result.add(new Face(bounds,direction,value==2));
                    for(int x=a;x<a+width;x++)for(int y=b;y<b+height;y++)mask[x][y]=0;
                }
            }
        }
        return List.copyOf(result);
    }

    boolean mesh() {
        return this == REBAR_MESH || this == CORRODED_REBAR_MESH
                || this == THINNED_REBAR_MESH || this == BROKEN_REBAR_MESH
                || this == LIGHTLY_SPALLED_RC_MESH || this == SPALLED_RC_MESH || this == SEVERE_RC_MESH;
    }

    VoxelShape shape(int[][] elements) {
        VoxelShape result = Shapes.empty();
        for (int[] b : elements) result = Shapes.or(result, Block.box(b[0],b[1],b[2],b[3],b[4],b[5]));
        return result;
    }

    int[][] along(Direction.Axis axis) {
        var result = new int[boxes.length][6];
        for (int i = 0; i < boxes.length; i++) {
            int[] b = boxes[i];
            result[i] = switch (axis) {
                case X -> new int[]{b[1],b[0],b[2],b[4],b[3],b[5]};
                case Z -> new int[]{b[0],b[2],b[1],b[3],b[5],b[4]};
                case Y -> b.clone();
            };
        }
        return result;
    }
}
