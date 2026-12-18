package com.lowdragmc.entitystudio.core.animdynamics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.wind.WindQuery;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Everything around the solver ({@link AnimDynamicsSim}): the space the chain is simulated in, what the rig's motion
 * and the world's gravity look like from inside it, and the switches that gate a frame. The solver itself is
 * {@link AnimDynamicsChainTest}'s.
 *
 * <p>Same rig, a three-bone chain along +X. Every test drives the sim as the node does: the game-thread readings
 * first, then the animated pose composed fresh and the chain applied over it, frame after frame.
 */
class AnimDynamicsSimTest {

    private static final float BONE = 0.5f;
    private static final Matrix4f IDENTITY = new Matrix4f();

    private final Skeleton skeleton = buildSkeleton();
    private final LocalPose local = new LocalPose(4);
    private final ModelPose animated = new ModelPose(4);
    private final ModelPose simulated = new ModelPose(4);
    private final AnimPhysBodyDefinition body = freeBody();
    private final List<AnimPhysBodyDefinition> bodies = List.of(body);

    private static Skeleton buildSkeleton() {
        Joint[] joints = {
            new Joint("root", -1), new Joint("tail1", 0), new Joint("tail2", 1), new Joint("tail3", 2),
        };
        LocalPose bind = new LocalPose(4);
        bind.identity();
        bind.setTranslation(2, BONE, 0f, 0f);
        bind.setTranslation(3, BONE, 0f, 0f);
        return new Skeleton(joints, bind);
    }

    private static AnimPhysBodyDefinition freeBody() {
        AnimPhysBodyDefinition body = new AnimPhysBodyDefinition();
        body.coneAngle = 180f;
        body.sphereCollisionRadius = 0.02f;
        return body;
    }

    /**
     * One frame as the node runs it: the animation composed fresh, then the chain applied over it.
     * Leaves the animated pose in {@link #animated} and the pose the renderer would see in
     * {@link #simulated}.
     */
    private void frame(AnimDynamicsSim sim, AnimDynamicsSettings settings, Consumer<LocalPose> animate) {
        skeleton.copyBindPoseTo(local);
        if (animate != null) {
            animate.accept(local);
        }
        animated.computeFrom(skeleton, local);
        // Read before the chain is applied: the model pose handed in is the node's scratch, and writeLocal
        // composes the simulated bones into it on the way to the local pose
        animated.matrix(3).getTranslation(animatedTip);
        assertTrue(
                sim.apply(
                        1f / 60f, skeleton, animated, local, "tail1", "tail3", settings, bodies, List.of(), List.of()),
                "the chain built and stepped");
        simulated.computeFrom(skeleton, local);
    }

    private void frames(AnimDynamicsSim sim, AnimDynamicsSettings settings, int count) {
        for (int i = 0; i < count; i++) {
            frame(sim, settings, null);
        }
    }

    private Vector3f tip() {
        return simulated.matrix(3).getTranslation(new Vector3f());
    }

    /** Where the animation had the tip on the last frame, before the chain was applied over it. */
    private final Vector3f animatedTip = new Vector3f();

    private Vector3f animatedTip() {
        return new Vector3f(animatedTip);
    }

    // ---- gravity ----

    /**
     * A gravity override replaces the world's (Unreal's {@code bUseGravityOverride} / {@code GravityOverride}):
     * pointed up, the chain rises; and {@code GravityScale} still scales it.
     */
    @Test
    void aGravityOverrideReplacesTheWorlds() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.useGravityOverride = true;
        settings.gravityOverride.set(0f, 9.8f, 0f);
        AnimDynamicsSim sim = new AnimDynamicsSim();
        sim.measure(IDENTITY, IDENTITY, 9.8f, settings);
        frames(sim, settings, 120);
        assertTrue(tip().y > 0.5f, "under an upward override the chain rises, tip at " + tip());

        settings.gravityScale = 0f;
        AnimDynamicsSim weightless = new AnimDynamicsSim();
        weightless.measure(IDENTITY, IDENTITY, 9.8f, settings);
        frames(weightless, settings, 120);
        assertEquals(0f, tip().y, 1.0E-3f, "…and the scale still applies to it, tip at " + tip());
    }

    /**
     * The override is in the world's axes unless told otherwise (Unreal's {@code bGravityOverrideInSimSpace}). On a
     * rig standing on its head a world-space "down" is up inside it, a sim-space "down" is down.
     */
    @Test
    void theOverrideCanBeGivenInTheSpacesOwnAxes() {
        Matrix4f upsideDown = new Matrix4f().rotateZ((float) Math.PI);
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.useGravityOverride = true;
        settings.gravityOverride.set(0f, -9.8f, 0f);

        AnimDynamicsSim world = new AnimDynamicsSim();
        world.measure(upsideDown, IDENTITY, 9.8f, settings);
        frames(world, settings, 120);
        assertTrue(tip().y > 0.5f, "a world-space down is up inside an inverted rig, tip at " + tip());

        settings.gravityOverrideInSimSpace = true;
        AnimDynamicsSim space = new AnimDynamicsSim();
        space.measure(upsideDown, IDENTITY, 9.8f, settings);
        frames(space, settings, 120);
        assertTrue(tip().y < -0.5f, "a sim-space down is down whichever way the rig stands, tip at " + tip());
    }

    /**
     * An override given in the space's axes is still authored in blocks, and goes into the space's units: on a rig
     * drawn at half size, World space is still the level's blocks. The two ways of writing the same vector on an
     * unrotated rig must fall the same.
     */
    @Test
    void anOverrideInTheSpacesAxesIsInBlocksWhateverTheRigsScale() {
        Matrix4f halfSize = new Matrix4f().scale(0.5f);
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.World;
        settings.useGravityOverride = true;
        settings.gravityOverride.set(0f, -9.8f, 0f);

        AnimDynamicsSim inWorldAxes = new AnimDynamicsSim();
        inWorldAxes.measure(halfSize, halfSize, 9.8f, settings);
        assertEquals(2f, inWorldAxes.modelUnitsPerBlock(), 1.0E-5f, "the rig has two units to the block");
        frames(inWorldAxes, settings, 60);
        Vector3f fellInWorldAxes = tip();

        settings.gravityOverrideInSimSpace = true;
        AnimDynamicsSim inSpaceAxes = new AnimDynamicsSim();
        inSpaceAxes.measure(halfSize, halfSize, 9.8f, settings);
        frames(inSpaceAxes, settings, 60);
        assertTrue(fellInWorldAxes.y < -0.2f, "it fell, tip at " + fellInWorldAxes);
        assertEquals(
                fellInWorldAxes.y,
                tip().y,
                1.0E-4f,
                "the same vector in the space's axes falls the same: " + fellInWorldAxes + " vs " + tip());
    }

    /** The world's own gravity is turned into the rig's space too: an inverted rig's chain rises. */
    @Test
    void worldGravityIsTurnedIntoTheRigsSpace() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        AnimDynamicsSim sim = new AnimDynamicsSim();
        sim.measure(new Matrix4f().rotateZ((float) Math.PI), IDENTITY, 9.8f, settings);
        frames(sim, settings, 120);
        assertTrue(tip().y > 0.5f, "inside an inverted rig the world's down is up, tip at " + tip());
    }

    // ---- the rig's motion ----

    /**
     * Moves the rig at a steady two blocks a second along {@code direction}, sampling once a tick
     * as the component does, three frames a tick; the peaks are reset once the start-up is over so
     * that what is measured is the steady state.
     */
    private void travel(
            AnimDynamicsSim sim,
            AnimDynamicsSettings settings,
            Vector3f direction,
            int ticks,
            Matrix4f modelToActor,
            boolean rigMovesInsideActor) {
        Matrix4f rigToWorld = new Matrix4f();
        Matrix4f actor = new Matrix4f(modelToActor);
        for (int tick = 0; tick < ticks; tick++) {
            Vector3f at = new Vector3f(direction).mul(tick * 0.1f);
            if (rigMovesInsideActor) {
                actor.set(modelToActor).setTranslation(at);
                rigToWorld.set(actor);
            } else {
                rigToWorld.translation(at).mul(modelToActor);
            }
            sim.measure(rigToWorld, actor, 9.8f, settings);
            sim.sampleMotion(rigToWorld, actor, 1f / 20f, settings);
            if (tick == 3) {
                sim.resetPeaks(); // the start IS an acceleration, and a real one; not what is under test
            }
            frames(sim, settings, 3);
        }
    }

    /**
     * Teleported (Unreal's {@code TeleportPhysics}), a World-space chain is carried across the jump as it hung: in the
     * rig's own space its tip is where it was. Left alone across the same jump, two blocks sideways and well inside the
     * reset distance, it stays behind in the level and is dragged after the rig.
     */
    @Test
    void aTeleportCarriesAWorldSpaceChainAsItHung() {
        float[] off = new float[2];
        for (int told = 0; told < 2; told++) {
            AnimDynamicsSettings settings = new AnimDynamicsSettings();
            settings.simulationSpace = AnimPhysSimSpaceType.World;
            settings.gravityScale = 0f;
            AnimDynamicsSim sim = new AnimDynamicsSim();
            Matrix4f rigToWorld = new Matrix4f();
            sim.measure(rigToWorld, IDENTITY, 9.8f, settings);
            frames(sim, settings, 10);
            Vector3f before = tip();
            rigToWorld.translation(0f, 0f, 2f);
            if (told == 1) {
                sim.teleport();
            }
            sim.measure(rigToWorld, IDENTITY, 9.8f, settings);
            frames(sim, settings, 1);
            off[told] = tip().distance(before);
        }
        assertTrue(off[0] > 0.3f, "left alone it is dragged: its tip " + off[0] + " off");
        assertTrue(off[1] < 1e-3f, "teleported it is carried as it hung: its tip " + off[1] + " off");
    }

    /**
     * Teleported, a chain measuring the rig's travel starts again from where the rig now is, so the jump is no blow;
     * the same jump untold is a tick's worth of acceleration at once.
     */
    @Test
    void aTeleportIsNotReadAsABlow() {
        float[] peak = new float[2];
        for (int told = 0; told < 2; told++) {
            AnimDynamicsSettings settings = new AnimDynamicsSettings();
            settings.gravityScale = 0f;
            settings.componentLinearAccScale = 1f;
            settings.componentLinearVelScale = 1f;
            AnimDynamicsSim sim = new AnimDynamicsSim();
            Matrix4f rigToWorld = new Matrix4f();
            for (int tick = 0; tick < 4; tick++) {
                sim.measure(rigToWorld, IDENTITY, 9.8f, settings);
                sim.sampleMotion(rigToWorld, IDENTITY, 1f / 20f, settings);
                frames(sim, settings, 3);
            }
            sim.resetPeaks();
            rigToWorld.translation(0f, 0f, 2f);
            if (told == 1) {
                sim.teleport();
            }
            sim.measure(rigToWorld, IDENTITY, 9.8f, settings);
            sim.sampleMotion(rigToWorld, IDENTITY, 1f / 20f, settings);
            peak[told] = sim.peakExternalAcceleration();
        }
        assertTrue(peak[0] > 1f, "untold the jump is a blow: " + peak[0]);
        assertEquals(0f, peak[1], 0f, "teleported it is none");
    }

    /**
     * Teleported with a turn, a quarter turn about a point a block off the rig, a World-space chain is turned across
     * the jump as well as moved: in the rig's own space its tip is where it was.
     */
    @Test
    void aTeleportTurnsTheChainWithTheRig() {
        float[] off = new float[2];
        for (int told = 0; told < 2; told++) {
            AnimDynamicsSettings settings = new AnimDynamicsSettings();
            settings.simulationSpace = AnimPhysSimSpaceType.World;
            settings.gravityScale = 0f;
            AnimDynamicsSim sim = new AnimDynamicsSim();
            Matrix4f rigToWorld = new Matrix4f();
            sim.measure(rigToWorld, IDENTITY, 9.8f, settings);
            frames(sim, settings, 10);
            Vector3f before = tip();
            rigToWorld.translation(1f, 0f, 0f).rotateY((float) Math.PI / 2f).translate(-1f, 0f, 0f);
            if (told == 1) {
                sim.teleport();
            }
            sim.measure(rigToWorld, IDENTITY, 9.8f, settings);
            frames(sim, settings, 1);
            off[told] = tip().distance(before);
        }
        assertTrue(off[0] > 0.3f, "left alone it is dragged round: its tip " + off[0] + " off");
        assertTrue(off[1] < 1e-3f, "teleported it is turned as it hung: its tip " + off[1] + " off");
    }

    /**
     * An Actor-space chain steps in the frame's Actor space, not the tick's. Sampled with the tick's matrices, here a
     * block behind the frame's, it is not dragged over to the tick's place every tick.
     */
    @Test
    void anActorSpaceChainStepsInTheFramesSpaceNotTheTicks() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.Actor;
        settings.gravityScale = 0f;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        sim.measure(IDENTITY, IDENTITY, 9.8f, settings);
        frames(sim, settings, 10);
        Vector3f rest = tip();
        Matrix4f behind = new Matrix4f().translation(0f, 0f, -1f);
        for (int tick = 0; tick < 4; tick++) {
            sim.measure(IDENTITY, IDENTITY, 9.8f, settings);
            sim.sampleMotion(behind, behind, 1f / 20f, settings);
            frames(sim, settings, 3);
        }
        assertTrue(tip().distance(rest) < 1e-3f, "it hangs as it did: its tip " + tip().distance(rest) + " off");
    }

    /**
     * A steady speed pushes the chain back only through the velocity scale (Unreal's
     * {@code ComponentLinearVelScale}). At a steady run the acceleration is nothing, so the acceleration scale alone
     * tells the solver nothing; the velocity scale tells it the speed, the only thing that makes a cape stream out
     * behind a runner.
     */
    @Test
    void aSteadySpeedPushesTheChainBackOnlyThroughTheVelocityScale() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.gravityScale = 0f;
        settings.componentLinearAccScale = 1f;
        settings.componentLinearVelScale = 0f;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        travel(sim, settings, new Vector3f(1f, 0f, 0f), 25, IDENTITY, false);
        assertTrue(
                sim.peakExternalAcceleration() < 0.01f,
                "at a steady speed the acceleration scale injects nothing: " + sim.peakExternalAcceleration());

        settings.componentLinearVelScale = 1f;
        AnimDynamicsSim streaming = new AnimDynamicsSim();
        travel(streaming, settings, new Vector3f(1f, 0f, 0f), 25, IDENTITY, false);
        assertEquals(
                2f,
                streaming.peakExternalAcceleration(),
                0.5f,
                "the velocity scale injects the speed itself, two blocks a second: "
                        + streaming.peakExternalAcceleration());
    }

    /**
     * The ceiling on that injection is in blocks, so it means the same on every rig.
     * {@code ComponentAppliedLinearAccClamp} is authored in blocks per second squared and what it clamps is already in
     * the space's units, so the limit must make the same trip. It once did not: on a rig of two model units to the
     * block the clamp bit at half the acceleration asked for, at eighty units at an eightieth.
     *
     * <p>Measured as "the same physical ceiling on two rigs", the property that matters and one a reader can check
     * without knowing which side of the unit boundary the code is on.
     */
    @Test
    void theInjectionCeilingIsInBlocksWhateverTheRigIsScaledBy() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.gravityScale = 0f;
        settings.componentLinearAccScale = 0f;
        settings.componentLinearVelScale = 1f;
        // well under the two blocks a second the travel below injects, so the clamp is what decides
        settings.componentAppliedLinearAccClamp = 0.5f;

        AnimDynamicsSim oneToOne = new AnimDynamicsSim();
        travel(oneToOne, settings, new Vector3f(1f, 0f, 0f), 25, IDENTITY, false);
        assertEquals(
                0.5f,
                oneToOne.peakExternalAcceleration(),
                1.0E-3f,
                "a rig at one unit to the block clamps where it says: " + oneToOne.peakExternalAcceleration());

        // the same rig drawn at half size: two model units to the block, so the same half a block per
        // second squared is ONE unit per second squared in the space the solver works in
        Matrix4f halfSize = new Matrix4f().scale(0.5f);
        AnimDynamicsSim scaled = new AnimDynamicsSim();
        travel(scaled, settings, new Vector3f(1f, 0f, 0f), 25, halfSize, false);
        assertEquals(2f, scaled.modelUnitsPerBlock(), 1.0E-4f, "set up: two model units to the block");
        assertEquals(
                1f,
                scaled.peakExternalAcceleration(),
                1.0E-3f,
                "and the same authored ceiling is the same acceleration there: " + scaled.peakExternalAcceleration());
    }

    /**
     * In World space nothing is injected and only the nailed root drags the chain (Unreal's
     * {@code SimulationSpace = World}): the space is the level, so the rig's motion is a real displacement of the one
     * pinned point rather than a pseudo-force. Dragged sideways the chain trails; in the rig's own space with the
     * injection off it never learns it moved.
     */
    @Test
    void worldSpaceInjectsNoMotionButTheRootDragsTheChain() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.World;
        settings.gravityScale = 0f;
        settings.componentLinearAccScale = 1f;
        settings.componentLinearVelScale = 1f;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        travel(sim, settings, new Vector3f(0f, 0f, 1f), 6, IDENTITY, false);
        assertEquals(0f, sim.peakExternalAcceleration(), 0f, "the level does not accelerate");
        assertTrue(tip().z < -0.02f, "the chain trails the rig, tip at " + tip() + " in the rig's space");

        AnimDynamicsSettings unaware = new AnimDynamicsSettings();
        unaware.gravityScale = 0f;
        unaware.componentLinearAccScale = 0f;
        unaware.componentLinearVelScale = 0f;
        AnimDynamicsSim still = new AnimDynamicsSim();
        travel(still, unaware, new Vector3f(0f, 0f, 1f), 6, IDENTITY, false);
        assertEquals(0f, tip().z, 1.0E-6f, "in its own space, with nothing injected, the chain never moves");
    }

    /**
     * An authored spin is the whole of a World space's turning and is not scaled by the alpha there, as in Unreal's
     * {@code FAnimNode_AnimDynamics::CalculateSimulationSpaceMotion}: in World space the space is stationary, so
     * {@code ExternalAngularVelocity} is handed over as it is; in any other space it is added to the measured turn and
     * the whole is scaled by {@code SimSpaceAngularAlpha}. Kept as Unreal has it, asymmetry included.
     */
    @Test
    void anExternalSpinIsUnscaledInWorldSpaceAndScaledElsewhere() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simSpaceAngularAlpha = 0.5f;
        settings.externalAngularVelocity.set(0f, 4f, 0f);

        settings.simulationSpace = AnimPhysSimSpaceType.World;
        AnimDynamicsSim world = new AnimDynamicsSim();
        world.sampleMotion(IDENTITY, IDENTITY, 1f / 20f, settings);
        assertEquals(4f, world.peakAngularVelocity(), 1.0E-5f, "the level's space: the spin as authored");

        settings.simulationSpace = AnimPhysSimSpaceType.Component;
        AnimDynamicsSim own = new AnimDynamicsSim();
        own.sampleMotion(IDENTITY, IDENTITY, 1f / 20f, settings); // the first sample only remembers where the rig was
        own.sampleMotion(IDENTITY, IDENTITY, 1f / 20f, settings);
        assertEquals(2f, own.peakAngularVelocity(), 1.0E-5f, "the rig's space: the spin through the alpha");
    }

    /**
     * A bone-relative space rides with its bone (Unreal's {@code BoneRelative} and {@code RootRelative}). The rig's
     * root turns: in the rig's own space the tail bones sweep past a chain with no reason to follow them, in the
     * root's space nothing moves at all.
     */
    @Test
    void aBoneRelativeSpaceRidesWithItsBone() {
        assertTrue(
                deviationWhileABoneTurns(AnimPhysSimSpaceType.Component, "", 0) > 0.3f,
                "in the rig's own space the chain is left behind by the turning root");
        assertEquals(
                0f,
                deviationWhileABoneTurns(AnimPhysSimSpaceType.BoneRelative, "root", 0),
                1.0E-3f,
                "in the root's own space the chain rides with it");
        assertEquals(
                0f,
                deviationWhileABoneTurns(AnimPhysSimSpaceType.RootRelative, "", 0),
                1.0E-3f,
                "root-relative is the same thing without naming the bone");
        // and it is the named bone's space, not the root's under another name: with the chain's own bound bone
        // turning and the root still, only the space named after it is quiet
        assertTrue(
                deviationWhileABoneTurns(AnimPhysSimSpaceType.RootRelative, "", 1) > 0.3f,
                "root-relative is left behind by a bone below the root");
        assertEquals(
                0f,
                deviationWhileABoneTurns(AnimPhysSimSpaceType.BoneRelative, "tail1", 1),
                1.0E-3f,
                "the space of that very bone rides with it");
    }

    private float deviationWhileABoneTurns(AnimPhysSimSpaceType space, String relativeBone, int turning) {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = space;
        settings.relativeSpaceBone = BoneName.of(relativeBone);
        settings.gravityScale = 0f;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        float[] angle = {0f};
        for (int i = 0; i < 30; i++) {
            sim.measure(IDENTITY, IDENTITY, 9.8f, settings);
            frame(sim, settings, pose -> {
                angle[0] += (float) Math.toRadians(2); // two degrees a frame: a brisk turn
                Quaternionf turn = new Quaternionf().rotationY(angle[0]);
                pose.setRotation(turning, turn.x, turn.y, turn.z, turn.w);
            });
        }
        return tip().distance(animatedTip());
    }

    /**
     * Actor space is the prefab's, not the rig's (Unreal's {@code SimulationSpace = Actor}). A rig sliding inside a
     * prefab that stands still has moved in its own space and not at all in the prefab's; a prefab that moves is felt
     * in both.
     */
    @Test
    void actorSpaceIgnoresTheRigsOwnMotionInsideItsPrefab() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.gravityScale = 0f;
        settings.componentLinearVelScale = 1f;
        AnimDynamicsSim component = new AnimDynamicsSim();
        travel(component, settings, new Vector3f(0f, 0f, 1f), 25, IDENTITY, true);
        assertEquals(2f, component.peakExternalAcceleration(), 0.5f, "the rig's own space feels the rig sliding");

        settings.simulationSpace = AnimPhysSimSpaceType.Actor;
        AnimDynamicsSim actor = new AnimDynamicsSim();
        travel(actor, settings, new Vector3f(0f, 0f, 1f), 25, IDENTITY, true);
        assertTrue(
                actor.peakExternalAcceleration() < 0.01f,
                "the prefab's space does not: " + actor.peakExternalAcceleration());

        AnimDynamicsSim carried = new AnimDynamicsSim();
        travel(carried, settings, new Vector3f(0f, 0f, 1f), 25, new Matrix4f().translation(0.3f, 0f, 0f), false);
        assertEquals(2f, carried.peakExternalAcceleration(), 0.5f, "…but feels the prefab itself moving");
    }

    // ---- the switches ----

    /**
     * Do Update off freezes the chain where it is (Unreal's {@code bDoUpdate}): the solver stops, the pose keeps
     * writing the frozen chain, and the frame is still counted.
     */
    @Test
    void doUpdateOffFreezesTheChain() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        AnimDynamicsSim sim = new AnimDynamicsSim();
        sim.measure(IDENTITY, IDENTITY, 9.8f, settings);
        frames(sim, settings, 60);
        Vector3f before = tip();
        int substeps = sim.substepsRun();
        int poses = sim.posesApplied();
        assertTrue(before.y < -0.3f, "it was falling, tip at " + before);

        settings.doUpdate = false;
        frames(sim, settings, 60);
        assertEquals(substeps, sim.substepsRun(), "not one more substep");
        assertEquals(poses + 60, sim.posesApplied(), "but every frame still wrote the pose");
        assertEquals(0f, before.distance(tip()), 1.0E-6f, "and the chain is exactly where it was");
    }

    /**
     * The chain is rebuilt when its rows or its shape change, and not otherwise: a row list is identity-compared, as
     * the node hands the same list every frame and a new one when the editor writes.
     */
    @Test
    void theChainIsRebuiltWhenTheRowsOrTheChainFlagChange() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        AnimDynamicsSim sim = new AnimDynamicsSim();
        sim.measure(IDENTITY, IDENTITY, 9.8f, settings);
        List<AnimPhysBodyDefinition> first = List.of(freeBody());
        List<AnimPhysBodyDefinition> second = List.of(freeBody());
        skeleton.copyBindPoseTo(local);
        animated.computeFrom(skeleton, local);
        sim.apply(1f / 60f, skeleton, animated, local, "tail1", "tail3", settings, first, List.of(), List.of());
        AnimPhysBodyDefinition builtFrom = sim.chain().definition(0);
        assertEquals(first.get(0).coneAngle, builtFrom.coneAngle, 0f, "built from the first list, scaled");

        sim.apply(1f / 60f, skeleton, animated, local, "tail1", "tail3", settings, first, List.of(), List.of());
        assertSame(builtFrom, sim.chain().definition(0), "the same list again: nothing rebuilt");

        sim.apply(1f / 60f, skeleton, animated, local, "tail1", "tail3", settings, second, List.of(), List.of());
        assertTrue(builtFrom != sim.chain().definition(0), "a new list: rebuilt from it");

        settings.chain = false;
        sim.apply(1f / 60f, skeleton, animated, local, "tail1", "tail3", settings, second, List.of(), List.of());
        assertEquals(1, sim.chain().bodyCount(), "the chain switched off: one body");
        settings.chain = true;
        sim.apply(1f / 60f, skeleton, animated, local, "tail1", "tail3", settings, second, List.of(), List.of());
        assertEquals(3, sim.chain().bodyCount(), "and on again: three");
    }

    /**
     * Lengths go into the space's units. A rig drawn at half size has two model units to the block, so an authored
     * radius is doubled in the rig's own space, and left alone in World space, whose coordinates are the level's
     * blocks whatever the rig's scale.
     */
    @Test
    void lengthsAreInTheSpacesUnits() {
        Matrix4f halfSize = new Matrix4f().scale(0.5f);
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        AnimDynamicsSim own = new AnimDynamicsSim();
        own.measure(halfSize, halfSize, 9.8f, settings);
        assertEquals(2f, own.modelUnitsPerBlock(), 1.0E-5f);
        frames(own, settings, 1);
        assertEquals(0.04f, own.chain().definition(0).sphereCollisionRadius, 1.0E-6f, "doubled into model units");
        assertEquals(0.04f, own.chain().body(0).collisionRadius, 1.0E-6f);

        settings.simulationSpace = AnimPhysSimSpaceType.World;
        AnimDynamicsSim world = new AnimDynamicsSim();
        world.measure(halfSize, halfSize, 9.8f, settings);
        frames(world, settings, 1);
        assertEquals(0.02f, world.chain().definition(0).sphereCollisionRadius, 1.0E-6f, "as authored, in blocks");
        assertEquals(0.02f, world.chain().body(0).collisionRadius, 1.0E-6f);
    }

    // ---- the chain is built once, and a body that turns is not a reason to build it again ----

    /**
     * Turning the body must not throw the chain away. A rebuild puts every body back exactly where the animation has
     * it ({@code AnimDynamicsChain.build}), so one per frame is a chain that never hangs: it snaps to the pose, swings
     * for a sixtieth of a second, and snaps again. The user saw it as flicker while turning the camera in place and as
     * the chain resetting to vertical when a key was let go.
     *
     * <p>The trigger is what this guards: the rebuild was gated on {@code modelUnitsPerBlock != builtScale}, an exact
     * float comparison against a quantity only mathematically constant. It is {@code 1 / |first row of the rig
     * matrix|}, and a rotation matrix's row is 1.0 ± an ULP or two, so it held while the body faced one way and broke
     * on every frame it turned.
     */
    @Test
    void turningTheBodyDoesNotRebuildTheChain() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        AnimDynamicsSim sim = new AnimDynamicsSim();
        Matrix4f rigToWorld = new Matrix4f();
        sim.measure(rigToWorld, IDENTITY, 32f, settings);
        frames(sim, settings, 120);
        float sagged = tip().y;
        assertTrue(sagged < -0.3f, "the chain should have left the animation by now, tip at " + tip());
        assertEquals(1, sim.builds(), "built once and then left alone");

        // a player turning the mouse: a couple of degrees of yaw per frame, and nothing else changes
        for (int i = 1; i <= 60; i++) {
            rigToWorld.identity().rotateY(i * 0.03f);
            sim.measure(rigToWorld, IDENTITY, 32f, settings);
            frame(sim, settings, null);
        }
        assertEquals(
                1,
                sim.builds(),
                "turning rebuilt the chain " + (sim.builds() - 1) + " times, and every one of those"
                        + " snapped it back to the animated pose");
        assertTrue(
                tip().y < sagged * 0.8f,
                "the chain was thrown back towards the animation by turning: tip at " + tip() + ", it had sagged to "
                        + sagged);
    }

    /**
     * And the same comparison once read a different quantity in World space: {@code apply} records
     * {@code builtScale} as the space's units per block, which World space pins to 1, while the frame-side check
     * compared it against the rig's. A World-space chain on any rig not exactly one unit to the block was rebuilt
     * every frame, and simply never hung.
     */
    @Test
    void aWorldSpaceChainOnAScaledRigIsNotRebuiltEveryFrame() {
        Matrix4f halfSize = new Matrix4f().scale(0.5f);
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.World;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        for (int i = 0; i < 30; i++) {
            sim.measure(halfSize, halfSize, 32f, settings);
            frame(sim, settings, null);
        }
        assertEquals(1, sim.builds(), "a rig scale that never changed rebuilt the chain every frame");
    }

    // ---- the wind (doc 72 §4.8) ----

    /** A steady wind along the level's +Z, {@code speed} blocks per second, wherever it is asked. */
    private static WindQuery steadyWind(float x, float y, float z, float speed) {
        return (px, py, pz, out) -> {
            out.begin();
            out.addDirectional(x, y, z, 1f, speed, 0f, 0f);
            out.finish();
        };
    }

    /** {@code count} frames, the wind read each, as the blueprint's game-thread half reads it. */
    private void windyFrames(
            AnimDynamicsSim sim, AnimDynamicsSettings settings, Matrix4f rigToWorld, WindQuery wind, int count) {
        for (int i = 0; i < count; i++) {
            sim.measure(rigToWorld, IDENTITY, 9.8f, settings, wind);
            frame(sim, settings, null);
        }
    }

    /**
     * With Enable Wind on, the level's wind pushes the chain downwind (Unreal's {@code bEnableWind}); the same chain with
     * it off, in the same wind, hangs in the plane it was built in, as does the one in still air.
     */
    @Test
    void theWindBlowsAChainThatFeelsItDownwindAndNoOther() {
        WindQuery breeze = steadyWind(0f, 0f, 1f, 2f);
        AnimDynamicsSettings feels = new AnimDynamicsSettings();
        feels.enableWind = true;
        AnimDynamicsSim blown = new AnimDynamicsSim();
        windyFrames(blown, feels, IDENTITY, breeze, 120);
        float downwind = tip().z;

        AnimDynamicsSettings deaf = new AnimDynamicsSettings();
        AnimDynamicsSim control = new AnimDynamicsSim();
        windyFrames(control, deaf, IDENTITY, breeze, 120);
        float unblown = tip().z;

        AnimDynamicsSim still = new AnimDynamicsSim();
        windyFrames(still, feels, IDENTITY, WindQuery.NONE, 120);
        float stillAir = tip().z;

        assertTrue(downwind > 0.1f, "blown along +Z: the tip is " + downwind + " downwind");
        assertEquals(0f, unblown, 1e-5f, "Enable Wind off, the wind does nothing");
        assertEquals(0f, stillAir, 1e-5f, "and in still air there is nothing to feel");
    }

    /** Wind Scale scales the push (Unreal's {@code WindScale}): nothing at 0, further at 2 than at 1. */
    @Test
    void windScaleScalesThePush() {
        WindQuery breeze = steadyWind(0f, 0f, 1f, 2f);
        float[] tips = new float[3];
        float[] scales = {0f, 1f, 2f};
        for (int i = 0; i < scales.length; i++) {
            AnimDynamicsSettings settings = new AnimDynamicsSettings();
            settings.enableWind = true;
            settings.windScale = scales[i];
            AnimDynamicsSim sim = new AnimDynamicsSim();
            // one gusting sequence for all three, so only the scale differs
            sim.seedWind(1);
            windyFrames(sim, settings, IDENTITY, breeze, 120);
            tips[i] = tip().z;
        }
        assertEquals(0f, tips[0], 1e-5f, "at 0 the wind does nothing");
        assertTrue(tips[2] > tips[1] + 0.02f, "further at 2 (" + tips[2] + ") than at 1 (" + tips[1] + ")");
    }

    /**
     * The wind is the level's, turned into the chain's own space: a rig turned a quarter about +Y, in a wind along the
     * level's +X, is blown just as an unturned one in a wind along +Z — the same direction in the rig's axes, the same
     * draws of the random gusting, so the same chain to the float.
     */
    @Test
    void theWindIsTurnedIntoTheChainsSpace() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.enableWind = true;
        AnimDynamicsSim straight = new AnimDynamicsSim();
        straight.seedWind(1);
        windyFrames(straight, settings, IDENTITY, steadyWind(0f, 0f, 1f, 2f), 90);
        Vector3f straightTip = tip();

        Matrix4f turned = new Matrix4f().rotateY((float) (Math.PI / 2));
        AnimDynamicsSim turnedSim = new AnimDynamicsSim();
        turnedSim.seedWind(1);
        windyFrames(turnedSim, settings, turned, steadyWind(1f, 0f, 0f, 2f), 90);
        Vector3f turnedTip = tip();

        assertTrue(straightTip.z > 0.05f, "it was blown: " + straightTip);
        assertEquals(straightTip.x, turnedTip.x, 1e-4f);
        assertEquals(straightTip.y, turnedTip.y, 1e-4f);
        assertEquals(straightTip.z, turnedTip.z, 1e-4f);
    }

    /**
     * Each body is asked about the wind where it hangs in the level (Unreal samples per body): the rig a hundred blocks
     * out, every point asked is a body's place, the rig's matrix times where the last step left it.
     */
    @Test
    void eachBodyIsAskedAboutTheWindWhereItHangs() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.enableWind = true;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        Matrix4f outThere = new Matrix4f().translation(100f, 64f, -20f);
        windyFrames(sim, settings, outThere, steadyWind(0f, 0f, 1f, 2f), 30);
        java.util.List<Vector3f> asked = new java.util.ArrayList<>();
        sim.measure(outThere, IDENTITY, 9.8f, settings, (x, y, z, out) -> {
            asked.add(new Vector3f((float) x, (float) y, (float) z));
            out.begin().finish();
        });
        AnimDynamicsChain chain = sim.chain();
        assertEquals(chain.bodyCount(), asked.size(), "once a body");
        for (int i = 0; i < chain.bodyCount(); i++) {
            Vector3f expected = outThere.transformPosition(new Vector3f(chain.body(i).position));
            assertEquals(expected.x, asked.get(i).x, 1e-4f);
            assertEquals(expected.y, asked.get(i).y, 1e-4f);
            assertEquals(expected.z, asked.get(i).z, 1e-4f);
        }
    }

    /**
     * Switched off mid-run, the wind stops at once: every body's push is dropped on the next frame (Unreal leaves its
     * bodies blowing until the chain is rebuilt, its flag for "was enabled" never being set).
     */
    @Test
    void switchingTheWindOffStopsItAtOnce() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.enableWind = true;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        windyFrames(sim, settings, IDENTITY, steadyWind(0f, 0f, 1f, 2f), 30);
        AnimDynamicsChain chain = sim.chain();
        boolean pushed = false;
        for (int i = 0; i < chain.bodyCount(); i++) {
            pushed |= chain.body(i).windEnabled && chain.body(i).wind.lengthSquared() > 0;
        }
        assertTrue(pushed, "blown while on: a body has a push");
        settings.enableWind = false;
        sim.measure(IDENTITY, IDENTITY, 9.8f, settings, steadyWind(0f, 0f, 1f, 2f));
        Vector3f none = new Vector3f();
        for (int i = 0; i < chain.bodyCount(); i++) {
            AnimPhysBody blown = chain.body(i);
            assertTrue(!blown.windEnabled, "body " + i + " no longer blown");
            // whatever push it last had, a step with no gravity now adds nothing to a body at rest
            blown.linearMomentum.zero();
            AnimPhys.initialiseBodyVelocity(1f / 60f, blown, none);
            assertEquals(0f, blown.linearMomentum.length(), 0f, "body " + i + " pushed by nothing");
        }
    }

    /**
     * How hard the wind pushes, worked out apart from the code: each body's push is the wind's direction in the chain's
     * axes times its speed, 2.5 (Unreal's 250 per centimetre) and the Wind Scale, times a random share in [0, 2) drawn
     * each frame — so between 0 and twice that, along the wind, about the speed-times-2.5-times-scale on average over
     * many frames; and one substep turns it into that much momentum times the substep, with no mass in it.
     */
    @Test
    void theWindPushesEachBodyAsHardAsItsSpeedAndScaleSay() {
        float speed = 2f, scale = 1.5f;
        float mean = speed * 2.5f * scale;
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.enableWind = true;
        settings.windScale = scale;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        WindQuery breeze = steadyWind(0f, 0f, 1f, speed);
        windyFrames(sim, settings, IDENTITY, breeze, 1);
        AnimDynamicsChain chain = sim.chain();
        double sum = 0;
        int samples = 0;
        for (int frame = 0; frame < 2000; frame++) {
            sim.measure(IDENTITY, IDENTITY, 9.8f, settings, breeze);
            for (int i = 0; i < chain.bodyCount(); i++) {
                Vector3f push = chain.body(i).wind;
                assertEquals(0f, push.x, 1e-6f, "along the wind");
                assertEquals(0f, push.y, 1e-6f, "along the wind");
                assertTrue(push.z >= 0 && push.z < 2 * mean, "between 0 and twice its mean: " + push.z);
                sum += push.z / mean;
                samples++;
            }
        }
        assertEquals(1.0, sum / samples, 0.05, "the random share averages 1");

        AnimPhysBody body = chain.body(0);
        Vector3f push = new Vector3f(body.wind);
        body.linearMomentum.zero();
        float substep = 1f / 60f;
        AnimPhys.initialiseBodyVelocity(substep, body, new Vector3f());
        assertEquals(push.z * substep, body.linearMomentum.z, 1e-6f, "one substep's momentum is the push times it");
        assertEquals(0f, body.linearMomentum.x, 1e-6f);
    }

    /**
     * A chain simulated in World space feels the level's wind along the level's axes, however the body under it is
     * turned; one simulated in Component space feels it turned into the body's. Unreal turns the wind into component
     * space for every space, which is wrong for a World-space chain: this pins the deviation.
     */
    @Test
    void aWorldSpaceChainFeelsTheWindAlongTheLevelsAxes() {
        Matrix4f turned = new Matrix4f().rotateY((float) (Math.PI / 2));
        WindQuery breeze = steadyWind(1f, 0f, 0f, 2f);
        AnimDynamicsSettings world = new AnimDynamicsSettings();
        world.enableWind = true;
        world.simulationSpace = AnimPhysSimSpaceType.World;
        AnimDynamicsSim worldSim = new AnimDynamicsSim();
        windyFrames(worldSim, world, turned, breeze, 3);
        Vector3f worldPush = new Vector3f(worldSim.chain().body(0).wind).normalize();

        AnimDynamicsSettings component = new AnimDynamicsSettings();
        component.enableWind = true;
        AnimDynamicsSim componentSim = new AnimDynamicsSim();
        windyFrames(componentSim, component, turned, breeze, 3);
        Vector3f componentPush = new Vector3f(componentSim.chain().body(0).wind).normalize();
        Vector3f intoBody = new Quaternionf().rotationY((float) (Math.PI / 2)).transformInverse(new Vector3f(1, 0, 0));

        assertEquals(1f, worldPush.x, 1e-4f, "World: along the level's +X, not turned with the body: " + worldPush);
        assertEquals(intoBody.x, componentPush.x, 1e-4f, "Component: the same wind in the body's axes");
        assertEquals(intoBody.z, componentPush.z, 1e-4f, "Component: " + componentPush + " against " + intoBody);
    }

    /**
     * Two chains side by side gust out of step — each simulation draws its own random shares — while two seeded alike
     * gust alike, so a test can still compare two to the float.
     */
    @Test
    void twoChainsGustOutOfStep() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.enableWind = true;
        WindQuery breeze = steadyWind(0f, 0f, 1f, 2f);
        AnimDynamicsSim one = new AnimDynamicsSim(), other = new AnimDynamicsSim();
        windyFrames(one, settings, IDENTITY, breeze, 3);
        windyFrames(other, settings, IDENTITY, breeze, 3);
        assertTrue(
                one.chain().body(0).wind.z != other.chain().body(0).wind.z,
                "two chains drew different shares: " + one.chain().body(0).wind + " and "
                        + other.chain().body(0).wind);

        AnimDynamicsSim twin = new AnimDynamicsSim(), sibling = new AnimDynamicsSim();
        twin.seedWind(5);
        sibling.seedWind(5);
        windyFrames(twin, settings, IDENTITY, breeze, 3);
        windyFrames(sibling, settings, IDENTITY, breeze, 3);
        assertEquals(twin.chain().body(0).wind.z, sibling.chain().body(0).wind.z, 0f, "seeded alike, alike");
    }

    // ---- far from the level's zero ----

    private static final double[] HOME = {1.5, -58.0, 1.5};

    /** Where game tests run, where a float is a whole block wide. */
    private static final double[] FAR = {13_372_983.5, -58.0, 8_059_118.5};

    /** A whole block near the point, as the blueprint measures the rig from. */
    private static Vector3d anchorNear(double x, double y, double z) {
        return new Vector3d(Math.floor(x), Math.floor(y), Math.floor(z));
    }

    /** The rig at {@code x, y, z} turned half round, measured from {@code anchor}. */
    private static Matrix4f rigAt(Vector3d anchor, double x, double y, double z) {
        return new Matrix4f()
                .translation((float) (x - anchor.x), (float) (y - anchor.y), (float) (z - anchor.z))
                .rotateY((float) Math.PI);
    }

    /**
     * A World-space chain hung for a second at {@code place}, then walked forty blocks along x at three blocks a second,
     * the rig handed in from a whole block near it or ({@code anchored} false) from the level's zero: its tip every
     * frame, in the rig's own space.
     */
    private Vector3f[] hangAndWalk(double[] place, boolean anchored) {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.World;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        Vector3f[] tips = new Vector3f[HUNG + 800];
        for (int frame = 0; frame < tips.length; frame++) {
            double x = place[0] + Math.max(0, frame - HUNG) * 0.05;
            Vector3d anchor = anchored ? anchorNear(x, place[1], place[2]) : new Vector3d();
            sim.measure(anchor, rigAt(anchor, x, place[1], place[2]), IDENTITY, 32f, settings, null);
            frame(sim, settings, null);
            tips[frame] = tip();
        }
        return tips;
    }

    private static final int HUNG = 60;

    /**
     * Thirteen million blocks out a World-space chain hangs and trails a walking rig exactly as it does near the level's
     * zero, frame by frame through the two moves of its zero on the way. Handed the rig's place whole in a float, as it
     * once was, it is a block off there.
     */
    @Test
    void farOutAWorldSpaceChainHangsAndTrailsAsNearTheZero() {
        Vector3f[] reference = hangAndWalk(HOME, false);
        Vector3f[] home = hangAndWalk(HOME, true);
        Vector3f[] far = hangAndWalk(FAR, true);
        Vector3f last = reference[reference.length - 1];
        assertTrue(last.distance(reference[HUNG - 1]) > 0.01f, "the walk drags the chain: " + last);
        for (int frame = 0; frame < reference.length; frame++) {
            assertTrue(
                    home[frame].distance(reference[frame]) < 1e-3f,
                    "frame " + frame + " near the zero: " + home[frame] + " " + reference[frame]);
            assertTrue(
                    far[frame].distance(reference[frame]) < 1e-3f,
                    "frame " + frame + " far out: " + far[frame] + " " + reference[frame]);
        }
        Vector3f whole = hangAndWalk(FAR, false)[HUNG - 1];
        assertTrue(
                whole.distance(reference[HUNG - 1]) > 0.01f,
                "the place handed whole in a float is off far out, or this is not far enough to test: " + whole);
    }

    /**
     * Teleported far out, a long way or a short one, a World-space chain swinging under gravity is carried as it hung:
     * a frame on, its tip is where its twin's, left in place, is. Not carried, a long jump is past the reset distance
     * and puts the chain back on the animation, which the twin, half a second into its fall, is well off; a short one
     * leaves it blocks from the rig.
     */
    @Test
    void farOutATeleportCarriesAWorldSpaceChainAsItHung() {
        double[][] jumps = {{5000.25, -3000.75}, {3.25, 0.5}};
        for (double[] jump : jumps) {
            AnimDynamicsSettings settings = new AnimDynamicsSettings();
            settings.simulationSpace = AnimPhysSimSpaceType.World;
            AnimDynamicsSim[] sims = {new AnimDynamicsSim(), new AnimDynamicsSim()};
            Vector3f[] tips = new Vector3f[2];
            for (int s = 0; s < 2; s++) {
                Vector3d anchor = anchorNear(FAR[0], FAR[1], FAR[2]);
                Matrix4f rig = rigAt(anchor, FAR[0], FAR[1], FAR[2]);
                for (int i = 0; i < 30; i++) {
                    sims[s].measure(anchor, rig, IDENTITY, 32f, settings, null);
                    frame(sims[s], settings, null);
                }
                if (s == 1) {
                    anchor = anchorNear(FAR[0] + jump[0], FAR[1], FAR[2] + jump[1]);
                    rig = rigAt(anchor, FAR[0] + jump[0], FAR[1], FAR[2] + jump[1]);
                    sims[s].teleport();
                }
                sims[s].measure(anchor, rig, IDENTITY, 32f, settings, null);
                frame(sims[s], settings, null);
                tips[s] = tip();
            }
            String by = "jumped " + jump[0] + ", " + jump[1] + ": ";
            assertTrue(tips[0].distance(animatedTip()) > 0.1f, by + "the twin swings off the animation: " + tips[0]);
            assertTrue(tips[1].distance(tips[0]) < 1e-3f, by + "carried as it hung: " + tips[1] + " " + tips[0]);
            assertEquals(1, sims[1].builds(), by + "carried, not rebuilt");
        }
    }

    /**
     * Far out, a chain measuring its rig's travel feels a steady two blocks a second as that, its samples' anchors a
     * block apart now and then and the frames' anchors (a frame between ticks) crossing blocks on other ticks:
     * Component space, the velocity scale at one, pushes back at two blocks per second squared, near the zero and far
     * out alike.
     */
    @Test
    void farOutTheRigsTravelIsMeasuredAsNearTheZero() {
        float[] peaks = new float[2];
        double[][] places = {HOME, FAR};
        for (int p = 0; p < 2; p++) {
            AnimDynamicsSettings settings = new AnimDynamicsSettings();
            settings.componentLinearVelScale = 1f;
            settings.componentLinearAccScale = 1f;
            AnimDynamicsSim sim = new AnimDynamicsSim();
            for (int tick = 0; tick < 40; tick++) {
                double x = places[p][0] + tick * 0.1;
                double drawnX = x + 0.07;
                Vector3d drawn = anchorNear(drawnX, places[p][1], places[p][2]);
                sim.measure(drawn, rigAt(drawn, drawnX, places[p][1], places[p][2]), IDENTITY, 9.8f, settings, null);
                Vector3d anchor = anchorNear(x, places[p][1], places[p][2]);
                Matrix4f rig = rigAt(anchor, x, places[p][1], places[p][2]);
                sim.sampleMotion(anchor, rig, IDENTITY, 1f / 20f, settings);
                if (tick == 3) {
                    sim.resetPeaks();
                }
                frames(sim, settings, 3);
            }
            peaks[p] = sim.peakExternalAcceleration();
        }
        assertEquals(2f, peaks[0], 0.01f, "near the zero");
        assertEquals(2f, peaks[1], 0.01f, "far out");
    }

    /**
     * Far out each body is asked about the wind where it hangs in the level, not where its float would put it: the rig
     * walked eight blocks first, so World space's zero is behind it, and every point asked is within the chain's length
     * of the rig. Asked again after a long trip with no step, it is still where it hangs.
     */
    @Test
    void farOutEachBodyIsAskedAboutTheWindWhereItHangs() {
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        settings.simulationSpace = AnimPhysSimSpaceType.World;
        settings.enableWind = true;
        AnimDynamicsSim sim = new AnimDynamicsSim();
        WindQuery breeze = steadyWind(0f, 0f, 1f, 2f);
        double x = FAR[0];
        Vector3d anchor = null;
        Matrix4f rig = null;
        for (int i = 0; i < 190; i++) {
            x = FAR[0] + Math.max(0, i - 30) * 0.05;
            anchor = anchorNear(x, FAR[1], FAR[2]);
            rig = rigAt(anchor, x, FAR[1], FAR[2]);
            sim.measure(anchor, rig, IDENTITY, 9.8f, settings, breeze);
            frame(sim, settings, null);
        }
        List<Vector3d> asked = new java.util.ArrayList<>();
        sim.measure(anchor, rig, IDENTITY, 9.8f, settings, (px, py, pz, out) -> {
            asked.add(new Vector3d(px, py, pz));
            out.begin().finish();
        });
        AnimDynamicsChain chain = sim.chain();
        assertEquals(chain.bodyCount(), asked.size(), "once a body");
        Vector3d rigInLevel = new Vector3d(x, FAR[1], FAR[2]);
        for (int i = 0; i < chain.bodyCount(); i++) {
            Vector3f inRig = sim.simToModel().transformPosition(new Vector3f(chain.body(i).position));
            Vector3f fromAnchor = rig.transformPosition(inRig);
            Vector3d expected = new Vector3d(anchor).add(fromAnchor.x, fromAnchor.y, fromAnchor.z);
            assertTrue(
                    asked.get(i).distance(expected) < 1e-3, "body " + i + " asked at " + asked.get(i) + " " + expected);
            assertTrue(
                    asked.get(i).distance(rigInLevel) < 1.5,
                    "body " + i + " asked at " + asked.get(i) + ", the rig at " + rigInLevel);
        }
        // the rig two million blocks on with no step since — the node switched off on the way: the bodies are still
        // where they hung, and asked there
        List<Vector3d> carried = new java.util.ArrayList<>();
        Vector3d away = anchorNear(x + 2_000_000.0, FAR[1], FAR[2]);
        sim.measure(away, rigAt(away, x + 2_000_000.0, FAR[1], FAR[2]), IDENTITY, 9.8f, settings, (px, py, pz, out) -> {
            carried.add(new Vector3d(px, py, pz));
            out.begin().finish();
        });
        for (int i = 0; i < chain.bodyCount(); i++) {
            assertTrue(
                    carried.get(i).distance(asked.get(i)) < 1e-3,
                    "body " + i + " asked at " + carried.get(i) + ", hanging at " + asked.get(i));
        }
    }
}
