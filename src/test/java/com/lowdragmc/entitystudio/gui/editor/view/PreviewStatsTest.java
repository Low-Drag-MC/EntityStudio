package com.lowdragmc.entitystudio.gui.editor.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * What the viewport's Display Info readout counts — Persona's Mesh Info over one of these preview
 * trees.
 *
 * <p>The question every one of these asks is "does the number agree with what is on screen": a
 * readout that counts a hidden body, or misses a second mesh, is worse than no readout, because an
 * author turns it on precisely to find out why a viewport is slow.
 *
 * <p>The renderers are stand-ins that hand back a mesh instead of resolving one from the asset
 * library — that resolution is {@code MeshRendererBase}'s and is tested where it lives. Everything
 * else here is the real thing: real objects, a real tree, the real enabled/active rules.
 */
class PreviewStatsTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** A renderer whose mesh is decided here rather than resolved from a library. */
    static final class Renderer extends MeshRendererBase {
        @Nullable
        private final Mesh fixed;

        Renderer(@Nullable Mesh fixed) {
            this.fixed = fixed;
        }

        @Override
        @Nullable
        public Mesh mesh() {
            return fixed;
        }

        @Override
        public String type() {
            return "test:renderer";
        }
    }

    /** {@code triangles} triangles over {@code vertices} vertices, in one material slot. */
    private static SubMesh submesh(int slot, int vertices, int triangles) {
        return new SubMesh(
                slot,
                new float[vertices * 3],
                new float[vertices * 3],
                new float[vertices * 2],
                null,
                null,
                null,
                new int[triangles * 3]);
    }

    private static Mesh mesh(SubMesh... submeshes) {
        return new Mesh("test", new String[0], new Matrix4f[0], submeshes);
    }

    /** An object in a tree — the state a preview's objects are actually in. */
    private static ESObject tree(String name) {
        ESObject root = new ESObject(name);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);
        return root;
    }

    private static ESObject child(ESObject parent, String name) {
        ESObject object = new ESObject(name);
        parent.addChild(object);
        return object;
    }

    @Test
    void nothingOpenIsAllZeroes() {
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(null));
    }

    @Test
    void aBodyWithNoRendererCostsNothing() {
        ESObject root = tree("Root");
        child(root, "Hips");
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(root));
    }

    @Test
    void everySubmeshOfEveryRendererCounts() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2), submesh(1, 6, 3))));
        child(root, "Hat").addComponent(new Renderer(mesh(submesh(0, 3, 1))));
        PreviewStats.Counts counts = PreviewStats.of(root);
        assertEquals(6, counts.triangles(), "2 + 3 + 1");
        assertEquals(13, counts.vertices(), "4 + 6 + 3");
        assertEquals(2, counts.meshes(), "two renderers, three submeshes");
    }

    /**
     * Drawn triangles, not unique ones — the GPU draws a shared mesh once per renderer, and the
     * question this readout answers is what the frame costs.
     */
    @Test
    void aMeshUsedTwiceCountsTwice() {
        Mesh shared = mesh(submesh(0, 4, 2));
        ESObject root = tree("Root");
        child(root, "Left").addComponent(new Renderer(shared));
        child(root, "Right").addComponent(new Renderer(shared));
        PreviewStats.Counts counts = PreviewStats.of(root);
        assertEquals(4, counts.triangles());
        assertEquals(8, counts.vertices());
        assertEquals(2, counts.meshes());
    }

    /** An object switched off draws nothing — and neither does anything under it. */
    @Test
    void aDisabledObjectTakesItsChildrenWithIt() {
        ESObject root = tree("Root");
        ESObject cloak = child(root, "Cloak");
        cloak.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        child(cloak, "Hood").addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        assertEquals(4, PreviewStats.of(root).triangles(), "both of them while it is shown");
        cloak.setEnabled(false);
        PreviewStats.Counts counts = PreviewStats.of(root);
        assertEquals(0, counts.triangles(), "the hood went with the cloak");
        assertEquals(0, counts.meshes());
    }

    @Test
    void aSwitchedOffRendererDrawsNothing() {
        ESObject root = tree("Root");
        Renderer renderer = new Renderer(mesh(submesh(0, 4, 2)));
        root.addComponent(renderer);
        assertEquals(2, PreviewStats.of(root).triangles());
        renderer.setEnabled(false);
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(root));
    }

    /**
     * A renderer resolves its mesh lazily, so the first frames after a preview is built have
     * renderers with nothing to draw yet. They are not meshes until they are.
     */
    @Test
    void aRendererWhoseMeshHasNotResolvedIsNotCounted() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(null));
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(root));
    }

    /**
     * The readout is not counted every frame: held while the tree is the same one in the same shape, counted again
     * when it is another, when its shape changes, and a quarter of a second on for what changes without the shape.
     */
    @Test
    void heldCountsAreCountedAgainWhenTheyMayBeStale() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        PreviewStats.Kept kept = new PreviewStats.Kept();
        int[] counted = {0};
        Function<ESObject, Supplier<PreviewStats.Counts>> count = of -> () -> {
            counted[0]++;
            return PreviewStats.of(of);
        };
        long t = 1_000_000_000L;

        assertEquals(2, kept.get(root, t, count.apply(root)).triangles());
        assertEquals(1, counted[0], "the first asking counts");
        assertEquals(2, kept.get(root, t + 1_000_000L, count.apply(root)).triangles());
        assertEquals(1, counted[0], "the same tree in the same shape a frame later is not counted again");

        child(root, "Hat").addComponent(new Renderer(mesh(submesh(0, 3, 1))));
        assertEquals(3, kept.get(root, t + 2_000_000L, count.apply(root)).triangles(), "an object added counts");
        assertEquals(2, counted[0]);

        root.components().getFirst().setEnabled(false);
        assertEquals(
                3,
                kept.get(root, t + 3_000_000L, count.apply(root)).triangles(),
                "a switch leaves the shape alone: held until the quarter second is up");
        assertEquals(
                1,
                kept.get(root, t + 2_000_000L + PreviewStats.Kept.RECOUNT_NANOS, count.apply(root))
                        .triangles(),
                "and counted again then");
        assertEquals(3, counted[0]);

        ESObject other = tree("Other");
        assertEquals(
                PreviewStats.Counts.NONE,
                kept.get(other, t + 2_000_001L + PreviewStats.Kept.RECOUNT_NANOS, count.apply(other)),
                "another tree is counted at once");
        assertEquals(PreviewStats.Counts.NONE, kept.get(null, t, count.apply(null)), "and so is none");
        assertEquals(5, counted[0]);
        kept.get(null, t + 1_000_000L, count.apply(null));
        assertEquals(5, counted[0], "none again is held");
        assertEquals(1, kept.get(root, t + 2_000_000L, count.apply(root)).triangles(), "a tree after none is counted");
        assertEquals(6, counted[0]);
    }

    /** Bones come from the rig the pose is evaluated for, which is not a fact about the tree. */
    @Test
    void bonesAreAddedByWhoeverKnowsTheRig() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        PreviewStats.Counts counts = PreviewStats.of(root).withBones(41);
        assertEquals(41, counts.bones());
        assertEquals(2, counts.triangles(), "and nothing else moved");
        assertEquals(4, counts.vertices());
        assertEquals(1, counts.meshes());
    }
}
