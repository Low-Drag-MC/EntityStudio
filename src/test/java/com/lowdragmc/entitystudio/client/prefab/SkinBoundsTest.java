package com.lowdragmc.entitystudio.client.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** A skinned mesh bounded by its physics asset's bodies (doc 62 §7): those set to Consider for Bounds, or every one. */
class SkinBoundsTest {

    @Test
    void onlyTheBodiesConsideredForBoundsUnlessAllAre() {
        float[] positions = {0, 0, 0, 1, 0, 0, 0, 1, 0};
        Mesh mesh = new Mesh(
                "m", new String[] {"hips", "hand"}, new Matrix4f[] {new Matrix4f(), new Matrix4f()}, new SubMesh[] {
                    new SubMesh(0, positions, new float[positions.length], new float[6], null, null, null, new int[] {
                        0, 1, 2
                    })
                });
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody hips = new PhysicsBody("hips");
        hips.shapes.add(PhysicsShape.sphere(0.5f));
        PhysicsBody hand = new PhysicsBody("hand");
        hand.shapes.add(PhysicsShape.sphere(0.25f));
        hand.considerForBounds = false;
        asset.bodies.add(hips);
        asset.bodies.add(hand);
        // the hand three blocks out along x, where its bone is now
        Matrix4f[] bones = {new Matrix4f(), new Matrix4f().translation(3, 0, 0)};

        RenderBox considered = new RenderBox();
        assertTrue(SkinBounds.addBodies(mesh, asset, bones, false, considered));
        assertEquals(0.5f, considered.maxX(), 1e-5f, "the hand, not considered for bounds, left out");

        RenderBox all = new RenderBox();
        assertTrue(SkinBounds.addBodies(mesh, asset, bones, true, all));
        assertEquals(3.25f, all.maxX(), 1e-5f, "every body, all of them considered");
        assertEquals(-0.5f, all.minX(), 1e-5f);
    }
}
