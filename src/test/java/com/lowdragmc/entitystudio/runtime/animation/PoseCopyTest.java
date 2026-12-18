package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PhysBodyOp;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link PoseCopy}: the body as it is drawn this frame, frozen, in a frame of the caller's choosing (doc 95). Each
 * expected vertex is worked out here from the sheet's own bind position, the bone's matrix and its inverse bind, not
 * through the skinner the copy uses.
 */
class PoseCopyTest {

    private static final float DT = 1 / 60f;
    private static final int ROOT = 0;
    private static final int BODY = 1;
    private static final int HEAD = 2;
    private static final Matrix4f[] INVERSE_BINDS = {
        new Matrix4f(), new Matrix4f().translation(0, -1, 0), new Matrix4f().translation(0, -2, 0)
    };
    /** Which joint carries each sheet: the body sheet, then the head sheet. */
    private static final int[] SHEET_JOINT = {BODY, HEAD};

    private record Rig(
            ESObject root,
            ESObject[] bones,
            ESObject drawn,
            SkinnedMeshRendererComponent mesh,
            AnimationComponent source) {

        /** Animated a couple of frames, then bent by hand so the pose is nothing like the bind pose. */
        Rig posed() {
            for (int i = 0; i < 2; i++) {
                source.updateFrame(DT);
                source.evaluateFrame();
                source.afterFrame(DT);
            }
            bones[BODY].transform().localRotation(new Quaternionf().rotateZ(0.6f));
            bones[HEAD].transform().localRotation(new Quaternionf().rotateX(-0.9f));
            root.transform().localPosition(new Vector3f(2, 0, -1));
            return this;
        }

        Matrix4f[] drawnBones() {
            Matrix4f[] live = mesh.boneMatrices(false);
            assertNotNull(live, "the mesh is bound");
            Matrix4f[] out = new Matrix4f[live.length];
            for (int i = 0; i < live.length; i++) {
                out[i] = new Matrix4f(live[i]);
            }
            return out;
        }
    }

    @Test
    void theCopyIsTheBodyAsDrawnLaidOutInTheFrameAskedFor() {
        Rig rig = rig(false).posed();
        Matrix4f toTarget = new Matrix4f().translation(3, -2, 5).rotateY(0.7f).scale(2f);

        PoseCopy copy = PoseCopy.of(rig.bones()[HEAD], toTarget);

        assertEquals(8, copy.vertexCount(), "both sheets, four corners each");
        assertEquals(12, copy.indices().length, "two triangles a sheet");
        Matrix4f[] bones = rig.drawnBones();
        assertEquals(1, copy.parts().size());
        PoseCopy.Part part = copy.parts().get(0);
        assertEquals(rig.mesh(), part.renderer());
        for (int i = 0; i < bones.length; i++) {
            assertTrue(part.bones()[i].equals(bones[i], 1e-6f), "bone " + i + " as drawn");
        }
        assertVertices(copy, rig, toTarget, bones, 0, 0, 1);
        SubMesh body = rig.mesh().mesh().submesh(0);
        Vector3f bindPose =
                toTarget.transformPosition(new Vector3f(body.positions()[0], body.positions()[1], body.positions()[2]));
        assertTrue(
                at(copy, 0).distance(bindPose) > 0.1f,
                "control: the pose is not the bind pose, so a copy of the bind pose would not pass");
        float[] uvs = new float[8];
        System.arraycopy(copy.uvs(), 0, uvs, 0, 8);
        assertArrayEquals(body.uv0(), uvs, "the mesh's own texture coordinates");
    }

    @Test
    void theCopyStaysWhereItWasWhenTheBodyMovesOn() {
        Rig rig = rig(false).posed();
        PoseCopy copy = PoseCopy.of(rig.root(), new Matrix4f());
        float[] then = copy.positions().clone();
        Matrix4f headThen = new Matrix4f(copy.parts().get(0).bones()[HEAD]);

        rig.bones()[BODY].transform().localRotation(new Quaternionf().rotateZ(-1.2f));
        rig.root().transform().localPosition(new Vector3f(-4, 1, 0));

        assertFalse(rig.drawnBones()[HEAD].equals(headThen, 1e-4f), "control: the body did move");
        assertArrayEquals(then, copy.positions(), "the copy did not");
        assertTrue(copy.parts().get(0).bones()[HEAD].equals(headThen, 0f), "nor the bones it was posed with");
    }

    @Test
    void onlyWhatTheBodyDrawsInThirdPersonIsCopied() {
        Rig rig = rig(false).posed();
        Matrix4f none = new Matrix4f();

        rig.mesh().showSection(1, false);
        PoseCopy bodyOnly = PoseCopy.of(rig.root(), none);
        assertEquals(4, bodyOnly.vertexCount(), "a hidden section is left out");
        assertVertices(bodyOnly, rig, none, rig.drawnBones(), 0, 0, 1);
        rig.mesh().showSection(1, true);

        rig.mesh().showMaterialSection(0, false);
        PoseCopy headOnly = PoseCopy.of(rig.root(), none);
        assertEquals(4, headOnly.vertexCount(), "a hidden material slot is left out");
        assertVertices(headOnly, rig, none, rig.drawnBones(), 0, 1, 2);
        rig.mesh().showAllMaterialSections();

        rig.drawn().setVisible(false);
        assertTrue(PoseCopy.of(rig.root(), none).isEmpty(), "an invisible object draws nothing");
        rig.drawn().setVisible(true);

        rig.drawn().setEnabled(false);
        assertTrue(PoseCopy.of(rig.root(), none).isEmpty(), "nor does a disabled one");
        rig.drawn().setEnabled(true);

        rig.mesh().setEnabled(false);
        assertTrue(PoseCopy.of(rig.root(), none).isEmpty(), "nor a disabled renderer");
        rig.mesh().setEnabled(true);

        rig.mesh().perspectiveSettings().thirdPerson = ThirdPersonRender.HIDE;
        assertTrue(PoseCopy.of(rig.root(), none).isEmpty(), "nor one only seen from inside the body");
        rig.mesh().perspectiveSettings().thirdPerson = ThirdPersonRender.DRAW;

        assertEquals(8, PoseCopy.of(rig.root(), none).vertexCount(), "control: all shown again, all copied");
    }

    @Test
    void aBoneHiddenByNameIsCopiedCollapsedAsItIsDrawn() {
        Rig rig = rig(false).posed();
        rig.mesh().hideBoneByName("Head", PhysBodyOp.NONE);

        PoseCopy copy = PoseCopy.of(rig.root(), new Matrix4f());

        Vector3f head = rig.mesh().boneMatrices()[HEAD].getTranslation(new Vector3f());
        for (int v = 4; v < 8; v++) {
            assertTrue(at(copy, v).distance(head) < 1e-4f, "head corner " + v + " shrunk to the head: " + at(copy, v));
        }
        assertVertices(copy, rig, new Matrix4f(), rig.drawnBones(), 0, 0, 1);
    }

    @Test
    void aMirroringFrameKeepsTheFrontInFront() {
        Rig rig = rig(false).posed();
        PoseCopy plain = PoseCopy.of(rig.root(), new Matrix4f());
        PoseCopy mirrored = PoseCopy.of(rig.root(), new Matrix4f().scale(-1, 1, 1));

        for (PoseCopy copy : new PoseCopy[] {plain, mirrored}) {
            int[] indices = copy.indices();
            for (int i = 0; i < indices.length; i += 3) {
                Vector3f a = at(copy, indices[i]);
                Vector3f face = at(copy, indices[i + 1])
                        .sub(a)
                        .cross(at(copy, indices[i + 2]).sub(a))
                        .normalize();
                Vector3f normal = new Vector3f(
                        copy.normals()[indices[i] * 3],
                        copy.normals()[indices[i] * 3 + 1],
                        copy.normals()[indices[i] * 3 + 2]);
                assertTrue(
                        face.dot(normal) > 0.99f,
                        (copy == plain ? "plain" : "mirrored") + " triangle " + i / 3 + " faces its normal: " + face
                                + " vs " + normal);
            }
        }
        assertFalse(
                Arrays.equals(plain.indices(), mirrored.indices()),
                "the mirrored copy's corners are swapped (the same order would face away)");
    }

    @Test
    void aMorphTargetIsCopiedAtItsWeight() {
        Rig rig = rig(true).posed();
        PoseCopy unmorphed = PoseCopy.of(rig.root(), new Matrix4f());
        rig.mesh().setMorphWeight("puff", 0.5f);

        PoseCopy copy = PoseCopy.of(rig.root(), new Matrix4f());

        Matrix4f skin = new Matrix4f(rig.drawnBones()[BODY]).mul(INVERSE_BINDS[BODY]);
        SubMesh body = rig.mesh().mesh().submesh(0);
        Vector3f expected = skin.transformPosition(
                new Vector3f(body.positions()[0], body.positions()[1], body.positions()[2] + 0.5f * 0.8f));
        assertTrue(at(copy, 0).distance(expected) < 1e-4f, "vertex 0 pushed half way: " + at(copy, 0));
        assertTrue(at(unmorphed, 0).distance(expected) > 0.3f, "control: without the weight it is not");
        assertTrue(at(copy, 1).distance(at(unmorphed, 1)) < 1e-5f, "a vertex the target does not move stays");
    }

    @Test
    void aPoseFromElsewhereStandsInForTheJointsItKnows() {
        Rig rig = rig(false).posed();
        Matrix4f[] live = rig.drawnBones();
        Matrix4f elsewhere = new Matrix4f().translation(5, 2, 0).rotateY(1f);
        BoneLocator then = (bone, dest) -> {
            if (!bone.equals("Head")) {
                return false;
            }
            dest.set(elsewhere);
            return true;
        };

        PoseCopy copy = PoseCopy.of(rig.root(), new Matrix4f(), then);

        Matrix4f[] expected = {live[ROOT], live[BODY], elsewhere};
        assertVertices(copy, rig, new Matrix4f(), expected, 0, 0, 1);
        assertVertices(copy, rig, new Matrix4f(), expected, 4, 1, 2);
        assertTrue(
                at(copy, 4).distance(at(PoseCopy.of(rig.root(), new Matrix4f()), 4)) > 1f,
                "control: the live head is somewhere else");
    }

    @Test
    void aTreeWithNoSkinnedMeshCopiesNothing() {
        ESObject root = new ESObject("Bare");
        PrefabInstance.in(ESAssets.builder().build()).adopt(root);
        root.addChild(new ESObject("child"));

        PoseCopy copy = PoseCopy.of(root, new Matrix4f());

        assertTrue(copy.isEmpty());
        assertEquals(0, copy.vertexCount());
        assertTrue(copy.parts().isEmpty());
    }

    // ---- expected values, worked out without the skinner ----

    private static void assertVertices(
            PoseCopy copy, Rig rig, Matrix4f toTarget, Matrix4f[] bones, int from, int sheet, int joint) {
        assertEquals(SHEET_JOINT[sheet], joint);
        SubMesh submesh = rig.mesh().mesh().submesh(sheet);
        Matrix4f skin = new Matrix4f(toTarget).mul(bones[joint]).mul(INVERSE_BINDS[joint]);
        for (int v = 0; v < submesh.vertexCount(); v++) {
            Vector3f expected = skinned(rig, toTarget, bones, sheet, v);
            Vector3f actual = at(copy, from + v);
            assertTrue(
                    actual.distance(expected) < 1e-4f,
                    "sheet " + sheet + " vertex " + v + ": " + actual + " expected " + expected);
            Vector3f normal = skin.transformDirection(new Vector3f(
                            submesh.normals()[v * 3], submesh.normals()[v * 3 + 1], submesh.normals()[v * 3 + 2]))
                    .normalize();
            int at = (from + v) * 3;
            Vector3f copied = new Vector3f(copy.normals()[at], copy.normals()[at + 1], copy.normals()[at + 2]);
            assertTrue(copied.distance(normal) < 1e-4f, "sheet " + sheet + " normal " + v + ": " + copied);
        }
    }

    private static Vector3f skinned(Rig rig, Matrix4f toTarget, Matrix4f[] bones, int sheet, int v) {
        SubMesh submesh = rig.mesh().mesh().submesh(sheet);
        int joint = SHEET_JOINT[sheet];
        return new Matrix4f(toTarget)
                .mul(bones[joint])
                .mul(INVERSE_BINDS[joint])
                .transformPosition(new Vector3f(
                        submesh.positions()[v * 3], submesh.positions()[v * 3 + 1], submesh.positions()[v * 3 + 2]));
    }

    private static Vector3f at(PoseCopy copy, int vertex) {
        float[] p = copy.positions();
        return new Vector3f(p[vertex * 3], p[vertex * 3 + 1], p[vertex * 3 + 2]);
    }

    /**
     * Root, Body a block up, Head a block above that; a sheet on the body in slot 0, one on the head in slot 1 (the
     * rig of {@code HiddenBonesTest}). With {@code morph}, the body sheet has a target pushing its first corner 0.8
     * along z.
     */
    private static Rig rig(boolean morph) {
        Skeleton skeleton = new Skeleton(
                new Joint[] {new Joint("Root", -1), new Joint("Body", ROOT), new Joint("Head", BODY)}, bind());
        Matrix4f place = new Matrix4f().translation(0, 1, 0.2f);
        SubMesh body = GridSheet.build(0, 2, 2, 0.5f, 0.5f, place, BODY);
        if (morph) {
            body = new SubMesh(
                    body.materialSlot(),
                    body.positions(),
                    body.normals(),
                    body.uv0(),
                    body.colors(),
                    body.joints(),
                    body.weights(),
                    body.indices(),
                    new MorphTarget[] {new MorphTarget("puff", new int[] {0}, new float[] {0, 0, 0.8f}, null)});
        }
        SubMesh head = GridSheet.build(1, 2, 2, 0.5f, 0.5f, new Matrix4f(place).translate(0, 1, 0), HEAD);
        Mesh mesh =
                new Mesh("sheets", new String[] {"Root", "Body", "Head"}, INVERSE_BINDS, new SubMesh[] {body, head});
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
        AnimationComponent source = root.addComponent(new AnimationComponent());
        source.setRootBone(bones[ROOT]);
        source.setBones(bones);
        source.setSkeletonRef("skeleton");
        return new Rig(root, bones, drawn, renderer, source);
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
