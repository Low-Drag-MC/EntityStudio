package com.lowdragmc.entitystudio.core.controlrig.locomotion;

import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.SpringInterp;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Procedural walking for any number of feet: given where the body is meant to be, it decides when each foot lifts,
 * where it comes down, how it arcs through the air, and where that leaves the body.
 *
 * <p><b>How it walks.</b> Every foot has a home: where it stood, relative to the goal, when it was added. A foot
 * stays planted until its home has got further than a minimum step away, then waits for its turn. Turns come from a
 * phase that runs from 0 to 1 once a stride: feet in the same set alternate half a stride apart, and each set has an
 * offset of its own. While its phase is in the swing part a foot travels from where it was planted towards a target
 * at most one stride towards home, lifted along a sine arc, and both ends are dropped onto the ground with a sphere
 * cast. The body is put at the average of the feet, tilted to the ground under them, pushed a little ahead of them
 * while speeding up, and bobbed by how high the feet are lifted.
 *
 * <p><b>What it leaves to the caller.</b> Bending the legs: this answers with where the feet and the pelvis should
 * be, in world space, and the rig reaches for them with whatever IK suits its legs.
 *
 * <p>Everything is in world space and world units, up is +Y, and the body faces its own -Z. One instance per walker;
 * it is the walker's memory. Nothing here allocates once the feet are added.
 *
 * @implNote Unreal's experimental Locomotor plugin ({@code FLocomotor}, {@code LocomotorCore.cpp}), ported function by
 *     function. Differences: Unreal's is written for Z up and a body facing +Y, and for centimetres, so the defaults
 *     here are its defaults over a hundred; the two rotations taken off a ground normal are normalised after they are
 *     scaled, where Unreal multiplies the unnormalised lerps; movement styles, spine and head are declared there and
 *     do nothing ({@code //TODO}), and are not here at all.
 */
public final class RigLocomotor {

    /** How fast it goes and how readily it steps. */
    public static final class MovementSettings {
        /** These settings as a value of rig graphs: what a walking node is handed, made by a node of its own. */
        public static final RigType<MovementSettings> TYPE = RigType.object(
                "walk_movement_settings", MovementSettings.class, MovementSettings::new, MovementSettings::set);

        /** A foot steps once its home is further than this from where it is planted. */
        public float minimumStepLength = 0.10f;

        public float speedMax = 0.8f;
        public float speedMin = 0.5f;
        /** Strides per second at top speed and at bottom speed; the stride is the speed over this. */
        public float phaseSpeedMax = 4f;

        public float phaseSpeedMin = 1f;
        public float acceleration = 1f;
        public float deceleration = 0.3f;
        /** Puts every foot at its home at once, with no steps: after the walker was moved, not walked. */
        public boolean teleport;

        public MovementSettings set(MovementSettings other) {
            minimumStepLength = other.minimumStepLength;
            speedMax = other.speedMax;
            speedMin = other.speedMin;
            phaseSpeedMax = other.phaseSpeedMax;
            phaseSpeedMin = other.phaseSpeedMin;
            acceleration = other.acceleration;
            deceleration = other.deceleration;
            teleport = other.teleport;
            return this;
        }
    }

    /** How a step looks. */
    public static final class StepSettings {
        public static final RigType<StepSettings> TYPE =
                RigType.object("walk_step_settings", StepSettings.class, StepSettings::new, StepSettings::set);

        /** The part of a stride a foot spends in the air at bottom speed, 0.1 to 0.95. */
        public float percentOfStrideInAir = 0.35f;
        /** How much more of the stride is in the air at top speed. */
        public float airExtensionAtMaxSpeed = 0.2f;

        public float stepHeight = 0.10f;
        public float stepEaseIn = 0.5f;
        public float stepEaseOut = 0.2f;
        /** Whether feet in the air keep their targets off other feet. */
        public boolean enableFootCollision;

        public float footCollisionGlobalScale = 1f;
        /** Whether targets are dropped onto the ground. */
        public boolean enableGroundCollision = true;
        /** How far above and below a target the ground is looked for. */
        public float maxCollisionHeight = 0.30f;
        /** How much of the ground's slope a foot takes on, fore and aft and side to side. */
        public float orientFootToGroundPitch = 0.8f;

        public float orientFootToGroundRoll = 0.5f;

        public StepSettings set(StepSettings other) {
            percentOfStrideInAir = other.percentOfStrideInAir;
            airExtensionAtMaxSpeed = other.airExtensionAtMaxSpeed;
            stepHeight = other.stepHeight;
            stepEaseIn = other.stepEaseIn;
            stepEaseOut = other.stepEaseOut;
            enableFootCollision = other.enableFootCollision;
            footCollisionGlobalScale = other.footCollisionGlobalScale;
            enableGroundCollision = other.enableGroundCollision;
            maxCollisionHeight = other.maxCollisionHeight;
            orientFootToGroundPitch = other.orientFootToGroundPitch;
            orientFootToGroundRoll = other.orientFootToGroundRoll;
            return this;
        }
    }

    /** How the body rides on the feet. */
    public static final class PelvisSettings {
        public static final RigType<PelvisSettings> TYPE =
                RigType.object("walk_pelvis_settings", PelvisSettings.class, PelvisSettings::new, PelvisSettings::set);

        public float rotationStiffness = 40f;
        public float rotationDamping = 0.9f;
        /** How far ahead of the feet the body is pushed, in frames of the feet's own motion. */
        public float leadAmount = 3f;

        public float leadDampingHalfLife = 0.1f;
        /** How much lower the body rides while walking than standing. */
        public float bobOffset = -0.04f;

        public float bobStiffness = 150f;
        public float bobDamping = 1.25f;
        /** How much of the ground's slope the body takes on. Negative leans against the slope. */
        public float orientToGroundPitch = -0.3f;

        public float orientToGroundRoll = -0.3f;

        public PelvisSettings set(PelvisSettings other) {
            rotationStiffness = other.rotationStiffness;
            rotationDamping = other.rotationDamping;
            leadAmount = other.leadAmount;
            leadDampingHalfLife = other.leadDampingHalfLife;
            bobOffset = other.bobOffset;
            bobStiffness = other.bobStiffness;
            bobDamping = other.bobDamping;
            orientToGroundPitch = other.orientToGroundPitch;
            orientToGroundRoll = other.orientToGroundRoll;
            return this;
        }
    }

    /** Everything a step of the simulation is told. */
    public static final class Settings {
        public final MovementSettings movement = new MovementSettings();
        public final StepSettings stepping = new StepSettings();
        public final PelvisSettings pelvis = new PelvisSettings();

        /**
         * Takes every number of {@code other}: for a walker that changes some of its settings as it goes, and so
         * needs a set of its own rather than the one it was configured with, which other walkers hold too.
         */
        public Settings set(Settings other) {
            movement.set(other.movement);
            stepping.set(other.stepping);
            pelvis.set(other.pelvis);
            return this;
        }
    }

    /** One foot: what it was told when it was added, and where it is in its stride. */
    public static final class Foot {
        /** The radius it is cast at the ground with, and keeps other feet away by. */
        float collisionRadius;
        /** How far the heel peels up at the start of a swing, as Euler angles in degrees. */
        final Vector3f maxHeelPeel = new Vector3f();
        /** Half a stride for every other foot of a set. */
        float staticPhaseOffset;

        int footSetIndex;

        float targetPhase;
        float currentPhase = 1f;
        float footPhaseWhenSwingEnds = 0.5f;
        boolean atRest = true;
        boolean inSwingPhase;
        boolean unplantingThisTick;
        boolean wantsToStep;
        float prevToFinalTargetDistance;
        final Trs initialRelativeToRootGoal = new Trs();
        final Trs initialRelativeToBody = new Trs();
        final Trs initialWorld = new Trs();
        float currentStrideHeight;
        final Trs strideOriginWorld = new Trs();
        final Trs plantedWorld = new Trs();
        final Trs currentTargetWorld = new Trs();
        final Vector3f targetSpringValue = new Vector3f();
        final SpringInterp.VectorState targetSpring = new SpringInterp.VectorState();
        final Trs finalTargetWorld = new Trs();
        final Vector3f currentWorldFlatPosition = new Vector3f();
        final Vector3f currentWorldFlatPositionNoEase = new Vector3f();
        final Trs currentWorld = new Trs();
        float currentHeightOffset;
        final Quaternionf rotationSpringValue = new Quaternionf();
        final SpringInterp.QuatState rotationSpring = new SpringInterp.QuatState();

        /** Where the foot is now, in world space. */
        public Trs currentWorld() {
            return currentWorld;
        }

        /** Where it is heading, while it is in the air. */
        public Trs currentTargetWorld() {
            return currentTargetWorld;
        }

        /** Where it was last planted. */
        public Trs plantedWorld() {
            return plantedWorld;
        }

        /** Its home: where it would stand with the body at rest where the goal is now. */
        public Trs homeWorld() {
            return finalTargetWorld;
        }

        /** Whether it is in the air. */
        public boolean isInSwingPhase() {
            return inSwingPhase;
        }

        /** Whether it is planted with no step due. */
        public boolean isAtRest() {
            return atRest;
        }

        /** Where it is in its stride, 0 to 1; the swing is the part below {@link #phaseWhenSwingEnds}. */
        public float phase() {
            return currentPhase;
        }

        public float phaseWhenSwingEnds() {
            return footPhaseWhenSwingEnds;
        }

        /** How high it is lifted right now. */
        public float heightOffset() {
            return currentHeightOffset;
        }
    }

    private static final Vector3fc UP = new Vector3f(0f, 1f, 0f);
    private static final float MAX_TIME_STEP = 1f / 120f;
    private static final float MIN_TIME_STEP = MAX_TIME_STEP / 4f;

    private final Trs initialRootGoalWorld = new Trs();
    private final List<Foot> feet = new ArrayList<>();
    private float[] setPhaseOffsets = new float[4];
    private int[] setSizes = new int[4];
    private int setCount;

    // ---- pelvis
    private final Trs pelvisInitialWorld = new Trs();
    private final Trs pelvisCurrentWorld = new Trs();
    private final Trs initialBodyWorld = new Trs();
    private final Trs currentBodyWorld = new Trs();
    private final Trs previousBodyTargetWorld = new Trs();
    private final Trs currentBodyTargetWorld = new Trs();
    private final Vector3f bodyLead = new Vector3f();
    private final Quaternionf bodyRotationValue = new Quaternionf();
    private final SpringInterp.QuatState bodyRotationSpring = new SpringInterp.QuatState();
    private float bobValue;
    private final SpringInterp.FloatState bobSpring = new SpringInterp.FloatState();

    private float currentGlobalPhase;
    private float currentPhaseSpeed;
    private float currentSpeed;
    private float currentPercentOfMaxSpeed;
    private float currentStrideLength;
    private boolean fullyAtRest = true;
    private boolean accelerating = true;
    private float accumulatedTimeToSimulate;
    private boolean postInitialized;

    // ---- what one step is given
    private Settings settings;
    /** Whether the step being made puts the feet at their homes. */
    private boolean teleport;
    /** A teleport asked for, the settings' flag or the caller's, that no step has been made with yet. */
    private boolean pendingTeleport;

    private final Trs rootGoal = new Trs();
    private float dt;
    private RigWorld world = RigWorld.NONE;

    // ---- scratch
    private final RigWorld.Hit hit = new RigWorld.Hit();
    private final Trs scratchA = new Trs();
    private final Trs scratchB = new Trs();
    private final Trs newTarget = new Trs();
    private final Vector3f v0 = new Vector3f();
    private final Vector3f v1 = new Vector3f();
    private final Vector3f v2 = new Vector3f();
    private final Vector3f forward = new Vector3f();
    private final Vector3f side = new Vector3f();
    private final Vector3f normal = new Vector3f();
    private final Quaternionf pitch = new Quaternionf();
    private final Quaternionf roll = new Quaternionf();
    private final Quaternionf q0 = new Quaternionf();
    private final Quaternionf q1 = new Quaternionf();
    private final Quaternionf identity = new Quaternionf();

    /** Forgets every foot and starts over from a body standing at these two places. */
    public void reset(Trs initialRootGoalWorld, Trs initialWorldPelvis) {
        this.initialRootGoalWorld.set(initialRootGoalWorld);
        pelvisInitialWorld.set(initialWorldPelvis);
        feet.clear();
        setCount = 0;
        currentGlobalPhase = 0f;
        currentSpeed = 0f;
        currentPhaseSpeed = 0f;
        currentPercentOfMaxSpeed = 0f;
        fullyAtRest = true;
        accelerating = true;
        accumulatedTimeToSimulate = 0f;
        pendingTeleport = false;
        postInitialized = false;
    }

    /**
     * Adds a group of feet that take turns among themselves: a pair of legs, or every leg on one tripod.
     *
     * @param phaseOffset how far into the stride this group runs behind the first, 0 to 1
     * @return the group's index
     */
    public int addFootSet(float phaseOffset) {
        postInitialized = false;
        if (setCount == setPhaseOffsets.length) {
            setPhaseOffsets = java.util.Arrays.copyOf(setPhaseOffsets, setCount * 2);
            setSizes = java.util.Arrays.copyOf(setSizes, setCount * 2);
        }
        setPhaseOffsets[setCount] = ((phaseOffset % 1f) + 1f) % 1f;
        setSizes[setCount] = 0;
        return setCount++;
    }

    /**
     * Adds a foot to a group. Feet of a group alternate: the first, third, fifth step together, half a stride from
     * the second, fourth, sixth.
     *
     * @param initialWorldFoot where it stands now, which becomes its home relative to the body
     * @return the foot's index among all feet, or {@code -1} for a group that does not exist
     */
    public int addFoot(int footSetIndex, Trs initialWorldFoot, float collisionRadius, Vector3fc maxHeelPeelDegrees) {
        postInitialized = false;
        if (footSetIndex < 0 || footSetIndex >= setCount) {
            return -1;
        }
        Foot foot = new Foot();
        foot.collisionRadius = collisionRadius;
        foot.maxHeelPeel.set(maxHeelPeelDegrees);
        foot.staticPhaseOffset = setSizes[footSetIndex]++ % 2 == 0 ? 0f : 0.5f;
        foot.footSetIndex = footSetIndex;
        foot.initialRelativeToRootGoal.relativeTo(initialWorldFoot, initialRootGoalWorld);
        foot.initialWorld.set(initialWorldFoot);
        foot.currentWorld.set(initialWorldFoot);
        foot.currentWorldFlatPosition.set(initialWorldFoot.translation);
        foot.currentWorldFlatPositionNoEase.set(initialWorldFoot.translation);
        foot.currentTargetWorld.set(initialWorldFoot);
        foot.rotationSpringValue.set(initialWorldFoot.rotation);
        foot.plantedWorld.set(initialWorldFoot);
        foot.finalTargetWorld.set(initialWorldFoot);
        foot.strideOriginWorld.set(initialWorldFoot);
        feet.add(foot);
        return feet.size() - 1;
    }

    public boolean hasFeet() {
        return !feet.isEmpty();
    }

    public int footCount() {
        return feet.size();
    }

    public Foot foot(int index) {
        return feet.get(index);
    }

    /** Where the pelvis should be, in world space. */
    public Trs pelvisWorld() {
        return pelvisCurrentWorld;
    }

    /** The body: the average of the feet, turned as the goal is, tilted and led. */
    public Trs bodyWorld() {
        return currentBodyWorld;
    }

    /**
     * How far the pelvis is lifted or dropped by the walk right now: already part of {@link #pelvisWorld}, and here
     * by itself for a rig that carries its body some other way and wants only the bob.
     */
    public float pelvisBob() {
        return bobValue;
    }

    /** Where in the stride the whole walker is, 0 to 1. */
    public float phase() {
        return currentGlobalPhase;
    }

    public float speed() {
        return currentSpeed;
    }

    /** How long one stride takes at the pace it is walking at now, in seconds; nothing before it has walked. */
    public float strideSeconds() {
        return currentPhaseSpeed < 1e-4f ? 0f : 1f / currentPhaseSpeed;
    }

    /** The part of a stride a foot that lifts now spends in the air, at the pace it is walking at now. */
    public float airFraction() {
        if (settings == null) {
            return 0.5f;
        }
        StepSettings stepping = settings.stepping;
        float atMin = clamp(stepping.percentOfStrideInAir, 0.1f, 0.95f);
        float atMax = clamp(atMin + clamp(stepping.airExtensionAtMaxSpeed, 0f, 0.95f), atMin, 0.95f);
        return atMin + (atMax - atMin) * currentPercentOfMaxSpeed;
    }

    /** Whether every foot is planted with no step due. */
    public boolean isFullyAtRest() {
        return fullyAtRest;
    }

    /**
     * Moves the simulation on by {@code deltaTime}, in steps of at most a 120th of a second so that a slow frame
     * walks the same as fast ones.
     *
     * @param currentWorldRootGoal where the body is meant to be now; the feet step to follow it
     * @param world                what the feet are dropped onto
     */
    public void simulate(Settings settings, Trs currentWorldRootGoal, float deltaTime, RigWorld world) {
        simulate(settings, currentWorldRootGoal, deltaTime, world, false);
    }

    /**
     * {@link #simulate(Settings, Trs, float, RigWorld)}, for a caller that decides frame by frame whether the walker
     * was moved rather than walked, and whose settings are shared with other walkers and so not its to write to.
     *
     * @param teleport puts every foot at its home this call, as {@link MovementSettings#teleport} does
     */
    public void simulate(
            Settings settings, Trs currentWorldRootGoal, float deltaTime, RigWorld world, boolean teleport) {
        if (!initialize()) {
            return;
        }
        this.settings = settings;
        pendingTeleport |= teleport || settings.movement.teleport;
        this.world = world == null ? RigWorld.NONE : world;
        rootGoal.set(currentWorldRootGoal);
        accumulatedTimeToSimulate += deltaTime;
        if (pendingTeleport && accumulatedTimeToSimulate <= MIN_TIME_STEP) {
            // A teleport does not wait for a step to be due. A call may be too short for one (a paused frame,
            // more frames a second than steps), and the caller says "teleport" on the one call the walker
            // moved in: dropped there, the feet would walk the whole way back. One short step, on time
            // borrowed from the calls that follow.
            step(MIN_TIME_STEP);
        }
        while (accumulatedTimeToSimulate > MIN_TIME_STEP) {
            step(Math.min(accumulatedTimeToSimulate, MAX_TIME_STEP));
        }
    }

    private void step(float seconds) {
        dt = seconds;
        accumulatedTimeToSimulate -= seconds;
        teleport = pendingTeleport;
        pendingTeleport = false;
        updateWorldSpeedAndPhase();
        updateFeetTargets();
        animateFeet();
        updateBody();
        animatePelvis();
    }

    private boolean initialize() {
        if (!postInitialized) {
            if (feet.isEmpty()) {
                return false;
            }
            pelvisCurrentWorld.set(pelvisInitialWorld);
            calculateBodyTransform(initialRootGoalWorld, initialBodyWorld);
            currentBodyWorld.set(initialBodyWorld);
            currentBodyTargetWorld.set(initialBodyWorld);
            previousBodyTargetWorld.set(initialBodyWorld);
            bodyLead.set(0f);
            bodyRotationValue.set(initialBodyWorld.rotation);
            bodyRotationSpring.reset();
            bobValue = 0f;
            bobSpring.reset();
            for (int i = 0, n = feet.size(); i < n; i++) {
                Foot foot = feet.get(i);
                foot.initialRelativeToBody.relativeTo(foot.initialWorld, initialBodyWorld);
            }
            postInitialized = true;
        }
        return !feet.isEmpty();
    }

    private void calculateBodyTransform(Trs goal, Trs out) {
        float x = 0f;
        float y = 0f;
        float z = 0f;
        int n = feet.size();
        for (int i = 0; i < n; i++) {
            Vector3f p = feet.get(i).currentWorldFlatPositionNoEase;
            x += p.x;
            y += p.y;
            z += p.z;
        }
        out.rotation.set(goal.rotation);
        out.translation.set(x / n, y / n, z / n);
    }

    private void updateWorldSpeedAndPhase() {
        MovementSettings movement = settings.movement;
        // how far is the pelvis from where it would be if it rode on the goal?
        scratchA.relativeTo(pelvisInitialWorld, initialRootGoalWorld);
        scratchB.mul(rootGoal, scratchA);
        float distanceToGoal = scratchB.translation.distance(pelvisCurrentWorld.translation);
        boolean goalFurtherThanSingleStride = distanceToGoal > movement.minimumStepLength * 2f;
        // the distance it takes to slow to the bottom speed from here
        float stoppingDistance =
                (movement.speedMin * movement.speedMin - currentSpeed * currentSpeed) / (-movement.deceleration * 2f);
        boolean goalBeyondStoppingDistance = distanceToGoal > stoppingDistance;
        accelerating = goalFurtherThanSingleStride && goalBeyondStoppingDistance;
        float acceleration = accelerating ? movement.acceleration : -movement.deceleration;
        currentSpeed = clamp(currentSpeed + acceleration * dt, movement.speedMin, movement.speedMax);
        float range = movement.speedMax - movement.speedMin;
        currentPercentOfMaxSpeed = Math.abs(range) < 1e-8f
                ? (currentSpeed >= movement.speedMax ? 1f : 0f)
                : clamp((currentSpeed - movement.speedMin) / range, 0f, 1f);
        currentPhaseSpeed =
                movement.phaseSpeedMin + (movement.phaseSpeedMax - movement.phaseSpeedMin) * currentPercentOfMaxSpeed;
        currentStrideLength = currentSpeed / currentPhaseSpeed;
        if (fullyAtRest) {
            currentGlobalPhase = 0f;
        } else {
            currentGlobalPhase = wrapPhase(currentGlobalPhase + currentPhaseSpeed * dt);
        }
    }

    private void updateFeetTargets() {
        MovementSettings movement = settings.movement;
        StepSettings stepping = settings.stepping;
        int n = feet.size();
        for (int i = 0; i < n; i++) {
            Foot foot = feet.get(i);
            foot.finalTargetWorld.mul(rootGoal, foot.initialRelativeToRootGoal);
            if (teleport) {
                foot.currentWorld.set(foot.finalTargetWorld);
                foot.plantedWorld.set(foot.finalTargetWorld);
                foot.currentTargetWorld.set(foot.finalTargetWorld);
                foot.rotationSpringValue.set(foot.finalTargetWorld.rotation);
                foot.rotationSpring.reset();
                foot.atRest = true;
                foot.inSwingPhase = foot.unplantingThisTick = foot.wantsToStep = false;
                continue;
            }
            if (stepping.enableGroundCollision) {
                projectToGround(foot, foot.finalTargetWorld, normal);
            }
            foot.prevToFinalTargetDistance = foot.finalTargetWorld.translation.distance(foot.plantedWorld.translation);
        }
        if (teleport) {
            return;
        }

        boolean anyFeetWantToStep = false;
        for (int i = 0; i < n; i++) {
            Foot foot = feet.get(i);
            foot.wantsToStep = foot.prevToFinalTargetDistance > movement.minimumStepLength;
            anyFeetWantToStep |= foot.wantsToStep;
        }

        // starting from a standstill: the foot furthest from home goes first
        if (fullyAtRest && anyFeetWantToStep) {
            float furthest = -1f;
            int furthestFoot = 0;
            for (int i = 0; i < n; i++) {
                if (feet.get(i).prevToFinalTargetDistance > furthest) {
                    furthest = feet.get(i).prevToFinalTargetDistance;
                    furthestFoot = i;
                }
            }
            // Each foot starts by where its turn is as the furthest lifts, its group's offset included. Unreal leaves
            // the group's offset out here and has the phase catch up afterwards, which for a group half a stride
            // off is a foot standing a whole stride before it first lifts: nothing to see where the body waits for
            // its feet, and a leg pulled straight where the body is carried on without them.
            float first = phaseOffsetOf(feet.get(furthestFoot));
            currentGlobalPhase = wrapPhase(-first);
            for (int i = 0; i < n; i++) {
                Foot foot = feet.get(i);
                foot.targetPhase = wrapPhase(phaseOffsetOf(foot) - first);
                foot.currentPhase = startingPhase(foot.targetPhase);
                foot.footPhaseWhenSwingEnds = 0.5f;
            }
        }

        for (int i = 0; i < n; i++) {
            Foot foot = feet.get(i);
            boolean wasInSwing = foot.inSwingPhase;
            foot.inSwingPhase = foot.currentPhase < foot.footPhaseWhenSwingEnds;
            foot.atRest = !foot.inSwingPhase && !foot.wantsToStep;
            foot.unplantingThisTick = !wasInSwing && foot.inSwingPhase;
        }

        float phaseBlendRate = currentPhaseSpeed * 2f * dt;
        for (int i = 0; i < n; i++) {
            Foot foot = feet.get(i);
            if (foot.atRest) {
                foot.currentPhase = foot.targetPhase = 1f;
            } else {
                foot.targetPhase = wrapPhase(currentGlobalPhase + phaseOffsetOf(foot));
                foot.currentPhase = blendTowardsTargetPhase(foot.currentPhase, foot.targetPhase, phaseBlendRate);
            }
            // locked in for the length of the step, so a change of speed mid-air does not move the landing
            if (foot.unplantingThisTick) {
                float inAirAtMin = clamp(stepping.percentOfStrideInAir, 0.1f, 0.95f);
                float extension = clamp(stepping.airExtensionAtMaxSpeed, 0f, 0.95f);
                float inAirAtMax = clamp(inAirAtMin + extension, inAirAtMin, 0.95f);
                foot.footPhaseWhenSwingEnds = inAirAtMin + (inAirAtMax - inAirAtMin) * currentPercentOfMaxSpeed;
            }
        }

        for (int i = 0; i < n; i++) {
            Foot foot = feet.get(i);
            if (!foot.inSwingPhase) {
                continue;
            }
            if (foot.unplantingThisTick) {
                // from where the foot's rest pose reaches, not from where it was planted, which may be behind that
                foot.strideOriginWorld.mul(currentBodyWorld, foot.initialRelativeToBody);
                projectToGround(foot, foot.strideOriginWorld, normal);
                float minStrideHeight = stepping.stepHeight * 0.2f;
                foot.currentStrideHeight =
                        minStrideHeight + (stepping.stepHeight - minStrideHeight) * currentPercentOfMaxSpeed;
            }
            // a stride from the origin towards home, or all the way if home is nearer
            newTarget.identity();
            v0.set(foot.finalTargetWorld.translation).sub(foot.strideOriginWorld.translation);
            float toFinal = v0.length();
            float stepLength = Math.min(toFinal, currentStrideLength);
            if (toFinal > 1e-8f) {
                v0.mul(stepLength / toFinal);
            } else {
                v0.set(0f);
            }
            newTarget.translation.set(foot.strideOriginWorld.translation).add(v0);
            if (stepping.enableGroundCollision) {
                projectToGround(foot, newTarget, normal);
                pitchRollFromNormal(normal, stepping.orientFootToGroundPitch, stepping.orientFootToGroundRoll);
                pitch.mul(roll, newTarget.rotation).mul(foot.finalTargetWorld.rotation);
            } else {
                newTarget.rotation.set(foot.finalTargetWorld.rotation);
            }

            // the first target of a step is taken whole; after that it only ever moves nearer home, on a spring:
            // a step is something committed to, not something that turns on the spot
            if (foot.unplantingThisTick) {
                foot.targetSpringValue.set(newTarget.translation);
                foot.targetSpring.reset();
            } else {
                float oldToFinal =
                        foot.finalTargetWorld.translation.distanceSquared(foot.currentTargetWorld.translation);
                float newToFinal = foot.finalTargetWorld.translation.distanceSquared(newTarget.translation);
                if (newToFinal < oldToFinal) {
                    SpringInterp.interp(
                            foot.targetSpringValue, newTarget.translation, foot.targetSpring, 10f, 2f, dt, 1f, 0f);
                    newTarget.translation.set(foot.targetSpringValue);
                    if (stepping.enableGroundCollision) {
                        // The spring smooths the height along with the rest, and where the ground is a step the
                        // smoothed height is inside the step: dropped onto the ground again, where it now is.
                        // Unreal leaves it, which on its terrain is a slope's worth of error.
                        projectToGround(foot, newTarget, v0);
                    }
                } else {
                    newTarget.translation.set(foot.currentTargetWorld.translation);
                }
            }
            foot.currentTargetWorld.set(newTarget);
        }

        if (stepping.enableFootCollision) {
            for (int i = 0; i < n; i++) {
                resolveFootToFootCollision(feet.get(i));
            }
        }

        // a target pushed so close to the planted foot that the step would be nothing is not taken
        float threshold = movement.minimumStepLength * 0.5f;
        threshold *= threshold;
        fullyAtRest = true;
        for (int i = 0; i < n; i++) {
            Foot foot = feet.get(i);
            if (foot.inSwingPhase
                    && foot.plantedWorld.translation.distanceSquared(foot.currentTargetWorld.translation) < threshold) {
                foot.atRest = true;
                foot.inSwingPhase = false;
                foot.currentPhase = foot.targetPhase = 1f;
            }
            fullyAtRest &= foot.atRest;
        }
    }

    /**
     * The phase a foot starts a walk at, given how far into the stride its turn is as the first foot lifts. A phase
     * below a half is a foot in the air that far through its step, which a foot standing still is not, so a turn
     * that falls there cannot simply be taken as the phase:
     * <ul>
     *   <li>its turn is now, or began less than the quarter stride a phase catches up
     *       ({@link #blendTowardsTargetPhase}): it lifts with the first;
     *   <li>its turn began longer ago than that: it stands, at the phase a resting foot has, until its turn comes
     *       round again;
     *   <li>its turn is still to come: it stands until then.
     * </ul>
     */
    private static float startingPhase(float turn) {
        if (turn <= 0.25f) {
            return 0f;
        }
        return turn < 0.5f ? 1f : turn;
    }

    /** How far into the stride a foot's turn is: its own half stride or none, and its group's offset. */
    private float phaseOffsetOf(Foot foot) {
        int set = Math.max(0, Math.min(foot.footSetIndex, setCount - 1));
        return foot.staticPhaseOffset + setPhaseOffsets[set];
    }

    private void resolveFootToFootCollision(Foot foot) {
        if (!foot.inSwingPhase) {
            return;
        }
        float scale = settings.stepping.footCollisionGlobalScale;
        for (int i = 0, n = feet.size(); i < n; i++) {
            Foot other = feet.get(i);
            if (other == foot) {
                continue;
            }
            // as circles on the floor; a planted foot does not give way
            float invMassB = other.inSwingPhase ? 1f : 0f;
            float totalInvMass = 1f + invMassB;
            Vector3f a = foot.currentTargetWorld.translation;
            Vector3f b = other.currentTargetWorld.translation;
            float dx = b.x - a.x;
            float dz = b.z - a.z;
            float distance = (float) Math.sqrt(dx * dx + dz * dz);
            float radii = (foot.collisionRadius + other.collisionRadius) * scale;
            if (distance >= radii || distance < 1e-8f) {
                continue;
            }
            float overlap = radii - distance;
            dx /= distance;
            dz /= distance;
            a.x -= dx * overlap / totalInvMass;
            a.z -= dz * overlap / totalInvMass;
            b.x += dx * overlap * invMassB / totalInvMass;
            b.z += dz * overlap * invMassB / totalInvMass;
        }
    }

    /**
     * Drops a transform onto the ground under it, keeping the height the foot stands above its goal at rest.
     *
     * @param normalOut the ground's normal there, or straight up when there is no ground in reach
     */
    private void projectToGround(Foot foot, Trs transform, Vector3f normalOut) {
        float reach = Math.max(settings.stepping.maxCollisionHeight, 0f);
        v1.set(transform.translation).add(0f, reach, 0f);
        v2.set(transform.translation).sub(0f, reach, 0f);
        if (world.sweepSphere(v1, v2, foot.collisionRadius, hit)) {
            transform.translation.set(hit.location).add(0f, foot.initialRelativeToRootGoal.translation.y, 0f);
            normalOut.set(hit.normal);
        } else {
            normalOut.set(UP);
        }
    }

    private void animateFeet() {
        StepSettings stepping = settings.stepping;
        for (int i = 0, n = feet.size(); i < n; i++) {
            Foot foot = feet.get(i);
            if (foot.atRest || !foot.inSwingPhase) {
                foot.currentWorldFlatPosition.set(foot.currentWorld.translation);
                foot.currentWorldFlatPositionNoEase.set(foot.currentWorld.translation);
                foot.plantedWorld.set(foot.currentWorld);
                foot.currentHeightOffset = 0f;
            }
            q1.identity();
            if (foot.inSwingPhase) {
                // Held at 1: the phase has already moved on this tick, so on a swing's last tick it is past the end
                // of the swing. Unreal lets it run past, which carries the foot beyond its target and under the
                // ground by the sine of the overshoot, and plants it there.
                float percentStep = foot.footPhaseWhenSwingEnds > 1e-8f
                        ? Math.min(foot.currentPhase / foot.footPhaseWhenSwingEnds, 1f)
                        : 1f;
                float eased = easeInOutNorm(percentStep, stepping.stepEaseIn, stepping.stepEaseOut);
                Vector3f planted = foot.plantedWorld.translation;
                Vector3f target = foot.currentTargetWorld.translation;
                foot.currentWorldFlatPosition.set(planted).lerp(target, eased);
                // also without the easing, for what reads the feet and should not jerk: the body
                foot.currentWorldFlatPositionNoEase.set(planted).lerp(target, percentStep);
                // Raised by half the rise between the two ends, which Unreal's is not: a straight line from the
                // foot of a step to its top passes through the step, and the arc has to clear its edge.
                float arc = foot.currentStrideHeight + 0.5f * Math.abs(target.y - planted.y);
                foot.currentHeightOffset = arc * (float) Math.sin(percentStep * Math.PI);
                foot.currentWorld.translation.set(foot.currentWorldFlatPosition).add(0f, foot.currentHeightOffset, 0f);

                // the heel peels up over the first fifth of the swing and is flat again a little before footfall
                float phaseAtMaxPeel = foot.footPhaseWhenSwingEnds * 0.2f;
                float phaseAtPeelEnd = foot.footPhaseWhenSwingEnds - 0.1f;
                q0.identity()
                        .rotateXYZ(
                                (float) Math.toRadians(foot.maxHeelPeel.x),
                                (float) Math.toRadians(foot.maxHeelPeel.y),
                                (float) Math.toRadians(foot.maxHeelPeel.z));
                fastLerp(identity, q0, 0.25f, q1);
                fastLerp(q1, q0, currentPercentOfMaxSpeed, q1);
                if (foot.currentPhase > phaseAtMaxPeel) {
                    fastLerp(q1, identity, rangePct(phaseAtMaxPeel, phaseAtPeelEnd, foot.currentPhase), q1);
                } else {
                    fastLerp(identity, q1, rangePct(0f, phaseAtMaxPeel, foot.currentPhase), q1);
                }
            }
            // sprung whatever the phase: a planted foot may still pivot
            SpringInterp.interp(
                    foot.rotationSpringValue,
                    foot.currentTargetWorld.rotation,
                    foot.rotationSpring,
                    40f,
                    0.9f,
                    dt,
                    1f,
                    0f);
            foot.rotationSpringValue.mul(q1, foot.currentWorld.rotation);
        }
    }

    private void updateBody() {
        if (feet.isEmpty()) {
            return;
        }
        PelvisSettings pelvis = settings.pelvis;
        calculateBodyTransform(rootGoal, currentBodyTargetWorld);
        if (teleport) {
            currentBodyWorld.set(currentBodyTargetWorld);
            previousBodyTargetWorld.set(currentBodyTargetWorld);
            bodyLead.set(0f);
            bobValue = 0f;
            bobSpring.reset();
            bodyRotationValue.set(currentBodyWorld.rotation);
            bodyRotationSpring.reset();
            return;
        }
        boolean pitchWithGround = Math.abs(pelvis.orientToGroundPitch) > 1e-8f;
        boolean rollWithGround = Math.abs(pelvis.orientToGroundRoll) > 1e-8f;
        if (pitchWithGround || rollWithGround) {
            float reach = Math.max(settings.stepping.maxCollisionHeight, 0f);
            normal.set(0f);
            for (int i = 0, n = feet.size(); i < n; i++) {
                Foot foot = feet.get(i);
                v1.set(foot.currentWorld.translation).add(0f, reach, 0f);
                v2.set(foot.currentWorld.translation).sub(0f, reach, 0f);
                if (world.sweepSphere(v1, v2, foot.collisionRadius, hit)) {
                    normal.add(hit.normal);
                }
            }
            if (normal.lengthSquared() > 1e-12f) {
                normal.normalize();
                pitchRollFromNormal(normal, pelvis.orientToGroundPitch, pelvis.orientToGroundRoll);
                pitch.mul(roll, q0).mul(currentBodyTargetWorld.rotation);
                currentBodyTargetWorld.rotation.set(q0).normalize();
            }
        }
        // the body runs ahead of the feet while speeding up and hangs back while slowing, smoothly
        v0.set(currentBodyTargetWorld.translation).sub(previousBodyTargetWorld.translation);
        v0.mul(accelerating ? pelvis.leadAmount : -pelvis.leadAmount);
        damp(bodyLead, v0, dt, pelvis.leadDampingHalfLife);
        currentBodyWorld.translation.set(currentBodyTargetWorld.translation).add(bodyLead);
        SpringInterp.interp(
                bodyRotationValue,
                currentBodyTargetWorld.rotation,
                bodyRotationSpring,
                pelvis.rotationStiffness,
                pelvis.rotationDamping,
                dt,
                1f,
                0f);
        currentBodyWorld.rotation.set(bodyRotationValue);
        previousBodyTargetWorld.set(currentBodyTargetWorld);
    }

    private void animatePelvis() {
        scratchA.relativeTo(pelvisInitialWorld, initialBodyWorld);
        pelvisCurrentWorld.mul(currentBodyWorld, scratchA);
        // down by a little while any foot is walking, up by how high the feet are lifted, on a spring
        float targetBob = 0f;
        float atRest = 0f;
        int n = feet.size();
        for (int i = 0; i < n; i++) {
            targetBob += feet.get(i).currentHeightOffset;
            atRest += feet.get(i).atRest ? 1f : 0f;
        }
        targetBob /= n;
        targetBob += settings.pelvis.bobOffset * (1f - atRest / n);
        bobValue = SpringInterp.interp(
                bobValue, targetBob, bobSpring, settings.pelvis.bobStiffness, settings.pelvis.bobDamping, dt, 1f, 0f);
        pelvisCurrentWorld.translation.y += bobValue;
    }

    /**
     * Splits the tilt of a ground normal into a rotation fore and aft and one side to side, relative to the way the
     * goal faces, each scaled by how much of it is wanted. Leaves them in {@link #pitch} and {@link #roll}.
     */
    private void pitchRollFromNormal(Vector3fc groundNormal, float pitchAmount, float rollAmount) {
        rootGoal.rotation.transform(forward.set(0f, 0f, -1f));
        UP.cross(forward, side);
        // the part of the normal in the plane of forward and up, and the part in the plane of side and up
        v1.set(side).mul(groundNormal.dot(side));
        v1.set(groundNormal.x() - v1.x, groundNormal.y() - v1.y, groundNormal.z() - v1.z);
        if (IkMath.safeNormalize(v1)) {
            IkMath.findBetweenNormals(UP, v1, pitch);
        } else {
            pitch.identity();
        }
        v2.set(forward).mul(groundNormal.dot(forward));
        v2.set(groundNormal.x() - v2.x, groundNormal.y() - v2.y, groundNormal.z() - v2.z);
        if (IkMath.safeNormalize(v2)) {
            IkMath.findBetweenNormals(UP, v2, roll);
        } else {
            roll.identity();
        }
        fastLerp(identity, pitch, pitchAmount, pitch);
        fastLerp(identity, roll, rollAmount, roll);
    }

    /** Unreal's {@code FQuat::FastLerp} on the shorter arc, normalised. {@code dest} may be either input. */
    private static void fastLerp(Quaternionf a, Quaternionf b, float alpha, Quaternionf dest) {
        float bias = a.dot(b) >= 0f ? 1f : -1f;
        float wa = bias * (1f - alpha);
        dest.set(b.x * alpha + a.x * wa, b.y * alpha + a.y * wa, b.z * alpha + a.z * wa, b.w * alpha + a.w * wa);
        if (dest.lengthSquared() < 1e-12f) {
            dest.identity();
        } else {
            dest.normalize();
        }
    }

    /** Daniel Holden's exact damper, as Unreal's {@code FVectorDamper} has it: {@code current} towards {@code target}. */
    private static void damp(Vector3f current, Vector3fc target, float dt, float halfLife) {
        float x = (0.69314718056f * dt) / (halfLife + 1e-5f);
        float param = 1f - 1f / (1f + x + 0.48f * x * x + 0.235f * x * x * x);
        current.lerp(target, param);
    }

    private static float easeInOutNorm(float input, float easeIn, float easeOut) {
        float squared = input * input;
        float eased = squared / (2f * (squared - input) + 1f);
        float amount = clamp(input < 0.5f ? easeIn : easeOut, 0f, 1f);
        return input + (eased - input) * amount;
    }

    private static float wrapPhase(float phase) {
        if (phase < 0f) {
            phase += 1f;
        }
        return phase - (float) Math.floor(phase);
    }

    /**
     * Moves a foot's phase towards where it should be, forwards only and without overshooting. A foot more than a
     * quarter stride behind waits where it is for the target to come round.
     */
    private static float blendTowardsTargetPhase(float current, float target, float rate) {
        float distance = target - current;
        if (distance < 0f) {
            distance += 1f;
        }
        if (distance > 0.25f) {
            return current;
        }
        return wrapPhase(current + Math.min(distance, rate));
    }

    private static float rangePct(float min, float max, float value) {
        float range = max - min;
        if (Math.abs(range) < 1e-8f) {
            return value >= max ? 1f : 0f;
        }
        return (value - min) / range;
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : Math.min(v, max);
    }
}
