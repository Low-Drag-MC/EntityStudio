package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePose;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import org.jetbrains.annotations.Nullable;

/**
 * Where a bone was at a montage time that has passed: a {@link BoneLocator} over a pose sampled at an arbitrary
 * position of a montage rather than the live one. For the editor's effect scrub: an unattached effect notify is placed
 * once, from the pose at the instant it fired, and a scrub replays it after the playhead has moved on. Asking the live
 * pose there would drag the effect along with the timeline, which is not what happens when the montage is played.
 *
 * <p>Read-only: nothing here writes to the instance (playhead, blend, section links, notify state). That is why it
 * exists rather than "move the montage there, look, and move it back", which is indistinguishable from playing for
 * everything that watches a montage and would fire notifies, accumulate root motion and disturb the blend once per
 * effect per frame of a drag.
 *
 * <p>It composes what was there — {@link MontagePose#sampleAt} (the sampling a server with no graph does),
 * {@link ModelPose#computeFrom} and {@link PoseBoneLocator} (the locator the live pose is read through) — so a bone
 * resolved here and live differ only in when.
 */
public final class MontagePoseAt implements IPoseSource {

    private final Skeleton skeleton;
    private final ESObject rig;
    private final LocalPose local;
    private final ModelPose model;
    private final PoseBoneLocator locator = new PoseBoneLocator(this);

    private MontagePoseAt(Skeleton skeleton, ESObject rig, int joints) {
        this.skeleton = skeleton;
        this.rig = rig;
        this.local = new LocalPose(joints);
        this.model = new ModelPose(joints);
    }

    /**
     * A locator for {@code instance}'s pose at {@code at} seconds, or null when there is not enough to pose with — no
     * rig, no skeleton, or a montage that contributes nothing there. {@code cache} is the caller's, kept across calls:
     * its clip bindings and sample cursors make a sample O(1) rather than a scan from the first key.
     */
    @Nullable
    public static BoneLocator of(
            MontageInstance instance,
            float at,
            @Nullable Skeleton skeleton,
            @Nullable ESObject rig,
            MontagePose.Cache cache) {
        if (skeleton == null || rig == null || !instance.isValid()) {
            return null;
        }
        MontagePoseAt source = new MontagePoseAt(skeleton, rig, skeleton.jointCount());
        // DEFAULT rather than the graph's mode: this pose is looked at, never moved with, so the travel belongs in
        // it. Taking it out would put every bone of a lunging clip short of where the body was drawn
        if (!MontagePose.sampleAt(instance, at, skeleton, RootMotionMode.DEFAULT, source.local, cache)) {
            return null;
        }
        source.model.computeFrom(skeleton, source.local);
        return source.locator;
    }

    @Override
    public Skeleton poseSkeleton() {
        return skeleton;
    }

    @Override
    public ModelPose modelPose() {
        return model;
    }

    @Override
    public ESObject poseRoot() {
        return rig;
    }

    /** Constant: this pose is sampled once and never re-evaluated, so a cache keyed on the version holds for ever. */
    @Override
    public int poseVersion() {
        return 1;
    }
}
