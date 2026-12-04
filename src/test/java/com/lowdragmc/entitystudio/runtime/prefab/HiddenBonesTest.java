package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Hide Bone By Name and Show Material Section on a skinned mesh (doc 76 §10.7): a hidden bone takes those below it to
 * its point in the drawing only, the last call wins, a name the rig does not have does nothing; a mesh whose rig follows
 * another's pose shows what the leader's meshes hide and ignores its own calls.
 */
class HiddenBonesTest {

    private static final float DT = 1 / 60f;
    private static final int ROOT = 0;
    private static final int BODY = 1;
    private static final int HEAD = 2;

    private record Rig(ESObject root, PoseSourceComponent source, SkinnedMeshRendererComponent mesh) {

        void frames(int count) {
            for (int i = 0; i < count; i++) {
                source.updateFrame(DT);
                source.evaluateFrame();
                source.afterFrame(DT);
            }
        }

        Matrix4f[] posed() {
            return copy(mesh.boneMatrices());
        }

        Matrix4f[] drawn() {
            return copy(mesh.boneMatrices(false));
        }
    }

    @Test
    void aHiddenBoneTakesThoseBelowItToItsPointInTheDrawingOnly() {
        Rig rig = rig(new AnimationComponent());
        rig.frames(2);
        Matrix4f[] posed = rig.posed();

        rig.mesh().hideBoneByName("Body", PhysBodyOp.NONE);
        Matrix4f[] drawn = rig.drawn();
        assertTrue(drawn[ROOT].equals(posed[ROOT], 1e-6f), "the root is drawn as posed");
        Vector3f body = posed[BODY].getTranslation(new Vector3f());
        for (int joint : new int[] {BODY, HEAD}) {
            assertCollapsedAt(drawn[joint], body, "joint " + joint);
        }
        assertTrue(same(posed, rig.posed()), "hits, bounds and cloth still see the pose");
        assertTrue(rig.mesh().isBoneHiddenByName("Body"), "hidden");
        assertTrue(rig.mesh().isBoneHiddenByName("Head"), "and the head with it");
        assertFalse(rig.mesh().isBoneHiddenByName("Root"));
        assertFalse(rig.mesh().isBoneHiddenByName("Nowhere"), "a bone the rig does not have is not hidden");

        rig.mesh().unHideBoneByName("Body");
        assertTrue(same(posed, rig.drawn()), "shown again, all drawn as posed");
        assertFalse(rig.mesh().isBoneHiddenByName("Head"));
    }

    @Test
    void theLastCallWinsAndABoneUnderAHiddenOneStaysHidden() {
        Rig rig = rig(new AnimationComponent());
        rig.frames(2);
        Matrix4f[] posed = rig.posed();

        rig.mesh().hideBoneByName("Body", PhysBodyOp.NONE);
        rig.mesh().hideBoneByName("Body", PhysBodyOp.NONE);
        rig.mesh().unHideBoneByName("Body");
        assertTrue(same(posed, rig.drawn()), "no count: one show undoes two hides");

        rig.mesh().hideBoneByName("Body", PhysBodyOp.NONE);
        rig.mesh().hideBoneByName("Head", PhysBodyOp.NONE);
        rig.mesh().unHideBoneByName("Head");
        assertTrue(rig.mesh().isBoneHiddenByName("Head"), "the head stays hidden under the hidden body");
        assertCollapsedAt(rig.drawn()[HEAD], posed[BODY].getTranslation(new Vector3f()), "the head");
        rig.mesh().unHideBoneByName("Body");
        assertTrue(same(posed, rig.drawn()), "the body shown, the head with it");
    }

    @Test
    void aNameTheRigDoesNotHaveDoesNothing() {
        Rig rig = rig(new AnimationComponent());
        rig.frames(2);
        Matrix4f[] posed = rig.posed();
        // the tree's root is named, but it is above the rig
        rig.mesh().hideBoneByName(rig.root().name(), PhysBodyOp.NONE);
        rig.mesh().hideBoneByName("Nowhere", PhysBodyOp.TERM);
        assertTrue(same(posed, rig.drawn()));
        assertFalse(rig.mesh().isBoneHiddenByName(rig.root().name()));
    }

    @Test
    void aMeshFollowingAnotherRigShowsWhatTheLeadersMeshesHide() {
        Rig leader = rig(new AnimationComponent());
        FollowPoseComponent follow = new FollowPoseComponent();
        Rig follower = rig(follow);
        follow.setLeaderPoseComponent(leader.source());
        leader.frames(2);
        follower.frames(2);
        Matrix4f[] posed = follower.posed();

        follower.mesh().hideBoneByName("Body", PhysBodyOp.NONE);
        assertTrue(same(posed, follower.drawn()), "its own hide does nothing while it follows");
        assertFalse(follower.mesh().isBoneHiddenByName("Body"));

        leader.mesh().hideBoneByName("Head", PhysBodyOp.NONE);
        assertTrue(follower.mesh().isBoneHiddenByName("Head"), "the leader's mesh hid its head");
        Matrix4f[] drawn = follower.drawn();
        assertTrue(drawn[BODY].equals(posed[BODY], 1e-6f), "and nothing else");
        assertCollapsedAt(drawn[HEAD], posed[HEAD].getTranslation(new Vector3f()), "the follower's head");

        leader.mesh().unHideBoneByName("Head");
        assertTrue(same(posed, follower.drawn()), "shown on the leader, shown here");

        follow.setLeaderPoseComponent(null);
        follower.frames(1);
        assertTrue(same(posed, follower.drawn()), "following nothing, it shows its own: it hid nothing");
        follower.mesh().hideBoneByName("Body", PhysBodyOp.NONE);
        assertTrue(follower.mesh().isBoneHiddenByName("Head"), "and now its own hide holds");
    }

    @Test
    void aMaterialSlotIsShownOrHiddenWholeAndOutOfRangeIsAlwaysShown() {
        SkinnedMeshRendererComponent mesh = rig(new AnimationComponent()).mesh();
        assertTrue(mesh.isMaterialSectionShown(0) && mesh.isMaterialSectionShown(1), "all shown as it comes");
        mesh.showMaterialSection(1, false);
        assertFalse(mesh.isMaterialSectionShown(1));
        assertTrue(mesh.isMaterialSectionShown(0));
        mesh.showMaterialSection(Long.SIZE, false);
        mesh.showMaterialSection(-1, false);
        assertTrue(mesh.isMaterialSectionShown(Long.SIZE) && mesh.isMaterialSectionShown(-1));
        mesh.showMaterialSection(0, false);
        mesh.showAllMaterialSections();
        assertTrue(mesh.isMaterialSectionShown(0) && mesh.isMaterialSectionShown(1), "Show All shows both");
        mesh.showMaterialSection(1, false);
        mesh.showMaterialSection(1, true);
        assertTrue(mesh.isMaterialSectionShown(1));
    }

    private static void assertCollapsedAt(Matrix4f drawn, Vector3f at, String what) {
        Vector3f scale = drawn.getScale(new Vector3f());
        assertTrue(scale.x < 1e-3f && scale.y < 1e-3f && scale.z < 1e-3f, what + " shrunk: " + scale);
        Vector3f where = drawn.getTranslation(new Vector3f());
        assertTrue(where.distance(at) < 1e-5f, what + " at " + at + ": " + where);
    }

    private static boolean same(Matrix4f[] a, Matrix4f[] b) {
        assertEquals(a.length, b.length);
        for (int i = 0; i < a.length; i++) {
            if (!a[i].equals(b[i], 1e-6f)) {
                return false;
            }
        }
        return true;
    }

    private static Matrix4f[] copy(Matrix4f[] matrices) {
        assertNotNull(matrices, "the mesh is bound");
        Matrix4f[] out = new Matrix4f[matrices.length];
        for (int i = 0; i < matrices.length; i++) {
            out[i] = new Matrix4f(matrices[i]);
        }
        return out;
    }

    /** Root, Body a block up, Head a block above that; a sheet on the body in slot 0, one on the head in slot 1. */
    private static Rig rig(PoseSourceComponent source) {
        Skeleton skeleton = new Skeleton(
                new Joint[] {new Joint("Root", -1), new Joint("Body", ROOT), new Joint("Head", BODY)}, bind());
        Matrix4f place = new Matrix4f().translation(0, 1, 0.2f);
        SubMesh body = GridSheet.build(0, 2, 2, 0.5f, 0.5f, place, BODY);
        SubMesh head = GridSheet.build(1, 2, 2, 0.5f, 0.5f, new Matrix4f(place).translate(0, 1, 0), HEAD);
        Mesh mesh = new Mesh(
                "sheets",
                new String[] {"Root", "Body", "Head"},
                new Matrix4f[] {
                    new Matrix4f(), new Matrix4f().translation(0, -1, 0), new Matrix4f().translation(0, -2, 0)
                },
                new SubMesh[] {body, head});
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "skeleton", skeleton)
                .put(ESAssetKinds.MESH, "sheets", mesh)
                .build();
        ESObject root = new ESObject("Tree");
        PrefabInstance.in(library).adopt(root);
        ESObject[] bones = {new ESObject("Root"), new ESObject("Body"), new ESObject("Head")};
        root.addChild(bones[ROOT]);
        bones[ROOT].addChild(bones[BODY]);
        bones[BODY].addChild(bones[HEAD]);
        bones[BODY].transform().localPosition(new Vector3f(0, 1, 0));
        bones[HEAD].transform().localPosition(new Vector3f(0, 1, 0));
        ESObject drawn = new ESObject("drawn");
        root.addChild(drawn);
        SkinnedMeshRendererComponent renderer = drawn.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName("sheets");
        renderer.setRootBone(bones[ROOT]);
        renderer.setBones(bones);
        root.addComponent(source);
        source.setRootBone(bones[ROOT]);
        source.setBones(bones);
        if (source instanceof AnimationComponent animation) {
            animation.setSkeletonRef("skeleton");
        } else if (source instanceof FollowPoseComponent follow) {
            follow.setSkeletonRef("skeleton");
        }
        return new Rig(root, source, renderer);
    }

    private static LocalPose bind() {
        LocalPose bind = new LocalPose(3);
        for (int i = 0; i < 3; i++) {
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        bind.setTranslation(BODY, 0f, 1f, 0f);
        bind.setTranslation(HEAD, 0f, 1f, 0f);
        return bind;
    }
}
