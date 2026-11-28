package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.GizmoView;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.lowdragmc.lowdraglib2.math.Ray;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link ESTransform} as an {@link ITransform}: the operations a scene gizmo performs. The editor's gizmo and its
 * Inspector rows drive the data itself through {@code ITransform} (they once drove a shadow LDLib2 {@code Transform}
 * reconciled with the real one every frame).
 *
 * <p>This class exists because no UI scenario covered the gizmo or a transform row, so repointing both was invisible
 * to every test. What is asserted is what {@code TransformGizmo} does to its target: read world position and rotation,
 * write them, read and write local scale.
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
     * A world getter hands back a value the caller owns. {@code TransformGizmo} captures {@code position()} and
     * {@code rotation()} as drag anchors when the drag starts; a live reference would move the anchor with the object
     * and measure every delta against a moving origin, a drag that accelerates away from the cursor.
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
     * A drag on a child is expressed against its parent, which is the whole reason the gizmo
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
     * A bone an animation is driving reports where the pose put it, and refuses to be moved. Its world matrix comes
     * from a {@link ModelPose} array rather than its own TRS, which a plain scene graph cannot represent (the editor
     * once folded the difference into a shadow transform every frame so the gizmo sat on the bone).
     *
     * <p>Writing is refused rather than accepted and lost: the next frame's pose would overwrite a drag and the object
     * would snap back unexplained. Stop driving it and the bone is editable again, the rule Unity applies to a live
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

    // ---- drag lifecycle callbacks (history bracketing) ----

    private static GizmoView frontView(Ray[] cursorRay) {
        return new GizmoView() {
            @Override
            public Vector3f eyePos() {
                return new Vector3f(0, 0, 10);
            }

            @Override
            public Vector3f lookAt() {
                return new Vector3f(0, 0, 0);
            }

            @Override
            public Vector3f worldUp() {
                return new Vector3f(0, 1, 0);
            }

            @Override
            public boolean isOrtho() {
                return true;
            }

            @Override
            public float viewHalfHeight(float distance) {
                return 1f / 0.23f; // gizmoScale == 1
            }

            @Override
            public Optional<Ray> mouseRay() {
                return Optional.ofNullable(cursorRay[0]);
            }
        };
    }

    @Test
    void dragLifecycleCallbacksPairStartWithCommitCancelAndTargetChange() {
        ESObject object = at(0, 0, 0);
        Ray[] ray = {Ray.create(new Vector3f(0.6f, 0f, 10f), new Vector3f(0.6f, 0f, -10f))};
        TransformGizmo gizmo = new TransformGizmo();
        gizmo.setView(frontView(ray));
        gizmo.setTargetTransform(object.transform());
        gizmo.setMode(TransformGizmo.Mode.TRANSLATE);

        AtomicInteger starts = new AtomicInteger();
        List<Boolean> ends = new ArrayList<>();
        gizmo.setOnDragStart(starts::incrementAndGet);
        gizmo.setOnDragEnd(ends::add);

        // 1. Normal drag + finishDrag (also covers releasing outside the viewport)
        assertTrue(gizmo.onMouseClick(ray[0]), "ray hits +X axis arrow");
        assertEquals(1, starts.get());
        assertTrue(ends.isEmpty());

        gizmo.finishDrag();
        gizmo.finishDrag(); // idempotent
        assertEquals(List.of(false), ends);

        // 2. Cancelled drag restores the transform and reports cancelled=true
        assertTrue(gizmo.onMouseClick(ray[0]));
        assertEquals(2, starts.get());
        object.transform().localPosition(5, 0, 0);
        gizmo.cancelDrag();
        assertEquals(new Vector3f(0, 0, 0), object.transform().localPosition());
        assertEquals(List.of(false, true), ends);

        // 3. Target cleared mid-drag still closes the bracket cleanly
        assertTrue(gizmo.onMouseClick(ray[0]));
        assertEquals(3, starts.get());
        gizmo.setTargetTransform((ITransform) null);
        assertFalse(gizmo.isDragging());
        assertEquals(List.of(false, true, false), ends);
    }
}
