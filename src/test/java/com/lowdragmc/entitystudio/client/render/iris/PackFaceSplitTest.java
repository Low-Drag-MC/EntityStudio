package com.lowdragmc.entitystudio.client.render.iris;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshEdgeSplit;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/** Which cut a mesh is drawn with under a shader pack's shadows (doc 37 §9), and how the cuts are kept. */
class PackFaceSplitTest {

    private static Matrix4f scaled(float scale) {
        return new Matrix4f().scale(scale);
    }

    /** A palette over {@code bones.length} joints with identity inverse binds, posed at {@code bones}. */
    private static SkinPalette palette(Matrix4f... bones) {
        String[] names = new String[bones.length];
        Matrix4f[] inverseBind = new Matrix4f[bones.length];
        for (int i = 0; i < bones.length; i++) {
            names[i] = "j" + i;
            inverseBind[i] = new Matrix4f();
        }
        SubMesh triangle = new SubMesh(
                0, new float[] {0, 0, 0, 1, 0, 0, 0, 0, 1}, new float[9], new float[6], null, null, null, new int[] {
                    0, 2, 1
                });
        SkinPalette palette = new SkinPalette(new Mesh("skinned", names, inverseBind, new SubMesh[] {triangle}));
        palette.update(bones);
        return palette;
    }

    @Test
    void aMeshDrawnAtItsOwnSizeIsCutAtTheSetting() {
        assertEquals(0, PackFaceSplit.step(new Matrix4f(), null));
        assertEquals(0, PackFaceSplit.step(new Matrix4f().translate(1e5f, -60f, 3e4f), null), "where it is: no matter");
    }

    @Test
    void eachDoublingIsOneStepFiner() {
        // 1.25 x 2^k is the top of step k, so a mesh between two steps comes out at most 1.25 x the setting
        assertEquals(-1, PackFaceSplit.step(scaled(0.6f), null));
        assertEquals(0, PackFaceSplit.step(scaled(1.2f), null));
        assertEquals(1, PackFaceSplit.step(scaled(2f), null));
        assertEquals(1, PackFaceSplit.step(scaled(2.4f), null));
        assertEquals(2, PackFaceSplit.step(scaled(2.6f), null));
        assertEquals(3, PackFaceSplit.step(scaled(8f), null));
    }

    @Test
    void aStretchedMeshIsCutForItsLongestAxis() {
        assertEquals(2, PackFaceSplit.step(new Matrix4f().scale(1f, 4f, 0.5f), null));
        assertEquals(3, PackFaceSplit.step(new Matrix4f().scale(6f, 0.25f, 8f), null));
    }

    @Test
    void aScaleAnAuthorTypesLandsOnOneStepWhicheverWayTheMeshIsTurned() {
        // the steps' edges sit just off 1.25 x 2^k: at the edge itself, the rounding of a turned pose would put the
        // shadow pass and the level, which build the pose apart, on different cuts and re-cut every frame
        float[] scales = {0.625f, 1.25f, 2.5f, 5f, 10f, 20f};
        int[] steps = {-1, 0, 1, 2, 3, 4};
        Random random = new Random(37);
        for (int s = 0; s < scales.length; s++) {
            for (int i = 0; i < 2000; i++) {
                Quaternionf turn = new Quaternionf()
                        .rotateXYZ(random.nextFloat() * 7f, random.nextFloat() * 7f, random.nextFloat() * 7f);
                Matrix4f pose = new Matrix4f()
                        .translate(random.nextFloat() * 1000f, random.nextFloat() * 300f, random.nextFloat() * 1000f)
                        .rotate(turn)
                        .scale(scales[s]);
                assertEquals(steps[s], PackFaceSplit.step(pose, null), "scale " + scales[s] + " turned " + turn);
            }
        }
    }

    @Test
    void aSkinnedMeshTakesItsBonesScale() {
        // a skinned mesh is posed at its tree's root, so its object's scale is in the palette, not the pose
        assertEquals(2, PackFaceSplit.step(new Matrix4f(), palette(scaled(3f))));
        assertEquals(3, PackFaceSplit.step(scaled(2f), palette(scaled(3f))), "the pose's scale times the bones'");
        // a rig modelled in centimetres: its bones scale it by a hundredth, so its faces in its own units are cut
        // longer
        assertEquals(-6, PackFaceSplit.step(new Matrix4f(), palette(scaled(0.01f))));
    }

    @Test
    void theLargestBoneDecides() {
        SkinPalette mixed = palette(scaled(1f), new Matrix4f().rotateY(1f).scale(4f), scaled(0.5f));
        assertEquals(2, PackFaceSplit.step(new Matrix4f(), mixed));
    }

    @Test
    void theStepsStopAtTheirEnds() {
        assertEquals(PackFaceSplit.MIN_STEP, PackFaceSplit.step(scaled(1e-4f), null));
        assertEquals(PackFaceSplit.MIN_STEP, PackFaceSplit.step(new Matrix4f(), palette(scaled(1e-3f))));
        assertEquals(PackFaceSplit.MAX_STEP, PackFaceSplit.step(scaled(5000f), null));
    }

    @Test
    void aPoseWithNoSizeOrNoNumberIsLeftAtTheSetting() {
        assertEquals(0, PackFaceSplit.step(scaled(0f), null));
        assertEquals(0, PackFaceSplit.step(scaled(Float.NaN), null));
        assertEquals(0, PackFaceSplit.step(scaled(Float.POSITIVE_INFINITY), null));
        assertEquals(0, PackFaceSplit.step(new Matrix4f(), palette(scaled(0f))));
    }

    private static Mesh quad(float side) {
        float[] positions = {0, 0, 0, side, 0, 0, side, 0, side, 0, 0, side};
        float[] normals = {0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0};
        SubMesh submesh =
                new SubMesh(0, positions, normals, new float[8], null, null, null, new int[] {0, 2, 1, 0, 3, 2});
        return new Mesh("quad", new String[0], new Matrix4f[0], new SubMesh[] {submesh});
    }

    @Test
    void eachStepIsCutOnceAndKept() {
        Mesh mesh = quad(8f);
        PackFaceSplit.Steps steps = new PackFaceSplit.Steps(0);
        int before = PackFaceSplit.cutsMade();
        Mesh atSetting = steps.get(mesh, 0, 0, 2f);
        Mesh finer = steps.get(mesh, 0, 1, 2f);
        assertNotSame(mesh, atSetting);
        assertTrue(MeshEdgeSplit.longestEdge(atSetting) <= 2f);
        assertTrue(MeshEdgeSplit.longestEdge(finer) <= 1f);
        assertSame(atSetting, steps.get(mesh, 0, 0, 2f));
        assertSame(finer, steps.get(mesh, 0, 1, 2f));
        assertEquals(before + 2, PackFaceSplit.cutsMade());
    }

    @Test
    void eachLevelIsCutOnItsOwn() {
        Mesh mesh = quad(8f).withLods(new MeshLod(new int[][] {{0, 2, 1}}, 0.5f));
        PackFaceSplit.Steps steps = new PackFaceSplit.Steps(1);
        Mesh whole = steps.get(mesh, 0, 0, 2f), half = steps.get(mesh, 1, 0, 2f);
        assertEquals(MeshEdgeSplit.triangleCount(whole) / 2, MeshEdgeSplit.triangleCount(half));
        assertEquals(0, half.lodCount(), "that level alone");
        assertSame(half, steps.get(mesh, 1, 0, 2f));
        assertSame(whole, steps.get(mesh, 0, 0, 2f));

        Mesh small = quad(1f).withLods(new MeshLod(new int[][] {{0, 2, 1}}, 0.5f));
        assertSame(small, new PackFaceSplit.Steps(1).get(small, 1, 0, 2f), "nothing to cut: drawn at the level of it");
    }

    @Test
    void aMeshWithNoLongFaceAtAStepIsDrawnAsItIs() {
        Mesh mesh = quad(1f);
        PackFaceSplit.Steps steps = new PackFaceSplit.Steps(0);
        int before = PackFaceSplit.cutsMade();
        assertSame(mesh, steps.get(mesh, 0, 0, 2f));
        assertSame(mesh, steps.get(mesh, 0, 0, 2f));
        assertEquals(before + 1, PackFaceSplit.cutsMade(), "found nothing to cut once, and kept that");
    }

    @Test
    void aCutPastTheLimitTakesTheNextCoarserStep() {
        // at 2 this needs about 4 million triangles, at 4 about one million
        Mesh mesh = quad(1500f);
        PackFaceSplit.Steps steps = new PackFaceSplit.Steps(0);
        Mesh cut = steps.get(mesh, 0, 0, 2f);
        assertNotSame(mesh, cut);
        float longest = MeshEdgeSplit.longestEdge(cut);
        assertTrue(longest > 2f && longest <= 4f, "cut to " + longest);
        assertTrue(MeshEdgeSplit.triangleCount(cut) <= 2 + PackFaceSplit.MAX_ADDED_TRIANGLES);
        int before = PackFaceSplit.cutsMade();
        assertSame(cut, steps.get(mesh, 0, 0, 2f), "the refusal kept, not tried again");
        assertEquals(before, PackFaceSplit.cutsMade());
    }

    @Test
    void aMeshNoStepCanCutIsDrawnAsItIs() {
        Mesh mesh = quad(1500f);
        assertSame(mesh, new PackFaceSplit.Steps(0).get(mesh, 0, PackFaceSplit.MIN_STEP, 2f / 1024f));
    }
}
