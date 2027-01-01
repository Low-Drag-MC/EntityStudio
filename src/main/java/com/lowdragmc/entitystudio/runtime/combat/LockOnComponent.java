package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.collision.LoadedBlocks;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPresets;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A target lock for the player whose body this is on: their lock action picks the body most in view, their view turns
 * to keep it framed, their body faces it, and a marker sits on it. Flicking the mouse, or the switch action, moves the
 * lock to the next body on that side; the lock lets go when the body dies (moving on to the next if asked), goes too
 * far, or stays out of sight too long.
 *
 * <p>The player's own machine decides — the view, the mouse and the marker are there — and tells the server, so
 * gameplay there can ask who is locked on ({@link #getTarget}). A script on the server may lock or let go as well,
 * or change any setting, and the player's machine follows. Nobody else is told: other players see nothing of it.
 *
 * <p>Which bodies may be locked, and in what order, is a targeting preset ({@link LockOnPresets#CANDIDATES} unless
 * set): the search a lock makes is any other search. Which keys lock is not this component's business: it listens for
 * two input actions, bound by whatever input context the prefab carries ({@link BuiltinInputs#LOCK_ON_CONTROLS} binds
 * the first to Pick Block).
 *
 * <p>For a player's body. An AI aims with its controller's focus, which this does not replace.
 *
 * @implNote Unreal has no lock-on of its own. What is the engine's is followed: the view is the control rotation a
 *     lock-on camera action aims ({@code UAimAtActorCameraAction}, {@code LockOnPolicy::KeepLock}), the candidates are
 *     a Targeting System preset, and the facing is the turn override a Turn Window uses. The rest follows the
 *     component everyone uses there (mklabs' {@code UTargetSystemComponent}): a toggle that locks or lets go, a
 *     switch from an axis, a line of sight lost for a delay, a range, Locked On and Locked Off events, Locked Off then
 *     Locked On for a switch. Where it does more: a switch picks by where bodies stand across the view from the
 *     target rather than from the view's middle; the range to let go is the component's own, so it can be wider than
 *     the search; a target that dies may hand over to the next; the server is told.
 */
@ScriptClass(category = "es_combat")
public class LockOnComponent extends ESComponent {

    public static final String TYPE = "lock_on";

    /** The warp target the lock keeps on its target while Face Target turns the body through Motion Warping. */
    public static final String WARP_TARGET = "lock_on";

    private static final int AIM_RETRY_TICKS = 20;

    /** How long the player's machine waits for a body the server locked on to that it has not been sent yet. */
    private static final int AWAIT_TICKS = 40;

    /** A body locked on or let go of. */
    public record Changed(Entity target) {}

    /**
     * On Locked On — a body was locked on: by the player's lock action, a switch, a hand-over from a body that died, or
     * a script. On the player's machine and on the server.
     */
    public static final ESEvent<LockOnComponent, Changed> ON_LOCKED_ON = ESEvent.builder(
                    "es:lock_on/locked_on", "es.event.lock_on.locked_on", LockOnComponent.class, Changed.class)
            .docs("es.event.lock_on.locked_on")
            .category("es.event.category.combat")
            .providedBy("es.event.provider.lock_on")
            .side(ESEvent.Side.SIMULATING)
            .delegate(lock -> lock.lockedOn)
            .locator(ESEventLocators.inTree(LockOnComponent.class))
            .param("target", Entity.class, "es.event.param.target", Changed::target)
            .build();

    /** On Locked Off — the body locked on was let go of, for whatever reason; before Locked On, for a switch. */
    public static final ESEvent<LockOnComponent, Changed> ON_LOCKED_OFF = ESEvent.builder(
                    "es:lock_on/locked_off", "es.event.lock_on.locked_off", LockOnComponent.class, Changed.class)
            .docs("es.event.lock_on.locked_off")
            .category("es.event.category.combat")
            .providedBy("es.event.provider.lock_on")
            .side(ESEvent.Side.SIMULATING)
            .delegate(lock -> lock.lockedOff)
            .locator(ESEventLocators.inTree(LockOnComponent.class))
            .param("target", Entity.class, "es.event.param.target", Changed::target)
            .build();

    // ---- settings ----

    @Configurable(name = "es.lock_on.targeting", tips = "es.lock_on.targeting.tips")
    @ESAssetRef(ESAssetKinds.TARGETING_PRESET_ID)
    private AssetRef targeting = AssetRef.of(LockOnPresets.CANDIDATES);

    @Configurable(name = "es.lock_on.lock_action", tips = "es.lock_on.lock_action.tips")
    @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef lockAction = AssetRef.of(BuiltinInputs.LOCK_ON);

    @Configurable(name = "es.lock_on.switch_action", tips = "es.lock_on.switch_action.tips")
    @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef switchAction = AssetRef.of(BuiltinInputs.SWITCH_TARGET);

    /** Degrees a quick turn of the mouse to one side must reach to switch that way; 0 switches by the action only. */
    @Configurable(name = "es.lock_on.switch_flick", tips = "es.lock_on.switch_flick.tips")
    @ConfigNumber(range = {0, 90})
    @ScriptProperty(getter = "switchFlick", setter = "setSwitchFlick", keywords = "lock on")
    private float switchFlick = 10f;

    /** Degrees from the middle of the view past which a body is not locked on, nor switched to. */
    @Configurable(name = "es.lock_on.max_angle", tips = "es.lock_on.max_angle.tips")
    @ConfigNumber(range = {1, 180})
    @ScriptProperty(getter = "maxAngle", setter = "setMaxAngle", keywords = "lock on")
    private float maxAngle = 75f;

    /** Blocks: a body further away is let go of, and not locked on to. */
    @Configurable(name = "es.lock_on.lose_distance", tips = "es.lock_on.lose_distance.tips")
    @ConfigNumber(range = {1, 256})
    @ScriptProperty(getter = "loseDistance", setter = "setLoseDistance", keywords = "lock on")
    private float loseDistance = 24f;

    /** Seconds the body may stay behind blocks before the lock lets go; below zero, however long. */
    @Configurable(name = "es.lock_on.lost_sight_seconds", tips = "es.lock_on.lost_sight_seconds.tips")
    @ConfigNumber(range = {-1, 60})
    @ScriptProperty(getter = "lostSightSeconds", setter = "setLostSightSeconds", keywords = "lock on")
    private float lostSightSeconds = 2f;

    /** Whether the lock moves on to the next body most in view when the one locked dies, rather than letting go. */
    @Configurable(name = "es.lock_on.hand_over_on_death", tips = "es.lock_on.hand_over_on_death.tips")
    @ScriptProperty(getter = "handOverOnDeath", setter = "setHandOverOnDeath", keywords = "lock on")
    private boolean handOverOnDeath = true;

    /** Whether the lock turns the player's view to keep the body in it; off, the player aims the view themselves. */
    @Configurable(name = "es.lock_on.steer_view", tips = "es.lock_on.steer_view.tips")
    @ScriptProperty(
            getter = "steerView",
            setter = "setSteerView",
            keywords = {"lock on", "camera", "turn view"})
    private boolean steerView = true;

    /** How fast the view catches up with the body, higher snappier; 0 turns it there at once. */
    @Configurable(name = "es.lock_on.turn_speed", tips = "es.lock_on.turn_speed.tips")
    @ConfigNumber(range = {0, 100})
    @ScriptProperty(getter = "turnSpeed", setter = "setTurnSpeed", keywords = "lock on")
    private float turnSpeed = 12f;

    /** Degrees the view looks below the body in third person, so the player's own body does not hide it. */
    @Configurable(name = "es.lock_on.framing_pitch", tips = "es.lock_on.framing_pitch.tips")
    @ConfigNumber(range = {-45, 45})
    @ScriptProperty(getter = "framingPitch", setter = "setFramingPitch", keywords = "lock on")
    private float framingPitch = 10f;

    /**
     * Whether the player's body turns to face the body locked on while locked: through Motion Warping on the player,
     * else with the view while Steer View turns it there.
     */
    @Configurable(name = "es.lock_on.face_target", tips = "es.lock_on.face_target.tips")
    @ScriptProperty(
            getter = "faceTarget",
            setter = "setFaceTarget",
            keywords = {"lock on", "orient", "strafe"})
    private boolean faceTarget = true;

    /** Degrees a second the body turns at to face it; below zero, at once. */
    @Configurable(name = "es.lock_on.face_turn_rate", tips = "es.lock_on.face_turn_rate.tips")
    @ConfigNumber(range = {-1, 3600})
    @ScriptProperty(getter = "faceTurnRate", setter = "setFaceTurnRate", keywords = "lock on")
    private float faceTurnRate = 720f;

    /**
     * The name of an object in the locked body's prefab the view aims at and the marker sits on; empty, or none by that
     * name, a little above the middle of the body.
     */
    @Configurable(name = "es.lock_on.aim_at", tips = "es.lock_on.aim_at.tips")
    @ScriptProperty(getter = "aimAt", setter = "setAimAt", keywords = "lock on")
    private String aimAt = "";

    @Configurable(name = "es.lock_on.marker", tips = "es.lock_on.marker.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef marker = AssetRef.of(LockOnPresets.MARKER);

    @Configurable(name = "es.lock_on.edge_marker", tips = "es.lock_on.edge_marker.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef edgeMarker = AssetRef.of(LockOnPresets.EDGE_MARKER);

    @Configurable(name = "es.perspective", tips = "es.lock_on.perspective.tips", subConfigurable = true)
    private final LockOnPerspective perspective = new LockOnPerspective();

    // ---- state ----

    @Nullable
    private Entity target;

    /** The object of the target's prefab the lock aims at; null for its own middle. */
    @Nullable
    private ESObject targetObject;

    /** Ticks until Aim At is looked for again on a target that had no such object, or whose tree was rebuilt. */
    private int aimRetry;

    private final transient MulticastDelegate<Changed> lockedOn = new MulticastDelegate<>();
    private final transient MulticastDelegate<Changed> lockedOff = new MulticastDelegate<>();

    /** The facing pushed while locked, and on what — so letting go takes back exactly that. */
    @Nullable
    private TurnOverride facing;

    @Nullable
    private MovementComponent facingMover;

    @Nullable
    private Entity facingBody;

    /** The body's Motion Warping, whose {@link #WARP_TARGET} the facing turns toward. */
    @Nullable
    private MotionWarpingComponent facingWarping;

    /** Whether {@link #WARP_TARGET} on it is this lock's to take back. */
    private boolean aimed;

    private float facingRate;

    // the player's machine only

    /** Where this lock last turned the view to; NaN when it has not since it last stopped turning it. */
    private float steeredYaw = Float.NaN;

    private float steeredPitch;
    private float outOfSight;
    private boolean switchHeld;
    private boolean lockHeld;
    private final LockOnRules.Flick flick = new LockOnRules.Flick();

    /** The controllers whose view this lock holds while it steers it. */
    private final List<ControllerComponent> viewsHeld = new ArrayList<>();

    private final List<ControllerComponent> viewControllers = new ArrayList<>();

    /** A body the server told this machine to lock on to that has not arrived here yet; -1 for none. */
    private int awaited = -1;

    private int awaitTicks;

    /** Counts what this machine asked the server, so a refusal of an older ask is not taken for the latest. */
    private int asked;

    /**
     * The server's own decisions: counted there, and on the player's machine the last one it heard. An ask made before
     * the latest decision reached the player is stale, and the server lets it be: the decision on its way wins.
     */
    private int decided;

    @Override
    public String type() {
        return TYPE;
    }

    /** On and off reach the player's machine, which locks by itself: a lock the server switched off takes nothing. */
    @Override
    public boolean replicatesByDefault() {
        return true;
    }

    // ---- reading ----

    /**
     * The body locked on, or null. On the player's machine and on the server, which the player's machine tells.
     *
     * @implNote mklabs' {@code GetLockedOnTargetActor}.
     */
    @Nullable
    @ScriptCallable(
            pure = true,
            keywords = {"lock on", "target lock", "locked target"})
    public Entity getTarget() {
        return target;
    }

    /**
     * Whether a body is locked on.
     *
     * @implNote mklabs' {@code IsLocked}.
     */
    @ScriptCallable(pure = true)
    public boolean isLocked() {
        return target != null;
    }

    /**
     * Where the lock aims on its body, in the level: the object Aim At names on the body's prefab, else a little
     * above its middle, between the middle and its eyes. The origin when nothing is locked.
     */
    @ScriptCallable(pure = true)
    public Vector3d getTargetPoint() {
        Vec3 point = targetPoint(1f);
        return new Vector3d(point.x, point.y, point.z);
    }

    /** {@link #getTargetPoint} at a moment between two ticks — what is drawn. */
    public Vec3 targetPoint(float partialTicks) {
        return target == null ? Vec3.ZERO : pointOn(target, partialTicks);
    }

    // ---- locking ----

    /**
     * Locks on to the body most in view, or lets go of the one locked on — the lock action's own. Bodies come from
     * the targeting preset, within Max Angle of the view; the one nearest the middle of the view wins. Where the lock
     * is made: on the player's machine, or on the server for a script there.
     *
     * @return whether a body is locked on now
     * @implNote mklabs' {@code TargetActor}, which picks the nearest in view; this picks by the preset's order, whose
     *     default sorts by the angle from the view as a lock-on in a game does.
     */
    @ScriptCallable(keywords = {"target actor", "lock on", "toggle"})
    public boolean toggleLockOn() {
        if (!isActive()) {
            return false;
        }
        if (target != null) {
            unlock();
            return false;
        }
        List<Entity> found = candidates(null);
        return !found.isEmpty() && lockOn(found.getFirst());
    }

    /**
     * Locks on to {@code body}, letting go of the one before — if it may be locked at all: in this world, alive, not
     * the player nor what they ride. Neither the preset nor the angle is asked: a script naming a body means it. On
     * the player's machine the server checks it as it checks any lock from there, so one invisible to the player is
     * let go of again.
     *
     * @param body the body to lock on to
     * @return whether it is locked on now
     */
    @ScriptCallable
    public boolean lockOn(@Nullable Entity body) {
        Entity host = hostEntity();
        if (host == null || !isActive() || !lockable(host, body)) {
            return false;
        }
        if (body == target) {
            return true;
        }
        set(body);
        tell();
        return true;
    }

    /**
     * Lets go of the body locked on, if any.
     *
     * @implNote mklabs' {@code TargetLockOff}.
     */
    @ScriptCallable(keywords = {"target lock off", "unlock", "release"})
    public void unlock() {
        if (target == null) {
            return;
        }
        set(null);
        tell();
    }

    /**
     * Moves the lock to the next body on one side of the target, as the player sees them: the one nearest across, a
     * body level with the target before one above or below it. Nothing when nothing is locked or nothing is on that
     * side.
     *
     * @param direction below zero the left, above zero the right
     * @return whether the lock moved
     * @implNote mklabs' {@code TargetActorWithAxisInput}, which measures from the view's middle and takes the body
     *     nearest the old target in metres; here the angle round from the target decides, which is what the player
     *     sees as "the next one over".
     */
    @ScriptCallable(keywords = {"switch target", "next target", "target actor with axis input"})
    public boolean switchTarget(float direction) {
        Entity host = hostEntity();
        Entity from = target;
        if (host == null || from == null || direction == 0f || !isActive()) {
            return false;
        }
        PlayerViewPoints.ViewPoint view = PlayerViewPoints.of(host);
        float yaw = (float) Math.toDegrees(Math.atan2(-view.direction().x, view.direction().z));
        Vec3 eye = view.origin();
        Vec3 at = pointOn(from, 1f);
        float fromAcross = LockOnRules.across(yaw, eye, at);
        float fromPitch = LockOnRules.pitchTo(eye, at);
        Entity next = null;
        float cheapest = Float.MAX_VALUE;
        for (Entity body : candidates(from)) {
            Vec3 point = pointOn(body, 1f);
            float cost = LockOnRules.switchCost(
                    Mth.wrapDegrees(LockOnRules.across(yaw, eye, point) - fromAcross),
                    LockOnRules.pitchTo(eye, point) - fromPitch,
                    direction > 0f);
            if (!Float.isNaN(cost) && cost < cheapest) {
                cheapest = cost;
                next = body;
            }
        }
        if (next == null) {
            return false;
        }
        set(next);
        tell();
        return true;
    }

    /**
     * The bodies the preset finds that may be locked, in its order, within Max Angle of the view — less {@code not}.
     */
    public List<Entity> candidates(@Nullable Entity not) {
        Entity host = hostEntity();
        List<Entity> found = new ArrayList<>();
        TargetingPreset preset = host == null ? null : preset();
        if (preset == null) {
            return found;
        }
        PlayerViewPoints.ViewPoint view = PlayerViewPoints.of(host);
        for (Entity body :
                Targeting.execute(preset, TargetingSourceContext.of(host)).actors()) {
            if (body != not
                    && lockable(host, body)
                    && !invisibleTo(host, body)
                    && host.distanceTo(body) <= loseDistance
                    && LockOnRules.offView(view.direction(), view.origin(), pointOn(body, 1f)) <= maxAngle) {
                found.add(body);
            }
        }
        return found;
    }

    @Nullable
    private TargetingPreset preset() {
        TargetingPreset preset = TargetingPresets.get(targeting.ref());
        return preset != null ? preset : assets().get(ESAssetKinds.TARGETING_PRESET, targeting.ref());
    }

    /** Whether {@code body} can be locked by {@code host} at all, whatever any preset says. */
    static boolean lockable(Entity host, @Nullable Entity body) {
        if (!host.isAlive()
                || body == null
                || body == host
                || body.isRemoved()
                || !body.isAlive()
                || body.isSpectator()) {
            return false;
        }
        if (body.level() != host.level() || body.isPassengerOfSameVehicle(host) || dead(body)) {
            return false;
        }
        return !(body instanceof LivingEntity living) || !living.isDeadOrDying();
    }

    /** Invisible to the player whose body this is; only a player has eyes vanilla asks about. */
    private static boolean invisibleTo(Entity host, Entity body) {
        return host instanceof Player player && body.isInvisibleTo(player);
    }

    /** An ability system's own death, which plays out while the entity still lives. */
    private static boolean dead(Entity body) {
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system != null && system.ownedTags().hasTag(EsGameplayTags.STATE_DEAD);
    }

    /**
     * Whether a body that may no longer be locked died, as opposed to went: unloaded, carried off, despawned, taken
     * out of the world by a script — which on a client all read alike.
     */
    private static boolean died(Entity body) {
        return body instanceof LivingEntity living && living.isDeadOrDying() || dead(body);
    }

    /**
     * Changes the body locked on here — events, the facing, the aim point — and nothing else: whoever called says
     * whether the other side is told.
     */
    private void set(@Nullable Entity next) {
        Entity before = target;
        if (before == next) {
            return;
        }
        target = next;
        targetObject = next == null ? null : objectOn(next);
        aimRetry = AIM_RETRY_TICKS;
        // not the flick: a switch it made keeps its cooldown, or the rest of the same swipe switches again
        outOfSight = 0f;
        if (next == null) {
            steeredYaw = Float.NaN;
            releaseFacing();
            holdViews(List.of());
        } else {
            keepFacing();
        }
        if (before != null) {
            lockedOff.broadcast(new Changed(before));
        }
        if (next != null) {
            lockedOn.broadcast(new Changed(next));
        }
    }

    /** Tells the other side what is locked on here: the server from the player's machine, the player's from it. */
    private void tell() {
        Entity host = hostEntity();
        if (host == null || !(host instanceof Player)) {
            return;
        }
        int id = target == null ? -1 : target.getId();
        if (host.level().isClientSide()) {
            awaited = -1;
            rpc(LOCK, id, ++asked, decided);
        } else {
            rpc(CLIENT_LOCK, id, 0, ++decided);
        }
    }

    // ---- the facing ----

    /**
     * Holds the facing Face Target asks for now, taking it again when what it should be has changed — the target, the
     * mover, the body's Motion Warping, the settings. With Motion Warping on the body, the body turns toward
     * {@link #WARP_TARGET}, kept on the target; without it, it can only turn with the view, which faces the target
     * only while Steer View turns it there, so nothing is held otherwise.
     */
    private void keepFacing() {
        Entity host = hostEntity();
        Entity body = target;
        boolean on = faceTarget && host != null && body != null;
        MotionWarpingComponent warping = on ? ESEntityRuntime.findCached(host, MotionWarpingComponent.class) : null;
        boolean wanted = on && (warping != null || steerView);
        MovementComponent mover = wanted ? ESEntityRuntime.drivingMover(host) : null;
        if (facing == null
                || !wanted
                || facingMover != mover
                || facingWarping != warping
                || Float.compare(facingRate, faceTurnRate) != 0) {
            releaseFacing();
            if (!wanted || !holdFacing(host, mover, warping)) {
                return;
            }
        }
        if (warping != null) {
            keepWarpTarget(warping, host, body);
        }
    }

    private boolean holdFacing(
            Entity host, @Nullable MovementComponent mover, @Nullable MotionWarpingComponent warping) {
        if (mover == null && !(host instanceof Player)) {
            return false;
        }
        TurnOverride override = warping != null
                ? new TurnOverride(TurnMode.WARP_TARGET, faceTurnRate, WARP_TARGET)
                : TurnOverride.of(TurnMode.CONTROL_ROTATION, faceTurnRate);
        if (mover != null) {
            mover.pushTurnOverride(override);
            facingMover = mover;
        } else if (BodyFacing.pushTurnOverride(host, override)) {
            facingBody = host;
        } else {
            return false;
        }
        facing = override;
        facingRate = faceTurnRate;
        facingWarping = warping;
        return true;
    }

    /**
     * Keeps {@link #WARP_TARGET} on the target — on its Aim At object if it has one, as the view — and puts it back if
     * anything took it or aimed it elsewhere. Only on the copy that steers the body, which alone turns it: on a
     * player's the server's copy would follow a moving target, so be sent to every watcher every tick, each time
     * replacing the steering client's own predicted targets — an attack's among them.
     */
    private void keepWarpTarget(MotionWarpingComponent warping, Entity host, Entity body) {
        if (!ESEntityRuntime.isLocallyControlled(host)) {
            if (aimed) {
                warping.removeWarpTarget(WARP_TARGET);
                aimed = false;
            }
            return;
        }
        ESObject object = targetObject;
        UUID on = object == null ? null : object.uuid();
        WarpTarget found = warping.findWarpTarget(WARP_TARGET);
        if (found != null && found.follow() && found.entityId() == body.getId() && Objects.equals(found.object(), on)) {
            aimed = true;
            return;
        }
        Vector3f none = new Vector3f();
        aimed = object != null
                ? warping.addOrUpdateWarpTargetFromObject(
                        WARP_TARGET, object, true, OffsetDirection.TARGET_FORWARD, none, 0f)
                : warping.addOrUpdateWarpTargetFromEntity(
                        WARP_TARGET, body, "", true, OffsetDirection.TARGET_FORWARD, none, 0f);
    }

    private void releaseFacing() {
        TurnOverride override = facing;
        if (override == null) {
            return;
        }
        if (facingMover != null) {
            facingMover.popTurnOverride(override);
        } else if (facingBody != null) {
            BodyFacing.popTurnOverride(facingBody, override);
        }
        if (facingWarping != null && aimed) {
            facingWarping.removeWarpTarget(WARP_TARGET);
        }
        facing = null;
        facingMover = null;
        facingBody = null;
        facingWarping = null;
        aimed = false;
    }

    /**
     * Holds the view of each of {@code controllers} while this lock steers it, giving back every hold not among them.
     * A prefab turning the view from the mouse spends that turn after this frame's steer, which would shake the view
     * every frame; held, the mouse still moves (the flick reads it) but turns nothing. Taken again if something
     * released every hold at once while this lock still steers.
     *
     * @implNote mklabs' {@code bIgnoreLookInput}: the component takes {@code SetIgnoreLookInput} while locked on.
     */
    private void holdViews(List<ControllerComponent> controllers) {
        for (int i = viewsHeld.size() - 1; i >= 0; i--) {
            ControllerComponent held = viewsHeld.get(i);
            if (!controllers.contains(held)) {
                held.setIgnoreLookInput(false);
                viewsHeld.remove(i);
            }
        }
        for (ControllerComponent controller : controllers) {
            if (!viewsHeld.contains(controller)) {
                controller.setIgnoreLookInput(true);
                viewsHeld.add(controller);
            } else if (controller.ignoreLookInputCount() == 0) {
                controller.setIgnoreLookInput(true);
            }
        }
    }

    /**
     * The controllers that turn the player's view: their body's own, and that of anything they ride and steer, whose
     * mouse turn lands on the rider's view as well.
     */
    private List<ControllerComponent> viewControllers(Entity host) {
        viewControllers.clear();
        for (Entity body = host; body != null; body = body.getVehicle()) {
            ControllerComponent controller = ESEntityRuntime.drivingController(body);
            if (controller != null && ControllerComponent.lookOf(body) == host) {
                viewControllers.add(controller);
            }
        }
        return viewControllers;
    }

    /** Whether something other than this lock holds one of these views — a cutscene, which aims it itself. */
    private boolean viewHeldElsewhere(List<ControllerComponent> controllers) {
        for (ControllerComponent controller : controllers) {
            if (controller.ignoreLookInputCount() > (viewsHeld.contains(controller) ? 1 : 0)) {
                return true;
            }
        }
        return false;
    }

    // ---- the aim point ----

    @Nullable
    private ESObject objectOn(Entity body) {
        if (aimAt.isEmpty()) {
            return null;
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(body);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            ESObject found = tree.root() == null ? null : tree.root().findByName(aimAt);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private Vec3 pointOn(Entity body, float partialTicks) {
        ESObject object = body == target ? targetObject : objectOn(body);
        if (object != null && object.tree() != null && object.tree().host() == body) {
            return object.levelPosition(partialTicks);
        }
        return middleOf(body, partialTicks);
    }

    /**
     * Looks for the Aim At object again while the target has none, now and then: its prefab may come after the lock,
     * or be built again, which leaves the object found before out of any tree.
     */
    private void keepAim(Entity body) {
        if (aimAt.isEmpty() || targetObject != null && targetObject.tree() != null) {
            return;
        }
        if (targetObject != null || --aimRetry <= 0) {
            targetObject = objectOn(body);
            aimRetry = AIM_RETRY_TICKS;
        }
    }

    /** Between the middle of a body's box and its eyes: a chest on anything shaped like a person. */
    private static Vec3 middleOf(Entity body, float partialTicks) {
        Vec3 feet = body.getPosition(partialTicks);
        return feet.add(0.0, (body.getBbHeight() * 0.5 + body.getEyeHeight()) * 0.5, 0.0);
    }

    // ---- the player's machine ----

    /**
     * The player's frame, from their machine's frame pass: the lock action and the switch, the mouse, and turning the
     * view. After vanilla's mouse turn, which the steer overrules, and before the frame is drawn; a prefab's own turn
     * comes later in the pass, which is why the view is held ({@link #holdViews}).
     *
     * @param seconds       the frame's length
     * @param mouseRight    degrees the mouse asked the view to turn right this frame (negative for left)
     * @param thirdPerson   whether the player looks from behind or in front of their body
     * @param mayTurnTheView false while the game is paused
     */
    public void frame(float seconds, float mouseRight, boolean thirdPerson, boolean mayTurnTheView) {
        Entity host = hostEntity();
        if (host == null || !ESEntityRuntime.isLocallyControlled(host)) {
            return;
        }
        ActionSource input = ActionSource.Holder.get();
        // once each time it starts triggering: on the press for a plain button, after the hold for a Hold trigger
        boolean lockFires = input.state(lockAction.ref()).fires(TriggerEvent.TRIGGERED);
        if (lockFires && !lockHeld) {
            toggleLockOn();
        }
        lockHeld = lockFires;
        // once per push, the push counted from before the lock: a stick held while locking on does not also switch
        float axis = axis(input.state(switchAction.ref()));
        boolean pushed = Math.abs(axis) >= 0.5f;
        boolean switchNow = pushed && !switchHeld;
        switchHeld = pushed;
        // the mouse moved under a view held elsewhere is not a flick
        List<ControllerComponent> controllers = viewControllers(host);
        boolean viewHeld = viewHeldElsewhere(controllers);
        if (target == null || viewHeld) {
            flick.reset();
        }
        if (target == null) {
            steeredYaw = Float.NaN;
            holdViews(List.of());
            return;
        }
        if (switchNow) {
            switchTarget(axis);
        }
        if (target != null && !viewHeld) {
            int side = flick.feed(mouseRight, seconds, switchFlick);
            if (side != 0) {
                switchTarget(side);
            }
        }
        if (target != null && steerView && mayTurnTheView && !viewHeld) {
            holdViews(controllers);
            steer(host, seconds, thirdPerson);
        } else {
            steeredYaw = Float.NaN;
            holdViews(List.of());
        }
    }

    private static float axis(ActionInstance action) {
        return action.event() == TriggerEvent.NONE ? 0f : action.value().x();
    }

    /**
     * Turns the view toward the target, from where this lock last left it — so whatever else turned it this frame is
     * overruled rather than fought. Aimed from where the view is looked through, so a camera off the look line (a
     * shoulder camera) still has the target in its middle.
     */
    private void steer(Entity host, float seconds, boolean thirdPerson) {
        Entity look = ControllerComponent.lookOf(host);
        Vec3 eye = PlayerViewPoints.of(look).origin();
        Vec3 point = pointOn(target, FrameTime.partialTicks());
        float wantYaw = LockOnRules.yawTo(eye, point);
        float wantPitch = LockOnRules.pitchTo(eye, point) + (thirdPerson ? framingPitch : 0f);
        if (Float.isNaN(steeredYaw)) {
            steeredYaw = look.getYRot();
            steeredPitch = look.getXRot();
        }
        float share = LockOnRules.share(turnSpeed, seconds);
        steeredYaw = LockOnRules.turnToward(steeredYaw, wantYaw, share);
        steeredPitch = Mth.clamp(steeredPitch + (wantPitch - steeredPitch) * share, -90f, 90f);
        float yaw = Mth.wrapDegrees(steeredYaw - look.getYRot());
        float pitch = steeredPitch - look.getXRot();
        look.setYRot(look.getYRot() + yaw);
        look.setXRot(look.getXRot() + pitch);
        look.yRotO += yaw;
        look.xRotO += pitch;
    }

    // ---- letting go ----

    /**
     * Where the body is steered — the player's machine, the server for anything else: lets go of a body gone, dead,
     * turned invisible, too far, or out of sight too long, handing over to the next body for one that died if asked.
     * On the server's copy of a player's: lets go of a body gone, dead or invisible, which the player's machine also
     * sees and answers for itself; the rest is that machine's to say.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        if (awaited >= 0) {
            awaitTold(host);
        }
        Entity locked = target;
        if (locked == null) {
            return;
        }
        keepAim(locked);
        keepFacing();
        boolean steers = ESEntityRuntime.isLocallyControlled(host);
        if (!steers && host.level().isClientSide()) {
            return;
        }
        if (!lockable(host, locked) || invisibleTo(host, locked)) {
            List<Entity> next =
                    steers && handOverOnDeath && host.isAlive() && died(locked) ? candidates(locked) : List.of();
            set(next.isEmpty() ? null : next.getFirst());
            if (steers) {
                tell();
            }
            return;
        }
        if (!steers) {
            return;
        }
        if (host.distanceTo(locked) > loseDistance) {
            unlock();
            return;
        }
        if (lostSightSeconds >= 0f) {
            outOfSight = inSight(host, locked) ? 0f : outOfSight + deltaSeconds;
            if (outOfSight > lostSightSeconds) {
                unlock();
            }
        }
    }

    /** A line of blocks from the eyes to the aim point, as the Line Of Sight targeting filter draws it. */
    private boolean inSight(Entity host, Entity body) {
        Level level = host.level();
        BlockHitResult wall = new LoadedBlocks(level).clip(host.getEyePosition(), pointOn(body, 1f));
        return wall == null || wall.getType() == HitResult.Type.MISS;
    }

    @Override
    public void onDisable() {
        Entity host = hostEntity();
        awaited = -1;
        if (target != null) {
            set(null);
            // a server switching the component off tells the player, whose copy is switched off too. Taken down with
            // its tree or its entity there is nothing to tell: the player's copy goes the same way
            if (host != null && !host.level().isClientSide() && hasRpcSlot(host)) {
                tell();
            }
        }
        releaseFacing();
        holdViews(List.of());
        steeredYaw = Float.NaN;
    }

    private boolean hasRpcSlot(Entity host) {
        ESEntityRuntime runtime = ESEntityRuntime.of(host);
        return runtime != null && runtime.rpcSlotOf(this) >= 0;
    }

    // ---- the wire ----

    /**
     * The player's machine to the server: this body is locked on now (-1 none), which ask this is, and the last
     * decision of the server's it had heard.
     */
    static final String LOCK = "lock";

    /**
     * The server to the player's machine: lock on this (-1 none); the ask it refuses, or 0 for its own decision; and
     * which decision of its own this is.
     */
    static final String CLIENT_LOCK = "client_lock";

    /**
     * The server takes what the player's machine locked if it could be locked: a body in this world, alive, not the
     * player, not invisible to them, within twice the distance the lock lets go at and a little more — a client may
     * say anything. Whether they see it past the walls is not asked: the server's view of that runs behind theirs.
     * What it refuses it tells the player to let go of, naming their ask, so a refusal overtaken by a later lock is
     * let be. An ask made before the player heard the server's latest decision is let be too, and the decision told
     * them again.
     */
    private void heard(int id, int ask, int seen) {
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        if (seen < decided) {
            // said again, not only left on its way: a decision sent before the player's tree was there reached nothing,
            // and every ask after it would be let be
            rpc(CLIENT_LOCK, target == null ? -1 : target.getId(), 0, decided);
            return;
        }
        // a player who heard more decisions than this copy made heard them from the one it replaced: counted on from
        // theirs, so an ask they make before hearing this copy's next is still found stale
        decided = seen;
        Entity body = id < 0 ? null : host.level().getEntity(id);
        boolean fine = id < 0
                || isActive()
                        && lockable(host, body)
                        && !invisibleTo(host, body)
                        && host.distanceTo(body) <= loseDistance * 2f + 4f;
        set(fine ? body : null);
        if (!fine) {
            rpc(CLIENT_LOCK, -1, ask, decided);
        }
    }

    /**
     * The player's machine follows what the server says, unless it refuses an ask this machine made since. A body not
     * here yet is waited for a while: one the server spawned and locked in the same tick is told of at once, its spawn
     * only at the end of that tick. A decision it cannot follow — the body never came, or is not lockable here — it
     * lets go of, and says so, or the server would keep a lock the player never sees.
     */
    private void told(int id, int ask, int decision) {
        Entity host = hostEntity();
        if (host == null || ask != 0 && ask != asked) {
            return;
        }
        if (ask == 0) {
            decided = decision;
        }
        awaited = -1;
        Entity body = id < 0 ? null : host.level().getEntity(id);
        if (body == null && id >= 0 && isActive()) {
            set(null);
            awaited = id;
            awaitTicks = AWAIT_TICKS;
            return;
        }
        follow(host, id, body);
    }

    private void awaitTold(Entity host) {
        Entity body = host.level().getEntity(awaited);
        if (body != null || --awaitTicks <= 0) {
            int id = awaited;
            awaited = -1;
            follow(host, id, body);
        }
    }

    private void follow(Entity host, int id, @Nullable Entity body) {
        boolean follows = body != null && isActive() && lockable(host, body);
        set(follows ? body : null);
        if (id >= 0 && !follows) {
            rpc(LOCK, -1, ++asked, decided);
        }
    }

    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(LockOnComponent.class)
                .server(
                        LOCK,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.INT),
                        (self, args, call) -> self.heard((Integer) args[0], (Integer) args[1], (Integer) args[2]))
                .client(
                        CLIENT_LOCK,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.INT),
                        (self, args, call) -> self.told((Integer) args[0], (Integer) args[1], (Integer) args[2]));
    }

    // ---- settings ----

    /**
     * Every setting goes to the player whose body this is, and only to them: their machine locks, steers and draws by
     * them, so one a script changes on the server takes effect there. One changed on the player's machine alone holds
     * only until the server sends them again. Not saved: a world loaded again has the prefab's.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(LockOnComponent.class)
                .utf("targeting", ESStateField.OWNER, c -> c.targeting.ref(), LockOnComponent::setTargetingPreset)
                .utf("lock_action", ESStateField.OWNER, c -> c.lockAction.ref(), LockOnComponent::setLockInputAction)
                .utf(
                        "switch_action",
                        ESStateField.OWNER,
                        c -> c.switchAction.ref(),
                        LockOnComponent::setSwitchInputAction)
                .f32("switch_flick", ESStateField.OWNER, c -> c.switchFlick, LockOnComponent::setSwitchFlick)
                .f32("max_angle", ESStateField.OWNER, c -> c.maxAngle, LockOnComponent::setMaxAngle)
                .f32("lose_distance", ESStateField.OWNER, c -> c.loseDistance, LockOnComponent::setLoseDistance)
                .f32(
                        "lost_sight_seconds",
                        ESStateField.OWNER,
                        c -> c.lostSightSeconds,
                        LockOnComponent::setLostSightSeconds)
                .bool("hand_over", ESStateField.OWNER, c -> c.handOverOnDeath, LockOnComponent::setHandOverOnDeath)
                .bool("steer_view", ESStateField.OWNER, c -> c.steerView, LockOnComponent::setSteerView)
                .f32("turn_speed", ESStateField.OWNER, c -> c.turnSpeed, LockOnComponent::setTurnSpeed)
                .f32("framing_pitch", ESStateField.OWNER, c -> c.framingPitch, LockOnComponent::setFramingPitch)
                .bool("face_target", ESStateField.OWNER, c -> c.faceTarget, LockOnComponent::setFaceTarget)
                .f32("face_turn_rate", ESStateField.OWNER, c -> c.faceTurnRate, LockOnComponent::setFaceTurnRate)
                .utf("aim_at", ESStateField.OWNER, c -> c.aimAt, LockOnComponent::setAimAt)
                .utf("marker", ESStateField.OWNER, c -> c.marker.ref(), LockOnComponent::setMarkerUI)
                .utf("edge_marker", ESStateField.OWNER, c -> c.edgeMarker.ref(), LockOnComponent::setEdgeMarkerUI)
                .varInt(
                        "third_person",
                        ESStateField.OWNER,
                        c -> c.perspective.thirdPerson.ordinal(),
                        (c, v) -> c.setThirdPersonMarkers(markersOf(v)))
                .varInt(
                        "first_person",
                        ESStateField.OWNER,
                        c -> c.perspective.firstPerson.ordinal(),
                        (c, v) -> c.setFirstPersonMarkers(markersOf(v)));
    }

    private static LockOnMarkers markersOf(int ordinal) {
        LockOnMarkers[] all = LockOnMarkers.values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : LockOnMarkers.BOTH;
    }

    public AssetRef targeting() {
        return targeting;
    }

    public void setTargeting(AssetRef targeting) {
        setTargetingPreset(targeting == null ? "" : targeting.ref());
    }

    /** The targeting preset the lock searches with. */
    @ScriptCallable(pure = true, keywords = "lock on")
    @ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID)
    public String getTargetingPreset() {
        return targeting.ref();
    }

    /**
     * Searches with another targeting preset from the next search on; the body locked on is kept.
     *
     * @param preset the targeting preset; none finds nothing
     */
    @ScriptCallable(keywords = "lock on")
    public void setTargetingPreset(@ScriptPin(kind = "asset:" + ESAssetKinds.TARGETING_PRESET_ID) String preset) {
        targeting = changed(targeting, preset);
    }

    public AssetRef lockAction() {
        return lockAction;
    }

    public void setLockAction(AssetRef lockAction) {
        setLockInputAction(lockAction == null ? "" : lockAction.ref());
    }

    /** The input action that locks on, or lets go. */
    @ScriptCallable(pure = true, keywords = "lock on")
    @ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_ACTION_ID)
    public String getLockInputAction() {
        return lockAction.ref();
    }

    /**
     * Locks on, or lets go, by another input action.
     *
     * @param action the input action; none locks by no key
     */
    @ScriptCallable(keywords = "lock on")
    public void setLockInputAction(@ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_ACTION_ID) String action) {
        lockAction = changed(lockAction, action);
    }

    public AssetRef switchAction() {
        return switchAction;
    }

    public void setSwitchAction(AssetRef switchAction) {
        setSwitchInputAction(switchAction == null ? "" : switchAction.ref());
    }

    /** The input action, one axis, that moves the lock to the next body to the left or the right. */
    @ScriptCallable(pure = true, keywords = "lock on")
    @ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_ACTION_ID)
    public String getSwitchInputAction() {
        return switchAction.ref();
    }

    /**
     * Switches by another input action.
     *
     * @param action the input action, one axis; none switches by the mouse only
     */
    @ScriptCallable(keywords = "lock on")
    public void setSwitchInputAction(@ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_ACTION_ID) String action) {
        switchAction = changed(switchAction, action);
    }

    public float switchFlick() {
        return switchFlick;
    }

    public void setSwitchFlick(float switchFlick) {
        float next = Mth.clamp(switchFlick, 0f, 90f);
        if (Float.isFinite(switchFlick) && Float.compare(next, this.switchFlick) != 0) {
            this.switchFlick = next;
            markStateDirty();
        }
    }

    public float maxAngle() {
        return maxAngle;
    }

    public void setMaxAngle(float maxAngle) {
        float next = Mth.clamp(maxAngle, 1f, 180f);
        if (Float.isFinite(maxAngle) && Float.compare(next, this.maxAngle) != 0) {
            this.maxAngle = next;
            markStateDirty();
        }
    }

    public float loseDistance() {
        return loseDistance;
    }

    public void setLoseDistance(float loseDistance) {
        float next = Mth.clamp(loseDistance, 1f, 256f);
        if (Float.isFinite(loseDistance) && Float.compare(next, this.loseDistance) != 0) {
            this.loseDistance = next;
            markStateDirty();
        }
    }

    public float lostSightSeconds() {
        return lostSightSeconds;
    }

    public void setLostSightSeconds(float lostSightSeconds) {
        float next = Mth.clamp(lostSightSeconds, -1f, 60f);
        if (Float.isFinite(lostSightSeconds) && Float.compare(next, this.lostSightSeconds) != 0) {
            this.lostSightSeconds = next;
            markStateDirty();
        }
    }

    public boolean handOverOnDeath() {
        return handOverOnDeath;
    }

    public void setHandOverOnDeath(boolean handOverOnDeath) {
        if (handOverOnDeath != this.handOverOnDeath) {
            this.handOverOnDeath = handOverOnDeath;
            markStateDirty();
        }
    }

    public boolean steerView() {
        return steerView;
    }

    public void setSteerView(boolean steerView) {
        if (steerView != this.steerView) {
            this.steerView = steerView;
            markStateDirty();
        }
    }

    public float turnSpeed() {
        return turnSpeed;
    }

    public void setTurnSpeed(float turnSpeed) {
        float next = Mth.clamp(turnSpeed, 0f, 100f);
        if (Float.isFinite(turnSpeed) && Float.compare(next, this.turnSpeed) != 0) {
            this.turnSpeed = next;
            markStateDirty();
        }
    }

    public float framingPitch() {
        return framingPitch;
    }

    public void setFramingPitch(float framingPitch) {
        float next = Mth.clamp(framingPitch, -45f, 45f);
        if (Float.isFinite(framingPitch) && Float.compare(next, this.framingPitch) != 0) {
            this.framingPitch = next;
            markStateDirty();
        }
    }

    public boolean faceTarget() {
        return faceTarget;
    }

    public void setFaceTarget(boolean faceTarget) {
        if (faceTarget != this.faceTarget) {
            this.faceTarget = faceTarget;
            markStateDirty();
        }
    }

    public float faceTurnRate() {
        return faceTurnRate;
    }

    public void setFaceTurnRate(float faceTurnRate) {
        float next = Mth.clamp(faceTurnRate, -1f, 3600f);
        if (Float.isFinite(faceTurnRate) && Float.compare(next, this.faceTurnRate) != 0) {
            this.faceTurnRate = next;
            markStateDirty();
        }
    }

    public String aimAt() {
        return aimAt;
    }

    /** Aims at another object of the body's prefab, the body locked on as well. */
    public void setAimAt(String aimAt) {
        String next = aimAt == null ? "" : aimAt;
        if (next.equals(this.aimAt)) {
            return;
        }
        this.aimAt = next;
        if (target != null) {
            targetObject = objectOn(target);
        }
        markStateDirty();
    }

    public AssetRef marker() {
        return marker;
    }

    public void setMarker(AssetRef marker) {
        setMarkerUI(marker == null ? "" : marker.ref());
    }

    /** The interface drawn on the body locked on; empty draws none. */
    @ScriptCallable(pure = true, keywords = "lock on")
    @ScriptPin(kind = "asset:" + ESAssetKinds.UI_ID)
    public String getMarkerUI() {
        return marker.ref();
    }

    /**
     * Draws another interface on the body locked on.
     *
     * @param marker the interface; none draws none
     */
    @ScriptCallable(keywords = "lock on")
    public void setMarkerUI(@ScriptPin(kind = "asset:" + ESAssetKinds.UI_ID) String marker) {
        this.marker = changed(this.marker, marker);
    }

    public AssetRef edgeMarker() {
        return edgeMarker;
    }

    public void setEdgeMarker(AssetRef edgeMarker) {
        setEdgeMarkerUI(edgeMarker == null ? "" : edgeMarker.ref());
    }

    /** The interface drawn at the screen's edge toward a body locked on that is off the screen; empty draws none. */
    @ScriptCallable(pure = true, keywords = "lock on")
    @ScriptPin(kind = "asset:" + ESAssetKinds.UI_ID)
    public String getEdgeMarkerUI() {
        return edgeMarker.ref();
    }

    /**
     * Draws another interface at the screen's edge, pointing up as it is drawn.
     *
     * @param marker the interface; none draws none
     */
    @ScriptCallable(keywords = "lock on")
    public void setEdgeMarkerUI(@ScriptPin(kind = "asset:" + ESAssetKinds.UI_ID) String marker) {
        edgeMarker = changed(edgeMarker, marker);
    }

    /** What is drawn in one perspective: first person when the player looks out of their body. */
    public LockOnMarkers markersIn(boolean firstPerson) {
        return firstPerson ? perspective.firstPerson : perspective.thirdPerson;
    }

    /** Which of the marker and the edge marker are drawn while the player sees their own body. */
    @ScriptCallable(
            pure = true,
            keywords = {"lock on", "perspective"})
    public LockOnMarkers getThirdPersonMarkers() {
        return perspective.thirdPerson;
    }

    /**
     * Draws other markers while the player sees their own body.
     *
     * @param markers which of the two are drawn; none draws both
     */
    @ScriptCallable(keywords = {"lock on", "perspective"})
    public void setThirdPersonMarkers(@Nullable LockOnMarkers markers) {
        LockOnMarkers next = markers == null ? LockOnMarkers.BOTH : markers;
        if (next != perspective.thirdPerson) {
            perspective.thirdPerson = next;
            markStateDirty();
        }
    }

    /** Which of the marker and the edge marker are drawn while the player looks out of their own body. */
    @ScriptCallable(
            pure = true,
            keywords = {"lock on", "perspective"})
    public LockOnMarkers getFirstPersonMarkers() {
        return perspective.firstPerson;
    }

    /**
     * Draws other markers while the player looks out of their own body.
     *
     * @param markers which of the two are drawn; none draws both
     */
    @ScriptCallable(keywords = {"lock on", "perspective"})
    public void setFirstPersonMarkers(@Nullable LockOnMarkers markers) {
        LockOnMarkers next = markers == null ? LockOnMarkers.BOTH : markers;
        if (next != perspective.firstPerson) {
            perspective.firstPerson = next;
            markStateDirty();
        }
    }

    /** {@code ref} as the reference, {@code now} kept if it is the same; a change is sent. */
    private AssetRef changed(AssetRef now, @Nullable String ref) {
        String next = ref == null ? "" : ref;
        if (next.equals(now.ref())) {
            return now;
        }
        markStateDirty();
        return AssetRef.of(next);
    }

    /** Whether the facing is held now — for tests. */
    public boolean holdsFacing() {
        return facing != null;
    }
}
