package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PoseBoneLocator} off a tree with no entity — an editor preview — where tree space is the
 * world: a bone is where the evaluated pose puts it, composed under the rig's own transform.
 */
class PoseBoneLocatorTest {

    private static Skeleton twoJoints() {
        return new Skeleton(new Joint[]{new Joint("Root", -1), new Joint("Hand", 0)}, new LocalPose(2));
    }

    /** Root slides one block along +x over a second; Hand sits one block above whatever Root does. */
    private static Clip sliding() {
        return new Clip("c", 1f, false, new Track[]{
                new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                        new float[]{0f, 1f}, new float[]{0, 0, 0, 1, 0, 0}),
                new Track("Hand", TrackPath.TRANSLATION, Interpolation.LINEAR,
                        new float[]{0f, 1f}, new float[]{0, 1, 0, 0, 1, 0})},
                Clip.NO_NOTIFIES, null);
    }

    private static PrefabAssets.Resolver library(Skeleton skeleton) {
        return new PrefabAssets.Resolver() {
            @Nullable @Override public Mesh mesh(String ref) { return null; }
            @Nullable @Override public MaterialData material(String ref) { return null; }
            @Nullable @Override public Clip clip(String ref) { return null; }
            @Nullable @Override public Skeleton skeleton(String ref) { return "sk".equals(ref) ? skeleton : null; }
            @Nullable @Override public BlendSpace blendSpace(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintIr(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintEventGraph(String ref) { return null; }
            @Nullable @Override public ESObject prefabTemplate(ResourceLocation ref) { return null; }
        };
    }

    @Test
    void aBoneIsWhereThePosePutItUnderTheRigsTransform() {
        ESObject root = new ESObject("Root");
        PrefabInstance.in(library(twoJoints())).editor(true).adopt(root);
        root.transform().localPosition().set(10f, 0f, 0f);   // the rig stands somewhere
        AnimationComponent component = new AnimationComponent();
        root.addComponent(component);
        component.setSkeletonRef("sk");
        Clip clip = sliding();
        component.setLiveClip(() -> clip);
        component.setTime(0f);
        component.play();
        component.advance(0.5f);

        BoneLocator bones = component.notifyEnvironment().bones();
        Matrix4f world = new Matrix4f();
        assertTrue(bones.boneWorld("Hand", world), "the pose knows the hand");
        Vector3f at = world.getTranslation(new Vector3f());
        assertEquals(10.5f, at.x, 1e-3f, "the rig's 10 plus half the root's slide");
        assertEquals(1f, at.y, 1e-3f, "the hand's own offset above the root");

        assertFalse(bones.boneWorld("Tail", world), "a joint the rig does not have");
        assertFalse(bones.boneWorld("", world), "and no name is no bone: the caller falls back to the body");
    }
}
