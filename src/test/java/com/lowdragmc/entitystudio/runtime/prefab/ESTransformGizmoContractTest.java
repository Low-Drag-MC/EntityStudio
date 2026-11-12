package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.math.ITransform;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>{@link ESTransform} as an {@link ITransform} — the six operations a scene gizmo performs.</b>
 *
 * <p>The editor's gizmo and its Inspector rows used to drive a shadow LDLib2 {@code Transform} on a
 * proxy object, which was then reconciled with the real one every frame by comparing values in both
 * directions. {@code ESTransform} implements {@code ITransform} now, so they drive the data itself and
 * the reconciliation is gone.
 *
 * <p>⚠️ <b>This class exists because nothing else covers that.</b> The UI suite passes 201 checks and
 * <b>not one of them touches the gizmo or a transform row</b> — so the change that repointed both was
 * invisible to every test in the project. What is asserted here is exactly what
 * {@code TransformGizmo} does to its target: read world position and rotation, write them, read and
 * write local scale.
 */
class ESTransformGizmoContractTest {

    private static ESObject at(float x, float y, float z) {
        ESObject object = new ESObject("o");
        object.transform().localPosition(x, y, z);
        return object;
    }

    /** What the gizmo holds: it never sees an ESTransform, only the interface. */
    private static ITransform gizmoTarget(ESObject object) {
        return object.transform();
    }

    // ---- world reads ----

    @Test
    void worldPositionComposesThroughTheParent() {
        ESObject parent = at(10, 0, 0);
        ESObject child = at(1, 2, 3);
        parent.addChild(child);

        assertEquals(new Vector3f(11, 2, 3), gizmoTarget(child).position());
    }

    /**
     * ⚠️ <b>A world getter hands back a value the caller owns.</b>
     *
     * <p>{@code TransformGizmo} captures {@code position()} and {@code rotation()} as drag anchors at
     * the moment the drag starts. If either handed back a live reference, the anchor would move with
     * the object as it is dragged and every delta would be measured against a moving origin — a drag
     * that accelerates away from the cursor, with nothing to point at.
     */
    @Test
    void worldGettersReturnASnapshotAndNotTheLiveValue() {
        ESObject object = at(1, 2, 3);
        ITransform target = gizmoTarget(object);

        Vector3f anchor = target.position();
        Quaternionf spin = target.rotation();
        object.transform().localPosition(50, 60, 70);
        object.transform().localRotation(new Quaternionf().rotateY(1.5f));

        assertEquals(new Vector3f(1, 2, 3), anchor, "the anchor did not move under the drag");
        assertEquals(new Quaternionf(), spin);
        assertNotSame(anchor, target.position(), "and it is a new one every time");
    }

    /** A local getter may be the live field — so it must not be handed out as an anchor. */
    @Test
    void localGettersAreAViewOfTheLiveValue() {
        ESObject object = at(1, 2, 3);

        assertEquals(new Vector3f(1, 2, 3), gizmoTarget(object).localPosition());
        object.transform().localPosition(9, 9, 9);
        assertEquals(new Vector3f(9, 9, 9), gizmoTarget(object).localPosition());
    }

    // ---- world writes: what a drag does ----

    @Test
    void draggingAnObjectWithNoParentSetsItsLocalPositionDirectly() {
        ESObject object = at(0, 0, 0);

        gizmoTarget(object).position(new Vector3f(4, 5, 6));

        assertEquals(new Vector3f(4, 5, 6), object.transform().localPosition());
        assertEquals(new Vector3f(4, 5, 6), gizmoTarget(object).position());
    }

    /**
     * <b>A drag on a child is expressed against its parent</b>, which is the whole reason the gizmo
     * works in world space and the data is stored in local space.
     */
    @Test
    void draggingAChildConvertsThroughTheParent() {
        ESObject parent = at(10, 0, 0);
        parent.transform().localRotation(new Quaternionf().rotateY((float) Math.PI / 2f));
        ESObject child = at(0, 0, 0);
        parent.addChild(child);

        gizmoTarget(child).position(new Vector3f(10, 0, 5));

        assertEquals(10f, gizmoTarget(child).position().x, 1e-4f);
        assertEquals(0f, gizmoTarget(child).position().y, 1e-4f);
        assertEquals(5f, gizmoTarget(child).position().z, 1e-4f);
    }

    @Test
    void rotatingSetsTheWorldRotationAndComposesBack() {
        ESObject parent = at(0, 0, 0);
        parent.transform().localRotation(new Quaternionf().rotateY((float) Math.PI / 2f));
        ESObject child = at(0, 0, 0);
        parent.addChild(child);

        Quaternionf wanted = new Quaternionf().rotateY((float) Math.PI);
        gizmoTarget(child).rotation(wanted);

        Quaternionf got = gizmoTarget(child).rotation();
        assertTrue(
                Math.abs(Math.abs(wanted.dot(got)) - 1f) < 1e-4f,
                "the world rotation is what was asked for, got " + got);
    }

    @Test
    void scaleIsLocalBecauseThatIsTheOnlyHonestKind() {
        ESObject object = at(0, 0, 0);

        gizmoTarget(object).localScale(new Vector3f(2, 3, 4));

        assertEquals(new Vector3f(2, 3, 4), object.transform().localScale());
    }

    // ---- the case a scene graph cannot express ----

    /**
     * ⚠️⚠️ <b>A bone an animation is driving reports where the pose put it, and refuses to be moved.</b>
     *
     * <p>Both halves are the point. Its world matrix comes from a {@link ModelPose} array rather than
     * from its own TRS, so a scene graph has no way to represent it — which is why the editor used to
     * invert the parent's matrix and fold the difference into a shadow transform by hand, every frame,
     * just so the gizmo would appear on the bone instead of on its reference pose.
     *
     * <p>And writing to it is refused rather than accepted-and-lost: the next frame's pose would
     * overwrite whatever a drag put there, so the object would snap back with nothing to explain it.
     * Stop the transport and the bone is editable again — the same rule Unity applies to a live
     * Animator.
     */
    @Test
    void aBoneDrivenByAPoseReportsThePoseAndRefusesToBeDragged() {
        ESObject rig = at(0, 0, 0);
        ESObject bone = at(1, 1, 1);
        rig.addChild(bone);
        DrivingPose pose = rig.addComponent(new DrivingPose(new Vector3f(7, 8, 9)));
        bone.transform().bindToJoint(pose, 1);

        ITransform target = gizmoTarget(bone);
        assertEquals(new Vector3f(7, 8, 9), target.position(), "where the pose put it, not its own TRS");

        target.position(new Vector3f(100, 100, 100));

        assertEquals(
                new Vector3f(1, 1, 1),
                bone.transform().localPosition(),
                "the reference pose is untouched — the drag was refused, not applied and lost");
        assertEquals(new Vector3f(7, 8, 9), target.position(), "and it is still where the pose says");

        bone.transform().bindToJoint(null, -1);
        target.position(new Vector3f(4, 4, 4));
        assertEquals(
                new Vector3f(4, 4, 4), bone.transform().localPosition(), "stop driving it and it is editable again");
    }

    /** A pose source that puts joint 1 wherever the test asks. */
    private static final class DrivingPose extends PoseSourceComponent {
        private final Skeleton skeleton =
                new Skeleton(new Joint[] {new Joint("root", -1), new Joint("bone", 0)}, new LocalPose(2));
        private final ModelPose pose = new ModelPose(2);

        private DrivingPose(Vector3f jointAt) {
            pose.matrix(1).translation(jointAt);
        }

        @Override
        public String type() {
            return "es_test_driving_pose";
        }

        @Nullable
        @Override
        public Skeleton poseSkeleton() {
            return skeleton;
        }

        @Nullable
        @Override
        public ModelPose modelPose() {
            return pose;
        }

        @Override
        public int poseVersion() {
            return 1;
        }
    }
}
