package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every pose source's section (an animation component, an animation blueprint): whether it is posing anything and
 * whether the pose reaches the body. Shown above the blueprint's own section for a blueprint, and above the clip
 * player's for a plain animation component.
 *
 * <p>Client only, and said so: the server does not run poses (doc 16 §4.1), so this is this machine's copy, the one
 * the body is drawn from.
 */
public final class PoseSourceDebugger implements ComponentDebugger<PoseSourceComponent> {

    public static final PoseSourceDebugger INSTANCE = new PoseSourceDebugger();

    private PoseSourceDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.pose_source";
    }

    @Override
    public void describe(DebugContext<PoseSourceComponent> context, List<DebugLine> into) {
        PoseSourceComponent source = context.local();
        if (source == null) {
            return;
        }
        Skeleton skeleton = source.poseSkeleton();
        if (skeleton == null) {
            into.add(new DebugLine("  no skeleton — nothing to pose", BAD));
            return;
        }
        into.add(new DebugLine("Pose", HEADING));
        int joints = skeleton.jointCount();
        int bound = source.boundBoneCount();
        // fewer bound than the skeleton has is a joint with no object to move — often deliberate (a
        // helper joint nothing hangs off), sometimes a rename that broke the binding; worth the colour
        into.add(new DebugLine(
                "  " + joints + " joints, " + bound + " bound to objects", bound < joints ? MODIFIED : WHITE));
        into.add(new DebugLine("  pose #" + source.poseVersion(), DIM));
        physics(source.physics(), into);
    }

    /** At most this many bodies listed one by one; the rest counted */
    private static final int LISTED = 24;

    /**
     * The physics half (doc 56 §20.13): what is simulating and how much of it the pose takes, what pulls it to the
     * animation, and whether the level's limit on moving ragdolls holds it. Nothing for a source with no physics asset.
     */
    private static void physics(PoseSourcePhysics physics, List<DebugLine> into) {
        PhysicsAssetInstance bodies = physics.instance();
        if (physics.physicsAsset() == null && bodies == null) {
            return;
        }
        into.add(new DebugLine("Physics", HEADING));
        if (bodies == null) {
            into.add(new DebugLine("  no bodies made — nothing has asked for them", DIM));
            return;
        }
        boolean held = physics.isHeld();
        int simulating = 0, asleep = 0, following = 0, off = 0;
        for (int i = 0; i < bodies.bodyCount(); i++) {
            if (!bodies.isLive(i)) {
                continue;
            }
            if (bodies.isDisabled(i)) {
                off++;
            } else if (!bodies.isSimulating(i)) {
                following++;
            } else {
                simulating++;
                if (!held && !bodies.body(i).isAwake()) {
                    asleep++;
                }
            }
        }
        into.add(new DebugLine(
                "  " + simulating + " simulating" + (asleep > 0 ? " (" + asleep + " asleep)" : "") + ", " + following
                        + " following the animation" + (off > 0 ? ", " + off + " off" : ""),
                simulating > 0 ? MODIFIED : WHITE));
        String ragdoll =
                switch (physics.ragdoll()) {
                    case MOVING -> "a ragdoll, moving";
                    case RESTING -> held ? "a ragdoll, held" : "a ragdoll, at rest";
                    case NONE -> null;
                };
        if (ragdoll != null) {
            into.add(new DebugLine("  " + ragdoll, held ? BAD : WHITE));
        }
        if (held && physics.scene() instanceof LevelPhysicsScene level) {
            into.add(new DebugLine(
                    "  held where it lies: this level moves " + level.movingRagdollLimit()
                            + " ragdolls at most, and it fell first — a push, a wake or standing up lets it go",
                    DIM));
        }
        int listed = 0, unlisted = 0;
        for (int i = 0; i < bodies.bodyCount(); i++) {
            if (!bodies.isLive(i) || !bodies.isSimulating(i) && !bodies.isDisabled(i)) {
                continue;
            }
            if (listed == LISTED) {
                unlisted++;
                continue;
            }
            listed++;
            String bone = bodies.bodySource(i).bone;
            String state = bodies.isDisabled(i)
                    ? "off"
                    : held ? "held" : bodies.body(i).isAwake() ? "awake" : "asleep";
            into.add(new DebugLine("    " + bone + "  w " + fixed(physics.bodyBlendWeight(bone)) + "  " + state, DIM));
        }
        if (unlisted > 0) {
            into.add(new DebugLine("    … " + unlisted + " more", DIM));
        }
        Map<Object, int[]> pulled = new LinkedHashMap<>();
        Map<Object, Float> strengths = new LinkedHashMap<>();
        physics.forEachPull((owner, bone, data, strength) -> {
            pulled.computeIfAbsent(owner, o -> new int[1])[0]++;
            strengths.put(owner, strength);
        });
        for (Map.Entry<Object, int[]> pull : pulled.entrySet()) {
            Object owner = pull.getKey();
            String who = owner instanceof ESComponent component
                    ? DebugNames.componentWithPath(component)
                    : owner.getClass().getSimpleName();
            into.add(new DebugLine(
                    "  pulled to the animation by " + who + ": " + pull.getValue()[0] + " bodies, strength ×"
                            + fixed(strengths.get(owner)),
                    WHITE));
        }
        into.add(new DebugLine(
                "  " + (physics.meetsEntities() ? "meets entities" : "entities pass through")
                        + " · gravity " + (physics.isGravityEnabled() ? "on" : "off")
                        + " · kinematic bones "
                        + physics.kinematicBonesUpdate().name().toLowerCase(Locale.ROOT),
                DIM));
    }

    private static String fixed(float value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
