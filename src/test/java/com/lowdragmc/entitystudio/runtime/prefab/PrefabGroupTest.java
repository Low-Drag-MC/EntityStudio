package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Trees standing together with no entity under them (doc 76 §10.8): what a preview of a prefab with Pre-mounts puts up.
 * An attachment and a Follow Pose find the other tree as they would on an entity, and a tree hanging from another runs
 * its frame after it.
 */
class PrefabGroupTest {

    private static final float DT = 1 / 20f;
    private static final String WEAPON = "mainhand";

    private static final ESAssets LIBRARY = ESAssets.builder()
            .put(ESAssetKinds.SKELETON, "rig", new Skeleton(new Joint[] {new Joint("Arm", -1)}, new LocalPose(1)))
            .build();

    /** The arm sweeps ten blocks along x over the second. */
    private static final Clip SWEEP = new Clip(
            "sweep",
            1f,
            true,
            new Track[] {
                new Track("Arm", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 10f, 0f, 0f
                })
            },
            Clip.NO_NOTIFIES,
            null);

    private record Body(PrefabInstance tree, ESObject arm, AnimationComponent clip) {}

    private record Weapon(PrefabInstance tree, ESObject blade, ESObject arm) {}

    private static ESMount worn(String id, int flags) {
        return new ESMount(id, ResourceLocation.fromNamespaceAndPath("estest", id), flags);
    }

    private static Body body() {
        ESObject root = new ESObject("Body");
        PrefabInstance tree = PrefabInstance.in(LIBRARY).adopt(root);
        ESObject arm = new ESObject("Arm");
        root.addChild(arm);
        AnimationComponent clip = root.addComponent(new AnimationComponent());
        clip.setRootBone(arm);
        clip.setBones(new ESObject[] {arm});
        clip.setSkeletonRef("rig");
        clip.setLiveClip(() -> SWEEP);
        clip.play();
        return new Body(tree, arm, clip);
    }

    /** Its root on the body's root, following its pose; a blade on the body's arm. */
    private static Weapon weapon() {
        ESObject root = new ESObject("Weapon");
        root.setAttachment(ESMount.BODY, "");
        PrefabInstance tree = PrefabInstance.in(LIBRARY).adopt(root);
        ESObject arm = new ESObject("Arm");
        root.addChild(arm);
        FollowPoseComponent follow = root.addComponent(new FollowPoseComponent());
        follow.setRootBone(arm);
        follow.setBones(new ESObject[] {arm});
        follow.setSkeletonRef("rig");
        ESObject blade = new ESObject("Blade");
        root.addChild(blade);
        blade.setAttachment(ESMount.BODY, "Arm");
        return new Weapon(tree, blade, arm);
    }

    private static void frame(PrefabInstance tree) {
        tree.updateFrame(DT, true);
        tree.afterFrame(DT);
    }

    private static float x(ESObject object) {
        return object.transform().localToWorld().getTranslation(new Vector3f()).x;
    }

    @Test
    void anAttachmentFindsTheOtherTreeThroughTheGroupAsOnAnEntity() {
        Body body = body();
        Weapon weapon = weapon();
        assertNull(weapon.blade().attachTarget(), "on no entity and in no group: nothing to hang from");
        assertEquals("", weapon.blade().mountId());

        PrefabGroup group = new PrefabGroup();
        group.join(worn(ESMount.BODY, ESMountFlags.NONE), body.tree());
        group.join(worn(WEAPON, ESMountFlags.NONE), weapon.tree());

        assertSame(body.tree(), weapon.tree().beside(ESMount.BODY));
        assertNull(weapon.tree().beside(WEAPON), "its own mount is not beside it");
        assertNull(weapon.tree().beside("offhand"), "nor one there is none of");
        assertSame(body.arm(), weapon.blade().attachTarget());
        assertEquals(WEAPON, weapon.blade().mountId());
        assertEquals(ESMount.BODY, body.arm().mountId());

        body.tree().destroy();
        assertNull(weapon.tree().beside(ESMount.BODY), "a destroyed tree is gone from beside it");
        assertNull(weapon.blade().attachTarget());
    }

    @Test
    void aTreeHangingFromAnotherRunsItsFrameAfterItWhicheverJoinedFirst() {
        Body body = body();
        Weapon weapon = weapon();
        PrefabGroup group = new PrefabGroup();
        group.join(worn(WEAPON, ESMountFlags.NONE), weapon.tree());
        group.join(worn(ESMount.BODY, ESMountFlags.NONE), body.tree());
        assertArrayEquals(new PrefabInstance[] {body.tree(), weapon.tree()}, group.inFrameOrder());

        weapon.tree().root().setAttachment(null, null);
        weapon.blade().setAttachment(null, null);
        assertArrayEquals(
                new PrefabInstance[] {weapon.tree(), body.tree()},
                group.inFrameOrder(),
                "attached to nothing: the order they joined");
    }

    @Test
    void aFollowerRunInThatOrderTakesItsLeadersPoseOfThisFrame() {
        Body body = body();
        Weapon weapon = weapon();
        PrefabGroup group = new PrefabGroup();
        group.join(worn(WEAPON, ESMountFlags.NONE), weapon.tree());
        group.join(worn(ESMount.BODY, ESMountFlags.NONE), body.tree());
        float before = -1f;
        for (int i = 0; i < 6; i++) {
            for (PrefabInstance tree : group.inFrameOrder()) {
                frame(tree);
            }
            float led = x(body.arm());
            assertTrue(led > before + 0.4f, "the body's arm moves each frame: " + before + " to " + led);
            before = led;
            assertEquals(led, x(weapon.arm()), 1e-4f, "frame " + i + ": the weapon's arm is the body's of this frame");
            assertEquals(led, x(weapon.blade()), 1e-4f, "and the blade on it");
        }

        // the order is what makes it this frame's: the other way round the weapon reads the frame before
        frame(weapon.tree());
        frame(body.tree());
        assertTrue(x(body.arm()) - x(weapon.arm()) > 0.4f, "run first, the follower is a frame behind");
    }

    @Test
    void theComponentDescribingThemIsOnTheOneWornToDriveThenTheBody() {
        Body body = body();
        Body other = body();
        Weapon weapon = weapon();
        PoseSourceComponent follow = weapon.tree().root().getComponent(FollowPoseComponent.class);
        PrefabGroup group = new PrefabGroup();
        group.join(worn(WEAPON, ESMountFlags.NONE), weapon.tree());
        group.join(worn("hat", ESMountFlags.NONE), other.tree());
        group.join(worn(ESMount.BODY, ESMountFlags.NONE), body.tree());
        assertSame(body.clip(), group.find(PoseSourceComponent.class), "the body over what is worn on it");

        body.clip().setEnabled(false);
        assertSame(follow, group.find(PoseSourceComponent.class), "switched off: the first joined of the rest");
        group.join(worn("hat", ESMountFlags.SKIN), other.tree());
        assertSame(other.clip(), group.find(PoseSourceComponent.class), "drawn as the entity, over what hangs on it");
        body.clip().setEnabled(true);
        assertSame(body.clip(), group.find(PoseSourceComponent.class), "not over the body");

        group.join(worn("hat", ESMountFlags.CONTROL), other.tree());
        assertSame(other.clip(), group.find(PoseSourceComponent.class), "worn to drive: over the body");
    }
}
