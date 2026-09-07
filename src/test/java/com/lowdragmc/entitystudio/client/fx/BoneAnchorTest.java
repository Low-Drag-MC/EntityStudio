package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link BoneAnchor} off a tree with no entity — an editor preview: Unreal's resolution order
 * ({@code GetSocketTransform}: the named bone, else the body) with the body being the animated
 * object, and an anchor that dies with its tree.
 */
class BoneAnchorTest {

    /** A pose that knows one bone, {@code Hand}, at (1, 2, 3). */
    private static final BoneLocator ONE_HAND = new BoneLocator() {
        @Override
        public boolean boneWorld(String bone, Matrix4f dest) {
            if ("Hand".equals(bone)) {
                dest.translation(1f, 2f, 3f);
                return true;
            }
            return false;
        }
    };

    private static ESObject bodyAt(float x) {
        ESObject root = new ESObject("Root");
        PrefabInstance.in(PrefabAssets.NONE).editor(true).adopt(root);
        root.transform().localPosition().set(x, 0f, 0f);
        return root;
    }

    private static Vector3f where(EffectAnchor anchor) {
        Matrix4f world = new Matrix4f();
        assertTrue(anchor.world(world), "the anchor is somewhere");
        return world.getTranslation(new Vector3f());
    }

    @Test
    void theNamedBoneWinsWhenThePoseKnowsIt() {
        BoneAnchor anchor = new BoneAnchor(ONE_HAND, "Hand", null, bodyAt(10f));
        assertEquals(new Vector3f(1f, 2f, 3f), where(anchor));
        assertTrue(anchor.alive());
    }

    @Test
    void aBoneTheRigDoesNotHaveFallsBackToTheBody() {
        BoneAnchor anchor = new BoneAnchor(ONE_HAND, "Tail", null, bodyAt(10f));
        assertEquals(new Vector3f(10f, 0f, 0f), where(anchor), "the animated object, not the origin");
    }

    @Test
    void anEmptyNameIsTheBody() {
        BoneAnchor anchor = new BoneAnchor(ONE_HAND, "", null, bodyAt(4f));
        assertEquals(new Vector3f(4f, 0f, 0f), where(anchor));
    }

    @Test
    void nowhereWhenThereIsNeitherBoneNorBody() {
        BoneAnchor anchor = new BoneAnchor(ONE_HAND, "Tail", null, null);
        Matrix4f untouched = new Matrix4f().translation(7f, 7f, 7f);
        assertFalse(anchor.world(untouched));
        assertEquals(new Vector3f(7f, 7f, 7f), untouched.getTranslation(new Vector3f()), "left as it was");
        assertTrue(anchor.alive(), "nothing to die: the effect plays where it was spawned");
    }

    /**
     * The frame's partial ticks reach the pose, not a constant: a body is drawn interpolated
     * between ticks, and a bone answered at the tick sits still for the frames of one tick and
     * jumps on the next — the in-game stutter, invisible in a preview that rides no entity.
     *
     * <p>⚠️ The double's <b>one</b>-argument form records {@code -1} rather than forwarding
     * {@code 1f}. It used to forward, and then "the one-argument form is the tick" was a claim about
     * the double and not about {@link BoneLocator}: whatever the interface's own default did, the
     * recorded value was 1. The marker makes the default the only thing that can put a 1 there.
     */
    @Test
    void theFramesPartialTicksReachThePose() {
        float[] asked = {Float.NaN};
        BoneLocator recording = new BoneLocator() {
            @Override
            public boolean boneWorld(String bone, Matrix4f dest) {
                asked[0] = -1f;   // reached without going through the interface's default
                dest.translation(-1f, 0f, 0f);
                return true;
            }

            @Override
            public boolean boneWorld(String bone, Matrix4f dest, float partialTicks) {
                asked[0] = partialTicks;
                dest.translation(partialTicks, 0f, 0f);
                return true;
            }
        };
        BoneAnchor anchor = new BoneAnchor(recording, "Hand", null, null);
        Matrix4f world = new Matrix4f();
        assertTrue(anchor.world(world, 0.25f));
        assertEquals(0.25f, asked[0], "the pose was asked about the frame, not the tick");
        assertEquals(new Vector3f(0.25f, 0f, 0f), world.getTranslation(new Vector3f()));
        assertTrue(anchor.world(world));
        assertEquals(1f, asked[0], "the one-argument anchor asks the pose about the tick — 1, not the double's marker");
        assertEquals(new Vector3f(1f, 0f, 0f), world.getTranslation(new Vector3f()));
    }

    @Test
    void theAnchorDiesWithItsTree() {
        ESObject body = bodyAt(1f);
        BoneAnchor anchor = new BoneAnchor(BoneLocator.NONE, "", null, body);
        assertTrue(anchor.alive());
        body.tree().destroy();
        assertFalse(anchor.alive(), "the tree is gone, so is the body");
        assertFalse(anchor.world(new Matrix4f()), "and it is nowhere");
    }
}
