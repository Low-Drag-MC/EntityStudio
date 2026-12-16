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
    private static StaticBatchBuild.Recipe recipe(Mesh mesh, Material material, float secondX, boolean perVertex) {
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
                new boolean[] {perVertex, perVertex});
    }

    private static void put(float[] trs, int object, Vector3f p, Quaternionf r, Vector3f s) {
        int at = object * 10;
        float[] values = {p.x, p.y, p.z, r.x, r.y, r.z, r.w, s.x, s.y, s.z};
        System.arraycopy(values, 0, trs, at, 10);
    }

    @Test
    void recipesAreEqualByValueWithMeshesAndMaterialsByIdentity() {
        Mesh mesh = triangleMesh();
        StaticBatchBuild.Recipe one = recipe(mesh, RED, 2f, false);
        StaticBatchBuild.Recipe same = recipe(mesh, RED, 2f, false);
        assertEquals(one, same);
        assertEquals(one.hashCode(), same.hashCode());
        assertNotEquals(one, recipe(triangleMesh(), RED, 2f, false), "an equal mesh that is another object");
        assertNotEquals(one, recipe(mesh, RED_AGAIN, 2f, false), "an equal material that is another object");
        assertNotEquals(one, recipe(mesh, RED, Math.nextUp(2f), false), "a part standing a hair elsewhere");
        assertNotEquals(one, recipe(mesh, RED, 2f, true), "its parts lit otherwise where it is drawn");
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
        BoundsSettings always = new BoundsSettings();
        always.neverCulled = true;
        assertNotEquals(key(RED, LightSampling.POINT), keyBounded(always));
        BoundsSettings unreachedFar = new BoundsSettings();
        unreachedFar.neverDistanceCull = true;
        unreachedFar.maxDrawDistance = 32f;
        BoundsSettings unreached = new BoundsSettings();
        unreached.neverDistanceCull = true;
        assertEquals(keyBounded(unreached), keyBounded(unreachedFar), "a far limit never reached splits nothing");
    }

    private static StaticBatchKey keyBounded(BoundsSettings bounds) {
        return StaticBatchKey.of(
                RED,
                List.of(),
                true,
                LightSampling.POINT,
                null,
                ThirdPersonRender.DRAW,
                FirstPersonRender.HIDE,
                bounds);
    }

    @Test
    void eachPartIsCarriedIntoTheRootSpaceThroughEveryObjectAboveIt() {
        StaticBatchBuild.Result made = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, false));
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
    void autoLightingIsMergedAsTheRecipeDecidedIt() {
        StaticBatchBuild.Result point = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, false));
        assertEquals(LightSampling.POINT, point.keys()[0].sampling());
        StaticBatchBuild.Result perVertex = StaticBatchBuild.make(recipe(triangleMesh(), RED, 2f, true));
        assertEquals(LightSampling.PER_VERTEX, perVertex.keys()[0].sampling());
    }

    /**
     * A part is decided as {@code MeshDrawing.lightFor} decides it drawn alone, under any host: scaled unevenly, turned,
     * and with the part turned under a parent scaled unevenly (sheared).
     */
    @Test
    void autoLightingIsDecidedForEachPartAsItIsDrawnAlone() {
        // a root, a parent scaled unevenly, and under it a part turned within it
        int[] parents = {-1, 0, 1};
        float[] trs = new float[3 * 10];
        put(trs, 1, new Vector3f(2, 0, 0), new Quaternionf().rotateX(0.3f), new Vector3f(1.5f, 0.5f, 1f));
        put(trs, 2, new Vector3f(0, 1, 0), new Quaternionf().rotateZ(0.7f), new Vector3f(1f, 2f, 1f));
        float[] linear = StaticBatchBuild.linearToRoot(parents, trs);
        Matrix4f toRoot = new Matrix4f()
                .translationRotateScale(2, 0, 0, 0, 0, 0, 1, 1, 1, 1)
                .rotateX(0.3f)
                .scale(1.5f, 0.5f, 1f)
                .translate(0, 1, 0)
                .rotateZ(0.7f)
                .scale(1f, 2f, 1f);
        Vector3f size = new Vector3f(3f, 1f, 0.5f);
        float[] columns = new float[9];
        for (int j = 0; j < 3; j++) {
            for (int k = 0; k < 3; k++) {
                columns[j * 3 + k] = linear[2 * 9 + j * 3 + k] * size.get(j);
            }
        }
        float[] gram = new float[6];
        Vector3f scale = new Vector3f();
        int perVertex = 0, point = 0;
        for (float s = 0.5f; s <= 6f; s += 0.05f) {
            Matrix4f host =
                    new Matrix4f().rotateY(1.1f).scale(s, s * 0.35f, s * 1.2f).rotateZ(-0.4f);
            StaticBatchBuild.gram(host, gram);
            new Matrix4f(host).mul(toRoot).getScale(scale);
            float alone = Math.max(size.x * scale.x, Math.max(size.y * scale.y, size.z * scale.z));
            if (Math.abs(alone - LightSampling.AUTO_SIZE) < 1e-3f) {
                continue;
            }
            boolean expected = LightSampling.AUTO.perVertex(alone);
            assertEquals(expected, StaticBatchBuild.perVertexUnder(columns, 0, gram), "host scale " + s);
            if (expected) {
                perVertex++;
            } else {
                point++;
            }
        }
        assertTrue(perVertex > 0 && point > 0, "the scales tried cross the Auto size");
    }

    @Test
    void theHostIsMeasuredTheSameHoweverItTurns() {
        float[] still = new float[6], turned = new float[6];
        StaticBatchBuild.gram(new Matrix4f().scale(1f, 4f, 0.5f), still);
        StaticBatchBuild.gram(new Matrix4f().rotateXYZ(0.4f, 1.2f, -2f).scale(1f, 4f, 0.5f), turned);
        for (int i = 0; i < still.length; i++) {
            assertEquals(still[i], turned[i], 1e-5f);
        }
        // the root scaled (1, 4, 1) and a part three long along x: four at most, so lit at one place alone
        float[] columns = {3, 0, 0, 0, 1, 0, 0, 0, 1};
        StaticBatchBuild.gram(new Matrix4f().scale(1f, 4f, 1f), still);
        assertFalse(StaticBatchBuild.perVertexUnder(columns, 0, still));
    }
}
