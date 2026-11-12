package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.SimulatedBackend;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * <b>Somebody else's mover, seen from here.</b>
 *
 * <p>A copy that is not simulating anything is <b>told</b>: drawn as the server had it at a frame of
 * the one timeline every watched body is on ({@code ProxyTimeline}, Unreal's interpolated simulated
 * proxy) — the position, the velocity, the floor and the mode all that frame's — and never guessed
 * past what it was told. A mover that only watches its host reads the host instead and pushes
 * nothing.
 *
 * <p>⚠️ These run on the GameTest server, where a proxy is made by hand: a client copy is the same
 * class taking the same path, but a client is not something a GameTest has. What arrives is what a
 * real message carries ({@link ESGameTestHelpers#tellProxy}).
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementProxyGameTest {

    private MovementProxyGameTest() {}

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /** The entity's mover made a proxy of the body it drives, and settled as one by a tick. */
    private static CharacterMovementComponent watched(GameTestHelper helper, StudioEntity entity) {
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);
        mover.tickMovement();
        assertTrue(
                helper,
                "a proxy of a body its mover drives is drawn from the server's frames",
                mover.isInterpolating());
        return mover;
    }

    /**
     * <b>A watched body is drawn as the server had it at the timeline's frame</b> — two behind the
     * newest it heard — with that frame's velocity and facing, and the next tick the next frame.
     *
     * <p>Nothing of this copy's own goes into it: input pushed in locally is dropped, as a proxy is
     * not steered from here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWatchedBodyIsDrawnAsTheServerHadItAtTheTimelinesFrame(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = watched(helper, entity);
        Vec3 start = entity.position();
        long base = ESGameTestHelpers.clearFrame(entity.level());
        ProxyTimeline timeline = null;
        for (int n = 0; n < 6; n++) {
            double z = start.z + 0.2 * n;
            timeline = ESGameTestHelpers.tellProxy(mover, entity.level(), base + n, said -> {
                said.setLocationWorld(start.x, start.y, z);
                said.velocity.set(0f, 0f, 4f);
                said.yaw = 30f;
            });
        }
        timeline.advance();
        assertTrue(
                helper,
                "the timeline runs two frames behind the newest it heard, at " + (timeline.frame() - base),
                timeline.frame() == base + 5 - ProxyTimeline.DESIRED_FRAMES);

        mover.addInputVector(1f, 0f, 0f); // a proxy is not steered from here; this must be dropped
        mover.tickMovement();
        long frame = timeline.frame();
        assertEq(
                helper,
                "drawn where the server had it at that frame",
                (float) (start.z + 0.2 * (frame - base)),
                (float) entity.getZ(),
                1e-6f);
        assertEq(
                helper,
                "and nothing sideways, which is where the local intent pointed",
                (float) start.x,
                (float) entity.getX(),
                1e-9f);
        assertEq(helper, "with that frame's velocity, per second", 4f, mover.state().velocity.z, 1e-6f);
        assertEq(helper, "and the entity's motion, per tick", 0.2f, (float) entity.getDeltaMovement().z, 1e-6f);
        assertEq(helper, "and that frame's facing", 30f, mover.yaw(), 1e-6f);

        timeline.advance();
        mover.tickMovement();
        assertEq(
                helper,
                "the next tick, the next frame",
                (float) (start.z + 0.2 * (frame + 1 - base)),
                (float) entity.getZ(),
                1e-6f);
        helper.succeed();
    }

    /**
     * <b>Out of frames, a watched body stays at the newest — it is not carried on past it.</b>
     *
     * <p>Unreal's interpolation never extrapolates: "if we under run an interpolation buffer we just
     * use latest state ('cap at 100%')". The copy this replaced carried a body on by its last velocity
     * for ten ticks and then stopped it, and the first packet back took it all back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWatchedBodyHoldsTheNewestFrameRatherThanGoingPastIt(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = watched(helper, entity);
        Vec3 start = entity.position();
        long base = ESGameTestHelpers.clearFrame(entity.level());
        ProxyTimeline timeline = null;
        for (int n = 0; n < 3; n++) {
            double z = start.z + 0.2 * n;
            timeline = ESGameTestHelpers.tellProxy(mover, entity.level(), base + n, said -> {
                said.setLocationWorld(start.x, start.y, z);
                said.velocity.set(0f, 0f, 4f);
            });
        }
        for (int i = 0; i < 6; i++) {
            timeline.advance();
            mover.tickMovement();
        }
        assertTrue(
                helper,
                "the timeline waits at the newest frame, at " + (timeline.frame() - base),
                timeline.frame() == base + 2);
        assertEq(
                helper,
                "and the body with it, where the server last had it",
                (float) (start.z + 0.4),
                (float) entity.getZ(),
                1e-6f);

        // and the next frame heard carries it on from there
        timeline = ESGameTestHelpers.tellProxy(mover, entity.level(), base + 3, said -> {
            said.setLocationWorld(start.x, start.y, start.z + 0.6);
            said.velocity.set(0f, 0f, 4f);
        });
        timeline.advance();
        mover.tickMovement();
        assertEq(helper, "and goes on when the next one comes", (float) (start.z + 0.6), (float) entity.getZ(), 1e-6f);
        helper.succeed();
    }

    /**
     * <b>A body the server put more than five blocks away is drawn there, not slid there</b> —
     * Unreal's teleport threshold for an interpolated body; a step of an ordinary size is lerped as
     * every drawn body is.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTeleportIsDrawnThereRatherThanSlidThere(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = watched(helper, entity);
        Vec3 start = entity.position();
        long base = ESGameTestHelpers.clearFrame(entity.level());
        ProxyTimeline timeline = null;
        double[] at = {0.0, 0.0, 0.0, 0.3, 12.3};
        for (int n = 0; n < at.length; n++) {
            double z = start.z + at[n];
            timeline = ESGameTestHelpers.tellProxy(
                    mover, entity.level(), base + n, said -> said.setLocationWorld(start.x, start.y, z));
        }
        timeline.advance(); // at base + 2
        mover.tickMovement();

        entity.setOldPosAndRot(); // what vanilla does at the start of every entity tick
        timeline.advance();
        mover.tickMovement();
        assertEq(helper, "an ordinary step is drawn from where it was", (float) start.z, (float) entity.zo, 1e-6f);
        assertEq(helper, "to where it is now", (float) (start.z + 0.3), (float) entity.getZ(), 1e-6f);

        entity.setOldPosAndRot();
        timeline.advance();
        mover.tickMovement();
        assertEq(helper, "a teleport is where it went", (float) (start.z + 12.3), (float) entity.getZ(), 1e-6f);
        assertEq(
                helper, "and drawn there, with nothing to slide from", (float) entity.getZ(), (float) entity.zo, 1e-6f);
        helper.succeed();
    }

    /**
     * <b>A mover that does not own its body reads it and does not push it.</b>
     *
     * <p>The configuration is real and reachable: {@code character_movement} is a registered prefab
     * component, so it can be authored into a prefab and mounted on a pig — and it is <i>meant</i> to
     * be, because that is how an animation graph on that prefab gets a first-hand velocity instead of
     * differencing an interpolated position.
     *
     * <p>What that mover must not do is move the pig, which is already being moved by its own AI on
     * the server and by vanilla's interpolation on every client — a second thing pushing the same
     * body, and the symptom is an entity travelling at roughly twice the speed its legs are animating
     * at. Nothing throws.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountedMoverWatchesItsHostRatherThanPushingIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents.register();
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));

        // Through the real path, not by setting a flag: a prefab whose root carries a mover, built
        // in an environment whose host entity is the pig. Nothing here tells the mover it is a
        // passenger — it has to work that out from having been given a host rather than a target,
        // which is the only signal the prefab pump can give it.
        var template = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("wings");
        template.addComponent(new CharacterMovementComponent());
        var instance = com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssets.builder()
                                .put(
                                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.PREFAB,
                                        "estest:wings",
                                        template)
                                .build())
                .host(pig)
                .instantiate(ResourceLocation.parse("estest:wings"));
        assertTrue(helper, "the mounted tree was built", instance != null);

        double startZ = pig.getZ();
        double startY = pig.getY();
        for (int i = 0; i < 5; i++) {
            pig.setDeltaMovement(new Vec3(0.0, 0.0, 0.2)); // as the server's own tracker would
            instance.updateTick();
        }

        assertEq(helper, "it must not have pushed the pig along", 0f, (float) (pig.getZ() - startZ), 1e-9f);
        assertEq(
                helper,
                "nor dropped it — a solver with no intent still applies gravity",
                0f,
                (float) (pig.getY() - startY),
                1e-9f);

        MovementComponent mounted = instance.root().getComponent(MovementComponent.class);
        assertTrue(helper, "the tree really does carry one", mounted != null);
        assertEq(
                helper,
                "and it is a proxy, because the body is not its to move",
                MovementRole.SIMULATED,
                mounted.role());
        assertTrue(helper, "one that watches its host rather than drawing frames", !mounted.isInterpolating());
        assertEq(
                helper, "which still reads what the host is doing, per second", 4.0f, mounted.horizontalSpeed(), 1e-4f);
        helper.succeed();
    }

    /**
     * <b>A proxy is told about the ground; it does not read vanilla's copy of it.</b>
     *
     * <p>{@code onGround} does ride in every movement packet. The problem is <i>when</i>:
     * {@code ServerLevel.tick()} runs {@code ChunkMap.tick()} — where vanilla broadcasts position,
     * rotation and {@code onGround} — <b>before</b> it ticks the entities that the mode and the ground
     * normal come out of. So vanilla's answer is one tick older than the two values it would be read
     * beside, and a landing seen as "walking, not grounded" for a tick is a blend that pops.
     *
     * <p>All three arrive on the mover's own channel, in one frame. The one that could not have come
     * from anywhere else is the normal: a proxy that allocated the floor block by writing
     * {@code grounded} into it defeated the "no floor state, assume straight up" fallback, and every
     * proxy in the game reported a <b>zero vector</b> as the direction of the ground under it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyIsToldAboutTheGroundRatherThanReadingVanillas(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 3, 1));
        CharacterMovementComponent mover = watched(helper, entity);
        Vec3 at = entity.position();

        // start it where a real proxy starts: nothing on this side ever runs a mode, so the only
        // way the floor state can be anything but empty is that it arrived. Without this the test
        // passes on whatever the entity simulated for itself before it became a proxy
        mover.state().block(CharacterMoveBlock.TYPE).reset();
        assertEq(
                helper,
                "a proxy that has been told nothing has no floor under it",
                0f,
                mover.groundNormal(new Vector3f()).y(),
                1e-6f);

        // what the authority's tick produced when it landed: three facts, one frame — while vanilla
        // still says airborne, because its packet was assembled a tick earlier
        entity.setOnGround(false);
        long frame = ESGameTestHelpers.clearFrame(entity.level());
        ProxyTimeline timeline = ESGameTestHelpers.tellProxy(mover, entity.level(), frame, said -> {
            said.setLocationWorld(at.x, at.y, at.z);
            said.modeId = MovementModes.WALKING;
            said.block(CharacterMoveBlock.TYPE).land(1f);
        });
        timeline.advance();
        mover.tickMovement();

        assertTrue(helper, "grounded because it was told, not because vanilla had caught up yet", mover.isGrounded());
        assertEq(helper, "in the mode that came from the same frame", MovementModes.WALKING, mover.modeId());
        Vector3f normal = mover.groundNormal(new Vector3f());
        assertEq(helper, "standing on a real direction rather than a zero vector", 1f, normal.y(), 0.02f);

        // and it stays told: a later tick must not quietly overwrite it from the older source
        timeline.advance();
        mover.tickMovement();
        assertTrue(helper, "which survives the next tick", mover.isGrounded());
        helper.succeed();
    }

    /**
     * <b>Vanilla's position packet moves no driven body</b> — not the one steering it, and not one
     * watching it.
     *
     * <p>An autonomous copy computed its own position this tick; the server's is a round trip old,
     * and applying it drags the body backwards every time a packet lands. A watching copy is drawn
     * from the server's frames, which the packet is a frame older than. What the packet still carries
     * that nothing of ours does is where the body is <b>looking</b>, and a watching copy eases toward
     * that over the steps it asks for.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillasPositionPacketMovesNoDrivenBody(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        entity.movement().assumeRole(MovementRole.AUTONOMOUS);
        double startZ = entity.getZ();
        entity.setYRot(0f);
        entity.setXRot(0f);

        entity.lerpTo(entity.getX(), entity.getY(), startZ + 10.0, 90f, 30f, 3);
        for (int i = 0; i < 5; i++) {
            entity.movement().clientLerpStep(entity);
        }
        assertEq(
                helper,
                "a stale position must not drag an autonomous body",
                0f,
                (float) (entity.getZ() - startZ),
                1e-9f);
        assertEq(helper, "nor turn the look it is steering", 0f, entity.getYRot(), 1e-6f);

        entity.movement().assumeRole(MovementRole.SIMULATED);
        entity.lerpTo(entity.getX(), entity.getY(), startZ + 1.0, 90f, 30f, 3);
        assertEq(helper, "a watching copy does not take it either", 0f, (float) (entity.getZ() - startZ), 1e-9f);
        for (int i = 0; i < 3; i++) {
            entity.movement().clientLerpStep(entity);
        }
        assertEq(
                helper,
                "but it does look where the packet says, in the steps it asked for",
                90f,
                entity.getYRot(),
                1e-4f);
        assertEq(helper, "pitch included", 30f, entity.getXRot(), 1e-4f);
        helper.succeed();
    }

    /**
     * The visual offset absorbs a correction and then gets out of the way.
     *
     * <p>It is what stops a correction being a jump on screen. A large one is refused outright:
     * beyond a couple of blocks the cause is a teleport rather than a mispredict, and smoothing that
     * draws the body sliding across the intervening ground.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theVisualOffsetAbsorbsACorrectionAndRefusesATeleport(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));

        assertEq(
                helper,
                "nothing to catch up with yet",
                0f,
                (float) entity.movement().visualOffset(1f).lengthSqr(),
                1e-9f);

        double wasZ = entity.getZ();
        entity.setPos(entity.getX(), entity.getY(), wasZ + 0.5);
        entity.movement().noteVisualDisplacement(entity, entity.getX(), entity.getY(), wasZ);
        assertEq(
                helper,
                "the drawn body stays where it was",
                -0.5f,
                (float) entity.movement().visualOffset(1f).z,
                1e-6f);

        double faraway = entity.getZ();
        entity.setPos(entity.getX(), entity.getY(), faraway + 50.0);
        entity.movement().noteVisualDisplacement(entity, entity.getX(), entity.getY(), faraway);
        assertEq(
                helper,
                "a teleport is not smoothed, it is just where you now are",
                0f,
                (float) entity.movement().visualOffset(1f).lengthSqr(),
                1e-9f);
        helper.succeed();
    }

    /**
     * A mover exists on the client too, so the animation has something to ask.
     *
     * <p>Asserted here as "an entity given a profile has a mover before anything simulated it",
     * because the client's own path — {@code tick()} behind an {@code isClientSide} guard — has no
     * server to run on. What it protects is the change that makes every other client-side number
     * first-hand: while {@code esMovement()} was null on a client, every question about speed, mode
     * or ground was answered by estimating.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProfileGivesTheEntityAMoverWhicheverSideItIsOn(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        assertTrue(helper, "the mover is there", entity.esMovement() != null);
        assertEq(helper, "and it is the authority on a server", MovementRole.AUTHORITY, entity.movementRole());

        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "and it settled on a real mode, which is what gets replicated",
                !entity.movement().modeId().isEmpty());
        assertTrue(
                helper,
                "a mover with legs starts by finding the floor",
                MovementModes.FALLING.equals(entity.movement().modeId())
                        || MovementModes.WALKING.equals(entity.movement().modeId()));
        helper.succeed();
    }
}
