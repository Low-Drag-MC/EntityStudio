package com.lowdragmc.entitystudio.client.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * What a static batch's merge is made from and what it makes (doc 86 §4.5): two trees share a merge only when their
 * parts are the same objects standing the same way, and a part lit by Auto is lit as it would be drawn alone.
 */
class StaticBatchBuildTest {

    private static final Material RED = MaterialData.defaultMaterial("red");
    private static final Material RED_AGAIN = MaterialData.defaultMaterial("red");

    private static Mesh triangleMesh() {
        return new Mesh("tri", new String[0], new Matrix4f[0], new SubMesh[] {StaticBatchCombineTest.triangle()});
    }

    private static StaticBatchKey key(Material material, LightSampling sampling) {
        return StaticBatchKey.of(
                material,
                List.of(),
                true,
                sampling,
                null,
                ThirdPersonRender.DRAW,
                FirstPersonRender.HIDE,
                new BoundsSettings());
    }

    /**
     * A root, an object a block up and five along z, and under it two parts' objects, one turned a quarter about y: one
     * cell holds both.
     */
    private static StaticBatchBuild.Recipe recipe(Mesh mesh, Material material, float secondX, float hostScale) {
        float[] trs = new float[4 * 10];
        put(trs, 1, new Vector3f(0, 1, 5), new Quaternionf(), new Vector3f(1));
        put(trs, 2, new Vector3f(0, 0, 0), new Quaternionf(), new Vector3f(1));
        put(trs, 3, new Vector3f(secondX, 0, 0), new Quaternionf().rotateY((float) Math.PI / 2), new Vector3f(1));
        StaticBatchKey key = key(material, LightSampling.AUTO);
        return new StaticBatchBuild.Recipe(
                new int[] {-1, 0, 1, 1},
                trs,
                new Mesh[] {mesh, mesh},
                new int[] {2, 3},
                new int[] {0, 0},
                new StaticBatchKey[] {key, key},
                hostScale);
    }

    private static void put(float[] trs, int object, Vector3f p, Quaternionf r, Vector3f s) {
        int at = object * 10;
        float[] values = {p.x, p.y, p.z, r.x, r.y, r.z, r.w, s.x, s.y, s.z};
        System.arraycopy(values, 0, trs, at, 10);
    }

    @Test
    void recipesAreEqualByValueWithMeshesAndMaterialsByIdentity() {
        Mesh mesh = triangleMesh();
        StaticBatchBuild.Recipe one = recipe(mesh, RED, 2f, 1f);
        StaticBatchBuild.Recipe same = recipe(mesh, RED, 2f, 1f);
        assertEquals(one, same);
        assertEquals(one.hashCode(), same.hashCode());
        assertNotEquals(one, recipe(triangleMesh(), RED, 2f, 1f), "an equal mesh that is another object");
        assertNotEquals(one, recipe(mesh, RED_AGAIN, 2f, 1f), "an equal material that is another object");
        assertNotEquals(one, recipe(mesh, RED, Math.nextUp(2f), 1f), "a part standing a hair elsewhere");
        assertNotEquals(one, recipe(mesh, RED, 2f, 2f), "drawn at another scale");
    }

    @Test
    void keysAreEqualByTheCustomDataValuesAndTheMaterialObject() {
        StaticBatchKey a = StaticBatchKey.of(
                RED,
                List.of(),
                true,
                LightSampling.POINT,
                new float[] {1, 2},
                ThirdPersonRender.DRAW,
                FirstPersonRender.HIDE,
                new BoundsSettings());
        StaticBatchKey b = StaticBatchKey.of(
                RED,
                List.of(),
                true,
                LightSampling.POINT,
                new float[] {1, 2},
                ThirdPersonRender.DRAW,
                FirstPersonRender.HIDE,
                new BoundsSettings());
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, a.withSampling(LightSampling.PER_VERTEX));
        assertNotEquals(a, key(RED_AGAIN, LightSampling.POINT));
        BoundsSettings far = new BoundsSettings();
        far.maxDrawDistance = 32f;
        assertNotEquals(
                key(RED, LightSampling.POINT),
                StaticBatchKey.of(
                        RED,
                        List.of(),
                        true,
                        LightSampling.POINT,
                        null,
                        ThirdPersonRender.DRAW,
                        FirstPersonRender.HIDE,
                        far));
    }

    @Test
    void eachPartIsCarriedIntoTheRootSpaceThroughEveryObjectAboveIt() {
        StaticBatchBuild.Result made = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, 1f));
        assertEquals(1, made.blocks().size());
        float[] p = made.blocks().get(0).mesh().submesh(0).positions();
        // the first part where its parent is: its +x vertex at (1, 1, 5)
        assertEquals(1f, p[3], 1e-6f);
        assertEquals(1f, p[4], 1e-6f);
        assertEquals(5f, p[5], 1e-6f);
        // the second two over and turned a quarter about y: its +x vertex at (2, 1, 4)
        assertEquals(2f, p[9 + 3], 1e-6f);
        assertEquals(1f, p[9 + 4], 1e-6f);
        assertEquals(4f, p[9 + 5], 1e-6f);
    }

    @Test
    void autoLightingIsWorkedOutForEachPartAtItsOwnSizeWhereItIsDrawn() {
        StaticBatchBuild.Result small = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, 1f));
        assertEquals(LightSampling.POINT, small.keys()[0].sampling());
        // a one-block part drawn eight times its size is lit where each vertex is, as drawn alone
        StaticBatchBuild.Result large = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, LightSampling.AUTO_SIZE));
        assertEquals(LightSampling.PER_VERTEX, large.keys()[0].sampling());
    }

    @Test
    void aTreeScaledAcrossTheAutoSizeIsMergedAgain() {
        StaticBatchBuild.Result small = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, 1f));
        assertTrue(small.lightsAlikeAt(1f));
        assertTrue(small.lightsAlikeAt(LightSampling.AUTO_SIZE * 0.9f));
        assertFalse(small.lightsAlikeAt(LightSampling.AUTO_SIZE));
        StaticBatchBuild.Result large = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, LightSampling.AUTO_SIZE));
        assertTrue(large.lightsAlikeAt(LightSampling.AUTO_SIZE));
        assertTrue(large.lightsAlikeAt(LightSampling.AUTO_SIZE * 4f));
        assertFalse(large.lightsAlikeAt(1f));
    }
}
