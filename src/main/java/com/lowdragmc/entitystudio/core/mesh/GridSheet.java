package com.lowdragmc.entitystudio.core.mesh;

import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * A flat sheet of {@code columns × rows} vertices — what a cloth is made of when it is built in code: a cape, a flag, a
 * banner. One vertex per grid point, so nothing needs welding and a vertex's index is its particle's
 * ({@link #vertex}).
 *
 * <p>In its own frame the sheet hangs from its top edge: x from −width/2 to +width/2 across the columns, y from 0 down
 * to −height across the rows, at z = 0, its front facing +Z with every triangle counter-clockwise seen from there.
 * {@code place} puts it where it belongs.
 */
public final class GridSheet {

    private GridSheet() {}

    /**
     * @param place  the sheet's frame into the mesh's: positions by the whole matrix, normals by its rotation
     * @param joint  the mesh joint every vertex is wholly on; -1 for an unskinned sheet
     * @throws IllegalArgumentException for fewer than two columns or rows
     */
    public static SubMesh build(
            int materialSlot, int columns, int rows, float width, float height, Matrix4fc place, int joint) {
        if (columns < 2 || rows < 2) {
            throw new IllegalArgumentException("a sheet needs two columns and two rows, not " + columns + "×" + rows);
        }
        int count = columns * rows;
        float[] positions = new float[3 * count];
        float[] normals = new float[3 * count];
        float[] uv = new float[2 * count];
        byte[] joints = joint < 0 ? null : new byte[4 * count];
        float[] weights = joint < 0 ? null : new float[4 * count];
        Vector3f at = new Vector3f();
        Vector3f facing = place.transformDirection(new Vector3f(0, 0, 1));
        if (facing.lengthSquared() > 1.0e-12f) {
            facing.normalize();
        } else {
            facing.set(0, 0, 1);
        }
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < columns; c++) {
                int i = vertex(columns, r, c);
                place.transformPosition(-width / 2 + width * c / (columns - 1), -height * r / (rows - 1), 0, at);
                positions[3 * i] = at.x;
                positions[3 * i + 1] = at.y;
                positions[3 * i + 2] = at.z;
                normals[3 * i] = facing.x;
                normals[3 * i + 1] = facing.y;
                normals[3 * i + 2] = facing.z;
                uv[2 * i] = c / (columns - 1f);
                uv[2 * i + 1] = r / (rows - 1f);
                if (joints != null) {
                    joints[4 * i] = (byte) joint;
                    weights[4 * i] = 1;
                }
            }
        }
        int[] indices = new int[6 * (columns - 1) * (rows - 1)];
        int k = 0;
        for (int r = 0; r + 1 < rows; r++) {
            for (int c = 0; c + 1 < columns; c++) {
                int topLeft = vertex(columns, r, c), topRight = topLeft + 1;
                int bottomLeft = topLeft + columns, bottomRight = bottomLeft + 1;
                indices[k++] = topLeft;
                indices[k++] = bottomLeft;
                indices[k++] = bottomRight;
                indices[k++] = topLeft;
                indices[k++] = bottomRight;
                indices[k++] = topRight;
            }
        }
        return new SubMesh(materialSlot, positions, normals, uv, null, joints, weights, indices);
    }

    /** The vertex at a row and column, rows counted from the top edge. */
    public static int vertex(int columns, int row, int column) {
        return row * columns + column;
    }
}
