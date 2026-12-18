package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMixer;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacing;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;
import com.lowdragmc.entitystudio.runtime.warp.WorldEntityLocator;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The layered moves of a body no mover of ours drives — the built-in player first among them (doc 80 §11.20). The
 * group a mover keeps ({@code MoveState.layered}) and the mixer it mixes with ({@link MovementMixer}), with vanilla's
 * travel as the mode: each tick the moves' proposal is mixed into the velocity vanilla is about to move the body by,
 * and vanilla's {@code travel} moves it — blocks, steps, water and ladders as vanilla meets them. A move that
 * overrides the velocity takes the keys' or the AI's push out of that travel, as an override discards the mode's
 * proposal. A blueprint queues a montage's root motion here as it does on a mover
 * ({@code AnimationBlueprintComponent.MontageRootMotionBridge}). What a mover's mode says by its tags, vanilla says by
 * the way its travel goes ({@link #fallsUnderGravity}).
 *
 * <p>The mode's turn is vanilla's own ({@code tickHeadTurn}, after the travel), not in the proposal. Where the mixer
 * puts the moves' turn in the mode's place ({@link MovementMixer#composesTurn}) the body's angle is held where the
 * moves leave it, on every copy ({@link IESEntity#esRootMotionYaw}). Anything but a player turns as a whole, its own
 * angle and its head's, as a mover turns its body; a player's own angle is its view.
 *
 * <p>The moves face the body's angle, where vanilla draws it, but for a player: theirs is kept up to 50 degrees behind
 * the view, or turned toward a walk, so a player's moves face the view, and a held facing sets off from there. While
 * the body is held, a play that takes over goes on from the facing held, as on a mover. A player's body facing a way
 * of its own ({@link BodyFacing}) is held there, and its moves set off that way and turn it as a mob's do.
 *
 * <p>Only the copy vanilla moves the body on runs the moves ({@link #drives}), every tick ({@link #afterTick}).
 *
 * @implNote Unreal's root motion on a character ({@code UCharacterMovementComponent}): extracted, warped by
 *     {@code UMotionWarpingComponent}, and made the velocity of the move the movement mode performs — also for a
 *     character with no controller, which walking otherwise leaves where it is ({@code PhysWalking}'s
 *     {@code HasAnimRootMotion() || CurrentRootMotion.HasOverrideVelocity()}). A player's view is the actor's
 *     rotation, which a character's controller turns to its own by default ({@code bUseControllerRotationYaw}). As
 *     there, a turn the moves would add to a player's facing while they do not hold it is lost to the view.
 */
public final class VanillaLayeredMoves implements LayeredMoveQueue {

    private static final float DT = ESUpdateList.TICK_SECONDS;
    private static final Vector3fc UP = new Vector3f(0f, 1f, 0f);
    /** What a body something pulls down holds, as a mover's falling mode does. */
    private static final GameplayTagContainer FALLS =
            GameplayTagContainer.of(MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION).immutable();

    /** Where the montages are read from — its library and skeleton — and the facing is published. */
    private final AnimationBlueprintComponent blueprint;

    private final LivingEntity body;

    private final MoveState state = new MoveState();
    private final MovementMixer mixer = new MovementMixer();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    /** No character settings: a play that leaves the turn to them is not allowed one, as their default says. */
    private final SharedSettings settings = new SharedSettings();

    private final ProposedMove layered = new ProposedMove();
    private final ProposedMove proposal = new ProposedMove();

    /**
     * Whether the moves have had this tick: run by the body's travel, or queued onto it idle after its travel went by —
     * those the next travel takes up, as a mover's next solve does. Else the tick's end runs them.
     */
    private boolean tickTaken;
    /** The body's facing this tick, the moves' {@code state.yaw}. */
    private float facing;
    /** The moves' turn this tick, in degrees, put on after the travel. */
    private float turn;
    /** Whether the moves' turn replaces vanilla's this tick. */
    private boolean holds;

    @Nullable
    private WorldEntityLocator locator;

    @Nullable
    private Level locatorOf;

    public VanillaLayeredMoves(AnimationBlueprintComponent blueprint, LivingEntity body) {
        this.blueprint = blueprint;
        this.body = body;
    }

    /** The blueprint the moves publish the body's facing by. */
    AnimationBlueprintComponent blueprint() {
        return blueprint;
    }

    /**
     * Whether this copy moves {@code body} the vanilla way: a player's own client; for anything else the client of the
     * player steering it, else the server. A server's player is not: the client says where it is, and a server that
     * also moved it would disagree with every move the client reported.
     *
     * @implNote Vanilla's {@code isControlledByLocalInstance} but for {@code Mob.isEffectiveAi}: a mob with no AI is
     *     still moved by its montages, as Unreal's root motion moves a character with no controller.
     */
    public static boolean drives(Entity body) {
        if (body instanceof Player player) {
            return player.isLocalPlayer();
        }
        return body.getControllingPassenger() instanceof Player rider
                ? rider.isLocalPlayer()
                : !body.level().isClientSide();
    }

    @Override
    public boolean queueLayeredMove(LayeredMove move) {
        if (!state.layered.add(move)) {
            return false;
        }
        IESEntity entity = IESEntity.of(body);
        if (entity.esLayeredMoves() != this) {
            entity.esSetLayeredMoves(this);
            tickTaken = true;
        }
        return true;
    }

    @Override
    public boolean cancelLayeredMoves(LayeredMoveType<?> type) {
        return state.layered.cancel(type);
    }

    @Override
    public boolean cancelLayeredMove(@Nullable LayeredMove move) {
        return state.layered.cancel(move);
    }

    /**
     * Mixes the moves into the velocity vanilla's travel is about to move the body by.
     *
     * @param push what the keys or the AI push the body by this tick
     * @return the push vanilla's travel is to take: none under a move that overrides the velocity
     */
    public Vec3 beforeTravel(Vec3 push) {
        tickTaken = true;
        Vec3 velocity = body.getDeltaMovement();
        // vanilla's proposal: what it moves the body by, before the push is added
        proposal.reset();
        proposal.velocity.set(velocity.x / DT, velocity.y / DT, velocity.z / DT);
        proposal.delta.set(velocity.x, velocity.y, velocity.z);
        boolean contributed = run();
        if (contributed) {
            mixer.mixProposedMoves(layered, UP, DT, settings, proposal);
        }
        boolean finished = state.layered.applyFinishVelocity(proposal, DT);
        turn = 0f;
        holds = false;
        if (body.isPassenger()) {
            return push; // what it rides places and turns it
        }
        if (contributed || finished) {
            body.setDeltaMovement(proposal.delta.x, proposal.delta.y, proposal.delta.z);
        }
        if (contributed && layered.hasAngularVelocity) {
            turn = proposal.angularYaw * DT;
            holds = !mixer.composesTurn(layered, settings);
        }
        boolean overrides = contributed && layered.mixMode.overridesVelocity();
        if (overrides && !body.isControlledByLocalInstance()) {
            // vanilla's travel moves a body nothing controls (a mob with no AI) nowhere; an override moves it all the
            // same, with vanilla's own move
            body.move(MoverType.SELF, body.getDeltaMovement());
        }
        return overrides ? Vec3.ZERO : push;
    }

    /** The moves' turn, after vanilla's travel; the facing published to every copy. */
    public void afterTravel() {
        if (turn != 0f) {
            facing = MovementUtils.wrapDegrees(facing + turn);
            body.yBodyRot = facing;
            if (!(body instanceof Player)) {
                body.setYRot(body.getYRot() + turn);
                body.yHeadRot += turn;
            }
        }
        publish(holds, facing);
    }

    /**
     * The end of the body's tick. A tick it did not travel (no longer this copy's to move, a mover driving it now, an
     * entity whose tick has no travel) runs the moves all the same and drops what they proposed; a copy that no longer
     * moves the body ends them. With none left, the body is let go.
     */
    public void afterTick() {
        if (!tickTaken) {
            if (!drives(body)) {
                state.layered.cancelAll();
            }
            run();
            state.layered.applyFinishVelocity(proposal, DT);
            publish(false, Float.NaN);
        }
        tickTaken = false;
        if (state.layered.isEmpty() && IESEntity.of(body).esLayeredMoves() == this) {
            IESEntity.of(body).esSetLayeredMoves(null);
            // a hold cancelled after the travel: no travel is left to let it go, and a play queued before the
            // blueprint looks again would set off from it
            publish(false, Float.NaN);
        }
        // the warp windows' events, raised after the moves ran, as a mover raises its own after the solve
        blueprint.rootMotionWarpEvents().drain();
    }

    /**
     * Publishes the play's facing while its turn holds the body, else lets the body go — unless its own facing holds
     * it, or a Turn Window turns it under the play, which publishes at the end of the tick
     * ({@link BodyFacing#afterTick}), so a tick sends one word.
     */
    private void publish(boolean holds, float played) {
        if (BodyFacing.played(body, holds, played)) {
            return;
        }
        blueprint.publishRootMotionYaw(body, holds ? played : Float.NaN);
    }

    /** One tick of the moves, into {@link #layered}: whether any contributed. */
    private boolean run() {
        // held, the body's angle is that facing, or where a sequence's key or the editor put the body since; a body
        // only coming round to the view faces it already; a player's body set to face its walk faces where it is
        boolean held = !Float.isNaN(IESEntity.of(body).esRootMotionYaw());
        facing = body instanceof Player && !PlayerFacing.turnsBody(body) && (!held || BodyFacing.fading(body))
                ? body.getYRot()
                : body.yBodyRot;
        env.tags.external(fallsUnderGravity() ? FALLS : GameplayTagContainer.EMPTY);
        env.position.set(body.getX(), body.getY(), body.getZ());
        var owner = blueprint.owner();
        var tree = owner == null ? null : owner.tree();
        var library = tree == null ? null : tree.assets();
        env.assets = library == null ? null : library.montages();
        env.skeleton = blueprint.montageSkeleton();
        WarpEvents events = blueprint.rootMotionWarpEvents();
        env.rootMotionScripts = events;
        env.warpListener = events;
        MotionWarpingComponent warping = ESEntityRuntime.find(body, MotionWarpingComponent.class);
        if (warping == null) {
            env.warpTargets.removeAll();
        } else {
            warping.resolveInto(env.warpTargets, env.position, facing, locator(), events, true);
        }
        input.dt = DT;
        state.yaw = facing;
        layered.reset();
        return state.layered.generate(state, input, env, settings, mixer, layered);
    }

    /**
     * Whether vanilla's travel has gravity pull the body this tick — its walking and falling, an elytra's glide —
     * rather than swim it (water, lava, a fluid of another mod's it moves through) or fly it (no gravity, a player
     * flying, a mob whose travel is flight, which never applies the gravity it has).
     */
    private boolean fallsUnderGravity() {
        if (body.getGravity() == 0.0
                || body instanceof FlyingMob
                || body instanceof Player player && player.getAbilities().flying) {
            return false;
        }
        return !body.isInFluidType() || body.canStandOnFluid(body.level().getFluidState(body.blockPosition()));
    }

    private WorldEntityLocator locator() {
        if (locator == null || locatorOf != body.level()) {
            locator = new WorldEntityLocator(body.level());
            locatorOf = body.level();
        }
        return locator;
    }
}
