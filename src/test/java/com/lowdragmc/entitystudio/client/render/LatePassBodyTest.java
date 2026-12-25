package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** What a body queued for the late pass keeps until it is drawn. */
class LatePassBodyTest {

    /** The bodies of one mesh are queued one after the other from one palette, refilled for each. */
    @Test
    void eachBodyKeepsItsOwnPose() {
        SkinPalette shared = new SkinPalette(mesh());
        LatePass.Body first = body(shared, 1f);
        LatePass.Body second = body(shared, 2f);

        assertEquals(1f, first.palette().matrix(0).m30());
        assertEquals(2f, second.palette().matrix(0).m30());
    }

    @Test
    void theSectionsOfABodyShareOnePose() {
        SkinPalette shared = new SkinPalette(mesh());
        LatePass.Body first = body(shared, 1f);
        LatePass.Body second = body(shared, 1f);

        assertSame(first.palette(), second.palette());
        assertNotSame(shared, first.palette());
    }

    private static LatePass.Body body(SkinPalette shared, float x) {
        shared.update(new Matrix4f[] {new Matrix4f().translate(x, 0f, 0f)});
        return new LatePass.Body(null, null, null, shared, null, null, 0, 0, -1, true, null);
    }

    private static Mesh mesh() {
        SubMesh submesh =
                new SubMesh(0, new float[3], new float[] {0, 1, 0}, new float[2], null, null, null, new int[0]);
        return new Mesh("m", new String[] {"root"}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {submesh});
    }
}
