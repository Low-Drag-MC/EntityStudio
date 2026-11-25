package com.lowdragmc.entitystudio.gui.editor.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** A click lands on the shape under it: where each kind is entered, what misses, and a ray from inside passing through. */
class ShapeRayTest {

    private static final Matrix4f NO_BONE = new Matrix4f();

    private static float shoot(
            PhysicsShape shape, Matrix4f bone, float ox, float oy, float oz, float dx, float dy, float dz) {
        return ShapeRay.hit(shape, bone, new Vector3f(ox, oy, oz), new Vector3f(dx, dy, dz));
    }

    @Test
    void eachKindIsEnteredWhereItsSurfaceIs() {
        assertEquals(4.5f, shoot(PhysicsShape.sphere(0.5f), NO_BONE, -5, 0, 0, 1, 0, 0), 1e-4f);
        // the side of the straight part, then a cap: the capsule is 0.2 wide and reaches 0.3 + 0.2 along Y
        assertEquals(4.8f, shoot(PhysicsShape.capsule(0.2f, 0.3f), NO_BONE, -5, 0.25f, 0, 1, 0, 0), 1e-4f);
        assertEquals(4.5f, shoot(PhysicsShape.capsule(0.2f, 0.3f), NO_BONE, 0, 5, 0, 0, -1, 0), 1e-4f);
        assertEquals(4.9f, shoot(PhysicsShape.box(0.1f, 0.2f, 0.3f), NO_BONE, -5, 0, 0, 1, 0, 0), 1e-4f);
        assertEquals(4.7f, shoot(PhysicsShape.box(0.1f, 0.2f, 0.3f), NO_BONE, 0, 0, -5, 0, 0, 1), 1e-4f);
        PhysicsShape tetrahedron = PhysicsShape.convex(
                new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1}, new int[] {0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3});
        assertEquals(
                4.2f, shoot(tetrahedron, NO_BONE, 0.1f, 0.1f, 5, 0, 0, -1), 1e-4f, "through its slanted face x+y+z=1");
        assertEquals(5f, shoot(tetrahedron, NO_BONE, 0.1f, 0.1f, -5, 0, 0, 1), 1e-4f, "through its floor z=0");
    }

    @Test
    void aRayPastTheShapeMissesWhereItsBoxWouldHaveCaughtIt() {
        // the corner of a capsule's bounding box is empty: a box test would say yes
        assertTrue(Float.isNaN(shoot(PhysicsShape.capsule(0.2f, 0.3f), NO_BONE, -5, 0.48f, 0.18f, 1, 0, 0)));
        assertTrue(Float.isNaN(shoot(PhysicsShape.sphere(0.5f), NO_BONE, -5, 0.4f, 0.4f, 1, 0, 0)));
        assertTrue(Float.isNaN(shoot(PhysicsShape.sphere(0.5f), NO_BONE, 5, 0, 0, 1, 0, 0)), "behind the ray");
    }

    @Test
    void aRayFromInsideGoesThrough() {
        assertTrue(Float.isNaN(shoot(PhysicsShape.sphere(0.5f), NO_BONE, 0, 0, 0, 1, 0, 0)));
        assertTrue(Float.isNaN(shoot(PhysicsShape.capsule(0.2f, 0.3f), NO_BONE, 0, 0.4f, 0, 1, 0, 0)));
        assertTrue(Float.isNaN(shoot(PhysicsShape.box(0.5f, 0.5f, 0.5f), NO_BONE, 0, 0, 0, 0, 1, 0)));
    }

    /**
     * The orthographic view's rays start hundreds of blocks back (LDLib2 puts them at least 256 behind the view): a
     * tapered capsule is entered where it is from there too. Each parallel ray across it, from 256 and from 1500 back,
     * against where a fine walk along the same line first meets the shape; rays that only graze it are left out.
     */
    @Test
    void aTaperedCapsuleIsHitFromFarBackAsFromNearby() {
        PhysicsShape[] shapes = {
            PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.5f),
            PhysicsShape.taperedCapsule(0.15f, 0.25f, 0.4f).widened(0.2f)
        };
        int compared = 0;
        for (PhysicsShape shape : shapes) {
            for (float x = -0.62f; x <= 0.62f; x += 0.04f) {
                for (float y = -0.92f; y <= 0.92f; y += 0.04f) {
                    float entry = walk(shape, x, y);
                    if (Float.isNaN(entry) && closest(shape, x, y) < 2e-3f) {
                        continue; // grazing: either answer is the surface
                    }
                    for (float back : new float[] {256, 1500}) {
                        for (float length : new float[] {1, 0.37f}) {
                            float t = shoot(shape, NO_BONE, x, y, back, 0, 0, -length);
                            String where = shape + " at (" + x + ", " + y + ") from " + back + " back";
                            if (Float.isNaN(entry)) {
                                assertTrue(Float.isNaN(t), where + ": a miss, but hit at " + t);
                            } else {
                                assertEquals(back - entry, t * length, 2e-3f, where);
                            }
                            compared++;
                        }
                    }
                }
            }
        }
        assertTrue(compared > 2000, "rays compared: " + compared);
    }

    /** Where the line {@code (x, y, z)} down Z first meets the shape, in z; NaN if it does not. */
    private static float walk(PhysicsShape shape, float x, float y) {
        // neither shape reaches more than 0.3 either side of z = 0
        for (int i = 0; i <= 5000; i++) {
            float z = 0.5f - i * 2e-4f;
            if (distance(shape, x, y, z) <= 0) {
                return z;
            }
        }
        return Float.NaN;
    }

    /** The least distance from the line down Z to the shape, from the same walk. */
    private static float closest(PhysicsShape shape, float x, float y) {
        float least = Float.MAX_VALUE;
        for (int i = 0; i <= 1000; i++) {
            least = Math.min(least, distance(shape, x, y, 0.5f - i * 1e-3f));
        }
        return least;
    }

    private static float distance(PhysicsShape shape, float x, float y, float z) {
        return ShapeRay.taperedDistance(x, y, z, shape.radius, shape.bottomRadius, shape.halfHeight, shape.halfWidth);
    }

    @Test
    void theShapeIsWhereItsBoneAndItsOwnPlacementPutIt() {
        // a capsule lying along X (its Y turned onto X), 1 up from a bone that is 2 along Z
        PhysicsShape capsule =
                PhysicsShape.capsule(0.1f, 0.5f).at(0, 1, 0).turned(new Quaternionf().rotateZ((float) -Math.PI / 2));
        Matrix4f bone = new Matrix4f().translate(0, 0, 2);
        assertEquals(4.9f, shoot(capsule, bone, 0.45f, 1, -3, 0, 0, 1), 1e-4f, "its side, far along its length");
        assertTrue(Float.isNaN(shoot(capsule, bone, 0, 0, -3, 0, 0, 1)), "not where it would be without its placement");
        // a direction that is not unit length gives t in its own units
        assertEquals(2.45f, shoot(capsule, bone, 0.45f, 1, -3, 0, 0, 2), 1e-4f);
    }
}
