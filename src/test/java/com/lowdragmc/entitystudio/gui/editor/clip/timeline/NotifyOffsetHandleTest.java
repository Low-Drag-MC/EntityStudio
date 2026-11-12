package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.PlacedNotify;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link NotifyOffsetHandle}: the notify's world transform is {@code bone × offset}, and every
 * world-space write from the gizmo comes back out as an offset in the bone's frame.
 */
class NotifyOffsetHandleTest {

    /** A notify with a place: what the two effect types are, without Photon. */
    private static final class Placed implements PlacedNotify {
        String bone = "";
        final Vector3f offset = new Vector3f();
        final Vector3f rotation = new Vector3f();
        final Vector3f scale = new Vector3f(1f, 1f, 1f);

        @Override
        public String bone() {
            return bone;
        }

        @Override
        public void setBone(String bone) {
            this.bone = bone;
        }

        @Override
        public Vector3f locationOffset() {
            return offset;
        }

        @Override
        public Vector3f rotationOffset() {
            return rotation;
        }

        @Override
        public Vector3f scale() {
            return scale;
        }

        @Override
        public void setLocationOffset(Vector3f offset) {
            this.offset.set(offset);
        }

        @Override
        public void setRotationOffset(Vector3f degrees) {
            this.rotation.set(degrees);
        }

        @Override
        public void setScale(Vector3f scale) {
            this.scale.set(scale);
        }
    }

    /** {@code Hand} stands at (1, 2, 3), turned a quarter about +Y: its +Z points along world +X. */
    private static final BoneLocator HAND = new BoneLocator() {
        @Override
        public boolean boneWorld(String bone, Matrix4f dest) {
            if ("Hand".equals(bone)) {
                dest.translation(1f, 2f, 3f).rotateY((float) Math.toRadians(90));
                return true;
            }
            return false;
        }
    };

    private static void assertNear(Vector3f expected, Vector3f actual) {
        assertNear(expected, actual, "");
    }

    private static void assertNear(Vector3f expected, Vector3f actual, String why) {
        assertTrue(expected.distance(actual) < 1e-4f, why + ": expected " + expected + " but was " + actual);
    }

    private static void assertSameRotation(Quaternionf expected, Quaternionf actual) {
        float dot = Math.abs(expected.dot(actual));
        assertTrue(dot > 1f - 1e-5f, "expected " + expected + " but was " + actual);
    }

    @Test
    void theWorldPlaceIsTheBoneTimesTheOffset() {
        Placed placed = new Placed();
        placed.bone = "Hand";
        placed.offset.set(0f, 0f, 1f);
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, HAND, null, () -> true, () -> {});
        assertNear(new Vector3f(2f, 2f, 3f), handle.position());
        assertSameRotation(new Quaternionf().rotateY((float) Math.toRadians(90)), handle.rotation());
        assertNear(new Vector3f(0f, 0f, 1f), handle.localPosition(), "the local side is the offset as authored");
    }

    @Test
    void aWorldPositionComesBackAsAnOffsetInTheBonesFrame() {
        Placed placed = new Placed();
        placed.bone = "Hand";
        int[] changes = {0};
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, HAND, null, () -> true, () -> changes[0]++);
        handle.position(new Vector3f(2f, 2f, 3f));
        assertNear(new Vector3f(0f, 0f, 1f), placed.offset);
        assertEquals(1, changes[0], "the document heard about it once");
        assertNear(new Vector3f(2f, 2f, 3f), handle.position(), "and it reads back where it was put");
    }

    @Test
    void aWorldRotationComesBackAsEulerDegreesInTheBonesFrame() {
        Placed placed = new Placed();
        placed.bone = "Hand";
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, HAND, null, () -> true, () -> {});
        Quaternionf world = new Quaternionf()
                .rotateY((float) Math.toRadians(90))
                .mul(new Quaternionf().rotateX((float) Math.toRadians(30)));
        handle.rotation(world);
        assertNear(new Vector3f(30f, 0f, 0f), placed.rotation);
        assertSameRotation(world, handle.rotation());
        assertSameRotation(new Quaternionf().rotateX((float) Math.toRadians(30)), handle.localRotation());
    }

    /** On a bone scaled as a Mixamo export's are, a turn reads and writes as on one that is not. */
    @Test
    void onAScaledBoneATurnReadsAndWritesTheSame() {
        BoneLocator scaledHand = new BoneLocator() {
            @Override
            public boolean boneWorld(String bone, Matrix4f dest) {
                if ("Hand".equals(bone)) {
                    dest.translation(1f, 2f, 3f)
                            .rotateY((float) Math.toRadians(90))
                            .scale(0.01f);
                    return true;
                }
                return false;
            }
        };
        Placed placed = new Placed();
        placed.bone = "Hand";
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, scaledHand, null, () -> true, () -> {});
        assertSameRotation(new Quaternionf().rotateY((float) Math.toRadians(90)), handle.rotation());
        Quaternionf world = new Quaternionf()
                .rotateY((float) Math.toRadians(90))
                .mul(new Quaternionf().rotateX((float) Math.toRadians(30)));
        handle.rotation(world);
        assertNear(new Vector3f(30f, 0f, 0f), placed.rotation);
        assertSameRotation(world, handle.rotation());
    }

    @Test
    void scaleIsLocalAndWrittenAsIs() {
        Placed placed = new Placed();
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, HAND, null, () -> true, () -> {});
        handle.localScale(new Vector3f(2f, 3f, 4f));
        assertEquals(new Vector3f(2f, 3f, 4f), placed.scale);
        assertEquals(new Vector3f(2f, 3f, 4f), handle.localScale(), "and reads back unscaled by the bone");
    }

    @Test
    void noBoneMeansTheBody() {
        ESObject body = new ESObject("Root");
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(body);
        body.transform().localPosition().set(10f, 0f, 0f);
        Placed placed = new Placed();
        placed.offset.set(0f, 1f, 0f);
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, HAND, body, () -> true, () -> {});
        assertNear(new Vector3f(10f, 1f, 0f), handle.position(), "an empty name hangs the notify on the body");
        placed.bone = "Tail";
        assertNear(new Vector3f(10f, 1f, 0f), handle.position(), "and so does a bone the rig has not got");
        handle.position(new Vector3f(10f, 0f, 2f));
        assertNear(new Vector3f(0f, 0f, 2f), placed.offset, "written back in the body's frame");
    }

    @Test
    void nowhereAtAllIsTheOrigin() {
        Placed placed = new Placed();
        placed.offset.set(1f, 1f, 1f);
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, BoneLocator.NONE, null, () -> true, () -> {});
        assertNear(new Vector3f(1f, 1f, 1f), handle.position(), "the offset stands in world space");
    }

    @Test
    void aReadOnlyDocumentTakesNoWrite() {
        Placed placed = new Placed();
        placed.bone = "Hand";
        int[] changes = {0};
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, HAND, null, () -> false, () -> changes[0]++);
        handle.position(new Vector3f(5f, 5f, 5f));
        handle.rotation(new Quaternionf().rotateZ(1f));
        handle.localScale(new Vector3f(3f, 3f, 3f));
        handle.localPosition(new Vector3f(1f, 0f, 0f));
        assertEquals(new Vector3f(), placed.offset);
        assertEquals(new Vector3f(), placed.rotation);
        assertEquals(new Vector3f(1f, 1f, 1f), placed.scale);
        assertEquals(0, changes[0]);
    }
}
