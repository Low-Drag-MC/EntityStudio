package com.lowdragmc.entitystudio.gui.editor.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.client.prefab.DrawnLevels;
import com.lowdragmc.entitystudio.client.prefab.EditorHidden;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabGroup;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.HashSet;
import java.util.Set;
import java.util.function.ToLongFunction;
import net.minecraft.resources.ResourceLocation;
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
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(null, null));
    }

    @Test
    void aBodyWithNoRendererCostsNothing() {
        ESObject root = tree("Root");
        child(root, "Hips");
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(root, null));
    }

    @Test
    void everySubmeshOfEveryRendererCounts() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2), submesh(1, 6, 3))));
        child(root, "Hat").addComponent(new Renderer(mesh(submesh(0, 3, 1))));
        PreviewStats.Counts counts = PreviewStats.of(root, null);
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
        PreviewStats.Counts counts = PreviewStats.of(root, null);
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
        assertEquals(4, PreviewStats.of(root, null).triangles(), "both of them while it is shown");
        cloak.setEnabled(false);
        PreviewStats.Counts counts = PreviewStats.of(root, null);
        assertEquals(0, counts.triangles(), "the hood went with the cloak");
        assertEquals(0, counts.meshes());
    }

    @Test
    void aSwitchedOffRendererDrawsNothing() {
        ESObject root = tree("Root");
        Renderer renderer = new Renderer(mesh(submesh(0, 4, 2)));
        root.addComponent(renderer);
        assertEquals(2, PreviewStats.of(root, null).triangles());
        renderer.setEnabled(false);
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(root, null));
    }

    /**
     * A renderer resolves its mesh lazily, so the first frames after a preview is built have
     * renderers with nothing to draw yet. They are not meshes until they are.
     */
    @Test
    void aRendererWhoseMeshHasNotResolvedIsNotCounted() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(null));
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(root, null));
    }

    /** An object set hidden is not drawn, and neither is anything under it, though both still run. */
    @Test
    void aHiddenObjectTakesItsChildrenWithIt() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        ESObject cloak = child(root, "Cloak");
        cloak.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        child(cloak, "Hood").addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        cloak.setVisible(false);
        PreviewStats.Counts counts = PreviewStats.of(root, null);
        assertEquals(2, counts.triangles(), "the root's only");
        assertEquals(1, counts.meshes());
    }

    /** What the editor's eye hides for the session, likewise, with a count that moves as it changes. */
    private static final class Eye implements EditorHidden {
        private final Set<ESObject> hidden = new HashSet<>();
        private int version;

        void hide(ESObject object, boolean hide) {
            if (hide ? hidden.add(object) : hidden.remove(object)) {
                version++;
            }
        }

        @Override
        public boolean test(ESObject object) {
            return hidden.contains(object);
        }

        @Override
        public int version() {
            return version;
        }
    }

    /**
     * An object the editor's eye hides is not drawn either, with what is under it; and changing what the eye hides is
     * counted at once, though the tree stands still: the eye is not part of what a still tree is found as.
     */
    @Test
    void anObjectTheEyeHidesTakesItsChildrenWithIt() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        ESObject cloak = child(root, "Cloak");
        cloak.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        child(cloak, "Hood").addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        Eye eye = new Eye();
        eye.hide(cloak, true);
        assertEquals(2, PreviewStats.of(root, eye).triangles(), "the root's only");

        PreviewStats.Kept kept = new PreviewStats.Kept(null);
        ToLongFunction<ESObject> still = each -> 7;
        long t = 1_000_000_000L;
        assertEquals(2, kept.get(root, t, still, eye).triangles());
        eye.hide(cloak, false);
        assertEquals(6, kept.get(root, t + 1, still, eye).triangles(), "shown again: counted at once");
        root.components().getFirst().setEnabled(false);
        assertEquals(
                6, kept.get(root, t + 2, still, eye).triangles(), "and held after: a renderer switched off unseen");
    }

    private static final ToLongFunction<ESObject> MOVING = each -> PreviewStats.Kept.NOT_STILL;

    /**
     * Not counted every frame: held while the tree is the same one in the same shape, counted again when it is
     * another, when its shape changes, and a quarter of a second on for what changes without the shape.
     */
    @Test
    void heldCountsAreCountedAgainWhenTheyMayBeStale() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        PreviewStats.Kept kept = new PreviewStats.Kept(null);
        long t = 1_000_000_000L;
        long quarter = PreviewStats.Kept.RECOUNT_NANOS;

        assertEquals(2, kept.get(root, t, MOVING, null).triangles());
        child(root, "Hat").addComponent(new Renderer(mesh(submesh(0, 3, 1))));
        assertEquals(3, kept.get(root, t + 1_000_000L, MOVING, null).triangles(), "an object added counts at once");

        root.components().getFirst().setEnabled(false);
        assertEquals(
                3,
                kept.get(root, t + 2_000_000L, MOVING, null).triangles(),
                "a switch leaves the shape alone: held until the quarter second is up");
        assertEquals(1, kept.get(root, t + 1_000_000L + quarter, MOVING, null).triangles(), "and counted again then");

        ESObject other = tree("Other");
        assertEquals(
                PreviewStats.Counts.NONE,
                kept.get(other, t + 1_000_001L + quarter, MOVING, null),
                "another tree is counted at once");
        assertEquals(PreviewStats.Counts.NONE, kept.get(null, t, MOVING, null), "and so is none");
        root.components().getFirst().setEnabled(true);
        assertEquals(
                3,
                kept.get(root, t + 1_000_002L + quarter, MOVING, null).triangles(),
                "a tree after another is counted");
    }

    /**
     * Found still by a view under the number it was counted at, a tree is held for as long as it stays so; found
     * under another, it is counted again as one that moved is.
     */
    @Test
    void aTreeFoundStillIsHeldForAsLongAsItIs() {
        ESObject root = tree("Root");
        Renderer renderer = new Renderer(mesh(submesh(0, 4, 2)));
        root.addComponent(renderer);
        PreviewStats.Kept kept = new PreviewStats.Kept(null);
        long[] found = {7};
        ToLongFunction<ESObject> still = each -> found[0];
        long t = 1_000_000_000L;
        long quarter = PreviewStats.Kept.RECOUNT_NANOS;

        assertEquals(2, kept.get(root, t, still, null).triangles());
        // a view would have found the tree otherwise; this is to see that nothing counted it
        renderer.setEnabled(false);
        assertEquals(2, kept.get(root, t + 10 * quarter, still, null).triangles(), "held however long");

        found[0] = 8;
        assertEquals(0, kept.get(root, t + 10 * quarter, still, null).triangles(), "another number: counted");
        renderer.setEnabled(true);
        found[0] = 9;
        assertEquals(
                0,
                kept.get(root, t + 10 * quarter + 1_000_000L, still, null).triangles(),
                "within the quarter second: held");
        assertEquals(2, kept.get(root, t + 11 * quarter, still, null).triangles(), "and counted again after it");

        child(root, "Hat").addComponent(new Renderer(mesh(submesh(0, 3, 1))));
        assertEquals(
                3, kept.get(root, t + 11 * quarter + 1, still, null).triangles(), "a shape changed is counted at once");
    }

    /**
     * The triangles are those of the level the view draws, counted again within the quarter second when it draws
     * another: moving the camera away leaves the tree itself still.
     */
    @Test
    void theLevelDrawnIsWhatIsCounted() {
        ESObject root = tree("Root");
        MeshLod coarser = new MeshLod(new int[][] {new int[3 * 3]}, 0.1f);
        Renderer renderer = new Renderer(mesh(submesh(0, 12, 8)).withLods(coarser));
        root.addComponent(renderer);
        Renderer plain = new Renderer(mesh(submesh(0, 4, 2)));
        root.addComponent(plain);
        DrawnLevels levels = new DrawnLevels();
        PreviewStats.Kept kept = new PreviewStats.Kept(levels);
        ToLongFunction<ESObject> still = each -> 7;
        long t = 1_000_000_000L;
        long quarter = PreviewStats.Kept.RECOUNT_NANOS;

        assertEquals(10, kept.get(root, t, still, null).triangles(), "not drawn yet: the meshes themselves");
        levels.drew(renderer, 1);
        assertEquals(10, kept.get(root, t + 1, still, null).triangles(), "not on every frame of a camera on its way");
        assertEquals(5, kept.get(root, t + quarter, still, null).triangles(), "3 + 2");
        assertEquals(1 + 4, kept.get(root, t + quarter, still, null).vertices(), "those its triangles are over");
        int version = levels.version();
        levels.drew(renderer, 1);
        levels.drew(plain, 0);
        assertEquals(version, levels.version(), "drawn as before: nothing to count again");
        levels.drew(renderer, 0);
        assertEquals(10, kept.get(root, t + 2 * quarter, still, null).triangles(), "near again");

        levels.drew(plain, 1);
        assertEquals(
                10,
                kept.get(root, t + 3 * quarter, still, null).triangles(),
                "a mesh put in its place has no such level");
        assertEquals(10, PreviewStats.of(root, null).triangles());
    }

    /** Each tree of a group is held on its own: one found still is not counted again for another that moved. */
    @Test
    void eachTreeOfAGroupIsHeldOnItsOwn() {
        ESObject body = tree("Body");
        body.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        ESObject hat = tree("Hat");
        Renderer worn = new Renderer(mesh(submesh(0, 3, 1)));
        hat.addComponent(worn);
        PrefabGroup group = new PrefabGroup();
        ResourceLocation prefab = ResourceLocation.fromNamespaceAndPath("estest", "worn");
        group.join(new ESMount("main", prefab, ESMountFlags.CONTROL), body.tree());
        group.join(new ESMount("hat", prefab, ESMountFlags.NONE), hat.tree());
        PreviewStats.Kept kept = new PreviewStats.Kept(null);
        ToLongFunction<ESObject> bodyStill = each -> each == body ? 5 : PreviewStats.Kept.NOT_STILL;
        long t = 1_000_000_000L;
        long quarter = PreviewStats.Kept.RECOUNT_NANOS;

        assertEquals(3, kept.get(body, t, bodyStill, null).triangles(), "both trees");
        body.components().getFirst().setEnabled(false);
        worn.setEnabled(false);
        assertEquals(
                2,
                kept.get(body, t + quarter, bodyStill, null).triangles(),
                "the moving tree counted again, the still one held");
        assertEquals(PreviewStats.Counts.NONE, PreviewStats.of(body, null), "where a fresh count of both is nothing");
    }

    /** A rig whose skeleton is decided here rather than resolved from a library. */
    static final class Rig extends AnimationComponent {
        @Nullable
        Skeleton skeleton;

        Rig(int joints) {
            skeleton = skeleton(joints);
        }

        @Override
        @Nullable
        public Skeleton poseSkeleton() {
            return skeleton;
        }
    }

    private static Skeleton skeleton(int count) {
        Joint[] joints = new Joint[count];
        for (int i = 0; i < count; i++) {
            joints[i] = new Joint("j" + i, i - 1);
        }
        LocalPose bind = new LocalPose(count);
        bind.identity();
        return new Skeleton(joints, bind);
    }

    /**
     * Bones are asked every frame and read off the rigs as they are now; the rigs are found again only when the tree
     * is another or its shape changed.
     */
    @Test
    void bonesAreReadOffTheRigsAsTheyAreNow() {
        ESObject root = tree("Root");
        PreviewStats.Rigs rigs = new PreviewStats.Rigs();
        assertEquals(0, rigs.bones(null));
        assertEquals(0, rigs.bones(root));

        Rig body = child(root, "Armature").addComponent(new Rig(4));
        assertEquals(4, rigs.bones(root), "a rig added is found");
        child(root, "Tail").addComponent(new Rig(3));
        assertEquals(7, rigs.bones(root), "each rig evaluated on its own");

        body.skeleton = skeleton(6);
        assertEquals(9, rigs.bones(root), "a skeleton resolved again is read as it is now");
        body.setEnabled(false);
        assertEquals(3, rigs.bones(root), "a switched-off rig poses nothing");

        ESObject other = tree("Other");
        other.addComponent(new Rig(2));
        assertEquals(2, rigs.bones(other), "another tree's rigs");
    }

    /** Bones come from the rig the pose is evaluated for, which is not a fact about the tree. */
    @Test
    void bonesAreAddedByWhoeverKnowsTheRig() {
        ESObject root = tree("Root");
        root.addComponent(new Renderer(mesh(submesh(0, 4, 2))));
        PreviewStats.Counts counts = PreviewStats.of(root, null).withBones(41);
        assertEquals(41, counts.bones());
        assertEquals(2, counts.triangles(), "and nothing else moved");
        assertEquals(4, counts.vertices());
        assertEquals(1, counts.meshes());
    }
}
