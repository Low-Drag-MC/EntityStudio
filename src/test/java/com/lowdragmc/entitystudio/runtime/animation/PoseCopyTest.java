package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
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
import org.joml.Matrix3f;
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
    /** What the renderer is told to draw, as any side can tell. */
    private static final PoseCopy.Sections SHOWN = PoseCopy.Sections.SHOWN;

    private record Rig(
            ESObject root,
            ESObject[] bones,
            ESObject drawn,
            SkinnedMeshRendererComponent mesh,
            AnimationComponent source) {

        /** Animated a couple of frames, then bent by hand so the pose is nothing like the bind pose. */
        Rig posed() {
            frames(2);
            bones[BODY].transform().localRotation(new Quaternionf().rotateZ(0.6f));
            bones[HEAD].transform().localRotation(new Quaternionf().rotateX(-0.9f));
            root.transform().localPosition(new Vector3f(2, 0, -1));
            return this;
        }

        void frames(int count) {
            for (int i = 0; i < count; i++) {
                source.updateFrame(DT);
                source.evaluateFrame();
                source.afterFrame(DT);
            }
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
        Rig rig = rig(false, false).posed();
        Matrix4f toTarget = new Matrix4f().translation(3, -2, 5).rotateY(0.7f).scale(2f);

        PoseCopy copy = PoseCopy.of(rig.bones()[HEAD], toTarget);

        assertEquals(8, copy.vertexCount(), "both sheets, four corners each");
        assertEquals(12, copy.indices().length, "two triangles a sheet");
        Matrix4f[] bones = rig.drawnBones();
        assertVertices(copy, rig, toTarget, bones, 0, 0, 1);
        assertVertices(copy, rig, toTarget, bones, 4, 1, 2);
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
        Rig rig = rig(false, false).posed();
        PoseCopy copy = PoseCopy.of(rig.root(), new Matrix4f());
        float[] then = copy.positions().clone();
        Matrix4f headThen = rig.drawnBones()[HEAD];

        rig.bones()[BODY].transform().localRotation(new Quaternionf().rotateZ(-1.2f));
        rig.root().transform().localPosition(new Vector3f(-4, 1, 0));

        assertFalse(rig.drawnBones()[HEAD].equals(headThen, 1e-4f), "control: the body did move");
        assertArrayEquals(then, copy.positions(), "the copy did not");
    }

    @Test
    void onlyWhatTheBodyDrawsInThirdPersonIsCopied() {
        Rig rig = rig(false, false).posed();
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
        assertEquals(
                4,
                PoseCopy.of(rig.root(), null, (renderer, mesh, s) -> s == 1).vertexCount(),
                "the sections the caller says are drawn, and only those");
    }

    @Test
    void theStandInAClothIsSimulatedOnIsNotCopied() {
        StandIn rig = standInRig();
        assertEquals(1, rig.renderer().hiddenClothSubmesh(rig.mesh()), "the drawing leaves the stand-in out");

        PoseCopy copy = PoseCopy.of(rig.root(), new Matrix4f());

        int drawn = rig.mesh().submesh(0).vertexCount();
        int standIn = rig.mesh().submesh(1).vertexCount();
        assertEquals(drawn, copy.vertexCount(), "only the part the cloth is drawn on");
        PoseCopy.Sections shownOnly = (renderer, mesh, s) -> renderer.isSectionShown(s)
                && renderer.isMaterialSectionShown(mesh.submesh(s).materialSlot());
        assertEquals(
                drawn + standIn,
                PoseCopy.of(rig.root(), null, shownOnly).vertexCount(),
                "control: the stand-in is shown as a section, so going by that alone would copy it");
    }

    @Test
    void aSectionWithNoWeightsIsCopiedWhereItIsDrawn() {
        Rig rig = rig(false, true).posed();
        Matrix4f toTarget = new Matrix4f().translation(1, 2, 3).rotateX(0.4f);

        PoseCopy copy = PoseCopy.of(rig.root(), toTarget);

        assertEquals(12, copy.vertexCount(), "both sheets and the unweighted one");
        assertVertices(copy, rig, toTarget, rig.drawnBones(), 0, 0, 1);
        assertVertices(copy, rig, toTarget, rig.drawnBones(), 4, 1, 2);
        SubMesh rigid = rig.mesh().mesh().submesh(2);
        assertFalse(rigid.isSkinned());
        for (int v = 0; v < rigid.vertexCount(); v++) {
            Vector3f expected = toTarget.transformPosition(
                    new Vector3f(rigid.positions()[v * 3], rigid.positions()[v * 3 + 1], rigid.positions()[v * 3 + 2]));
            assertTrue(
                    at(copy, 8 + v).distance(expected) < 1e-4f,
                    "unweighted corner " + v + " where the mesh has it, in the tree's space: " + at(copy, 8 + v));
        }
        Vector3f byRoot = new Matrix4f(toTarget)
                .mul(rig.drawnBones()[ROOT])
                .transformPosition(new Vector3f(rigid.positions()[0], rigid.positions()[1], rigid.positions()[2]));
        assertTrue(at(copy, 8).distance(byRoot) > 1f, "control: not moved by the root bone, which has moved");
    }

    @Test
    void aBoneHiddenByNameIsCopiedCollapsedAsItIsDrawn() {
        Rig rig = rig(false, false).posed();
        rig.mesh().hideBoneByName("Head", PhysBodyOp.NONE);

        PoseCopy copy = PoseCopy.of(rig.root(), new Matrix4f());

        Vector3f head = rig.mesh().boneMatrices()[HEAD].getTranslation(new Vector3f());
        for (int v = 4; v < 8; v++) {
            assertTrue(at(copy, v).distance(head) < 1e-4f, "head corner " + v + " shrunk to the head: " + at(copy, v));
        }
        assertVertices(copy, rig, new Matrix4f(), rig.drawnBones(), 0, 0, 1);
    }

    @Test
    void aBoneHiddenByNameIsCollapsedWhereAPoseFromElsewhereHasIt() {
        Rig rig = rig(false, false).posed();
        rig.mesh().hideBoneByName("Head", PhysBodyOp.NONE);
        Matrix4f elsewhere = new Matrix4f().translation(5, 2, 0).rotateY(1f);
        BoneLocator then = (bone, dest) -> {
            if (!bone.equals("Head")) {
                return false;
            }
            dest.set(elsewhere);
            return true;
        };

        PoseCopy copy = PoseCopy.of(rig.root(), then, SHOWN).in(new Matrix4f());

        Vector3f there = elsewhere.getTranslation(new Vector3f());
        Vector3f live = rig.mesh().boneMatrices()[HEAD].getTranslation(new Vector3f());
        assertTrue(live.distance(there) > 1f, "control: the head hidden where it stands now is somewhere else");
        for (int v = 4; v < 8; v++) {
            assertTrue(
                    at(copy, v).distance(there) < 1e-4f,
                    "head corner " + v + " shrunk to the head where that pose has it: " + at(copy, v));
        }
        assertVertices(copy, rig, new Matrix4f(), rig.drawnBones(), 0, 0, 1);
    }

    @Test
    void theFrontStaysInFrontHoweverTheFrameAndItsDrawerMirror() {
        Rig rig = rig(false, false).posed();
        Matrix4f none = new Matrix4f();
        Matrix4f mirror = new Matrix4f().scale(-1, 1, 1);
        PoseCopy pose = PoseCopy.of(rig.root(), null, SHOWN);

        PoseCopy plain = pose.in(none, none);
        PoseCopy intoAMirror = pose.in(mirror, none);
        PoseCopy drawnByAMirror = pose.in(none, mirror);
        PoseCopy mirroredTwice = pose.in(mirror, mirror);

        assertFacesOut(plain, none, "plain");
        assertFacesOut(intoAMirror, none, "laid out mirrored, drawn as it is");
        assertFacesOut(drawnByAMirror, mirror, "laid out as it is, drawn mirrored");
        assertFacesOut(mirroredTwice, mirror, "mirrored, then mirrored back by its drawer");
        assertArrayEquals(plain.indices(), mirroredTwice.indices(), "two mirrors are none: corners as they were");
        assertFalse(
                Arrays.equals(plain.indices(), drawnByAMirror.indices()),
                "control: a drawer that mirrors alone has the corners swapped, as the same order would face away");
    }

    @Test
    void aMorphTargetIsCopiedAtItsWeight() {
        Rig rig = rig(true, false).posed();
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
        Rig rig = rig(false, false).posed();
        Matrix4f[] live = rig.drawnBones();
        Matrix4f elsewhere = new Matrix4f().translation(5, 2, 0).rotateY(1f);
        BoneLocator then = (bone, dest) -> {
            if (!bone.equals("Head")) {
                return false;
            }
            dest.set(elsewhere);
            return true;
        };

        PoseCopy copy = PoseCopy.of(rig.root(), then, SHOWN).in(new Matrix4f());

        Matrix4f[] expected = {live[ROOT], live[BODY], elsewhere};
        assertVertices(copy, rig, new Matrix4f(), expected, 0, 0, 1);
        assertVertices(copy, rig, new Matrix4f(), expected, 4, 1, 2);
        assertTrue(
                at(copy, 4).distance(at(PoseCopy.of(rig.root(), new Matrix4f()), 4)) > 1f,
                "control: the live head is somewhere else");
    }

    @Test
    void aLocatorsAnswersInTheLevelAreTakenIntoTheTreesSpace() {
        Rig rig = rig(false, false).posed();
        Matrix4f[] live = rig.drawnBones();
        Matrix4f inTree = new Matrix4f().translation(1, 3, 0).rotateZ(0.5f);
        // the tree stands far out and turned; the level's answer is the tree's matrix carried out there
        Matrix4f treeToLevelFromZero =
                new Matrix4f().translation(1000, 64, -300).rotateY(0.8f);
        Vector3f origin = new Vector3f(998, 60, -297);
        Matrix4f treeToLevel =
                new Matrix4f().translation(-origin.x, -origin.y, -origin.z).mul(treeToLevelFromZero);
        BoneLocator level = (bone, dest) -> {
            if (!bone.equals("Head")) {
                return false;
            }
            dest.set(treeToLevelFromZero).mul(inTree);
            return true;
        };

        PoseCopy copy = PoseCopy.of(
                        rig.root(), PoseCopy.inTree(level, treeToLevel, 1f, origin.x, origin.y, origin.z), SHOWN)
                .in(new Matrix4f());

        Matrix4f[] expected = {live[ROOT], live[BODY], inTree};
        assertVertices(copy, rig, new Matrix4f(), expected, 4, 1, 2);
        PoseCopy taken = PoseCopy.of(rig.root(), level, SHOWN).in(new Matrix4f());
        assertTrue(
                at(taken, 4).distance(at(copy, 4)) > 100f,
                "control: the level's answer taken for the tree's is far off");
    }

    @Test
    void aTreeWithNoSkinnedMeshCopiesNothing() {
        ESObject root = new ESObject("Bare");
        PrefabInstance.in(ESAssets.builder().build()).adopt(root);
        root.addChild(new ESObject("child"));

        PoseCopy copy = PoseCopy.of(root, new Matrix4f());

        assertTrue(copy.isEmpty());
        assertEquals(0, copy.vertexCount());
        assertEquals(0, copy.positions().length);
    }

    // ---- expected values, worked out without the skinner ----

    private static void assertVertices(
            PoseCopy copy, Rig rig, Matrix4f toTarget, Matrix4f[] bones, int from, int sheet, int joint) {
        assertEquals(SHEET_JOINT[sheet], joint);
        SubMesh submesh = rig.mesh().mesh().submesh(sheet);
        Matrix4f skin = new Matrix4f(toTarget).mul(bones[joint]).mul(INVERSE_BINDS[joint]);
        for (int v = 0; v < submesh.vertexCount(); v++) {
            Vector3f expected = skin.transformPosition(new Vector3f(
                    submesh.positions()[v * 3], submesh.positions()[v * 3 + 1], submesh.positions()[v * 3 + 2]));
            Vector3f actual = at(copy, from + v);
            assertTrue(
                    actual.distance(expected) < 1e-4f,
                    "sheet " + sheet + " vertex " + v + ": " + actual + " expected " + expected);
            Vector3f normal = skin.normal(new Matrix3f())
                    .transform(new Vector3f(
                            submesh.normals()[v * 3], submesh.normals()[v * 3 + 1], submesh.normals()[v * 3 + 2]))
                    .normalize();
            int at = (from + v) * 3;
            Vector3f copied = new Vector3f(copy.normals()[at], copy.normals()[at + 1], copy.normals()[at + 2]);
            assertTrue(copied.distance(normal) < 1e-4f, "sheet " + sheet + " normal " + v + ": " + copied);
        }
    }

    /** Every triangle, put in the world by {@code drawnBy}, has its counter-clockwise front where its normal points. */
    private static void assertFacesOut(PoseCopy copy, Matrix4f drawnBy, String what) {
        Matrix3f normals = drawnBy.normal(new Matrix3f());
        int[] indices = copy.indices();
        for (int i = 0; i < indices.length; i += 3) {
            Vector3f a = drawnBy.transformPosition(at(copy, indices[i]));
            Vector3f face = drawnBy.transformPosition(at(copy, indices[i + 1]))
                    .sub(a)
                    .cross(drawnBy.transformPosition(at(copy, indices[i + 2])).sub(a))
                    .normalize();
            int n = indices[i] * 3;
            Vector3f normal = normals.transform(
                            new Vector3f(copy.normals()[n], copy.normals()[n + 1], copy.normals()[n + 2]))
                    .normalize();
            assertTrue(
                    face.dot(normal) > 0.99f,
                    what + ": triangle " + i / 3 + " faces its normal: " + face + " vs " + normal);
        }
    }

    private static Vector3f at(PoseCopy copy, int vertex) {
        float[] p = copy.positions();
        return new Vector3f(p[vertex * 3], p[vertex * 3 + 1], p[vertex * 3 + 2]);
    }

    /**
     * Root, Body a block up, Head a block above that; a sheet on the body in slot 0, one on the head in slot 1 (the
     * rig of {@code HiddenBonesTest}). With {@code morph}, the body sheet has a target pushing its first corner 0.8
     * along z. With {@code rigid}, a third sheet in slot 2 with no weights, beside the body.
     */
    private static Rig rig(boolean morph, boolean rigid) {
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
        SubMesh[] sheets = rigid
                ? new SubMesh[] {
                    body, head, GridSheet.build(2, 2, 2, 0.5f, 0.5f, new Matrix4f(place).translate(1, 0, 0), -1)
                }
                : new SubMesh[] {body, head};
        Mesh mesh = new Mesh("sheets", new String[] {"Root", "Body", "Head"}, INVERSE_BINDS, sheets);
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

    // ---- a cloth drawn on one part of its mesh and simulated on another (the rig of ClothStandInTest)

    private record StandIn(ESObject root, SkinnedMeshRendererComponent renderer, Mesh mesh) {}

    /** A fine sheet drawn (part 0) over a coarse one the cloth is simulated on (part 1), held still, posed. */
    private static StandIn standInRig() {
        Skeleton skeleton = new Skeleton(new Joint[] {new Joint("Root", -1), new Joint("Body", 0)}, standInBind());
        Matrix4f place = new Matrix4f().translation(0, 1, 0.2f).rotateX((float) Math.toRadians(-90));
        SubMesh fine = GridSheet.build(0, 9, 11, 0.5f, 0.6f, place, 1);
        SubMesh coarse = GridSheet.build(0, 5, 6, 0.5f, 0.6f, place, 1);
        Mesh mesh = new Mesh(
                "stand_in",
                new String[] {"Root", "Body"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -1, 0)},
                new SubMesh[] {fine, coarse});
        ClothAsset cloth = ClothAsset.create("stand_in", mesh, 0, 1);
        assertTrue(cloth.hideSimMesh, "a stand-in is hidden as it comes");
        float[] pinned = cloth.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < pinned.length; i++) {
            pinned[i] = i < 5 ? 0 : 1;
        }
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "skeleton", skeleton)
                .put(ESAssetKinds.MESH, "stand_in", mesh)
                .put(ESAssetKinds.CLOTH, "stand_in_cloth", cloth)
                .build();
        ESObject root = new ESObject("Root");
        PrefabInstance.in(library).adopt(root);
        ESObject[] bones = {new ESObject("Root"), new ESObject("Body")};
        root.addChild(bones[0]);
        bones[0].addChild(bones[1]);
        bones[1].transform().localPosition(new Vector3f(0, 1, 0));
        ESObject drawn = new ESObject("drawn");
        root.addChild(drawn);
        SkinnedMeshRendererComponent renderer = drawn.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName("stand_in");
        renderer.setBones(bones);
        renderer.setDisableClothSimulation(true);
        renderer.setCloth("stand_in_cloth");
        AnimationComponent source = root.addComponent(new AnimationComponent());
        source.setSkeletonRef("skeleton");
        for (int i = 0; i < 3; i++) {
            source.updateFrame(DT);
            source.evaluateFrame();
            source.afterFrame(DT);
        }
        return new StandIn(root, renderer, mesh);
    }

    private static LocalPose standInBind() {
        LocalPose bind = new LocalPose(2);
        for (int i = 0; i < 2; i++) {
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        bind.setTranslation(1, 0f, 1f, 0f);
        return bind;
    }
}
