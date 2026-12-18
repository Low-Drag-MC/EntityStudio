package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The body turns of {@link PlayerFacingComponent.Mode#MOVEMENT} and {@link PlayerFacingComponent.Mode#CAMERA} (doc 89
 * §3.2). The body keeps a facing of its own while either is set, as when Use Controller Rotation Yaw is off
 * ({@link BodyFacing}): the player's own client turns it each tick toward where the movement keys push it, or where the
 * player looks, and holds it there on every copy, the server's included, as a montage's turn holds it. So knockback, a
 * push, a teleport or a montage's root motion moves the body without turning it, the server faces it where its client
 * does, and a player another one starts watching is drawn facing the way it does.
 *
 * <p>A montage's turn, Set Actor Rotation and a Turn Window turn the body over this as they do over a body switched off
 * the view; let go, it is turned on from where they left it. Back on vanilla's way, it comes round to the view as a
 * body switched back to it does.
 *
 * @implNote Unreal's {@code bOrientRotationToMovement} on (keys) and off (view) for a Mover character: the pawn turns
 *     the move input into an orientation intent on the owning client ({@code AMoverExamplesCharacter.ProduceInput}),
 *     which reaches the server with the input, and the movement turns toward it at its {@code TurningRate} or by its
 *     turn generator. Vanilla sends no input, so what is sent here is the angle the client turned to.
 */
public final class PlayerFacing {

    private static final float DT = ESUpdateList.TICK_SECONDS;

    private PlayerFacing() {}

    /** What the rule keeps of one body between ticks, on the copy that turns it; none of it saved or sent. */
    static final class Turning {
        /** Which way the movement keys push the body this tick, a body yaw; NaN when none is held. */
        private float pushed = Float.NaN;
        /** The way they last pushed it, a body yaw; NaN until they have. */
        private float lastPushed = Float.NaN;

        private final MoveState state = new MoveState();
        private final MoveInput input = new MoveInput();
        private final MoveEnv env = new MoveEnv();
        private final SharedSettings settings = new SharedSettings();
        /** A graph's Turn Rate is the component's; vanilla walks the body, so the walk's numbers stay 0. */
        private final CharacterMovementSettings character = turnRateOnly(settings);

        private final ProposedMove proposed = new ProposedMove();
        private final Vector3f turn = new Vector3f();

        @Nullable
        private ESAssets graphsOf;

        @Nullable
        private MoveGraphAssets graphs;

        private static CharacterMovementSettings turnRateOnly(SharedSettings settings) {
            CharacterMovementSettings character = settings.install(CharacterMovementSettings.TYPE);
            character.maxSpeed = 0f;
            character.acceleration = 0f;
            character.deceleration = 0f;
            character.jumpUpwardsSpeed = 0f;
            return character;
        }
    }

    /** The facing settings of a player's body, or null for anything else or a body without them. */
    @Nullable
    public static PlayerFacingComponent of(@Nullable Entity body) {
        return body instanceof Player ? ESEntityRuntime.findCached(body, PlayerFacingComponent.class) : null;
    }

    /**
     * Whether this player's body is turned by its facing settings rather than vanilla's rule: then it is the way they
     * face in play too ({@code BodyFacing.actorYaw}), not their view. False for anything but a player.
     */
    public static boolean turnsBody(@Nullable Entity body) {
        PlayerFacingComponent facing = of(body);
        return facing != null && facing.mode() != PlayerFacingComponent.Mode.VANILLA;
    }

    /**
     * Whether the machine looking through this player's eyes draws their body facing the view though it is turned to
     * the walk: first person, with {@link PlayerFacingComponent#orientToMovementFirstPerson} off. Drawing only — the
     * body's angle, which the server agrees with, stays the walk's.
     */
    public static boolean drawnFacingView(LivingEntity body) {
        if (!(body instanceof Player player) || !player.isLocalPlayer()) {
            return false;
        }
        PlayerFacingComponent facing = of(player);
        return facing != null
                && facing.mode() == PlayerFacingComponent.Mode.MOVEMENT
                && !facing.orientToMovementFirstPerson()
                && ActionSource.viewPerspective().isFirstPerson();
    }

    /**
     * The end of a living body's tick, before its facing is held ({@code LivingEntityMixin}): a player's body keeps a
     * facing of its own while its settings turn it, on every copy, so each answers which way it faces in play alike.
     */
    public static void endOfTick(LivingEntity body) {
        if (body instanceof Player player) {
            PlayerFacingComponent facing = of(player);
            boolean ruled = facing != null && facing.mode() != PlayerFacingComponent.Mode.VANILLA;
            BodyFacing.setRuled(player, ruled);
            if (facing != null && !ruled) {
                // kept whatever the facing does with them, as a pawn's last input is: switched to the keys' rule, the
                // body picks up from this walk, not from keys pushed the last time the rule was on
                float pushed = BodyFacing.keysPush(player);
                if (Float.isFinite(pushed)) {
                    facing.turning.lastPushed = Mth.wrapDegrees(pushed);
                }
            }
        }
    }

    /**
     * Where the movement keys push the body this tick, on the copy that turns it, every tick its settings turn it —
     * under a montage's turn or a Turn Window too, so the way they last pushed is the keys', as a pawn's input is read
     * whatever the movement does with it.
     *
     * @param pushed a body yaw, NaN when no key is held
     */
    public static void keys(LivingEntity body, float pushed) {
        PlayerFacingComponent facing = of(body);
        if (facing != null) {
            Turning turning = facing.turning;
            turning.pushed = pushed;
            if (Float.isFinite(pushed)) {
                turning.lastPushed = Mth.wrapDegrees(pushed);
            }
        }
    }

    /**
     * One tick of the body's settings turning it from {@code from}: toward where the keys push it ({@link #keys}), or
     * where they last did with {@link PlayerFacingComponent#maintainLastInputOrientation} on; or toward the view. By
     * the component's turn generator, or at its rate.
     *
     * @return the body's yaw after the tick; {@code from} when nothing turns it
     */
    public static float turn(LivingEntity body, float from) {
        PlayerFacingComponent facing = of(body);
        if (facing == null) {
            return from;
        }
        Turning turning = facing.turning;
        float target =
                switch (facing.mode()) {
                    case CAMERA -> body.getYRot();
                    case MOVEMENT ->
                        Float.isFinite(turning.pushed)
                                ? turning.pushed
                                : facing.maintainLastInputOrientation() ? turning.lastPushed : Float.NaN;
                    case VANILLA -> Float.NaN;
                };
        if (!Float.isFinite(target)) {
            return from;
        }
        TurnGenerator generator = facing.turnGenerator();
        if (generator == null) {
            return from + MovementUtils.turnToward(from, target, facing.turningRate(), DT) * DT;
        }
        MoveState state = turning.state;
        state.yaw = from;
        state.pitch = 0f;
        state.roll = 0f;
        Vec3 velocity = body.getDeltaMovement();
        state.velocity.set((float) velocity.x / DT, (float) velocity.y / DT, (float) velocity.z / DT);
        MoveInput input = turning.input;
        input.dt = DT;
        input.controlYaw = body.getYRot();
        input.controlPitch = body.getXRot();
        input.flags = MoveFlags.LOOK;
        Orientation.forward(target, 0f, input.orientationIntent);
        if (Float.isFinite(turning.pushed)) {
            Orientation.forward(turning.pushed, 0f, input.intent);
        } else {
            input.intent.zero();
        }
        turning.env.moveGraphs = graphs(facing);
        turning.character.turningRate = facing.turningRate();
        turning.proposed.reset();
        Vector3f rate = generator.getTurn(
                target, 0f, 0f, state, input, turning.env, turning.settings, DT, turning.proposed, turning.turn);
        return Float.isFinite(rate.y) ? from + rate.y * DT : from;
    }

    /** Where a drawn turn generator finds its graph: the body's own library, as its mover's would. */
    @Nullable
    private static MoveGraphAssets graphs(PlayerFacingComponent facing) {
        ESObject owner = facing.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        ESAssets library = tree == null ? null : tree.assets();
        Turning turning = facing.turning;
        if (library == null) {
            return null;
        }
        if (library != turning.graphsOf) {
            turning.graphsOf = library;
            turning.graphs = new MoveGraphAssets() {
                @Override
                public CompiledMoveGraph graph(String ref) {
                    return library.get(ESAssetKinds.COMPILED_MOVE_GRAPH, ref);
                }

                @Override
                public Object source(String ref) {
                    return library.get(ESAssetKinds.MOVE_GRAPH, ref);
                }
            };
        }
        return turning.graphs;
    }
}
