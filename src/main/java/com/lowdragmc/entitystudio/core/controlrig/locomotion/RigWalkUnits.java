package com.lowdragmc.entitystudio.core.controlrig.locomotion;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Walking on any number of legs, as nodes: one that says where each foot is this frame, and three that make the
 * settings it is told how to walk by. What a rig's graph does with the feet (reach each leg for its own, with
 * whatever solver suits the leg) is the graph's.
 *
 * <p>The walk is a simulation ({@link RigLocomotor}) carried along by where the rig stands in the world. The body is
 * taken to be carried by whatever moves the character and not by its feet, so the feet are told the body is a little
 * ahead of where it is, by the ground it covers while a foot is in the air.
 *
 * @implNote Unreal's {@code FRigUnit_Locomotor} (the experimental Locomotor plugin), whose pins these are; the
 *     stepping ahead and the capped speed are ours, for a body that is carried (design doc 70 §10).
 */
public final class RigWalkUnits {

    private RigWalkUnits() {}

    /** How long the body's speed takes to be believed. */
    private static final float VELOCITY_EASE_SECONDS = 0.08f;

    // ----------------------------------------------------------------------------------------------- settings

    /**
     * How fast the walk goes and how readily it steps.
     *
     * @param minimumStepLength a foot steps once its home is further than this from where it is planted
     * @param speedMax          the fastest the feet follow, in world units a second
     * @param speedMin          the slowest a foot moves once it has set off
     * @param phaseSpeedMax     strides a second at top speed
     * @param phaseSpeedMin     strides a second at bottom speed
     * @param acceleration      how fast the walk picks up speed
     * @param deceleration      how fast it loses it
     * @param teleport          puts every foot at its home at once, with no steps, for as long as it is on
     */
    @RigUnit(id = "walk.movement_settings", name = "Movement Settings", category = "Locomotion", pure = true)
    public static void movementSettings(
            @RigUnit.Pin(value = "0.1") float minimumStepLength,
            @RigUnit.Pin(value = "0.8") float speedMax,
            @RigUnit.Pin(value = "0.5") float speedMin,
            @RigUnit.Pin(value = "4") float phaseSpeedMax,
            @RigUnit.Pin(value = "1") float phaseSpeedMin,
            @RigUnit.Pin(value = "1") float acceleration,
            @RigUnit.Pin(value = "0.3") float deceleration,
            boolean teleport,
            @RigUnit.Out RigLocomotor.MovementSettings settings) {
        settings.minimumStepLength = minimumStepLength;
        settings.speedMax = speedMax;
        settings.speedMin = speedMin;
        settings.phaseSpeedMax = phaseSpeedMax;
        settings.phaseSpeedMin = phaseSpeedMin;
        settings.acceleration = acceleration;
        settings.deceleration = deceleration;
        settings.teleport = teleport;
    }

    /**
     * How a step looks.
     *
     * @param percentOfStrideInAir     the part of a stride a foot spends in the air at bottom speed, 0.1 to 0.95
     * @param airExtensionAtMaxSpeed   how much more of the stride is in the air at top speed
     * @param stepHeight               how high a foot lifts
     * @param stepEaseIn               how gently a foot leaves the ground
     * @param stepEaseOut              how gently it comes down
     * @param enableFootCollision      whether feet in the air keep their targets off other feet
     * @param footCollisionGlobalScale how much room each foot keeps, as a multiple of its own radius
     * @param enableGroundCollision    whether feet are put down onto the ground under them
     * @param maxCollisionHeight       how far above and below a foot's target the ground is looked for
     * @param orientFootToGroundPitch  how much of the ground's slope a foot takes on, fore and aft
     * @param orientFootToGroundRoll   and side to side
     */
    @RigUnit(id = "walk.step_settings", name = "Step Settings", category = "Locomotion", pure = true)
    public static void stepSettings(
            @RigUnit.Pin(value = "0.35") float percentOfStrideInAir,
            @RigUnit.Pin(value = "0.2") float airExtensionAtMaxSpeed,
            @RigUnit.Pin(value = "0.1") float stepHeight,
            @RigUnit.Pin(value = "0.5") float stepEaseIn,
            @RigUnit.Pin(value = "0.2") float stepEaseOut,
            boolean enableFootCollision,
            @RigUnit.Pin(value = "1") float footCollisionGlobalScale,
            @RigUnit.Pin(value = "true") boolean enableGroundCollision,
            @RigUnit.Pin(value = "0.3") float maxCollisionHeight,
            @RigUnit.Pin(value = "0.8") float orientFootToGroundPitch,
            @RigUnit.Pin(value = "0.5") float orientFootToGroundRoll,
            @RigUnit.Out RigLocomotor.StepSettings settings) {
        settings.percentOfStrideInAir = percentOfStrideInAir;
        settings.airExtensionAtMaxSpeed = airExtensionAtMaxSpeed;
        settings.stepHeight = stepHeight;
        settings.stepEaseIn = stepEaseIn;
        settings.stepEaseOut = stepEaseOut;
        settings.enableFootCollision = enableFootCollision;
        settings.footCollisionGlobalScale = footCollisionGlobalScale;
        settings.enableGroundCollision = enableGroundCollision;
        settings.maxCollisionHeight = maxCollisionHeight;
        settings.orientFootToGroundPitch = orientFootToGroundPitch;
        settings.orientFootToGroundRoll = orientFootToGroundRoll;
    }

    /**
     * How the body rides on the feet.
     *
     * @param rotationStiffness   how hard the body is pulled to the tilt of the ground under its feet
     * @param rotationDamping     how quickly that settles
     * @param leadAmount          how far ahead of the feet the body is pushed, in frames of the feet's own motion
     * @param leadDampingHalfLife how long that push takes to halve
     * @param bobOffset           how much lower the body rides while walking than standing
     * @param bobStiffness        how hard the body is pulled to that height
     * @param bobDamping          how quickly that settles
     * @param orientToGroundPitch how much of the ground's slope the body takes on; negative leans against it
     * @param orientToGroundRoll  and side to side
     */
    @RigUnit(id = "walk.pelvis_settings", name = "Pelvis Settings", category = "Locomotion", pure = true)
    public static void pelvisSettings(
            @RigUnit.Pin(value = "40") float rotationStiffness,
            @RigUnit.Pin(value = "0.9") float rotationDamping,
            @RigUnit.Pin(value = "3") float leadAmount,
            @RigUnit.Pin(value = "0.1") float leadDampingHalfLife,
            @RigUnit.Pin(value = "-0.04") float bobOffset,
            @RigUnit.Pin(value = "150") float bobStiffness,
            @RigUnit.Pin(value = "1.25") float bobDamping,
            @RigUnit.Pin(value = "-0.3") float orientToGroundPitch,
            @RigUnit.Pin(value = "-0.3") float orientToGroundRoll,
            @RigUnit.Out RigLocomotor.PelvisSettings settings) {
        settings.rotationStiffness = rotationStiffness;
        settings.rotationDamping = rotationDamping;
        settings.leadAmount = leadAmount;
        settings.leadDampingHalfLife = leadDampingHalfLife;
        settings.bobOffset = bobOffset;
        settings.bobStiffness = bobStiffness;
        settings.bobDamping = bobDamping;
        settings.orientToGroundPitch = orientToGroundPitch;
        settings.orientToGroundRoll = orientToGroundRoll;
    }

    // --------------------------------------------------------------------------------------------- the walk

    /** What a walk remembers from frame to frame: the simulation, and the body's place and speed. */
    public static final class Walk {
        private final RigLocomotor locomotor = new RigLocomotor();
        private final RigLocomotor.Settings settings = new RigLocomotor.Settings();

        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;
        private RigElementKey[] markerKeys = new RigElementKey[0];
        private RigTransformElement[] markers = new RigTransformElement[0];
        /** For each foot marker handed in, the simulation's foot for it, or -1 for one that is not there. */
        private int[] footOf = new int[0];

        private int markerCount;
        private int footCount;

        @Nullable
        private RigElementKey pelvisKey;

        @Nullable
        private RigTransformElement pelvis;

        private boolean started;
        private final Trs rootGoal = new Trs();
        private final Trs lastRootGoal = new Trs();
        private final Trs leadGoal = new Trs();
        private final Vector3f velocity = new Vector3f();
        private final Trs pelvisRest = new Trs();
        private final Trs scratch = new Trs();
        private final Trs target = new Trs();
        private final Vector3f noPeel = new Vector3f();

        /** The simulation, for a debugger or a test. */
        public RigLocomotor locomotor() {
            return locomotor;
        }

        /** How fast the body is taken to be carried over the ground, in world units a second. */
        public Vector3f bodyVelocity() {
            return velocity;
        }

        /** How many of the feet it was told about it found. */
        public int footCount() {
            return footCount;
        }

        /** The simulation's foot for the marker at {@code index} of those handed in, or -1. */
        public int footOf(int index) {
            return index < markerCount ? footOf[index] : -1;
        }

        /** Whether what was found last time is still what is being asked for. */
        private boolean resolvedFor(RigHierarchy h, RigElementKey pelvisBone, RigArray footMarkers) {
            if (hierarchy != h
                    || topology != h.topologyVersion()
                    || markerCount != footMarkers.size()
                    || !pelvisBone.equals(pelvisKey)) {
                return false;
            }
            for (int i = 0; i < markerCount; i++) {
                if (!markerKeys[i].equals(footMarkers.get(i))) {
                    return false;
                }
            }
            return true;
        }

        private void resolve(RigContext context, RigElementKey pelvisBone, RigArray footMarkers) {
            RigHierarchy h = context.hierarchy();
            hierarchy = h;
            topology = h.topologyVersion();
            pelvisKey = pelvisBone;
            pelvis = h.find(pelvisBone) instanceof RigTransformElement transform ? transform : null;
            if (pelvis == null && pelvisBone.isValid()) {
                context.report(
                        RigContext.Severity.WARNING, "Locomotor: the rig has no " + pelvisBone + " to carry the body");
            }
            markerCount = footMarkers.size();
            if (markers.length < markerCount) {
                markers = Arrays.copyOf(markers, markerCount);
                markerKeys = Arrays.copyOf(markerKeys, markerCount);
                footOf = Arrays.copyOf(footOf, markerCount);
            }
            footCount = 0;
            for (int i = 0; i < markerCount; i++) {
                RigElementKey key = footMarkers.get(i);
                markerKeys[i] = key;
                if (h.find(key) instanceof RigTransformElement transform) {
                    markers[i] = transform;
                    footOf[i] = footCount++;
                } else {
                    markers[i] = null;
                    footOf[i] = -1;
                    // a key that names nothing is a leg left out on purpose, by a graph that found it wanting
                    if (key.isValid()) {
                        context.report(
                                RigContext.Severity.WARNING,
                                "Locomotor: the rig has no " + key + " to mark a foot, and that leg will not walk");
                    }
                }
            }
            // found anew, the walk starts anew: from the pose there is now
            started = false;
        }

        /** Takes the pose the rig holds now, the one that came in, as how the character stands. */
        private void start(
                RigContext context,
                RigArray footSets,
                RigArray setPhaseOffsets,
                float footRadius,
                boolean markerFootHeight,
                float footHeight) {
            RigHierarchy h = context.hierarchy();
            if (pelvis != null) {
                h.getGlobalTransform(pelvis, pelvisRest);
            } else {
                pelvisRest.identity();
            }
            context.toWorld(pelvisRest, scratch);
            locomotor.reset(rootGoal, scratch);
            int setCount = Math.max(1, setPhaseOffsets.size());
            int firstSet = -1;
            for (int i = 0; i < setCount; i++) {
                int set = locomotor.addFootSet(i < setPhaseOffsets.size() ? setPhaseOffsets.getFloat(i) : 0f);
                if (i == 0) {
                    firstSet = set;
                }
            }
            for (int i = 0; i < markerCount; i++) {
                if (footOf[i] < 0) {
                    continue;
                }
                h.getGlobalTransform(markers[i], scratch);
                context.toWorld(scratch, target);
                if (!markerFootHeight) {
                    target.translation.y = rootGoal.translation.y + footHeight;
                }
                int set = i < footSets.size() ? footSets.getInt(i) : 0;
                locomotor.addFoot(firstSet + Math.max(0, Math.min(set, setCount - 1)), target, footRadius, noPeel);
            }
            lastRootGoal.set(rootGoal);
            velocity.zero();
            started = true;
        }
    }

    /**
     * Walks: says where each foot is this frame, stepping them in turn after the body as the rig is carried over the
     * ground, and how the body rides on them.
     *
     * <p>How the character stands is taken from the pose the rig holds the first time this runs, which is the pose
     * that came in: where each foot marker is then is that foot's home. Run it before anything moves the legs.
     *
     * @param pelvis           the bone that carries the body, for the walk to start from; may name nothing
     * @param footMarkers      for each foot, an element that is where the foot rests when the character stands
     * @param footSets         for each foot, which set it steps with; feet of a set take turns
     * @param setPhaseOffsets  for each set, how far through a stride it starts, from 0 to 1
     * @param footRadius       how big a foot is, for finding the ground and keeping feet apart
     * @param markerFootHeight each foot rests as high above where the rig stands as its marker is in the pose
     *                         that came in; off, every foot rests at {@code footHeight}
     * @param footHeight       how far above where the rig stands a foot rests, with {@code markerFootHeight} off
     * @param stepAhead        how much of the ground covered while a foot is planted it steps ahead by, 0 to 1
     * @param teleportDistance the rig moved further than this in a frame was put there, and the feet go with it
     * @param stepHeight       how high a foot lifts; below zero for what the step settings say
     * @param bodyHeight       how much higher the body rides, in world units
     * @param feet             where each foot is, in the rig's space, for the foot of each marker in turn
     * @param swinging         for each foot, whether it is in the air
     * @param lift             how far to raise the body from where the pose has it, in the rig's units
     * @param tilt             how to turn the body from how the pose has it
     */
    @RigUnit(id = "walk.locomotor", name = "Locomotor", category = "Locomotion", keywords = "walk,legs,feet,gait,step")
    public static void locomotor(
            RigElementKey pelvis,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray footMarkers,
            @RigUnit.Pin(elements = int.class) RigArray footSets,
            @RigUnit.Pin(elements = float.class) RigArray setPhaseOffsets,
            RigLocomotor.MovementSettings movement,
            RigLocomotor.StepSettings stepping,
            RigLocomotor.PelvisSettings pelvisSettings,
            @RigUnit.Pin(value = "0.1") float footRadius,
            @RigUnit.Pin(value = "true") boolean markerFootHeight,
            float footHeight,
            @RigUnit.Pin(value = "0.5") float stepAhead,
            @RigUnit.Pin(value = "8") float teleportDistance,
            @RigUnit.Pin(value = "-1") float stepHeight,
            float bodyHeight,
            @RigUnit.Out @RigUnit.Pin(elements = Trs.class) RigArray feet,
            @RigUnit.Out @RigUnit.Pin(elements = boolean.class) RigArray swinging,
            @RigUnit.Out FloatRef lift,
            @RigUnit.Out Quaternionf tilt,
            @RigUnit.State Walk walk,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (!walk.resolvedFor(h, pelvis, footMarkers)) {
            walk.resolve(context, pelvis, footMarkers);
        }
        int count = walk.markerCount;
        feet.resize(count);
        swinging.resize(count);
        lift.value = 0f;
        tilt.identity();
        if (walk.footCount == 0) {
            return;
        }
        RigLocomotor locomotor = walk.locomotor;
        RigLocomotor.Settings settings = walk.settings;
        // its own copy: the ones handed in are the graph's, and the step height is changed below
        settings.movement.set(movement);
        settings.stepping.set(stepping);
        settings.pelvis.set(pelvisSettings);
        // The walker works in world units: where the rig stands and which way it faces, without the rig's own
        // scale, which is in where its feet and its pelvis are instead.
        Trs rootGoal = walk.rootGoal;
        rootGoal.set(context.toWorldTransform());
        rootGoal.scale.set(1f, 1f, 1f);
        if (!walk.started) {
            walk.start(context, footSets, setPhaseOffsets, footRadius, markerFootHeight, footHeight);
        }
        Trs lastRootGoal = walk.lastRootGoal;
        Vector3f velocity = walk.velocity;
        // said per call and not written into the settings handed in
        boolean teleport = rootGoal.translation.distance(lastRootGoal.translation) > teleportDistance;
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
        float ahead = (air + stepAhead * (1f - air)) * locomotor.strideSeconds();
        Trs leadGoal = walk.leadGoal;
        leadGoal.set(rootGoal);
        leadGoal.translation.add(velocity.x * ahead, 0f, velocity.z * ahead);
        if (stepHeight >= 0f) {
            settings.stepping.stepHeight = stepHeight;
        }
        locomotor.simulate(settings, leadGoal, dt, context.world(), teleport);

        // the body stays where the pose has it over the ground and takes the walk's bob and tilt: the walker's own
        // idea of where the body is trails the feet, and here the body is carried, not following
        float worldPerRigUnit = Math.abs(context.toWorldTransform().scale.y);
        lift.value = (locomotor.pelvisBob() + bodyHeight) / (worldPerRigUnit > 1e-6f ? worldPerRigUnit : 1f);
        tilt.set(rootGoal.rotation)
                .conjugate()
                .mul(locomotor.bodyWorld().rotation)
                .normalize();
        for (int i = 0; i < count; i++) {
            int foot = walk.footOf[i];
            if (foot < 0) {
                feet.<Trs>get(i).identity();
                swinging.setInt(i, 0);
            } else {
                context.toRig(locomotor.foot(foot).currentWorld(), feet.get(i));
                swinging.setInt(i, locomotor.foot(foot).isInSwingPhase() ? 1 : 0);
            }
        }
    }
}
