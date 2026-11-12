package com.lowdragmc.entitystudio.gui.editor.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.physics.ConstraintEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import com.lowdragmc.lowdraglib2.gui.ui.utils.KeyState;
import java.util.function.Function;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/** The physics asset editor's joint gizmo on a rig whose bones are scaled — a Mixamo export's 0.01. */
class ConstraintHandleScaleTest {

    @Test
    void itStandsTurnedAsTheJointsFrameAndATurnIsWrittenBackAsTurned() {
        Skeleton skeleton = PhysicsTestModels.underArmature(
                        PhysicsTestModels.blockHumanoid(),
                        new Quaternionf().rotationX((float) Math.toRadians(90)),
                        0.01f)
                .skeleton();
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsConstraint made = ConstraintEdits.make(asset, skeleton, "leftArm", "root");
        made.parentRotation.rotateZ(0.3f);
        PhysicsAssetEditorState state = new PhysicsAssetEditorState(new PhysicsAssetDocument(asset), true);
        state.select(new PhysicsSelection.Constraint(made.name));
        Function<String, Matrix4f> boneWorld =
                bone -> skeleton.bindComponentTransform(skeleton.indexOf(bone), new Matrix4f(), new Matrix4f());
        Quaternionf root = boneWorld.apply("root").getUnnormalizedRotation(new Quaternionf());

        try (var keys = KeyState.scoped(key -> false)) {
            ConstraintHandle handle = new ConstraintHandle(state, boneWorld);
            Quaternionf frame = new Quaternionf(root).mul(state.asset().constraint(made.name).parentRotation);
            Quaternionf shown = handle.rotation();
            assertTrue(same(frame, shown), "stands as the parent frame: " + frame + " / " + shown);

            Quaternionf turned = new Quaternionf().rotationY(0.5f).mul(frame);
            handle.begin();
            handle.rotation(turned);
            handle.end();
            Quaternionf now = new Quaternionf(root).mul(state.asset().constraint(made.name).parentRotation);
            assertTrue(same(turned, now), "turned where it was dragged: " + turned + " / " + now);
        }
    }

    private static boolean same(Quaternionf a, Quaternionf b) {
        return Math.abs(a.lengthSquared() - 1) < 1e-3f
                && Math.abs(b.lengthSquared() - 1) < 1e-3f
                && Math.abs(a.dot(b)) > 1 - 1e-4f;
    }
}
