package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * {@code AnimationComponent.setLiveClip} — how a clip that is being edited, and therefore has no
 * path to resolve, drives a preview.
 */
class AnimationComponentLiveClipTest {

    private static final float EPS = 1e-5f;
    /** The bind pose puts the joint here, so "fell back to bind pose" is not the same as "zero". */
    private static final float BIND_X = 7f;

    // ------------------------------------------------------------------ fixture

    private static Skeleton oneJoint() {
        LocalPose bind = new LocalPose(1);
        bind.setTranslation(0, BIND_X, 0f, 0f);
        return new Skeleton(new Joint[]{new Joint("Root", -1)}, bind);
    }

    private static Clip clipAt(float x) {
        return new Clip("c", 1f, false,
                new Track[]{new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                        new float[]{0f, 1f}, new float[]{x, 0, 0, x, 0, 0})},
                new ClipEvent[0], null);
    }

    /** Component wired into a one-object tree whose context resolves exactly one skeleton. */
    private static AnimationComponent mounted(@Nullable Clip assetClip) {
        Skeleton skeleton = oneJoint();
        PrefabAssets.Resolver resolver = new PrefabAssets.Resolver() {
            @Nullable @Override public Mesh mesh(String ref) { return null; }
            @Nullable @Override public MaterialData material(String ref) { return null; }
            @Nullable @Override public Clip clip(String ref) { return "asset".equals(ref) ? assetClip : null; }
            @Nullable @Override public Skeleton skeleton(String ref) { return "sk".equals(ref) ? skeleton : null; }
            @Nullable @Override public BlendSpace blendSpace(String ref) { return null; }
            @Nullable @Override public com.lowdragmc.entitystudio.core.animgraph.BlendProfile blendProfile(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintIr(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintEventGraph(String ref) { return null; }
            @Nullable @Override public ESObject prefabTemplate(ResourceLocation ref) { return null; }
        };
        ESObject root = new ESObject("Root");
        PrefabInstance.in(resolver).editor(true).adopt(root);
        AnimationComponent component = new AnimationComponent();
        root.addComponent(component);
        component.setSkeletonRef("sk");
        return component;
    }

    private static float posedX(AnimationComponent component) {
        assertNotNull(component.modelPose(), "no pose was built");
        return component.modelPose().matrix(0).getTranslation(new Vector3f()).x;
    }

    // ------------------------------------------------------------------ tests

    @Test
    void aLiveClipDrivesThePoseWithNoAssetReferenceAtAll() {
        AnimationComponent component = mounted(null);
        ClipDocument doc = ClipDocument.fromAsset(clipAt(1f));

        component.setLiveClip(doc::toAsset);
        component.setTime(0f);

        assertEquals(1f, posedX(component), EPS);
        assertSame(doc.toAsset(), component.clip());
    }

    @Test
    void anEditIsPickedUpOnTheNextScrub() {
        AnimationComponent component = mounted(null);
        ClipDocument doc = ClipDocument.fromAsset(clipAt(1f));
        component.setLiveClip(doc::toAsset);
        component.setTime(0f);

        ClipDocument.Channel channel = doc.channel("Root", TrackPath.TRANSLATION);
        assertNotNull(channel);
        doc.setKeyValue(channel, channel.key(0), 0, 4f);
        component.setTime(0f);

        assertEquals(4f, posedX(component), EPS,
                "applyPose does not resolve; a document changes between two scrubs and an asset cannot");
    }

    /**
     * The one that looks like it works. {@code Clip.sample} only writes the channels a clip HAS, so
     * a pose buffer that is not refilled with the bind pose keeps the deleted channel's last value —
     * the joint stays exactly where the author left it and nothing reports anything.
     */
    @Test
    void deletingAChannelReturnsTheJointToTheBindPose() {
        AnimationComponent component = mounted(null);
        ClipDocument doc = ClipDocument.fromAsset(clipAt(1f));
        component.setLiveClip(doc::toAsset);
        component.setTime(0f);
        assertEquals(1f, posedX(component), EPS);

        doc.removeChannel(doc.channel("Root", TrackPath.TRANSLATION));
        component.setTime(0f);

        assertEquals(BIND_X, posedX(component), EPS,
                "the joint must fall back to the bind pose, not freeze at the deleted channel's value");
    }

    @Test
    void aLiveClipOutranksTheAssetReference() {
        AnimationComponent component = mounted(clipAt(2f));
        component.setClipName("asset");
        component.clip();   // the asset path is lazy; updateFrame is what asks in production
        component.setTime(0f);
        assertEquals(2f, posedX(component), EPS);

        component.setLiveClip(() -> clipAt(5f));
        component.setTime(0f);

        assertEquals(5f, posedX(component), EPS);
    }

    @Test
    void clearingTheLiveClipHandsTheComponentBackToItsReference() {
        AnimationComponent component = mounted(clipAt(2f));
        component.setClipName("asset");
        component.setLiveClip(() -> clipAt(5f));
        component.setTime(0f);
        assertEquals(5f, posedX(component), EPS);

        component.setLiveClip(null);
        component.setTime(0f);

        assertEquals(2f, posedX(component), EPS);
    }

    @Test
    void aLiveSupplierThatGoesEmptyStopsPosingRatherThanKeepingTheLastClip() {
        AnimationComponent component = mounted(null);
        Clip[] held = {clipAt(1f)};
        component.setLiveClip(() -> held[0]);
        component.setTime(0f);
        assertEquals(1f, posedX(component), EPS);

        held[0] = null;
        component.setTime(0f);

        assertNull(component.modelPose(), "no clip is not the same as the previous clip");
    }
}
