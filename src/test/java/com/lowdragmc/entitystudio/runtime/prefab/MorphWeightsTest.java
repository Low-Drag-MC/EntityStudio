package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * The morph weights a renderer carries — design doc 31 §3.3: set by name, replicated and saved, and
 * turned into the per-target array the deformer takes.
 */
class MorphWeightsTest {

    private static final float EPS = 1e-5f;

    /** A submesh with two shapes, in this order — which is what the array's order means. */
    private static SubMesh face() {
        float[] positions = {0, 0, 0, 1, 0, 0, 2, 0, 0};
        float[] normals = {0, 1, 0, 0, 1, 0, 0, 1, 0};
        MorphTarget smile = new MorphTarget("Smile", new int[] {1}, new float[] {0, 1, 0}, null);
        MorphTarget blink = new MorphTarget("Blink", new int[] {0}, new float[] {0, -1, 0}, null);
        return new SubMesh(
                0, positions, normals, new float[6], null, null, null, new int[] {0, 1, 2}, new MorphTarget[] {
                    smile, blink
                });
    }

    private static SkinnedMeshRendererComponent renderer() {
        return new SkinnedMeshRendererComponent();
    }

    @Test
    void aRendererWithNoWeightsSetHasNothingToDeformWith() {
        SkinnedMeshRendererComponent renderer = renderer();
        assertTrue(renderer.morphTargetsInUse().isEmpty());
        assertNull(
                renderer.morphWeightsFor(face()),
                "null is what tells the draw path to use the shared, undeformed buffer");
    }

    @Test
    void aWeightIsSetAndReadBackByName() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("Smile", 0.5f);
        assertEquals(0.5f, renderer.morphWeight("Smile"), EPS);
        assertEquals(0f, renderer.morphWeight("Blink"), EPS, "a name nothing set reads as zero");
    }

    /** ⚠️ The array is in the SUBMESH's target order, which is how the deformer indexes it. */
    @Test
    void theWeightsComeOutInTheSubmeshesOwnTargetOrder() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("Blink", 1f);
        float[] weights = renderer.morphWeightsFor(face());
        assertNotNull(weights);
        assertEquals(2, weights.length);
        assertEquals(0f, weights[0], EPS, "Smile is target 0 and was not set");
        assertEquals(1f, weights[1], EPS, "Blink is target 1");
    }

    @Test
    void aNameTheMeshDoesNotHaveContributesNothingToItsArray() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("SomethingElse", 1f);
        assertNull(
                renderer.morphWeightsFor(face()),
                "a weight for a shape this mesh has no target for leaves it undeformed");
        assertEquals(
                1f,
                renderer.morphWeight("SomethingElse"),
                EPS,
                "but it is still remembered — the mesh may be about to change");
    }

    /**
     * ⚠️ Zero is <b>removal</b>, not storage: the table is what decides whether this renderer takes
     * the per-entity buffer path at all, so a faded-out expression must leave no trace.
     */
    @Test
    void settingAWeightBackToZeroTakesItOutOfTheTable() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("Smile", 1f);
        assertEquals(1, renderer.morphTargetsInUse().size());
        renderer.setMorphWeight("Smile", 0f);
        assertTrue(renderer.morphTargetsInUse().isEmpty());
        assertNull(renderer.morphWeightsFor(face()));
    }

    @Test
    void theVersionChangesOnlyWhenAWeightActuallyChanges() {
        SkinnedMeshRendererComponent renderer = renderer();
        int before = renderer.morphVersion();
        renderer.setMorphWeight("Smile", 0.5f);
        int afterFirst = renderer.morphVersion();
        assertNotEquals(before, afterFirst, "a new weight is a change");
        renderer.setMorphWeight("Smile", 0.5f);
        assertEquals(afterFirst, renderer.morphVersion(), "the same value again is not");
        renderer.setMorphWeight("Smile", 0.25f);
        assertNotEquals(afterFirst, renderer.morphVersion());
        int afterClear = renderer.morphVersion();
        renderer.clearMorphWeights();
        assertNotEquals(afterClear, renderer.morphVersion());
        int afterEmptyClear = renderer.morphVersion();
        renderer.clearMorphWeights();
        assertEquals(afterEmptyClear, renderer.morphVersion(), "clearing nothing is not a change");
    }

    /**
     * ⚠️⚠️ Both sources at once, which is the only case where the precedence means anything: a scripted
     * weight <b>overrides</b> the curve, as Unreal's {@code SetMorphTarget} overrides the animation's
     * morph curves (doc 31 §3.4), and taking it away hands the shape back to the curve. A mutation that
     * dropped the precedence survived every other test in this file, because none of them had a curve.
     */
    @Test
    void aScriptedWeightOverridesACurveAndGivesItBackWhenRemoved() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("Smile", 0.25f);
        renderer.setCurveMorphWeight("Smile", 0.75f);

        assertTrue(renderer.isCurveDriven("Smile"));
        assertEquals(0.25f, renderer.morphWeight("Smile"), EPS, "the script's value is what shows");
        assertEquals(0.25f, renderer.morphWeightsFor(face())[0], EPS, "and what the deformer gets");

        renderer.setMorphWeight("Smile", 0f);
        assertEquals(0.75f, renderer.morphWeight("Smile"), EPS, "a 0 removes the override and the curve comes back");
        assertFalse(renderer.hasScriptedMorphWeight("Smile"));
    }

    /**
     * Unreal's {@code bRemoveZeroWeight = false}: a 0 that is kept is still an override, so it holds the
     * shape flat against the curve — and it is state like any other scripted weight, so it travels.
     */
    @Test
    void aZeroKeptAsAnOverrideHoldsTheShapeFlatAgainstTheCurveAndTravels() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setCurveMorphWeight("Smile", 0.75f);
        renderer.setMorphWeight("Smile", 0f, false);

        assertTrue(renderer.hasScriptedMorphWeight("Smile"));
        assertEquals(0f, renderer.morphWeight("Smile"), EPS);
        assertNull(renderer.morphWeightsFor(face()), "nothing left to deform with, so the shared buffer is drawn");

        SkinnedMeshRendererComponent restored = renderer();
        assertTrue(ESStateSync.restore(List.of(restored), ESStateSync.capture(List.of(renderer))));
        restored.setCurveMorphWeight("Smile", 0.75f);
        assertTrue(restored.hasScriptedMorphWeight("Smile"), "the kept zero arrives as a kept zero");
        assertEquals(0f, restored.morphWeight("Smile"), EPS);
    }

    @Test
    void aCurveDrivenWeightOnItsOwnStillDeformsAndStillMovesTheVersion() {
        SkinnedMeshRendererComponent renderer = renderer();
        int before = renderer.morphVersion();
        renderer.setCurveMorphWeight("Blink", 1f);
        assertNotEquals(before, renderer.morphVersion(), "the buffer has to be re-deformed");
        float[] weights = renderer.morphWeightsFor(face());
        assertNotNull(weights, "a curve alone is enough to take the deformed path");
        assertEquals(1f, weights[1], EPS);
        assertTrue(renderer.morphTargetsInUse().contains("Blink"));
    }

    /** ⚠️ A curve-driven weight is derived, so it must not travel — every copy computes its own. */
    @Test
    void aCurveDrivenWeightIsNotSavedOrSent() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setCurveMorphWeight("Smile", 0.5f);
        CompoundTag saved = ESStateSync.capture(List.of(renderer));

        SkinnedMeshRendererComponent restored = renderer();
        assertTrue(ESStateSync.restore(List.of(restored), saved));
        assertEquals(
                0f,
                restored.morphWeight("Smile"),
                EPS,
                "the receiver derives it from the same animation, so sending it would be two truths");
    }

    @Test
    void clearingTheScriptedWeightsLeavesTheCurveDrivenOnesAlone() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("Smile", 0.25f);
        renderer.setCurveMorphWeight("Blink", 1f);

        renderer.clearMorphWeights();

        assertEquals(0f, renderer.morphWeight("Smile"), EPS);
        assertEquals(1f, renderer.morphWeight("Blink"), EPS, "a curve is not a script's to clear");
        renderer.clearCurveMorphWeights();
        assertEquals(0f, renderer.morphWeight("Blink"), EPS);
    }

    @Test
    void anEmptyNameIsIgnoredRatherThanStored() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("", 1f);
        assertTrue(renderer.morphTargetsInUse().isEmpty());
    }

    /** A script setting an expression on the server has to show up on every client (doc 31 §3.3). */
    @Test
    void theWeightsSurviveASaveAndARestore() {
        SkinnedMeshRendererComponent renderer = renderer();
        renderer.setMorphWeight("Smile", 0.75f);
        renderer.setMorphWeight("Blink", 1f);
        CompoundTag saved = ESStateSync.capture(List.of(renderer));

        SkinnedMeshRendererComponent restored = renderer();
        assertTrue(ESStateSync.restore(List.of(restored), saved));
        assertEquals(0.75f, restored.morphWeight("Smile"), EPS);
        assertEquals(1f, restored.morphWeight("Blink"), EPS);
        assertEquals(2, restored.morphTargetsInUse().size());
    }

    @Test
    void aRestoreReplacesWhateverWasThereRatherThanMergingWithIt() {
        SkinnedMeshRendererComponent source = renderer();
        source.setMorphWeight("Smile", 0.5f);
        CompoundTag saved = ESStateSync.capture(List.of(source));

        SkinnedMeshRendererComponent restored = renderer();
        restored.setMorphWeight("Blink", 1f);
        assertTrue(ESStateSync.restore(List.of(restored), saved));
        assertEquals(0.5f, restored.morphWeight("Smile"), EPS);
        assertEquals(
                0f,
                restored.morphWeight("Blink"),
                EPS,
                "the authority's table is the table, not an addition to this copy's");
    }

    @Test
    void aRendererThatNeverMorphedWritesNoWeightsAtAll() {
        CompoundTag saved = ESStateSync.capture(List.of(renderer()));
        SkinnedMeshRendererComponent restored = renderer();
        assertTrue(ESStateSync.restore(List.of(restored), saved));
        assertTrue(restored.morphTargetsInUse().isEmpty());
    }
}
