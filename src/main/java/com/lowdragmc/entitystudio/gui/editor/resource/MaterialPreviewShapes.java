package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What the material editor's preview draws a material on: a sphere, a cube or a plane, each a block across and
 * standing on the grid. Built in code and named only to the preview's own library: no asset is ever one of these.
 */
public enum MaterialPreviewShapes {
    SPHERE,
    CUBE,
    PLANE;

    private static final String KEY = "material_preview.shape";
    private static final String REF_PREFIX = "es_material_preview_";

    @Nullable
    private Mesh mesh;

    /** The one shown, kept per user so every preview and the next session agree. */
    public static MaterialPreviewShapes current() {
        return EditorPrefs.choice(KEY, SPHERE);
    }

    public static void set(MaterialPreviewShapes shape) {
        EditorPrefs.setChoice(KEY, shape);
    }

    public String ref() {
        return REF_PREFIX + name().toLowerCase(Locale.ROOT);
    }

    public String nameKey() {
        return "es.material_preview.shape." + name().toLowerCase(Locale.ROOT);
    }

    @Nullable
    public static Mesh meshOf(String ref) {
        for (MaterialPreviewShapes shape : values()) {
            if (shape.ref().equals(ref)) {
                return shape.mesh();
            }
        }
        return null;
    }

    public synchronized Mesh mesh() {
        if (mesh == null) {
            SubMesh submesh =
                    switch (this) {
                        case SPHERE -> sphere(32, 20);
                        case CUBE -> cube();
                        case PLANE -> plane();
                    };
            mesh = new Mesh(ref(), new String[0], new Matrix4f[0], new SubMesh[] {submesh});
        }
        return mesh;
    }

    /** Wound counter-clockwise seen from outside, as every face here is. */
    private static SubMesh sphere(int segments, int rings) {
        int vertices = (rings + 1) * (segments + 1);
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uvs = new float[vertices * 2];
        int v = 0;
        for (int r = 0; r <= rings; r++) {
            double phi = Math.PI * r / rings;
            float y = (float) Math.cos(phi);
            float ring = (float) Math.sin(phi);
            for (int s = 0; s <= segments; s++) {
                double theta = 2.0 * Math.PI * s / segments;
                float x = (float) (ring * Math.cos(theta));
                float z = (float) (ring * Math.sin(theta));
                positions[v * 3] = x * 0.5f;
                positions[v * 3 + 1] = y * 0.5f + 0.5f;
                positions[v * 3 + 2] = z * 0.5f;
                normals[v * 3] = x;
                normals[v * 3 + 1] = y;
                normals[v * 3 + 2] = z;
                uvs[v * 2] = (float) s / segments;
                uvs[v * 2 + 1] = (float) r / rings;
                v++;
            }
        }
        int[] indices = new int[rings * segments * 6];
        int i = 0;
        int stride = segments + 1;
        for (int r = 0; r < rings; r++) {
            for (int s = 0; s < segments; s++) {
                int a = r * stride + s;
                int b = a + 1;
                int c = a + stride;
                int d = c + 1;
                indices[i++] = a;
                indices[i++] = b;
                indices[i++] = c;
                indices[i++] = b;
                indices[i++] = d;
                indices[i++] = c;
            }
        }
        return new SubMesh(0, positions, normals, uvs, null, null, null, indices);
    }

    private static SubMesh cube() {
        Faces faces = new Faces(6);
        Vector3f up = new Vector3f(0, 1, 0);
        faces.add(new Vector3f(1, 0, 0), new Vector3f(0, 0, -1), up);
        faces.add(new Vector3f(-1, 0, 0), new Vector3f(0, 0, 1), up);
        faces.add(new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), up);
        faces.add(new Vector3f(0, 0, -1), new Vector3f(-1, 0, 0), up);
        faces.add(new Vector3f(0, 1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, -1));
        faces.add(new Vector3f(0, -1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, 1));
        return faces.build(0.5f);
    }

    /** Upright, facing where the preview's camera starts. */
    private static SubMesh plane() {
        Faces faces = new Faces(1);
        float d = (float) Math.sqrt(0.5);
        faces.add(new Vector3f(-d, 0, -d), new Vector3f(-d, 0, d), new Vector3f(0, 1, 0));
        return faces.build(0f);
    }

    /** Unit squares around the point half a block up, each pushed out along its normal. */
    private static final class Faces {
        private final float[] positions;
        private final float[] normals;
        private final float[] uvs;
        private final int[] indices;
        private int count;

        Faces(int faces) {
            positions = new float[faces * 12];
            normals = new float[faces * 12];
            uvs = new float[faces * 8];
            indices = new int[faces * 6];
        }

        /** {@code right × up} is {@code normal}, which makes it counter-clockwise seen from outside. */
        void add(Vector3f normal, Vector3f right, Vector3f up) {
            float[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
            float[][] texture = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
            int first = count * 4;
            for (int k = 0; k < 4; k++) {
                int at = (first + k) * 3;
                positions[at] = (right.x * corners[k][0] + up.x * corners[k][1]) * 0.5f;
                positions[at + 1] = (right.y * corners[k][0] + up.y * corners[k][1]) * 0.5f + 0.5f;
                positions[at + 2] = (right.z * corners[k][0] + up.z * corners[k][1]) * 0.5f;
                normals[at] = normal.x;
                normals[at + 1] = normal.y;
                normals[at + 2] = normal.z;
                uvs[(first + k) * 2] = texture[k][0];
                uvs[(first + k) * 2 + 1] = texture[k][1];
            }
            int at = count * 6;
            indices[at] = first;
            indices[at + 1] = first + 1;
            indices[at + 2] = first + 2;
            indices[at + 3] = first;
            indices[at + 4] = first + 2;
            indices[at + 5] = first + 3;
            count++;
        }

        SubMesh build(float pushOut) {
            for (int k = 0; k < count * 4; k++) {
                positions[k * 3] += normals[k * 3] * pushOut;
                positions[k * 3 + 1] += normals[k * 3 + 1] * pushOut;
                positions[k * 3 + 2] += normals[k * 3 + 2] * pushOut;
            }
            return new SubMesh(0, positions, normals, uvs, null, null, null, indices);
        }
    }
}
