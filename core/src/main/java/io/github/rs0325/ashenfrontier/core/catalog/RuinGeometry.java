package io.github.rs0325.ashenfrontier.core.catalog;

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
    REBAR_MESH(new int[][]{
            {0,0,0,2,16,2},{14,0,0,16,16,2},{0,0,14,2,16,16},{14,0,14,16,16,16},
            {2,4,0,14,6,2},{2,4,14,14,6,16},{0,4,2,2,6,14},{14,4,2,16,6,14},
            {2,12,0,14,14,2},{2,12,14,14,14,16},{0,12,2,2,14,14},{14,12,2,16,14,14}}),
    CORRODED_REBAR_MESH(new int[][]{
            {0,0,0,2,11,2},{14,3,0,16,16,2},{0,0,14,2,14,16},{14,1,14,16,16,16},
            {2,4,0,14,6,2},{2,4,14,14,6,16},{0,4,2,2,6,14},{14,4,2,16,6,14},
            {2,12,0,14,14,2},{0,12,2,2,14,14}}),
    SPALLED_RC_MESH(new int[][]{
            {0,0,14,16,16,16},{0,0,0,2,16,14},
            {2,2,2,4,14,4},{12,2,2,14,14,4},{2,2,12,4,14,14},{12,2,12,14,14,14},
            {4,5,2,12,7,4},{4,5,12,12,7,14},{2,5,4,4,7,12},{12,5,4,14,7,12},
            {4,10,2,12,12,4},{4,10,12,12,12,14},{2,10,4,4,12,12},{12,10,4,14,12,12}}, 2),
    SEVERE_RC_MESH(new int[][]{
            {0,0,14,9,11,16},{0,0,5,2,8,14},
            {2,2,2,4,9,4},{12,5,2,14,14,4},{2,2,12,4,12,14},{12,3,12,14,14,14},
            {4,5,2,12,7,4},{4,5,12,12,7,14},{2,5,4,4,7,12},{12,5,4,14,7,12},
            {4,10,2,12,12,4},{2,10,4,4,12,12}}, 2),
    BROKEN_CONCRETE(new int[][]{{0,0,0,16,7,16},{0,7,3,9,13,16},{0,13,7,6,16,16}}),
    HOLLOW_CONCRETE(new int[][]{{0,0,0,16,16,3},{0,0,13,12,16,16},{0,0,3,3,16,13},{7,0,3,10,12,13},{13,0,3,16,7,13}}),
    BROKEN_BRICK(new int[][]{{0,0,0,16,6,16},{0,6,0,12,11,16},{0,11,0,7,16,16},{12,6,7,16,9,16}}),
    RUBBLE(new int[][]{{0,0,2,9,4,12},{8,1,5,16,6,16},{2,4,6,8,8,13},{4,1,0,13,3,5}}),
    RC_RUBBLE(new int[][]{{0,0,2,9,4,12},{8,1,5,16,6,16},{2,4,6,8,8,13},{4,1,0,13,3,5},{3,7,7,15,9,9},{11,0,6,13,12,10}}, 4),
    STEEL_RUBBLE(new int[][]{{0,0,2,13,2,6},{3,2,3,15,4,5},{5,0,8,16,3,15},{2,0,9,4,7,14}}),
    WOOD_RUBBLE(new int[][]{{0,0,1,13,3,5},{4,0,7,16,2,11},{2,3,2,5,6,14},{7,2,9,14,5,14}}),
    ASPHALT_FRAGMENT(new int[][]{{0,0,2,12,2,14},{4,2,4,10,4,11},{12,0,5,16,1,12}}),
    BEAM(new int[][]{{0,0,0,16,16,3},{7,0,3,9,16,13},{0,0,13,16,16,16}}),
    DAMAGED_BEAM(new int[][]{{0,0,0,16,7,3},{0,7,0,10,16,3},{7,0,3,9,12,13},{0,0,13,16,9,16},{4,9,13,16,16,16}}),
    ERODED_WOOD(new int[][]{{0,0,0,16,16,16}}),
    DECOMPOSED_WOOD(new int[][]{{1,0,1,7,6,13},{7,0,3,15,4,15},{2,0,13,7,8,16}}),
    PEBBLE(new int[][]{{5,0,5,11,1,11},{6,1,6,10,2,10}}),
    PANE_POST(new int[][]{{7,0,7,9,16,9}}),
    PANE_ARM(new int[][]{{7,0,0,9,16,7}}),
    BROKEN_PANE_ARM(new int[][]{{7,0,0,9,2,7},{7,14,0,9,16,7}}),
    WINDOW(new int[][]{{0,0,7,16,16,9}}),
    BROKEN_WINDOW(new int[][]{{0,0,7,16,2,9},{0,2,7,2,16,9},{14,2,7,16,16,9},{2,14,7,14,16,9},{2,2,7,7,6,9},{11,10,7,14,14,9}}),
    BROKEN_TIMBER(new int[][]{{0,0,0,16,8,16},{0,8,2,8,16,16},{8,8,9,13,13,16}}),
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

    RuinGeometry(int[][] boxes) { this(boxes, boxes.length); }
    RuinGeometry(int[][] boxes, int rebarFrom) {
        this.boxes = boxes;
        this.rebarFrom = rebarFrom;
        rotations = new int[4][][];
        rotations[0] = boxes;
        for (int turn = 1; turn < 4; turn++) {
            rotations[turn] = new int[boxes.length][6];
            for (int i = 0; i < boxes.length; i++) {
                int[] b = rotations[turn - 1][i];
                rotations[turn][i] = new int[]{16-b[5],b[1],b[0],16-b[2],b[4],b[3]};
            }
        }
    }

    int[][] oriented(Direction direction) {
        int turns = switch (direction) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        return rotations[turns];
    }

    boolean mesh() {
        return this == REBAR_MESH || this == CORRODED_REBAR_MESH
                || this == SPALLED_RC_MESH || this == SEVERE_RC_MESH;
    }

    // 接合部で完全に埋もれる面は出力しない。部分的な接面は隣接する体積に隠れる。
    static boolean hiddenFace(int[][] elements, int index, Direction direction) {
        int[] b = elements[index];
        int axis = direction.getAxis().ordinal(), u = (axis + 1) % 3, v = (axis + 2) % 3;
        boolean positive = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        for (int a = b[u]; a < b[u+3]; a++) for (int c = b[v]; c < b[v+3]; c++) {
            double[] point = new double[3];
            point[axis] = b[axis + (positive ? 3 : 0)] + (positive ? .5 : -.5);
            point[u] = a + .5;
            point[v] = c + .5;
            boolean covered = false;
            for (int j = 0; j < elements.length; j++) {
                if (j == index) continue;
                int[] other = elements[j];
                if (point[0] >= other[0] && point[0] < other[3]
                        && point[1] >= other[1] && point[1] < other[4]
                        && point[2] >= other[2] && point[2] < other[5]) {
                    covered = true;
                    break;
                }
            }
            if (!covered) return false;
        }
        return true;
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
