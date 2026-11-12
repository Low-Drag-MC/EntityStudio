package com.lowdragmc.entitystudio.gui.editor.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** <b>Physics shapes as triangles</b>: every face outward and lit by a normal on its side, the solid as big as the shape. */
class ShapeTessellationTest {

    private static List<PhysicsShape> shapes() {
        Quaternionf turn = new Quaternionf().rotateXYZ(0.3f, 0.7f, -0.2f);
        return List.of(
                PhysicsShape.sphere(0.4f).at(0.1f, 0.2f, 0.3f),
                PhysicsShape.capsule(0.2f, 0.5f).at(-0.1f, 0, 0.2f).turned(turn),
                PhysicsShape.box(0.3f, 0.1f, 0.6f).at(0, 1, 0).turned(turn),
                PhysicsShape.convex(
                                new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1},
                                new int[] {0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3})
                        .at(0.5f, 0, 0));
    }

    @Test
    void everyTriangleFacesOutwardAndItsNormalsAgree() {
        for (PhysicsShape shape : shapes()) {
            ShapeTessellation mesh = ShapeTessellation.of(shape);
            assertTrue(mesh.vertexCount() >= 12 && mesh.vertexCount() % 3 == 0, shape.toString());
            assertTrue(mesh.edgeCount() >= 6, shape.toString());
            Vector3f middle = middle(shape);
            float[] p = mesh.positions, n = mesh.normals;
            for (int t = 0; t < mesh.vertexCount(); t += 3) {
                Vector3f a = new Vector3f(p[3 * t], p[3 * t + 1], p[3 * t + 2]);
                Vector3f b = new Vector3f(p[3 * t + 3], p[3 * t + 4], p[3 * t + 5]);
                Vector3f c = new Vector3f(p[3 * t + 6], p[3 * t + 7], p[3 * t + 8]);
                Vector3f face = b.sub(a, new Vector3f()).cross(c.sub(a, new Vector3f()));
                if (face.length() < 1e-7f) {
                    continue; // a pole's sliver
                }
                Vector3f centroid = a.add(b, new Vector3f()).add(c).div(3);
                assertTrue(
                        face.dot(centroid.sub(middle, new Vector3f())) > 0, shape + " triangle " + t / 3 + " faces in");
                for (int k = 0; k < 3; k++) {
                    Vector3f normal = new Vector3f(n[3 * (t + k)], n[3 * (t + k) + 1], n[3 * (t + k) + 2]);
                    assertEquals(1, normal.length(), 1e-4f);
                    assertTrue(normal.dot(face) > 0, shape + " a normal against its face");
                }
            }
        }
    }

    /** A point inside the shape: its centre, or a hull's corners' mean. */
    private static Vector3f middle(PhysicsShape shape) {
        if (shape.kind != PhysicsShape.Kind.CONVEX) {
            return new Vector3f(shape.center);
        }
        Vector3f sum = new Vector3f();
        for (int i = 0; i < shape.convexPoints.length; i += 3) {
            sum.add(shape.convexPoints[i], shape.convexPoints[i + 1], shape.convexPoints[i + 2]);
        }
        return sum.div(shape.convexPoints.length / 3f).add(shape.center);
    }

    @Test
    void aCapsuleReachesItsTipsAlongItsTurnedLengthAndNoFurther() {
        Quaternionf turn = new Quaternionf().rotateZ((float) Math.PI / 2);
        PhysicsShape capsule = PhysicsShape.capsule(0.2f, 0.5f).turned(turn);
        ShapeTessellation mesh = ShapeTessellation.of(capsule);
        float far = 0;
        for (int i = 0; i < mesh.vertexCount(); i++) {
            far = Math.max(far, Math.abs(mesh.positions[3 * i]));
            assertTrue(Math.abs(mesh.positions[3 * i + 1]) <= 0.2f + 1e-5f, "no wider than its radius");
        }
        assertEquals(0.7f, far, 1e-5f, "its local Y turned onto X: the tips at half height plus radius");
    }
}
