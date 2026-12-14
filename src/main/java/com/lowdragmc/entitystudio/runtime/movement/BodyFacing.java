package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.instant.SetFacingEffect;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Which way a body faces in play, and a player's body facing a way of its own while they look elsewhere (doc 80 §11.20
 * 二十二).
 *
 * <p>A player's body follows the view: in play it faces where they look ({@link #actorYaw}), and its root motion sets
 * off that way, unless a montage's turn holds it ({@link VanillaLayeredMoves}). Switched off ({@link #setFollowsView}),
 * the body keeps a facing of its own — where it was drawn when switched off, then wherever {@link #setActorYaw} or its
 * root motion's turn puts it — held on every copy as a montage's turn holds it ({@link IESEntity#esRootMotionYaw}),
 * while the view, the camera and the head go on where the player looks. Switched back on, the body faces the view
 * again at once, in play and for its root motion; drawn, it comes round to it over {@value #RETURN} seconds.
 *
 * <p>Anything else has no view to follow and faces where its body does, turned as a whole; a body a mover drives faces
 * the mover's way and is turned by an instant effect ({@link SetFacingEffect}), predicted and replicated with its moves.
 *
 * <p>Only the copy that moves the body turns it ({@link VanillaLayeredMoves#drives}): for a player, their own client.
 * On the server's half of a predicted ability a turn leaves the body where its client says, and only faces it so in
 * play to the end of the tick, by when the client's own turn has come with the ability. The switch is kept on whichever
 * copy sets it, for {@link #followsView} and {@link #actorYaw} to answer there.
 *
 * <p>A body that carries no animation blueprint has nothing to tell the other copies by: it faces its own way on the
 * copy that moves it only.
 *
 * @implNote Unreal's {@code SetActorRotation} and {@code GetActorRotation}, and the pawn's
 *     {@code bUseControllerRotationYaw}, on by default for a character: while it is on {@code APawn::FaceRotation} sets
 *     the actor's yaw to the controller's every update, so a rotation set meanwhile does not last; off, only
 *     {@code SetActorRotation}, the movement component and root motion turn it. Unreal snaps back when the flag is
 *     turned on again and leaves the smoothing to the animation; the fade back here is ours. A server's
 *     {@code SetActorRotation} on a player's pawn does not reach their client there either: an autonomous proxy keeps
 *     its own rotation, and the server's copy is turned until the client's next move.
 */
public final class BodyFacing {

    /** How long a body drawn turned away from the view takes to come round to it, seconds. */
    public static final float RETURN = 0.12f;

    private static final float RETURN_STEP = ESUpdateList.TICK_SECONDS / RETURN;

    private boolean followsView = true;
    /** The body's own facing while it does not follow the view, a body yaw. */
    private float yaw;
    /** Coming round to the view: from how far off it, degrees, and how much of that is still to go, 1 to 0. */
    private boolean returning;

    private float returnFrom;
    private float returnLeft;
    /** Whether a montage's turn held the body on its last travel: the hold is then the play's, not this one's. */
    private boolean playHolds;
    /** A turn on a copy that does not move the body: its facing in play to the end of the tick, else NaN. */
    private float toldYaw = Float.NaN;

    private BodyFacing() {}

    /** Whether {@code body} turns with the view: a player's does unless switched off; nothing else has a view. */
    public static boolean followsView(Entity body) {
        if (!(body instanceof Player)) {
            return false;
        }
        BodyFacing own = IESEntity.of(body).esBodyFacing();
        return own == null || own.followsView;
    }

    /**
     * Switches whether a player's body turns with the view. Off, it stays where it is drawn until {@link #setActorYaw}
     * or its root motion turns it; on, it faces the view again at once, its drawn body coming round over
     * {@value #RETURN} seconds. Nothing on anything but a player, or on a body a mover drives, which turns as its
     * movement's settings say.
     */
    public static void setFollowsView(Entity body, boolean follows) {
        if (!(body instanceof Player player) || followsView(player) == follows) {
            return;
        }
        IESEntity entity = IESEntity.of(player);
        BodyFacing own = entity.esBodyFacing();
        if (own == null) {
            own = new BodyFacing();
            entity.esSetBodyFacing(own);
        }
        own.followsView = follows;
        own.toldYaw = Float.NaN;
        float hold = entity.esRootMotionYaw();
        if (follows) {
            // every copy faces the view in play while the body comes round, not the hold coming round with it
            own.returning = !Float.isNaN(hold);
            own.returnFrom = own.returning ? Mth.wrapDegrees(hold - player.getYRot()) : 0f;
            own.returnLeft = 1f;
            return;
        }
        own.returning = false;
        if (!VanillaLayeredMoves.drives(player)) {
            return;
        }
        own.yaw = Mth.wrapDegrees(Float.isNaN(hold) ? player.yBodyRot : hold);
        if (!own.playHolds) {
            publish(player, own.restingYaw(player));
        }
    }

    /**
     * Turns {@code body} to face {@code yaw} — Unreal's {@code SetActorRotation}, the yaw of it. A player's body turns
     * only while it does not follow the view, as Unreal's next update would turn it back; the view and the head stay
     * where they look. Anything else turns as a whole, its look and its head with it. A body a mover drives is turned
     * on the mover's next tick ({@link SetFacingEffect}).
     *
     * @param yaw a body yaw, Minecraft's: 0 south, 90 west
     * @return whether it turned, or a mover took the turn; on another copy of a player (the server's), whether play
     *     faces it so there to the end of the tick; false on any other copy that does not move the body
     */
    public static boolean setActorYaw(Entity body, float yaw) {
        if (!Float.isFinite(yaw)) {
            return false;
        }
        MovementComponent mover = DrivenEntities.drivingMover(body);
        if (mover != null) {
            return mover.queueInstantEffect(SetFacingEffect.toBodyYaw(yaw));
        }
        float to = Mth.wrapDegrees(yaw);
        IESEntity entity = IESEntity.of(body);
        if (body instanceof Player player) {
            BodyFacing own = entity.esBodyFacing();
            if (own == null || own.followsView || player.isPassenger()) {
                return false;
            }
            if (!VanillaLayeredMoves.drives(player)) {
                // the server's half of a predicted ability: the rest of it (a target, an area in front) agrees with
                // its client's half
                own.toldYaw = to;
                return true;
            }
            own.yaw = to;
            player.yBodyRot = to;
            // a play holding the body goes on from here: its moves set off from the body's angle every tick
            publish(player, to);
            return true;
        }
        if (!VanillaLayeredMoves.drives(body)) {
            return false;
        }
        if (body instanceof LivingEntity living) {
            float turn = Mth.wrapDegrees(to - living.yBodyRot);
            living.yBodyRot = to;
            living.setYRot(living.getYRot() + turn);
            living.yHeadRot += turn;
            if (!Float.isNaN(entity.esRootMotionYaw())) {
                publish(living, to);
            }
            return true;
        }
        body.setYRot(IESEntity.hostYRot(body, to));
        return true;
    }

    /**
     * Which way {@code body} faces in play, a body yaw — Unreal's {@code GetActorRotation}, the yaw of it: a driving
     * mover's facing; a player's view, unless their body is held another way (switched off, or by a montage's turn);
     * anything else's body.
     */
    public static float actorYaw(Entity body) {
        MovementView mover = IESEntity.of(body).esDrivingMovement();
        if (mover != null) {
            return mover.yaw();
        }
        if (body instanceof Player player) {
            IESEntity entity = IESEntity.of(player);
            BodyFacing own = entity.esBodyFacing();
            if (own != null && !Float.isNaN(own.toldYaw)) {
                return own.toldYaw;
            }
            float hold = entity.esRootMotionYaw();
            return Float.isNaN(hold) || fading(player) ? Mth.wrapDegrees(player.getYRot()) : hold;
        }
        return IESEntity.hostBodyYaw(body);
    }

    // ---- the copy that moves a player's body: VanillaLayeredMoves and LivingEntityMixin ----

    /**
     * Whether the body is only coming round to the view: it faces the view already in play, and its root motion sets
     * off along the view rather than from where the body is drawn.
     */
    static boolean fading(LivingEntity body) {
        BodyFacing own = IESEntity.of(body).esBodyFacing();
        return own != null && own.returning && !own.playHolds;
    }

    /**
     * What the body's moves did on its travel: whether a montage's turn held it, at which facing (NaN with no travel).
     * A body facing its own way takes the moves' turn, as anything without a view does; one coming round to the view
     * comes round from where the play left it.
     *
     * @return whether the body's own facing publishes the hold where the play does not, at the end of the tick
     */
    static boolean played(LivingEntity body, boolean holds, float facing) {
        BodyFacing own = IESEntity.of(body).esBodyFacing();
        if (own == null) {
            return false;
        }
        own.playHolds = holds;
        if (Float.isNaN(facing) || body.isPassenger()) {
            return true;
        }
        if (!own.followsView) {
            own.yaw = Mth.wrapDegrees(facing);
        } else if (holds && own.returning) {
            own.returnFrom = Mth.wrapDegrees(facing - body.getYRot());
            own.returnLeft = 1f;
        }
        return true;
    }

    /**
     * The end of the body's tick, after its moves': the hold for the tick, unless a montage's turn held it. A copy that
     * does not move the body keeps the switch and times the coming round as the copy that does, and lets go of it once
     * it is back on.
     */
    public static void afterTick(LivingEntity body) {
        IESEntity entity = IESEntity.of(body);
        BodyFacing own = entity.esBodyFacing();
        if (own == null) {
            return;
        }
        if (!VanillaLayeredMoves.drives(body)) {
            own.toldYaw = Float.NaN;
            own.stepReturn();
            if (own.followsView && !own.returning) {
                entity.esSetBodyFacing(null);
            }
            return;
        }
        if (body.isPassenger() || DrivenEntities.drivingMover(body) != null) {
            // what it rides, or the mover, turns it: once let off it goes on from there
            own.returning = false;
            own.playHolds = false;
            if (!own.followsView) {
                own.yaw = Mth.wrapDegrees(body.yBodyRot);
            }
        }
        if (own.playHolds) {
            return;
        }
        own.stepReturn();
        float rest = own.restingYaw(body);
        if (Float.compare(rest, entity.esRootMotionYaw()) != 0) {
            publish(body, rest);
        }
        if (own.followsView && !own.returning) {
            entity.esSetBodyFacing(null);
        }
    }

    /**
     * A tick of coming round to the view. At the view it stays held a tick more before letting go: two words a tick
     * apart can reach the server in one of its ticks, and the watchers then hear only the last.
     */
    private void stepReturn() {
        if (returning) {
            returnLeft -= RETURN_STEP;
            returning = returnLeft > -2f * RETURN_STEP;
        }
    }

    private float restingYaw(LivingEntity body) {
        if (body.isPassenger() || DrivenEntities.drivingMover(body) != null) {
            return Float.NaN;
        }
        if (!followsView) {
            return yaw;
        }
        return returning ? Mth.wrapDegrees(body.getYRot() + returnFrom * Math.max(0f, returnLeft)) : Float.NaN;
    }

    /**
     * Holds the body at {@code yaw} on every copy, as its moves do: through the blueprint they publish by, else any it
     * carries; a body with none is held on this copy alone.
     */
    private static void publish(LivingEntity body, float yaw) {
        IESEntity entity = IESEntity.of(body);
        VanillaLayeredMoves moves = entity.esLayeredMoves();
        AnimationBlueprintComponent blueprint =
                moves != null ? moves.blueprint() : ESEntityRuntime.find(body, AnimationBlueprintComponent.class);
        if (blueprint != null) {
            blueprint.publishRootMotionYaw(body, yaw);
        } else {
            entity.esSetRootMotionYaw(yaw);
        }
    }
}
