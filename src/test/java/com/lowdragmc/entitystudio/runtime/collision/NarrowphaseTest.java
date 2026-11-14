package com.lowdragmc.entitystudio.runtime.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import java.util.Optional;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * A sweep against a box stops where the shape itself first touches it, not where its bounding sphere would: a box or a
 * capsule is much smaller than the sphere around it, and stopped there it was reported up to half a block short.
 */
class NarrowphaseTest {

    private static final Quaternionf UPRIGHT = new Quaternionf();
    private static final Vec3 FROM = new Vec3(0, 0, 0);
    private static final Vec3 TO = new Vec3(5, 0, 0);
    /** A wall face on at x = 3. */
    private static final AABB WALL = new AABB(3, -1, -1, 4, 1, 1);

    private static double hit(EsShape shape) {
        Optional<Double> when = Narrowphase.sweep(shape, UPRIGHT, FROM, TO, WALL);
        assertTrue(when.isPresent(), "it meets the wall");
        return when.get() * FROM.distanceTo(TO);
    }

    @Test
    void aBoxStopsWhereItsFaceMeetsTheWall() {
        // its front face half a block ahead of its centre; its bounding sphere reaches 0.87
        assertEquals(2.5, hit(EsShape.box(0.5f, 0.5f, 0.5f)), 1e-3);
    }

    @Test
    void aCapsuleStopsWhereItsSideMeetsTheWall() {
        // upright, moving sideways: its side is its radius from the centre line; its bounding sphere reaches 0.8
        assertEquals(2.7, hit(EsShape.capsule(0.3f, 0.5f)), 1e-3);
    }

    @Test
    void aSphereStopsWhereItsSurfaceMeetsTheWall() {
        assertEquals(2.5, hit(EsShape.sphere(0.5f)), 1e-3);
    }

    @Test
    void aSpherePassingAnEdgeMissesIt() {
        // along the wall's top front edge (x = 3, y = 1), 0.57 from it: inside the box grown by the radius, never
        // touching the wall
        Optional<Double> when =
                Narrowphase.sweep(EsShape.sphere(0.5f), UPRIGHT, new Vec3(2.6, 1.4, -5), new Vec3(2.6, 1.4, 5), WALL);
        assertTrue(when.isEmpty(), "it passes the edge: " + when);
    }

    @Test
    void aRayStillStopsAtTheFace() {
        Optional<Double> when = Narrowphase.sweep(null, UPRIGHT, FROM, TO, WALL);
        assertTrue(when.isPresent());
        assertEquals(3.0, when.get() * 5.0, 1e-9);
    }
}
