package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontagePose;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.PoseCopy;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Poses this rig as another one is posed (doc 76 §10.4): armour or clothes carrying the body's bones move as the body
 * does, and a weapon animated on the same skeleton as the body moves with the body's attack.
 *
 * <p>Each bone the leader also has (by name) takes the leader's bone as it is this frame, measured from this rig's
 * object as the leader's is from its own: put this rig's object where the leader's is (attach it with no offset) and
 * the bones coincide. A bone the leader does not have hangs from its parent by the track the leader's playing montage
 * has for it, at the same moment and weight, else by its rest pose — so one montage animates the body and the weapon's
 * own bones both, and its notifies fire once, on the leader.
 *
 * <p>The leader is the pose source this rig hangs from — the one driving what its object is attached to on another
 * mount, or its parent, or the nearest animated object above those — unless one is set from a script. With none, the
 * bones stand in their rest pose. A rig wanting animation of its own
 * as well has an Animation Blueprint instead, whose Slot can show the main blueprint's montages.
 *
 * @implNote Unreal's Leader Pose ({@code USkinnedMeshComponent::SetLeaderPoseComponent}), set on the rig rather than
 *     on each mesh: our bones are objects a pose source drives, which several meshes may share. Unreal gives a bone
 *     the leader lacks only its reference pose ({@code SkeletalRender.cpp}); the montage tracks are ours. A leader is
 *     read after it has posed because attached trees evaluate after what they hang from, Unreal's tick prerequisite.
 *     An object has one pose source, so there is no follower's own anim instance to keep ticking: Unreal's
 *     {@code bFollowerShouldTickPose} has nothing to act on.
 */
public class FollowPoseComponent extends PoseSourceComponent {

    public static final String TYPE = "follow_pose";

    @Configurable(name = "es.abp.skeleton")
    @ESAssetRef(ESAssetKinds.SKELETON_ID)
    private AssetRef skeleton = AssetRef.EMPTY;

    /** Set from a script; null to follow whatever this rig is attached to. */
    @Nullable
    private transient PoseSourceComponent leaderOverride;

    @Nullable
    private transient Skeleton resolvedSkeleton;

    @Nullable
    private transient String resolvedFor;

    private final transient AssetRetry retry = new AssetRetry();

    @Nullable
    private transient LocalPose local;

    @Nullable
    private transient ModelPose model;

    /** Whether {@link #model} is this frame's; the bones read their own transforms (the rest pose) while it is not. */
    private transient boolean posing;

    /** Whether {@link #local} holds the whole pose, the leader's bones included; worked out only when it is read. */
    private transient boolean localValid;

    private transient int poseVersion;

    /** For each of this rig's joints, the leader's joint of its name, or -1; for {@link #mappedTo}. */
    private transient int[] map = new int[0];

    @Nullable
    private transient Skeleton mappedFrom;

    @Nullable
    private transient Skeleton mappedTo;

    private transient int unmapped;

    private final transient MontagePose.Cache montageCache = new MontagePose.Cache();
    private final transient PoseCopy.Scratch scratch = new PoseCopy.Scratch();

    /** Decided on the frame's (or tick's) own thread for {@link #follow}, which may be a worker's. */
    @Nullable
    private transient PoseSourceComponent frameLeader;

    private transient RootMotionMode frameMode = RootMotionMode.DEFAULT;
    private transient boolean framePending;

    /** Whether the leader's pose is read as it is on the worker, or as {@link #leaderCopy} holds it. */
    private transient boolean frameLive = true;

    @Nullable
    private transient ModelPose leaderCopy;

    private transient boolean leaderCopyValid;

    /** The blueprint this rig is registered with on a server, which poses it on its own tick. */
    @Nullable
    private transient AnimationBlueprintComponent serverLeader;

    /**
     * Whether the leading blueprint has posed this rig since its own tick last ran, so that tick does not pose it again.
     * A flag rather than the game time: an entity ticked by hand (a test) ticks several times in one game tick.
     */
    private transient boolean posedByLeader;

    /** The leader last reported, so a change of leader is said once. */
    @Nullable
    private transient PoseSourceComponent reported;

    private transient boolean reportedNone;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- IPoseSource ----

    @Nullable
    @Override
    public Skeleton poseSkeleton() {
        return resolvedSkeleton;
    }

    @Nullable
    @Override
    public ModelPose modelPose() {
        return posing ? model : null;
    }

    @Override
    public int poseVersion() {
        return poseVersion;
    }

    @Nullable
    @Override
    public LocalPose animationPose() {
        return posing && localValid ? layeredOr(local) : null;
    }

    @Override
    public String skeletonRef() {
        return skeleton.ref();
    }

    public void setSkeletonRef(String skeletonRef) {
        setSkeleton(AssetRef.of(skeletonRef));
    }

    @ConfigSetter(field = "skeleton")
    public void setSkeleton(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(skeleton)) {
            return;
        }
        skeleton = next;
        resolvedFor = null;
        retry.reset();
        // as the clip player's: a rig put together by hand finds its bones once it names its skeleton
        if (hasNoBones()) {
            rebindByName();
            bindBones();
        }
    }

    // ---- the leader ----

    /**
     * Follows {@code newLeader} rather than what this rig is attached to; set nothing to follow the attachment again.
     *
     * @param newLeader the pose source to follow; nothing to follow the attachment again
     * @implNote Unreal's {@code SetLeaderPoseComponent}. Its Force Update is not here (the pose follows from the next
     *     frame), nor its Follower Should Tick Pose (see the class note). A leader this rig does not hang from is read
     *     as it was the frame before: Unreal's call adds a tick prerequisite, ours orders trees by attachment only.
     */
    @ScriptCallable(category = "es_anim", keywords = "leader pose master pose follow")
    public void setLeaderPoseComponent(@Nullable PoseSourceComponent newLeader) {
        leaderOverride = newLeader == this ? null : newLeader;
    }

    /**
     * The pose source this rig follows now, or nothing.
     *
     * @return the leader
     * @implNote Unreal's {@code LeaderPoseComponent}.
     */
    @Nullable
    @ScriptCallable(category = "es_anim", pure = true)
    public PoseSourceComponent getLeaderPoseComponent() {
        return findLeader();
    }

    /** The leader the last frame or tick took the pose from, without looking for it again: what a mesh draws by. */
    @Nullable
    PoseSourceComponent frameLeader() {
        return frameLeader;
    }

    @Nullable
    private PoseSourceComponent findLeader() {
        PoseSourceComponent set = leaderOverride;
        if (set != null) {
            return set.isActive() ? set : null;
        }
        return attachedParentSource(owner(), this);
    }

    // ---- per frame ----

    @Override
    public void updateFrame(float deltaSeconds) {
        prepare(false);
        PrefabInstance tree = tree();
        preparePostPose(tree != null && tree.isPlaying() ? deltaSeconds : 0f);
    }

    @Override
    public void evaluateFrame() {
        if (framePending) {
            framePending = false;
            follow();
        }
        runPostPose();
    }

    @Override
    public void afterFrame(float deltaSeconds) {
        endPostPoseFrame();
    }

    /**
     * A server poses this rig only when its leader posed this tick (a montage playing on a body set to pose on the
     * server); the client's frame does the rest. A blueprint leading it poses it itself, before its notifies read the
     * bones ({@link #poseOnLeadersTick}); this tick then leaves it be.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        PrefabInstance tree = tree();
        Level level = tree == null ? null : tree.level();
        if (level == null || level.isClientSide()) {
            return;
        }
        if (posedByLeader) {
            posedByLeader = false;
            return;
        }
        prepare(true);
        if (framePending) {
            framePending = false;
            follow();
        }
    }

    /** From the leading blueprint's server tick, as soon as it has posed. */
    void poseOnLeadersTick() {
        posedByLeader = true;
        prepare(true);
        if (framePending) {
            framePending = false;
            follow();
        }
    }

    /** Registers this rig with the blueprint that leads it on a server, and off the one that did. */
    private void serveFrom(@Nullable AnimationBlueprintComponent next) {
        AnimationBlueprintComponent was = serverLeader;
        if (was == next) {
            return;
        }
        if (was != null) {
            was.removeServerFollower(this);
        }
        serverLeader = next;
        if (next != null) {
            next.addServerFollower(this);
        }
    }

    /**
     * On this side's own thread: the skeleton, the leader and what to read of it. A leader not posed before this
     * frame's worker half runs (not a tree this one hangs from) is read as it last was, copied here.
     *
     * @param onTick a server's tick, where everything runs on this thread in order
     */
    private void prepare(boolean onTick) {
        resolve();
        PoseSourceComponent lead = findLeader();
        report(lead);
        if (onTick) {
            serveFrom(lead instanceof AnimationBlueprintComponent blueprint ? blueprint : null);
        }
        frameLeader = lead;
        frameMode = lead instanceof AnimationBlueprintComponent blueprint
                ? blueprint.montageRootMotionMode()
                : RootMotionMode.DEFAULT;
        frameLive = onTick || lead == null || posedBefore(lead);
        if (!frameLive) {
            ModelPose last = lead.modelPose();
            leaderCopy = last == null ? null : PoseCopy.snapshot(last, leaderCopy);
            leaderCopyValid = last != null;
            // its curves as they were too, here: on the worker they may be being written
            pushMorphCurves(lead instanceof AnimationBlueprintComponent blueprint ? blueprint : null);
        }
        framePending = resolvedSkeleton != null;
    }

    private void resolve() {
        String ref = skeleton.ref();
        if (ref.equals(resolvedFor) && (resolvedSkeleton != null || retry.waiting())) {
            return;
        }
        resolvedFor = ref;
        Skeleton found = ref.isEmpty() ? null : assets().get(ESAssetKinds.SKELETON, ref);
        if (found == null) {
            retry.failed();
        } else {
            retry.resolved();
        }
        if (found != resolvedSkeleton) {
            resolvedSkeleton = found;
            local = found == null ? null : new LocalPose(found.jointCount());
            model = found == null ? null : new ModelPose(found.jointCount());
            mappedTo = null;
            montageCache.clear();
            posing = false;
        }
    }

    /** Says once that there is nothing to follow, and once again whenever that changes. */
    private void report(@Nullable PoseSourceComponent lead) {
        boolean none = lead == null;
        if (lead == reported && none == reportedNone) {
            return;
        }
        reported = lead;
        reportedNone = none;
        PrefabInstance tree = tree();
        ESObject owner = owner();
        if (none && owner != null && tree != null && tree.entity() != null) {
            WarnOnce.warn(
                    "follow-pose-no-leader:" + owner.prefabId() + ":" + owner.name(),
                    "Follow Pose on '{}' in {} has nothing to follow: nothing its rig hangs from is animated (attach it"
                            + " to another mount's rig) and no leader is set, so its bones stand in their rest pose",
                    owner.name(),
                    owner.prefabId());
        }
    }

    /** The pose: the leader's bones as they are, this rig's own by the leader's montage, else at rest. */
    private void follow() {
        Skeleton mine = resolvedSkeleton;
        LocalPose pose = local;
        ModelPose out = model;
        PoseSourceComponent lead = frameLeader;
        Skeleton theirs = lead == null ? null : lead.poseSkeleton();
        ModelPose source = lead == null ? null : frameLive ? lead.modelPose() : leaderCopyValid ? leaderCopy : null;
        if (mine == null || pose == null || out == null) {
            posing = false;
            return;
        }
        if (theirs == null || source == null || source.size() != theirs.jointCount()) {
            if (posing) {
                posing = false;
                poseVersion++;
                pushMorphCurves(null);
            }
            return;
        }
        int[] joints = mapFor(mine, theirs);
        MontagePlayer montages = lead instanceof AnimationBlueprintComponent blueprint ? blueprint.montages() : null;
        boolean tracks = unmapped > 0
                && montages != null
                && MontagePose.evaluateSnapshot(montages, mine, frameMode, pose, montageCache);
        if (!tracks) {
            mine.copyBindPoseTo(pose);
        }
        // the leader's bones in local terms only for what reads them: rig layers and a physics blend
        boolean wantLocal = hasRigLayers() || physics().isBlending();
        for (int i = 0; i < joints.length; i++) {
            int parent = mine.joint(i).parent();
            Matrix4f parentModel = parent < 0 ? null : out.matrix(parent);
            if (joints[i] >= 0) {
                Matrix4fc at = source.matrix(joints[i]);
                if (wantLocal) {
                    PoseCopy.setLocal(pose, i, parentModel, at, scratch);
                }
                out.matrix(i).set(at);
            } else {
                PoseCopy.compose(pose, i, parentModel, out.matrix(i));
            }
        }
        localValid = wantLocal;
        if (wantLocal) {
            applyRigLayers(mine, pose, out);
            physics().blend();
        }
        posing = true;
        poseVersion++;
        if (frameLive) {
            pushMorphCurves(lead instanceof AnimationBlueprintComponent blueprint ? blueprint : null);
        }
    }

    private int[] mapFor(Skeleton mine, Skeleton theirs) {
        if (mine != mappedTo || theirs != mappedFrom) {
            map = PoseCopy.byName(mine, theirs);
            int missing = 0;
            for (int joint : map) {
                if (joint < 0) {
                    missing++;
                }
            }
            unmapped = missing;
            mappedTo = mine;
            mappedFrom = theirs;
        }
        return map;
    }

    /** The leader's curves onto this tree's morph targets of their names; none to follow, they go back to zero. */
    private void pushMorphCurves(@Nullable AnimationBlueprintComponent lead) {
        ESObject owner = owner();
        if (owner != null) {
            AnimationBlueprintComponent.pushMorphCurves(owner.root(), lead == null ? null : lead.instance());
        }
    }

    @Override
    protected void onPhysicsPose() {
        poseVersion++;
    }

    @Override
    public void onDisable() {
        posing = false;
        framePending = false;
        serveFrom(null);
        super.onDisable();
    }

    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        resolvedFor = null;
    }

    /** Whether the bones show the leader's pose now, rather than their rest pose. */
    public boolean isFollowing() {
        return posing;
    }
}
