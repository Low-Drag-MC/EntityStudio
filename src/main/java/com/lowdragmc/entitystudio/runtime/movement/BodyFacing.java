package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.instant.SetFacingEffect;
import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.core.warp.WarpTargetSet;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacing;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.WorldEntityLocator;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * Which way a body faces in play, and a player's body facing a way of its own while they look elsewhere (doc 80 §11.20
 * 二十二).
 *
 * <p>A player's body follows the view: in play it faces where they look ({@link #actorYaw}), and its root motion sets
 * off that way, unless a montage's turn holds it ({@link VanillaLayeredMoves}). Switched off ({@link #setFollowsView}),
 * the body keeps a facing of its own — where it was drawn when switched off, then wherever {@link #setActorYaw} or its
 * root motion's turn puts it — held on every copy as a montage's turn holds it ({@link IESEntity#esRootMotionYaw}),
 * while the view, the camera and the head go on where the player looks. Switched back on, the body faces the view
 * again at once, in play and for its root motion; drawn, it comes round to it over {@value #RETURN} seconds. A Turn
 * Window holds it the same way for its span ({@link #pushTurnOverride}), turning it as the window says.
 *
 * <p>A player's body set to face its walk or the view ({@link PlayerFacing}) keeps a facing of its own the same way,
 * turned each tick by those settings on the copy that moves it, and faces it in play; a montage's turn, Set Actor
 * Rotation and a Turn Window turn it over them, and it is turned on from where they left it.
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
    /** The body's facing settings turn it ({@link PlayerFacing}), as last seen on this copy ({@link #setRuled}). */
    private boolean ruled;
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
    /** Turn Windows open on the body, the last opened in force ({@link #pushTurnOverride}). */
    private final List<TurnOverride> windows = new ArrayList<>(2);

    /** What a {@link TurnMode#WARP_TARGET} window reads its target with. */
    @Nullable
    private WorldEntityLocator locator;

    @Nullable
    private Level locatorOf;

    private final WarpTargetSet targets = new WarpTargetSet();
    private final Vector3d position = new Vector3d();

    private BodyFacing() {}

    /**
     * Whether {@code body} turns with the view: a player's does unless switched off or set to face its walk or the view
     * ({@link PlayerFacing}); nothing else has a view.
     */
    public static boolean followsView(Entity body) {
        if (!(body instanceof Player)) {
            return false;
        }
        BodyFacing own = IESEntity.of(body).esBodyFacing();
        return own == null || own.followsView && !own.ruled;
    }

    /**
     * Switches whether a player's body turns with the view. Off, it stays where it is drawn until {@link #setActorYaw}
     * or its root motion turns it; on, it faces the view again at once, its drawn body coming round over
     * {@value #RETURN} seconds. Nothing on anything but a player, or on a body a mover drives, which turns as its
     * movement's settings say. A body its facing settings turn goes on turning by them either way, as Unreal's
     * {@code bOrientRotationToMovement} does with the switch off; the switch is kept for when they no longer turn it.
     */
    public static void setFollowsView(Entity body, boolean follows) {
        if (!(body instanceof Player player)) {
            return;
        }
        BodyFacing existing = IESEntity.of(player).esBodyFacing();
        if ((existing == null || existing.followsView) == follows) {
            return;
        }
        BodyFacing own = of(player);
        boolean owned = own.ownsFacing();
        own.followsView = follows;
        own.toldYaw = Float.NaN;
        own.held(player, owned);
    }

    /**
     * Opens a Turn Window on a player's body vanilla moves (doc 89 §3.6): until {@link #popTurnOverride} it is held as
     * when switched off the view, and the copy that moves it turns it as the window says — after the keys' push, the
     * view or a warp target, at the window's rate, under a montage's turn too; a locked one leaves it to the montage.
     * Windows nest as on a mover ({@link MovementComponent#pushTurnOverride}): the last opened is in force, and a
     * {@link TurnMode#DEFAULT} one is a span of the body's own rules.
     *
     * @return false, and nothing opened, for anything but a player or for one a mover drives, whose mover takes it
     */
    public static boolean pushTurnOverride(Entity body, TurnOverride override) {
        if (!(body instanceof Player player) || DrivenEntities.drivingMover(player) != null) {
            return false;
        }
        BodyFacing own = of(player);
        boolean owned = own.ownsFacing();
        own.windows.add(override);
        own.held(player, owned);
        return true;
    }

    /** Closes the window {@link #pushTurnOverride} opened with that very object, wherever it is in the stack. */
    public static void popTurnOverride(Entity body, TurnOverride override) {
        BodyFacing own = body instanceof Player ? IESEntity.of(body).esBodyFacing() : null;
        if (own == null) {
            return;
        }
        boolean owned = own.ownsFacing();
        for (int i = own.windows.size() - 1; i >= 0; i--) {
            if (own.windows.get(i) == override) {
                own.windows.remove(i);
                break;
            }
        }
        own.held((Player) body, owned);
    }

    /** The Turn Window in force on a player's body vanilla moves, or null; never a {@link TurnMode#DEFAULT} one. */
    @Nullable
    public static TurnOverride turnOverride(Entity body) {
        BodyFacing own = body instanceof Player ? IESEntity.of(body).esBodyFacing() : null;
        return own == null ? null : own.window();
    }

    /**
     * Whether a player's facing settings turn their body ({@link PlayerFacing#endOfTick}, every tick on every copy):
     * while they do, the body keeps a facing of its own, which the copy that moves it turns by them and holds there on
     * every copy. Let go, it faces the view again as a body switched back to it does.
     */
    public static void setRuled(Player player, boolean ruled) {
        BodyFacing existing = IESEntity.of(player).esBodyFacing();
        if ((existing != null && existing.ruled) == ruled) {
            return;
        }
        BodyFacing own = of(player);
        boolean owned = own.ownsFacing();
        own.ruled = ruled;
        own.held(player, owned);
    }

    /**
     * Whether the body faces as its facing settings turn it this tick, nothing over them: no Turn Window, no switch off
     * the view, no montage's turn. Then a body facing its walk may be drawn facing the view in first person
     * ({@link PlayerFacing#drawnFacingView}).
     */
    public static boolean ruleTurns(Entity body) {
        BodyFacing own = IESEntity.of(body).esBodyFacing();
        return own != null && own.ruleOnly() && !own.playHolds;
    }

    private static BodyFacing of(Player player) {
        IESEntity entity = IESEntity.of(player);
        BodyFacing own = entity.esBodyFacing();
        if (own == null) {
            own = new BodyFacing();
            entity.esSetBodyFacing(own);
        }
        return own;
    }

    @Nullable
    private TurnOverride window() {
        TurnOverride top = windows.isEmpty() ? null : windows.get(windows.size() - 1);
        return top != null && top.overrides() ? top : null;
    }

    /**
     * Whether the body keeps a facing of its own: switched off the view, turned by its facing settings, or held by a
     * Turn Window.
     */
    private boolean ownsFacing() {
        return !followsView || ruled || window() != null;
    }

    /** Whether only the facing settings keep the body's facing: on the view otherwise, and no window open. */
    private boolean ruleOnly() {
        return ruled && followsView && window() == null;
    }

    /** Whether a Turn Window turns the body after something, a montage's turn or not: any but a locked one. */
    private boolean windowTurns() {
        TurnOverride window = window();
        return window != null && window.mode() != TurnMode.LOCKED;
    }

    /**
     * After the switch or the windows changed, from {@code owned}: a body now keeping a facing of its own takes the one
     * it has, and the copy that moves it holds it there at once; one let go faces the view again at once, its drawn
     * body coming round over {@value #RETURN} seconds.
     */
    private void held(Player player, boolean owned) {
        boolean owns = ownsFacing();
        if (owns == owned) {
            return;
        }
        float hold = IESEntity.of(player).esRootMotionYaw();
        if (!owns) {
            // every copy faces the view in play while the body comes round, not the hold coming round with it
            returning = !Float.isNaN(hold);
            returnFrom = returning ? Mth.wrapDegrees(hold - player.getYRot()) : 0f;
            returnLeft = 1f;
            return;
        }
        returning = false;
        if (!VanillaLayeredMoves.drives(player)) {
            return;
        }
        yaw = Mth.wrapDegrees(Float.isNaN(hold) ? player.yBodyRot : hold);
        if (!playHolds) {
            publish(player, restingYaw(player));
        }
    }

    /**
     * Turns {@code body} to face {@code yaw} — Unreal's {@code SetActorRotation}, the yaw of it. A player's body turns
     * only while it does not follow the view or a Turn Window holds it, as Unreal's next update would turn it back; the
     * view and the head stay where they look. Anything else turns as a whole, its look and its head with it. A body a
     * mover drives is turned on the mover's next tick ({@link SetFacingEffect}).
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
            if (own == null || !own.ownsFacing() || player.isPassenger()) {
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
     * mover's facing; a player's view, unless their body is held another way (switched off, or by a montage's turn) or
     * set to face its walk or the view ({@link PlayerFacing}); anything else's body.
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
            if (PlayerFacing.turnsBody(player)) {
                return Mth.wrapDegrees(Float.isNaN(hold) ? player.yBodyRot : hold);
            }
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
     * A body facing its own way takes the moves' turn, as anything without a view does, unless a Turn Window turns it
     * after something, which goes on under the montage's turn as on a mover; one coming round to the view comes round
     * from where the play left it.
     *
     * @return whether the body's own facing publishes the hold at the end of the tick, in place of the play's
     */
    static boolean played(LivingEntity body, boolean holds, float facing) {
        BodyFacing own = IESEntity.of(body).esBodyFacing();
        if (own == null) {
            return false;
        }
        boolean windowTurns = own.windowTurns();
        own.playHolds = holds && !windowTurns;
        if (Float.isNaN(facing) || body.isPassenger()) {
            return !own.playHolds;
        }
        if (own.ownsFacing()) {
            if (!windowTurns) {
                own.yaw = Mth.wrapDegrees(facing);
            }
        } else if (holds && own.returning) {
            own.returnFrom = Mth.wrapDegrees(facing - body.getYRot());
            own.returnLeft = 1f;
        }
        return !own.playHolds;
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
            if (own.done()) {
                entity.esSetBodyFacing(null);
            }
            return;
        }
        boolean carried = own.carried(body);
        if (carried) {
            // what it rides, the mover, the bed or the death turns it: once let off it goes on from there
            own.returning = false;
            own.playHolds = false;
            if (own.ownsFacing()) {
                own.yaw = Mth.wrapDegrees(body.yBodyRot);
            }
        }
        if (own.ruled) {
            PlayerFacing.keys(body, carried ? Float.NaN : pushed(body));
        }
        if (own.playHolds) {
            return;
        }
        if (!carried) {
            if (own.window() != null) {
                own.turnByWindow(body);
            } else if (own.ruled) {
                own.yaw = Mth.wrapDegrees(PlayerFacing.turn(body, own.yaw));
            }
        }
        own.stepReturn();
        float rest = own.restingYaw(body);
        if (Float.compare(rest, entity.esRootMotionYaw()) != 0) {
            publish(body, rest);
        }
        if (own.done()) {
            entity.esSetBodyFacing(null);
        }
    }

    /** Nothing left to hold or time. */
    private boolean done() {
        return followsView && !ruled && !returning && windows.isEmpty();
    }

    /**
     * Whether something else turns the body for now, and nothing here holds it: what it rides or a mover; and for a
     * body only its facing settings turn, a bed, a death, an elytra glide or a riptide spin, which vanilla draws its own
     * way (a glide goes where the view does, whatever key was last held).
     */
    private boolean carried(LivingEntity body) {
        return body.isPassenger()
                || DrivenEntities.drivingMover(body) != null
                || ruleOnly()
                        && (body.isSleeping()
                                || body.isDeadOrDying()
                                || body.isFallFlying()
                                || body.isAutoSpinAttack());
    }

    /** Where the movement keys push the body this tick, on the copy that moves it; NaN while something carries it. */
    public static float keysPush(Player player) {
        return VanillaLayeredMoves.drives(player)
                        && !player.isPassenger()
                        && DrivenEntities.drivingMover(player) == null
                ? pushed(player)
                : Float.NaN;
    }

    /**
     * A tick of the Turn Window in force, on the copy that moves the body: its facing turned toward what the window
     * follows, at the window's rate. Held where it is when that is nowhere (no key pushed, no such target), as a
     * mover's window holds it.
     */
    private void turnByWindow(LivingEntity body) {
        TurnOverride window = window();
        if (window == null || window.mode() == TurnMode.LOCKED) {
            return;
        }
        float target =
                switch (window.mode()) {
                    case MOVEMENT -> pushed(body);
                    case CONTROL_ROTATION -> body.getYRot();
                    case WARP_TARGET -> towardWarpTarget(body, window.warpTarget());
                    default -> Float.NaN;
                };
        if (Float.isFinite(target)) {
            float dt = ESUpdateList.TICK_SECONDS;
            yaw = Mth.wrapDegrees(yaw + MovementUtils.turnToward(yaw, target, window.rate(), dt) * dt);
        }
    }

    /** Which way the keys push the body this tick, a body yaw, or NaN when none is held ({@code getInputVector}). */
    private static float pushed(LivingEntity body) {
        float strafe = body.xxa;
        float forward = body.zza;
        if (strafe * strafe + forward * forward < 1.0e-4f) {
            return Float.NaN;
        }
        float view = body.getYRot() * Mth.DEG_TO_RAD;
        float sin = Mth.sin(view);
        float cos = Mth.cos(view);
        return yawOf(strafe * cos - forward * sin, forward * cos + strafe * sin);
    }

    /** Toward the body's warp target of that name, read where it is now, or NaN with no such target. */
    private float towardWarpTarget(LivingEntity body, String name) {
        MotionWarpingComponent warping =
                name.isEmpty() ? null : ESEntityRuntime.find(body, MotionWarpingComponent.class);
        if (warping == null) {
            return Float.NaN;
        }
        if (locator == null || locatorOf != body.level()) {
            locator = new WorldEntityLocator(body.level());
            locatorOf = body.level();
        }
        warping.resolveInto(targets, position.set(body.getX(), body.getY(), body.getZ()), yaw, locator, null, false);
        WarpTarget target = targets.find(name);
        if (target == null || !target.isResolved()) {
            return Float.NaN;
        }
        double dx = target.x() - body.getX();
        double dz = target.z() - body.getZ();
        return dx * dx + dz * dz < 1.0e-6 ? Float.NaN : yawOf(dx, dz);
    }

    /** The body yaw of a flat direction. */
    private static float yawOf(double dx, double dz) {
        return (float) Mth.atan2(dz, dx) * Mth.RAD_TO_DEG - 90f;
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
        if (carried(body)) {
            return Float.NaN;
        }
        if (ownsFacing()) {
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
