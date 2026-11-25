package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.junit.jupiter.api.Test;

/**
 * Remap Paint on a mesh imported again (doc 72 §4.1, §5): the paint goes to the part that is the one it was painted on —
 * found by its fingerprint when only the parts' order changed, else as the part whose surface lies where the old one did
 * — never to whatever part now has the old part's number, which can be the body. A cloth part the mesh no longer has is
 * no error.
 */
class ClothRemapTest {

    /** A body standing where a cape hangs behind: a box 0.6 wide, 1.2 tall, 0.3 deep, its top at y = 0. */
    private static SubMesh body() {
        SubMesh box = ClothFixtures.blockbenchBox(0.3f, 0.6f, 0.15f);
        float[] positions = box.positions().clone();
        for (int v = 0; v < positions.length / 3; v++) {
            positions[3 * v + 1] -= 0.6f;
        }
        return new SubMesh(0, positions, box.normals(), box.uv0(), null, box.joints(), box.weights(), box.indices());
    }

    /** A cape behind the body: a block wide and tall, hanging from y = 0 at z = {@code back}. */
    private static SubMesh cape(int points, float back) {
        return ClothFixtures.sheet(points, points, 1, 1, false, back);
    }

    /** What is painted at a point: something every point has a different value of. */
    private static float paint(float[] positions, int i) {
        return Math.clamp(0.5f + 0.4f * positions[3 * i] - 0.3f * positions[3 * i + 1], 0f, 1f);
    }

    private static ClothAsset painted(Mesh mesh, int render, int sim) {
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, render, sim);
        float[] values = asset.masks.get(0).values;
        for (int i = 0; i < values.length; i++) {
            values[i] = paint(asset.particlePositions, i);
        }
        return asset;
    }

    @Test
    void partsReorderedThePaintFollowsItsPartNotItsNumber() {
        Mesh before = ClothFixtures.mesh(body(), cape(5, 0.2f));
        ClothAsset asset = painted(before, 1, -1);
        float[] was = asset.masks.get(0).values.clone();
        // imported again with the cape first: part 1 is the body now
        Mesh after = ClothFixtures.mesh(cape(5, 0.2f), body());
        assertTrue(asset.isStale(after));

        ClothAsset.Remap remap = asset.remap(after);
        assertNotNull(remap);
        assertEquals(0, remap.renderSubmesh(), "the cape, where it went");
        assertEquals(0, remap.simSubmesh());
        assertEquals(0, asset.renderSubmesh);
        assertEquals(-1, asset.simSubmesh);
        assertEquals(0, remap.moved(), 1e-6f, "the same vertices: nothing moved");
        assertTrue(java.util.Arrays.equals(was, asset.masks.get(0).values), "every value where it was");
        assertTrue(!asset.isStale(after));
    }

    @Test
    void aCapeChangedOnImportIsFoundByWhereItIsNotTheBody() {
        Mesh before = ClothFixtures.mesh(body(), cape(5, 0.2f));
        ClothAsset asset = painted(before, 1, -1);
        // a finer cape, a little further back, after the body: no part has the old fingerprint
        Mesh after = ClothFixtures.mesh(body(), cape(7, 0.22f), body());
        ClothAsset.Remap remap = asset.remap(after);
        assertNotNull(remap);
        assertEquals(1, remap.renderSubmesh());
        assertEquals(7 * 7, asset.particleCount());
        assertTrue(remap.moved() > 0.019f && remap.moved() < 0.2f, "moved " + remap.moved());
        // each new point took the value of the old point nearest it
        float[] values = asset.masks.get(0).values;
        float[] positions = asset.particlePositions;
        for (int i = 0; i < values.length; i++) {
            assertEquals(paint(positions, i), values[i], 0.15f, "point " + i);
        }
    }

    @Test
    void aMeshWithFewerPartsIsNoError() {
        Mesh before = ClothFixtures.mesh(body(), cape(5, 0.2f));
        ClothAsset asset = painted(before, 1, -1);
        float[] was = asset.masks.get(0).values.clone();
        Mesh capeOnly = ClothFixtures.mesh(cape(5, 0.23f));
        assertTrue(asset.isStale(capeOnly));
        ClothAsset.Remap remap = asset.remap(capeOnly);
        assertNotNull(remap);
        assertEquals(0, remap.renderSubmesh());
        assertEquals(0.03f, remap.moved(), 1e-5f);
        assertTrue(java.util.Arrays.equals(was, asset.masks.get(0).values), "moved together: each the same value");
    }

    @Test
    void aSeparateSimulatedPartIsFoundOnItsOwn() {
        Mesh before = ClothFixtures.mesh(body(), cape(7, 0.2f), cape(4, 0.2f));
        ClothAsset asset = painted(before, 1, 2);
        Mesh after = ClothFixtures.mesh(cape(4, 0.2f), body(), cape(7, 0.2f));
        ClothAsset.Remap remap = asset.remap(after);
        assertNotNull(remap);
        assertEquals(2, remap.renderSubmesh());
        assertEquals(0, remap.simSubmesh());
        assertEquals(2, asset.renderSubmesh);
        assertEquals(0, asset.simSubmesh);
        assertEquals(16, asset.particleCount());
    }

    @Test
    void noPartThatCanBeClothIsNoRemap() {
        Mesh before = ClothFixtures.mesh(body(), cape(5, 0.2f));
        ClothAsset asset = painted(before, 1, -1);
        ClothAsset untouched = asset.copy();
        SubMesh sheet = cape(5, 0.2f);
        SubMesh unskinned =
                new SubMesh(0, sheet.positions(), sheet.normals(), sheet.uv0(), null, null, null, sheet.indices());
        assertNull(asset.remap(ClothFixtures.mesh(unskinned)));
        assertEquals(untouched, asset, "left as it was");
    }

    @Test
    void whatKeepsAPartFromBeingCloth() {
        SubMesh sheet = cape(3, 0);
        SubMesh unskinned =
                new SubMesh(0, sheet.positions(), sheet.normals(), sheet.uv0(), null, null, null, sheet.indices());
        SubMesh empty = new SubMesh(
                0, sheet.positions(), sheet.normals(), sheet.uv0(), null, sheet.joints(), sheet.weights(), new int[0]);
        Mesh mesh = ClothFixtures.mesh(sheet, unskinned, empty);
        assertNull(ClothAsset.partProblem(mesh, 0));
        assertEquals(ClothAsset.PartProblem.NOT_SKINNED, ClothAsset.partProblem(mesh, 1));
        assertEquals(ClothAsset.PartProblem.NO_TRIANGLES, ClothAsset.partProblem(mesh, 2));
        assertEquals(ClothAsset.PartProblem.MISSING, ClothAsset.partProblem(mesh, 3));
        assertEquals(ClothAsset.PartProblem.MISSING, ClothAsset.partProblem(mesh, -1));
    }
}
