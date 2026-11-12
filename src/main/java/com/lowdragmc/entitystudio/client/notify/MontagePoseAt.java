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
 * <b>Where a bone was at a montage time that has passed.</b>
 *
 * <p>A {@link BoneLocator} over a pose sampled at an arbitrary position of a montage, rather than
 * over the live one. What needs it is the editor's effect scrub: an effect notify that is not
 * attached to anything is placed <b>once</b>, from the pose at the instant it fired, and a scrub
 * replays it long after the playhead has moved on. Asking the live pose there puts the effect
 * wherever the playhead happens to be, so dragging the timeline drags the effect along with it —
 * which is not what happens when the montage is played, and so not what the author is authoring.
 *
 * <p>⚠️ <b>Read-only.</b> Nothing here writes to the instance: not its playhead, not its blend, not
 * its section links, not its notify state. That is the whole reason it exists rather than the
 * obvious "move the montage there, look, and move it back" — the second one is indistinguishable
 * from playing for everything that watches a montage, and would fire notifies, accumulate root
 * motion and disturb the blend once per effect per frame of a drag.
 *
 * <p>It composes what was already there: {@link MontagePose#sampleAt} is the same sampling a server
 * with no graph does, {@link ModelPose#computeFrom} is the same local-to-model walk every pose
 * takes, and {@link PoseBoneLocator} is the same locator the live pose is read through — so a bone
 * resolved here and the same bone resolved live differ only in <i>when</i>.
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
     * A locator for {@code instance}'s pose at {@code at} seconds, or null when there is not enough
     * to pose with — no rig, no skeleton, or a montage that contributes nothing there.
     *
     * <p>{@code cache} is the caller's, kept across calls: it holds the clip bindings and sample
     * cursors, which is what makes a sample O(1) rather than a scan from the first key.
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
        // ⚠️ DEFAULT rather than the graph's mode: this pose is looked at, never moved with, so the
        // travel belongs in it. Taking it out would put every bone of a lunging clip short of where
        // the body was actually drawn — which is the error this class exists to remove.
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

    /**
     * Constant: this pose is sampled once, at construction, and never re-evaluated. Anything that
     * caches off the version is right to cache for ever — the answer cannot change.
     */
    @Override
    public int poseVersion() {
        return 1;
    }
}
