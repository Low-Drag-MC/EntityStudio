package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.SimulatedBackend;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;


import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Somebody else's mover, seen from here.</b>
 *
 * <p>What a copy that is not simulating anything reads instead of guessing: the replicated velocity
 * it carries forward, the floor state it is told about, the host it watches rather than pushes, and
 * where it stops guessing when nobody confirms it.
 *
 * <p>This file used to hold the server half of client prediction as well — a mock player remotely
 * driving a {@code studio_entity}. That case does not exist any more: a player drives their own
 * body, and a prefab is what makes that body a fox. The pipeline those tests covered
 * ({@code ServerPrediction}) survives and is <b>uncovered</b> until the input milestone gives it a
 * real client; see {@code docs/design/21}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementProxyGameTest {

    private MovementProxyGameTest() {
    }


    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }



    /**
     * The queue of requests waiting on this entity's mover, made if this is the first.
     *
     * <p>There is no driver here any more, and that is the point: what a client asked for is state
     * on the mover, like Unreal's {@code FNetworkPredictionData_Server_Character}. Who is allowed to
     * ask is a question for whatever owns the connection, and asking it does not belong to movement.
     */

    /** Whether the server and the client disagree about where this entity ended up. */
    @Nullable

    /**
     * <b>A proxy reads the replicated velocity, and carries the body forward with it.</b>
     *
     * <p>This is what a client's copy of an entity somebody else is driving does. The number is not
     * new and not extra: {@code EntityMovementTarget} already writes it to {@code deltaMovement}
     * every tick and vanilla already broadcasts it, because {@code studio_entity} is not on
     * {@code EntityType.trackDeltas}'s exclusion list.
     *
     * <p><b>The moving half replaced a version that deliberately moved nothing</b>, on the reasoning
     * that vanilla's interpolation already owned the position and a second thing pushing it would
     * fight. Measured, that reasoning cost 150 ms: interpolation alone can only ever sit behind the
     * position it was given. Now the drift covers the ground and the interpolation corrects it, and
     * what is left is the transport delay. See {@link SimulatedBackend}.
     *
     * <p>Asserted as "moved by the replicated delta", not "moved a bit": the whole claim is that the
     * guess is the server's own per-tick displacement rather than an approximation of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyCarriesTheReplicatedVelocityForward(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);

        // what the server's own sweep would have set, and what vanilla replicates
        entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));
        double startZ = entity.getZ();
        double startX = entity.getX();

        mover.addInputVector(1f, 0f, 0f);   // a proxy is not steered from here; this must be dropped
        mover.tickMovement();

        assertEq(helper, "the velocity is the replicated one, per second", 4.0f,
                mover.state().velocity.z, 1e-4f);
        assertEq(helper, "and horizontal speed agrees", 4.0f, mover.horizontalSpeed(), 1e-4f);
        assertEq(helper, "one tick of it must have been travelled", 0.2f,
                (float) (entity.getZ() - startZ), 1e-6f);
        assertEq(helper, "and nothing sideways, which is where the local intent pointed",
                0f, (float) (entity.getX() - startX), 1e-9f);

        mover.tickMovement();
        assertEq(helper, "and local intent must not have been banked for later", 4.0f,
                mover.state().velocity.z, 1e-4f);
        assertEq(helper, "a second tick carries it a second time", 0.4f,
                (float) (entity.getZ() - startZ), 1e-6f);
        helper.succeed();
    }

    /**
     * <b>A guess stops being made once nobody is confirming it.</b>
     *
     * <p>Carrying a velocity forward is estimation while the thing being estimated keeps saying
     * where it is, and invention once it stops. A connection that stalls would otherwise walk the
     * drawn body out of the world at four blocks a second and leave it there, and the first packet
     * back would arrive as a teleport across everything it invented.
     *
     * <p>The velocity is zeroed along with the motion, and that is the half worth asserting
     * separately: a body standing still with a run cycle playing under it is a worse lie than a body
     * standing still, and the animation reads {@code horizontalSpeed()} rather than the position.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyStopsGuessingWhenNobodyConfirmsIt(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);
        entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));
        double startZ = entity.getZ();

        // ten ticks is the allowance, and all ten of them still move it
        for (int i = 0; i < 10; i++) {
            mover.tickMovement();
        }
        double travelled = entity.getZ() - startZ;
        assertTrue(helper, "it must still be estimating throughout the allowance, got " + travelled,
                travelled > 1.9);
        double stoppedAt = entity.getZ();

        for (int i = 0; i < 5; i++) {
            mover.tickMovement();
        }
        assertEq(helper, "and past the allowance it must stop rather than invent",
                0f, (float) (entity.getZ() - stoppedAt), 1e-6f);
        assertEq(helper, "with the velocity given up too, so nothing downstream animates a run",
                0f, mover.horizontalSpeed(), 1e-6f);

        // and a position arriving starts it again, which is what makes this a pause and not a death
        mover.notePositionReplicated();
        entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));
        double before = entity.getZ();
        mover.tickMovement();
        assertEq(helper, "being told where it is starts the estimate again", 0.2f,
                (float) (entity.getZ() - before), 1e-6f);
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
     * the server and by vanilla's interpolation on every client. Carrying the replicated velocity
     * forward was added for {@code StudioEntity}, where the mover <i>is</i> what decides the position;
     * applied to a mounted host it is a second thing pushing the same body, and the symptom is an
     * entity travelling at roughly twice the speed its legs are animating at. Nothing throws.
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
        var instance = com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance
                .in(new TemplateOnly(ResourceLocation.parse("estest:wings"), template))
                .host(pig)
                .instantiate(ResourceLocation.parse("estest:wings"));
        assertTrue(helper, "the mounted tree was built", instance != null);

        double startZ = pig.getZ();
        double startY = pig.getY();
        for (int i = 0; i < 5; i++) {
            pig.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));   // as the server's own tracker would
            instance.updateTick();
        }

        assertEq(helper, "it must not have pushed the pig along", 0f,
                (float) (pig.getZ() - startZ), 1e-9f);
        assertEq(helper, "nor dropped it — a solver with no intent still applies gravity", 0f,
                (float) (pig.getY() - startY), 1e-9f);

        MovementComponent mounted = instance.root().getComponent(MovementComponent.class);
        assertTrue(helper, "the tree really does carry one", mounted != null);
        assertEq(helper, "and it is a proxy, because the body is not its to move",
                MovementRole.SIMULATED, mounted.role());
        assertEq(helper, "which still reads what the host is doing, per second", 4.0f,
                mounted.horizontalSpeed(), 1e-4f);
        helper.succeed();
    }

    /** A library with exactly one prefab in it and no assets at all. */
    private record TemplateOnly(ResourceLocation ref,
                                com.lowdragmc.entitystudio.runtime.prefab.ESObject template)
            implements com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver {
        @Override
        public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.material.MaterialData material(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.Clip clip(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String r) {
            return null;
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.animgraph.BlendProfile blendProfile(String ref) {
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintIr(String r) {
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintEventGraph(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(ResourceLocation r) {
            return ref.equals(r) ? template : null;
        }
    }

    /**
     * A guess cannot walk through a wall.
     *
     * <p>The drift goes through the ordinary sweep — {@code Entity.move(MoverType.SELF, …)} — for the
     * same reason everything else here does: whatever stops the server stops this copy, at the same
     * place, without either of them having to be told about the other. An extrapolation that ignored
     * collision would put the drawn body inside the wall for as long as the guess lasted and then
     * yank it out, which is precisely the artefact that gives client-side prediction its bad name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGuessCannotWalkThroughAWall(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        helper.setBlock(new BlockPos(1, 2, 3), Blocks.STONE);
        helper.setBlock(new BlockPos(1, 3, 3), Blocks.STONE);
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);

        double wallFace = helper.absolutePos(new BlockPos(1, 2, 3)).getZ();
        for (int i = 0; i < 9; i++) {
            entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));   // the server still says "forward"
            mover.tickMovement();
        }

        assertTrue(helper, "it must have set off, got " + entity.getZ(),
                entity.getZ() > helper.absolutePos(new BlockPos(1, 2, 1)).getZ());
        assertTrue(helper, "and stopped at the wall rather than inside it, front face at "
                        + (entity.getZ() + entity.getBbWidth() / 2) + " vs wall at " + wallFace,
                entity.getZ() + entity.getBbWidth() / 2 <= wallFace + 1e-6);
        helper.succeed();
    }

    /**
     * <b>A proxy is told about the ground; it does not read vanilla's copy of it.</b>
     *
     * <p>{@code onGround} does ride in every movement packet, and taking it from there is what this
     * used to do. The problem is <i>when</i>: {@code ServerLevel.tick()} runs {@code ChunkMap.tick()}
     * — where vanilla broadcasts position, rotation and {@code onGround} — <b>before</b> it ticks the
     * entities that the mode and the ground normal come out of. So vanilla's answer is one tick older
     * than the two values it would be read beside, and a landing seen as "walking, not grounded" for
     * a tick is a blend that pops.
     *
     * <p>All three now arrive on the mover's own channel, from one tick. The one that could not have
     * come from anywhere else is the normal: before this, {@code SimulatedBackend} allocated the
     * floor block by writing {@code grounded} into it, which defeated the "no floor state, assume
     * straight up" fallback — so every proxy in the game reported a <b>zero vector</b> as the
     * direction of the ground it was standing on, and {@code es_get_ground_normal} read it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyIsToldAboutTheGroundRatherThanReadingVanillas(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 3, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);

        // what the authority's tick produced when it landed: three facts, one tick
        CharacterMovementComponent authority = new CharacterMovementComponent();
        authority.settleState();
        authority.state().modeId = MovementModes.WALKING;
        authority.state().block(CharacterMoveBlock.TYPE).land(1f);
        var schema = authority.stateSchema();
        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        schema.write(authority, schema.netMask(), wire);

        // start it where a real proxy starts: nothing on this side ever runs a mode, so the only
        // way the floor state can be anything but empty is that it arrived. Without this the test
        // passes on whatever the entity simulated for itself before it became a proxy
        mover.state().block(CharacterMoveBlock.TYPE).reset();
        assertEq(helper, "a proxy that has been told nothing has no floor under it", 0f,
                mover.groundNormal(new Vector3f()).y(), 1e-6f);

        // vanilla still says airborne, because its packet was assembled a tick earlier
        entity.setOnGround(false);
        schema.read(mover, schema.netMask(),
                com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));
        mover.tickMovement();

        assertTrue(helper, "grounded because it was told, not because vanilla had caught up yet",
                mover.isGrounded());
        assertEq(helper, "in the mode that came from the same tick", MovementModes.WALKING,
                mover.modeId());
        Vector3f normal = mover.groundNormal(new Vector3f());
        assertEq(helper, "standing on a real direction rather than a zero vector", 1f, normal.y(),
                0.02f);
        assertEq(helper, "and the jump budget the landing refreshed", 0, mover.jumpCount());

        // and it stays told: a later tick must not quietly overwrite it from the older source
        mover.tickMovement();
        assertTrue(helper, "which survives the next tick", mover.isGrounded());
        helper.succeed();
    }

    /**
     * An autonomous copy ignores the position vanilla is interpolating toward.
     *
     * <p>It computed its own this tick; the server's is a round trip old. Applying both means the
     * body is dragged backwards every time a movement packet lands, which reads as the entity
     * fighting the player. Corrections arrive on their own channel carrying the move they refer to,
     * and a position with no sequence attached cannot be told from one that has been superseded.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAutonomousCopyIgnoresTheInterpolationTarget(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        entity.movement().assumeRole(MovementRole.AUTONOMOUS);
        double startZ = entity.getZ();

        entity.lerpTo(entity.getX(), entity.getY(), startZ + 10.0, 0f, 0f, 3);
        for (int i = 0; i < 5; i++) {
            entity.movement().clientLerpStep(entity);
        }

        assertEq(helper, "a stale target must not drag an autonomous body",
                0f, (float) (entity.getZ() - startZ), 1e-9f);

        // and it starts obeying again the moment it stops being the one deciding — immediately,
        // because a copy with a mover is placed where the server says rather than eased toward it
        entity.movement().assumeRole(MovementRole.SIMULATED);
        entity.lerpTo(entity.getX(), entity.getY(), startZ + 1.0, 0f, 0f, 3);
        assertEq(helper, "a proxy takes the server's position at once",
                1f, (float) (entity.getZ() - startZ), 1e-6f);
        entity.movement().clientLerpStep(entity);
        assertEq(helper, "and the interpolation does not then drag it somewhere else",
                1f, (float) (entity.getZ() - startZ), 1e-6f);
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

        assertEq(helper, "nothing to catch up with yet", 0f,
                (float) entity.movement().visualOffset(1f).lengthSqr(), 1e-9f);

        double wasZ = entity.getZ();
        entity.setPos(entity.getX(), entity.getY(), wasZ + 0.5);
        entity.movement().noteVisualDisplacement(entity, entity.getX(), entity.getY(), wasZ);
        assertEq(helper, "the drawn body stays where it was", -0.5f,
                (float) entity.movement().visualOffset(1f).z, 1e-6f);

        double faraway = entity.getZ();
        entity.setPos(entity.getX(), entity.getY(), faraway + 50.0);
        entity.movement().noteVisualDisplacement(entity, entity.getX(), entity.getY(), faraway);
        assertEq(helper, "a teleport is not smoothed, it is just where you now are", 0f,
                (float) entity.movement().visualOffset(1f).lengthSqr(), 1e-9f);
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
        assertEq(helper, "and it is the authority on a server", MovementRole.AUTHORITY,
                entity.movementRole());

        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "and it settled on a real mode, which is what gets replicated",
                !entity.movement().modeId().isEmpty());
        assertTrue(helper, "a mover with legs starts by finding the floor",
                MovementModes.FALLING.equals(entity.movement().modeId())
                        || MovementModes.WALKING.equals(entity.movement().modeId()));
        helper.succeed();
    }
}
