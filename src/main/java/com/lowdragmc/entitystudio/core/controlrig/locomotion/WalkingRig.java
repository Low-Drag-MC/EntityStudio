package com.lowdragmc.entitystudio.core.controlrig.locomotion;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigNullElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.units.RigIk;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A rig that walks: legs with no walking animation at all, stepping after the body wherever it is carried.
 *
 * <p>A rig written in Java, and an example of one: a {@link RigLocomotor} decides where each foot is, and each leg
 * is reached for its foot with FABRIK. It is told which bones are legs ({@link Config}) and works on any skeleton
 * that has them, with any number of legs.
 *
 * <p>What it does each frame: takes where the rig stands in the world as the place the body is meant to be, lets the
 * locomotor step the feet after it, tilts and bobs the body by what the feet are doing, and bends each leg to its
 * foot.
 *
 * <p>A foot's home, where it stands when the body is at rest, is where its marker bone is in the pose that comes in
 * when the rig first solves: the stance of whatever animation is under the rig, or the rig's initial pose when no
 * pose comes in. Not always the initial pose, which is where a character was modelled and for many is not a pose it
 * could stand in (arms out, legs straight).
 */
public final class WalkingRig implements RigLogic {

    /**
     * One leg.
     *
     * @param firstBone  the bone at the hip
     * @param lastBone   the last bone of the leg, whose far end is the foot
     * @param footMarker a bone standing where the foot is: in the initial pose it says how far past
     *                   {@code lastBone} the leg ends, and in the pose that comes in, where the foot stands at rest.
     *                   An IK target bone beside the leg, or a foot bone at its end
     * @param footSet    which group of feet it steps with ({@link Config#footSetPhaseOffsets})
     */
    public record Leg(String firstBone, String lastBone, String footMarker, int footSet) {}

    /** What the rig is told about the character it is on. */
    public static final class Config {
        /** The bone the body hangs from, tilted and bobbed by the walk; empty for none. */
        public String pelvisBone = "";

        public final List<Leg> legs = new ArrayList<>();
        /**
         * One entry per group of feet: how far into the stride the group runs behind the first, 0 to 1. Feet of one
         * group alternate, so a pair of legs is a group, and for six legs the middle pair half a stride behind the
         * other two gives the two tripods an insect walks on.
         */
        public float[] footSetPhaseOffsets = {0f};

        public final RigLocomotor.Settings settings = new RigLocomotor.Settings();
        /** The radius a foot is cast at the ground with, in world units. */
        public float footRadius = 0.05f;
        /**
         * How high over the ground a planted foot's marker rides, in world units. Not a number, the default, takes
         * the height each marker has over where the rig stands in the pose it starts from: an ankle's, in a pose that
         * stands on the ground. A number is for a pose whose feet are not all on it, and zero for a leg ending in a
         * point.
         */
        public float footHeight = Float.NaN;
        /**
         * How far in front of its home a foot comes down, as a part of the ground the body covers while that foot
         * is planted. A half spreads a planted foot's travel evenly before and behind its home; nothing has every
         * foot trailing a body that is carried.
         */
        public float stepAhead = 0.5f;
        /** A move of the body further than this in one frame is a teleport: the feet are put down, not walked. */
        public float teleportDistance = 8f;
        /** How near the foot a leg has to get, in rig units. */
        public float reachPrecision = 0.001f;

        public int reachIterations = 16;
    }

    /** The input variable for how high a foot is lifted in a step, in world units: the configured height to begin with. */
    public static final String STEP_HEIGHT = "Step Height";
    /** The input variable for how far the body is raised over where the pose has it, in world units; negative lowers. */
    public static final String BODY_HEIGHT = "Body Height";

    /**
     * A rig definition that walks {@code config}'s legs on whatever skeleton it is bound to. It has two input
     * variables, {@link #STEP_HEIGHT} and {@link #BODY_HEIGHT}, for whoever hosts it to set as the walk goes.
     */
    public static ControlRigDefinition definition(Config config) {
        float stepHeight = config.settings.stepping.stepHeight;
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input(STEP_HEIGHT, RigType.FLOAT, stepHeight).input(BODY_HEIGHT, RigType.FLOAT, 0f))
                .logic(() -> new WalkingRig(config))
                .build();
    }

    private static final class LegState {
        RigTransformElement[] chain = new RigTransformElement[0];
        int count;
        final RigIk.FabrikWork work = new RigIk.FabrikWork();
        RigBoneElement marker;
        int footSet;
        float reachError;
    }

    private final Config config;
    private final RigLocomotor locomotor = new RigLocomotor();
    private final List<LegState> legs = new ArrayList<>();
    private RigBoneElement pelvis;
    private boolean started;
    /** How long the body's speed takes to be believed. */
    private static final float VELOCITY_EASE_SECONDS = 0.08f;

    private final Trs rootGoal = new Trs();
    private final Trs lastRootGoal = new Trs();
    private final Trs leadGoal = new Trs();
    /** How fast the body is being carried over the ground, in world units a second. */
    private final Vector3f velocity = new Vector3f();

    private final Trs pelvisRest = new Trs();
    private final Trs scratch = new Trs();
    private final Trs target = new Trs();
    private final Quaternionf tilt = new Quaternionf();
    private final Vector3f point = new Vector3f();
    private final Vector3f noPeel = new Vector3f();

    /**
     * This instance's own settings: the configured ones, with what its variables say over them. The configured ones
     * are every instance's, and not this one's to write to.
     */
    private final RigLocomotor.Settings settings = new RigLocomotor.Settings();

    private int stepHeightVariable = -1;
    private int bodyHeightVariable = -1;

    public WalkingRig(Config config) {
        this.config = config;
        settings.set(config.settings);
    }

    /** The simulation, for a debugger or a test. */
    public RigLocomotor locomotor() {
        return locomotor;
    }

    /** How fast it takes the body to be carried over the ground, in world units a second: what it steps ahead by. */
    public Vector3f bodyVelocity() {
        return velocity;
    }

    /** How many of the legs it was told about it found; foot {@code i} of the simulation is leg {@code i}. */
    public int legCount() {
        return legs.size();
    }

    /**
     * How far the end of leg {@code i} was from its foot on the last solve, in rig units: nothing while the leg
     * reaches, and the shortfall when the foot is further off than the leg is long.
     */
    public float reachError(int leg) {
        return legs.get(leg).reachError;
    }

    @Override
    public boolean supports(String event) {
        return event.equals(RigEvents.CONSTRUCTION) || event.equals(RigEvents.FORWARDS_SOLVE);
    }

    /** Finds the legs' bones and stands a null at each foot, for the leg to be reached to. */
    @Override
    public void construction(RigContext context) {
        RigHierarchy h = context.hierarchy();
        legs.clear();
        started = false;
        // -1 on a definition made some other way than definition(), which then walks as configured
        stepHeightVariable = floatVariable(context, STEP_HEIGHT);
        bodyHeightVariable = floatVariable(context, BODY_HEIGHT);
        pelvis = config.pelvisBone.isEmpty() ? null : h.findBone(config.pelvisBone);
        if (pelvis == null && !config.pelvisBone.isEmpty()) {
            context.report(RigContext.Severity.WARNING, "no bone called " + config.pelvisBone + " to carry the body");
        }
        List<RigTransformElement> chain = new ArrayList<>();
        for (Leg leg : config.legs) {
            RigBoneElement first = h.findBone(leg.firstBone());
            RigBoneElement last = h.findBone(leg.lastBone());
            RigBoneElement marker = h.findBone(leg.footMarker());
            if (first == null || last == null || marker == null) {
                context.report(
                        RigContext.Severity.WARNING,
                        "leg " + leg.firstBone() + " to " + leg.lastBone() + " is missing a bone and will not walk");
                continue;
            }
            chain.clear();
            RigTransformElement at = last;
            while (at != null && at != first) {
                chain.add(0, at);
                at = at.firstParent();
            }
            if (at == null) {
                context.report(
                        RigContext.Severity.WARNING,
                        leg.lastBone() + " does not hang under " + leg.firstBone() + ", so that leg will not walk");
                continue;
            }
            chain.add(0, first);
            h.getInitialGlobalTransform(marker, scratch);
            RigNullElement foot = context.controller().addNull(leg.lastBone() + "_foot", last, scratch, true);
            chain.add(foot);
            LegState state = new LegState();
            state.chain = chain.toArray(new RigTransformElement[0]);
            state.count = chain.size();
            state.marker = marker;
            state.footSet = leg.footSet();
            legs.add(state);
        }
    }

    @Override
    public void forwardsSolve(RigContext context) {
        if (legs.isEmpty()) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        // The walker works in world units: where the rig stands and which way it faces, without the rig's own
        // scale, which is in where its feet and its pelvis are instead.
        rootGoal.set(context.toWorldTransform());
        rootGoal.scale.set(1f, 1f, 1f);
        if (!started) {
            start(context);
        }
        // said per call and not written into the settings, which every instance of this rig shares
        boolean teleport = rootGoal.translation.distance(lastRootGoal.translation) > config.teleportDistance;
        float dt = context.deltaTime();
        if (teleport) {
            velocity.zero();
        } else if (dt > 1e-5f) {
            float vx = (rootGoal.translation.x - lastRootGoal.translation.x) / dt;
            float vz = (rootGoal.translation.z - lastRootGoal.translation.z) / dt;
            // No faster than the walker can walk. After a frame that took long the time handed to an animation is
            // cut short while the body has covered all of it, and the two divided are a speed nothing moved at.
            float speed = (float) Math.sqrt(vx * vx + vz * vz);
            float top = settings.movement.speedMax;
            if (speed > top && speed > 1e-6f) {
                vx *= top / speed;
                vz *= top / speed;
            }
            // eased: a body moves once a tick and is drawn between ticks, so its speed frame to frame is in steps
            float blend = 1f - (float) Math.exp(-dt / VELOCITY_EASE_SECONDS);
            velocity.x += (vx - velocity.x) * blend;
            velocity.z += (vz - velocity.z) * blend;
        }
        lastRootGoal.set(rootGoal);
        // The walker is told the body is ahead of where it is: by the ground it covers while a foot is in the air,
        // which is when that foot's landing was chosen, and by part of what it covers while the foot is planted, so
        // that the foot comes down in front of its home and is left behind it by as much. The walker this is taken
        // from needs no such thing: its body follows its feet. Here the body is carried.
        float air = locomotor.airFraction();
        float ahead = (air + config.stepAhead * (1f - air)) * locomotor.strideSeconds();
        leadGoal.set(rootGoal);
        leadGoal.translation.add(velocity.x * ahead, 0f, velocity.z * ahead);
        if (stepHeightVariable >= 0) {
            settings.stepping.stepHeight = Math.max(0f, context.variables().getFloat(stepHeightVariable));
        }
        locomotor.simulate(settings, leadGoal, dt, context.world(), teleport);

        if (pelvis != null) {
            // the body stays where the pose has it over the ground and takes the walk's bob and tilt: the walker's
            // own idea of where the body is trails the feet, and here the body is carried, not following
            h.getGlobalTransform(pelvis, scratch);
            float worldPerRigUnit = Math.abs(context.toWorldTransform().scale.y);
            float raised = bodyHeightVariable < 0 ? 0f : context.variables().getFloat(bodyHeightVariable);
            scratch.translation.y +=
                    (locomotor.pelvisBob() + raised) / (worldPerRigUnit > 1e-6f ? worldPerRigUnit : 1f);
            tilt.set(rootGoal.rotation)
                    .conjugate()
                    .mul(locomotor.bodyWorld().rotation)
                    .normalize();
            tilt.mul(scratch.rotation, scratch.rotation).normalize();
            h.setGlobalTransform(pelvis, scratch, true);
        }

        for (int i = 0, n = legs.size(); i < n; i++) {
            LegState leg = legs.get(i);
            context.toRig(locomotor.foot(i).currentWorld(), target);
            RigIk.fabrik(
                    h,
                    leg.chain,
                    leg.count,
                    target,
                    config.reachPrecision,
                    1f,
                    true,
                    config.reachIterations,
                    false,
                    leg.work);
            h.getGlobalTransform(leg.chain[leg.count - 1], scratch);
            leg.reachError = scratch.translation.distance(target.translation);
            if (context.draw().isEnabled()) {
                point.set(target.translation);
                context.draw().point(point, locomotor.foot(i).isInSwingPhase() ? 0xFFFFC040 : 0xFF40FF80, 6f);
            }
        }
    }

    private static int floatVariable(RigContext context, String name) {
        int index = context.variables().index(name);
        return index >= 0 && context.variables().type(index) == RigType.FLOAT ? index : -1;
    }

    /** Takes the pose the rig holds now, the one that came in, as how the character stands. */
    private void start(RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (pelvis != null) {
            h.getGlobalTransform(pelvis, pelvisRest);
        } else {
            pelvisRest.identity();
        }
        context.toWorld(pelvisRest, scratch);
        locomotor.reset(rootGoal, scratch);
        int[] sets = new int[Math.max(1, config.footSetPhaseOffsets.length)];
        for (int i = 0; i < sets.length; i++) {
            sets[i] = locomotor.addFootSet(i < config.footSetPhaseOffsets.length ? config.footSetPhaseOffsets[i] : 0f);
        }
        for (int i = 0, n = legs.size(); i < n; i++) {
            LegState leg = legs.get(i);
            h.getGlobalTransform(leg.marker, scratch);
            context.toWorld(scratch, target);
            if (!Float.isNaN(config.footHeight)) {
                target.translation.y = rootGoal.translation.y + config.footHeight;
            }
            int set = sets[Math.max(0, Math.min(leg.footSet, sets.length - 1))];
            locomotor.addFoot(set, target, config.footRadius, noPeel);
        }
        lastRootGoal.set(rootGoal);
        velocity.zero();
        started = true;
    }
}
