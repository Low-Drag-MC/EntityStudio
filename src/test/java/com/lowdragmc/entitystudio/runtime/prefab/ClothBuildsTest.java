package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * The cloth builds kept for sharing are let go of when what they were made for goes away — a world left, a mesh imported
 * over — and a build on its way then is let go of as it finishes: nothing of the old ones lands after the clear.
 */
class ClothBuildsTest {

    @Test
    void aClearLetsGoOfEveryBuildKept() {
        ClothBuilds.clear();
        Mesh mesh = sheet();
        ClothAsset cloth = pinnedFirstRow(mesh);
        ClothBuilds.Pending first = ClothBuilds.request(cloth, mesh, null);
        assertSame(first, ClothBuilds.request(cloth, mesh, null), "asked again, the one build is shared");
        ClothBuilds.awaitIdle();
        assertTrue(first.done());
        assertNotNull(first.build(), "built");
        assertFalse(first.dropped());
        assertEquals(1, ClothBuilds.keptCount(), "and kept");

        ClothBuilds.clear();
        assertEquals(0, ClothBuilds.keptCount(), "cleared, none kept");
        assertNotNull(first.build(), "one done before the clear stays with whoever holds it");
        ClothBuilds.Pending again = ClothBuilds.request(cloth, mesh, null);
        assertNotSame(first, again, "asked after the clear, it is built anew");
        ClothBuilds.awaitIdle();
        assertNotNull(again.build());
        assertEquals(1, ClothBuilds.keptCount());
        ClothBuilds.clear();
    }

    /**
     * A build asked for, then a clear before it finishes: it finishes let go of, with neither a build nor a refusal, and
     * is not kept. It is held from finishing while the class is locked, so the clear comes first every run.
     */
    @Test
    void aBuildThatFinishesAfterAClearIsNotKept() {
        ClothBuilds.clear();
        Mesh mesh = sheet();
        ClothAsset cloth = pinnedFirstRow(mesh);
        ClothBuilds.Pending late;
        synchronized (ClothBuilds.class) {
            late = ClothBuilds.request(cloth, mesh, null);
            ClothBuilds.clear();
        }
        ClothBuilds.awaitIdle();
        assertTrue(late.done());
        assertTrue(late.dropped(), "let go of as it finished");
        assertNull(late.build(), "nothing of it kept");
        assertNull(late.refusal(), "and not taken for a cloth that cannot go on the mesh");
        assertEquals(0, ClothBuilds.keptCount());

        // the control: the same, asked for with no clear after it, lands
        ClothBuilds.Pending kept;
        synchronized (ClothBuilds.class) {
            kept = ClothBuilds.request(cloth, mesh, null);
        }
        ClothBuilds.awaitIdle();
        assertFalse(kept.dropped());
        assertNotNull(kept.build());
        assertEquals(1, ClothBuilds.keptCount());
        ClothBuilds.clear();
    }

    private static Mesh sheet() {
        Matrix4f place = new Matrix4f().translation(0, 1, 0.2f).rotateX((float) Math.toRadians(-90));
        SubMesh sheet = GridSheet.build(0, 5, 6, 0.5f, 0.6f, place, 1);
        return new Mesh(
                "sheet",
                new String[] {"Root", "Body"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -1, 0)},
                new SubMesh[] {sheet});
    }

    private static ClothAsset pinnedFirstRow(Mesh mesh) {
        ClothAsset asset = ClothAsset.create("sheet", mesh, 0, -1);
        float[] values = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < values.length; i++) {
            values[i] = i < 5 ? 0 : 1;
        }
        return asset;
    }
}
