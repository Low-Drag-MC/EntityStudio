package com.lowdragmc.entitystudio.core.animdynamics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>Everything around the solver</b> — {@link AnimDynamicsSim}: the space the chain is simulated
 * in, what the rig's motion and the world's gravity look like from inside it, and the switches
 * that gate a frame. The solver itself is {@link AnimDynamicsChainTest}'s.
 *
 * <p>Same four-joint rig, a three-bone chain along +X. Every test drives the sim exactly as the node
 * does: the game-thread readings first, then the animated pose composed fresh and the chain applied
 * over it, frame after frame.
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
        // ⚠️ Read BEFORE the chain is applied: the model pose handed in is the node's scratch, and
        // writeLocal composes the simulated bones into it on the way to the local pose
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
     * ⭐⭐ <b>A gravity override replaces the world's</b> — Unreal's {@code bUseGravityOverride} /
     * {@code GravityOverride}: pointed up, the chain rises; and {@code GravityScale} still scales it.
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
     * ⭐⭐ <b>The override is given in the world's axes unless told otherwise</b> — Unreal's
     * {@code bGravityOverrideInSimSpace}. A rig standing on its head: a world-space "down" is up
     * inside it, a sim-space "down" is down.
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
     * ⚠️ An override given in the space's axes is still authored in <b>blocks</b>, and the units it
     * goes into are the space's: on a rig drawn at half size, World space is still the level's
     * blocks. The two ways of writing the same vector on an unrotated rig have to fall the same —
     * which they did not, once, for exactly this case.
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

    /** ⭐⭐ The world's own gravity is turned into the rig's space too: an inverted rig's chain rises. */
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
     * ⭐⭐⭐ <b>A steady speed pushes the chain back only through the velocity scale</b> — Unreal's
     * {@code ComponentLinearVelScale}. At a steady run the acceleration is nothing, so with the
     * acceleration scale alone the solver is told nothing; with the velocity scale it is told the
     * speed, and that is the only thing that makes a cape stream out behind a runner.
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
     * ⚠️⚠️ <b>The ceiling on that injection is in blocks, so it means the same on every rig.</b>
     *
     * <p>{@code ComponentAppliedLinearAccClamp} is authored in blocks per second squared, and the thing
     * it clamps has already been divided into the <b>space's</b> units — so the limit has to make the
     * same trip. It did not: the game-thread half compared a space-unit vector against the raw authored
     * number, so on a rig that is two model units to the block the clamp bit at half the acceleration
     * the author asked for, and on one at eighty units it bit at a eightieth.
     *
     * <p>Measured as "the same physical ceiling on two rigs", which is the property that matters and the
     * only one a reader can check without knowing which side of the boundary the code is on.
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
     * ⭐⭐⭐ <b>In World space nothing is injected and only the nailed root drags the chain</b> —
     * Unreal's {@code SimulationSpace = World}: the space is the level, so the rig's motion is not
     * a pseudo-force but a real displacement of the one point that is pinned. Dragged sideways, the
     * chain trails behind; in the rig's own space with the injection off, it never learns it moved.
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
     * <b>An authored spin is the whole of a World space's turning, and is not scaled by the alpha
     * there</b> — Unreal's {@code PreUpdate} (AnimNode_AnimDynamics.cpp 372–376): in World space
     * the space is stationary, so {@code ExternalAngularVelocity} is handed over as it is; in any
     * other space it is added to the measured turn and the whole is scaled by
     * {@code SimSpaceAngularAlpha}. Kept as Unreal has it, asymmetry included.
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
     * ⭐⭐⭐ <b>A bone-relative space rides with its bone</b> — Unreal's {@code BoneRelative} and
     * {@code RootRelative}. The rig's root turns; in the rig's own space the tail bones sweep past
     * a chain that has no reason to follow them, but in the root's space nothing moves at all.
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
        // ⚠️ and it is THE NAMED bone's space, not the root's under another name: with the chain's
        // own bound bone turning and the root standing still, only the space named after it is quiet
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
     * ⭐⭐ <b>Actor space is the prefab's, not the rig's</b> — Unreal's {@code SimulationSpace =
     * Actor}. A rig sliding about inside a prefab that stands still has moved as far as its own
     * space is concerned, and not at all as far as the prefab's is; a prefab that moves is felt in
     * both.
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
     * ⭐⭐ <b>Do Update off freezes the chain where it is</b> — Unreal's {@code bDoUpdate}: the
     * solver stops, the pose keeps writing the frozen chain, and the frame is still counted.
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
     * <b>The chain is rebuilt when its rows or its shape change</b>, and not otherwise: a row list
     * is identity-compared, as the node hands the same list every frame and a new one when the
     * editor writes.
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
     * ⚠️ <b>Lengths go into the SPACE's units.</b> A rig drawn at half size has two model units to
     * the block, so an authored radius is doubled in the rig's own space — and left alone in World
     * space, whose coordinates are the level's blocks whatever the rig is scaled by.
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
     * ⚠️⚠️⚠️ <b>Turning the body must not throw the chain away.</b>
     *
     * <p>Reported from a real session, wearing the ribbon: <i>"我原地转相机朝向…这个东西一点都不贴身会有闪烁
     * 瞬移感"</i>, and <i>"当我停止按住 A 键的瞬间…它会瞬间重置回垂直状态"</i>. Both are this: a rebuild puts
     * every body back exactly where the animation has it ({@code AnimDynamicsChain.build}), so one per
     * frame is a chain that can never hang — it snaps to the pose, swings for a sixtieth of a second,
     * and snaps again.
     *
     * <p><b>What triggered it</b> is the thing worth keeping a test for: the rebuild was gated on
     * {@code modelUnitsPerBlock != builtScale}, an <b>exact</b> float comparison against a quantity
     * that is only <i>mathematically</i> constant. It is {@code 1 / |first row of the rig matrix|},
     * and a rotation matrix's row is 1.0 ± an ULP or two — so it held while the body faced one way and
     * broke on every frame the body turned, which is exactly the pattern that was reported: fine on
     * the arrow keys, broken the moment the mouse moved.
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
     * ⚠️⚠️ And the same comparison read a <b>different quantity</b> in World space.
     *
     * <p>{@code apply} records {@code builtScale} as the space's units per block, which World space
     * pins to 1 whatever the rig is scaled by — while the frame-side check compared it against the
     * <i>rig's</i> units per block. A World-space chain on any rig that is not exactly one unit to the
     * block therefore asked to be rebuilt on <b>every frame</b>, for ever, with no way to notice: the
     * chain simply never hung.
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
}
