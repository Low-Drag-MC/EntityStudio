package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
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
 * and the player's machine follows. Nobody else is told: other players see nothing of it.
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

    @Configurable(name = "es.lock_on.switch_flick", tips = "es.lock_on.switch_flick.tips")
    @ConfigNumber(range = {0, 90})
    private float switchFlick = 10f;

    @Configurable(name = "es.lock_on.max_angle", tips = "es.lock_on.max_angle.tips")
    @ConfigNumber(range = {1, 180})
    private float maxAngle = 75f;

    @Configurable(name = "es.lock_on.lose_distance", tips = "es.lock_on.lose_distance.tips")
    @ConfigNumber(range = {1, 256})
    private float loseDistance = 24f;

    @Configurable(name = "es.lock_on.lost_sight_seconds", tips = "es.lock_on.lost_sight_seconds.tips")
    @ConfigNumber(range = {-1, 60})
    private float lostSightSeconds = 2f;

    @Configurable(name = "es.lock_on.hand_over_on_death", tips = "es.lock_on.hand_over_on_death.tips")
    private boolean handOverOnDeath = true;

    @Configurable(name = "es.lock_on.steer_view", tips = "es.lock_on.steer_view.tips")
    private boolean steerView = true;

    @Configurable(name = "es.lock_on.turn_speed", tips = "es.lock_on.turn_speed.tips")
    @ConfigNumber(range = {0, 100})
    private float turnSpeed = 12f;

    @Configurable(name = "es.lock_on.framing_pitch", tips = "es.lock_on.framing_pitch.tips")
    @ConfigNumber(range = {-45, 45})
    private float framingPitch = 10f;

    @Configurable(name = "es.lock_on.face_target", tips = "es.lock_on.face_target.tips")
    private boolean faceTarget = true;

    @Configurable(name = "es.lock_on.face_turn_rate", tips = "es.lock_on.face_turn_rate.tips")
    @ConfigNumber(range = {-1, 3600})
    private float faceTurnRate = 720f;

    @Configurable(name = "es.lock_on.aim_at", tips = "es.lock_on.aim_at.tips")
    private String aimAt = "";

    @Configurable(name = "es.lock_on.marker", tips = "es.lock_on.marker.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef marker = AssetRef.of(LockOnPresets.MARKER);

    @Configurable(name = "es.lock_on.edge_marker", tips = "es.lock_on.edge_marker.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef edgeMarker = AssetRef.of(LockOnPresets.EDGE_MARKER);

    // ---- state ----

    @Nullable
    private Entity target;

    /** The object of the target's prefab the lock aims at, found once per target; null for its own middle. */
    @Nullable
    private ESObject targetObject;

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

    /** The controller whose view this lock holds while it steers it; null when it holds none. */
    @Nullable
    private ControllerComponent viewHeldOn;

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
        Entity best = best(candidates(null), null);
        return best != null && lockOn(best);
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

    /** The first of {@code found}, the preset's order; null for none. */
    @Nullable
    private static Entity best(List<Entity> found, @Nullable Entity not) {
        for (Entity body : found) {
            if (body != not) {
                return body;
            }
        }
        return null;
    }

    @Nullable
    private TargetingPreset preset() {
        TargetingPreset preset = TargetingPresets.get(targeting.ref());
        return preset != null ? preset : assets().get(ESAssetKinds.TARGETING_PRESET, targeting.ref());
    }

    /** Whether {@code body} can be locked by {@code host} at all, whatever any preset says. */
    static boolean lockable(Entity host, @Nullable Entity body) {
        if (body == null || body == host || body.isRemoved() || !body.isAlive() || body.isSpectator()) {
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
        // not the flick: a switch it made keeps its cooldown, or the rest of the same swipe switches again
        outOfSight = 0f;
        if (next == null) {
            steeredYaw = Float.NaN;
            releaseFacing();
            holdView(null);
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
     * Holds {@code controller}'s view while this lock steers it, or gives the hold back for null. A prefab turning the
     * view from the mouse spends that turn after this frame's steer, which would shake the view every frame; held, the
     * mouse still moves (the flick reads it) but turns nothing. Taken again if something released every hold at once
     * while this lock still steers.
     *
     * @implNote mklabs' {@code bIgnoreLookInput}: the component takes {@code SetIgnoreLookInput} while locked on.
     */
    private void holdView(@Nullable ControllerComponent controller) {
        ControllerComponent held = viewHeldOn;
        if (held != null && held != controller) {
            held.setIgnoreLookInput(false);
            viewHeldOn = null;
        }
        if (controller != null && (viewHeldOn == null || controller.ignoreLookInputCount() == 0)) {
            controller.setIgnoreLookInput(true);
            viewHeldOn = controller;
        }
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

    /** Between the middle of a body's box and its eyes: a chest on anything shaped like a person. */
    public static Vec3 middleOf(Entity body, float partialTicks) {
        Vec3 feet = body.getPosition(partialTicks);
        return feet.add(0.0, (body.getBbHeight() * 0.5 + body.getEyeHeight()) * 0.5, 0.0);
    }

    // ---- the player's machine ----

    /**
     * The player's frame, from their machine's frame pass: the lock action and the switch, the mouse, and turning the
     * view. After the frame's input handlers, so a turn they asked for is overruled, and before the frame is drawn.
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
        // a cutscene holding the view aims it itself, and the mouse moved under it is not a flick; this lock's own
        // hold is not one
        ControllerComponent controller = ESEntityRuntime.drivingController(host);
        boolean viewHeld = controller != null && controller.ignoreLookInputCount() > (viewHeldOn == controller ? 1 : 0);
        if (target == null || viewHeld) {
            flick.reset();
        }
        if (target == null) {
            steeredYaw = Float.NaN;
            holdView(null);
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
            holdView(controller);
            steer(host, seconds, thirdPerson);
        } else {
            steeredYaw = Float.NaN;
            holdView(null);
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
     * On the player's machine: lets go of a body gone, dead, too far, or out of sight too long, handing over to the
     * next body for one that died if asked. On the server: lets go of a body gone or dead, which the player's machine
     * also sees and answers for itself; the rest is that machine's to say.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        Entity host = hostEntity();
        Entity locked = target;
        if (host == null || locked == null) {
            return;
        }
        keepFacing();
        boolean here = host.level().isClientSide() ? ESEntityRuntime.isLocallyControlled(host) : true;
        if (!here) {
            return;
        }
        boolean died = !lockable(host, locked);
        if (died || !host.isAlive()) {
            Entity next =
                    died && handOverOnDeath && host.isAlive() && host.level().isClientSide()
                            ? best(candidates(locked), locked)
                            : null;
            set(next);
            if (host.level().isClientSide()) {
                tell();
            }
            return;
        }
        if (!host.level().isClientSide()) {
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
        if (target != null) {
            set(null);
            // a server taking the component off tells the player; their machine takes its own off when it is told
            if (host != null && !host.level().isClientSide()) {
                tell();
            }
        }
        releaseFacing();
        holdView(null);
        steeredYaw = Float.NaN;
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
     * player, not invisible to them, not twice as far as the lock lets go — a client may say anything. Whether they
     * see it past the walls is not asked: the server's view of that runs behind theirs. What it refuses it tells the
     * player to let go of, naming their ask, so a refusal overtaken by a later lock is let be. An ask made before the
     * player heard the server's latest decision is let be too, and the decision told them again.
     */
    private void heard(int id, int ask, int seen) {
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        if (seen != decided) {
            // said again, not only left on its way: a decision sent before the player's tree was there reached nothing,
            // and every ask after it would be let be
            rpc(CLIENT_LOCK, target == null ? -1 : target.getId(), 0, decided);
            return;
        }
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
     * The player's machine follows what the server says, unless it refuses an ask this machine made since. A
     * decision it cannot follow — the body is not here, or not lockable here — it lets go of, and says so, or the
     * server would keep a lock the player never sees.
     */
    private void told(int id, int ask, int decision) {
        Entity host = hostEntity();
        if (host == null || ask != 0 && ask != asked) {
            return;
        }
        if (ask == 0) {
            decided = decision;
        }
        Entity body = id < 0 ? null : host.level().getEntity(id);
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

    // ---- settings, from Java ----

    public AssetRef targeting() {
        return targeting;
    }

    public void setTargeting(AssetRef targeting) {
        this.targeting = targeting == null ? AssetRef.EMPTY : targeting;
    }

    public AssetRef lockAction() {
        return lockAction;
    }

    public void setLockAction(AssetRef lockAction) {
        this.lockAction = lockAction == null ? AssetRef.EMPTY : lockAction;
    }

    public AssetRef switchAction() {
        return switchAction;
    }

    public void setSwitchAction(AssetRef switchAction) {
        this.switchAction = switchAction == null ? AssetRef.EMPTY : switchAction;
    }

    public float switchFlick() {
        return switchFlick;
    }

    public void setSwitchFlick(float switchFlick) {
        this.switchFlick = switchFlick;
    }

    public float maxAngle() {
        return maxAngle;
    }

    public void setMaxAngle(float maxAngle) {
        this.maxAngle = maxAngle;
    }

    public float loseDistance() {
        return loseDistance;
    }

    public void setLoseDistance(float loseDistance) {
        this.loseDistance = loseDistance;
    }

    public float lostSightSeconds() {
        return lostSightSeconds;
    }

    public void setLostSightSeconds(float lostSightSeconds) {
        this.lostSightSeconds = lostSightSeconds;
    }

    public boolean handOverOnDeath() {
        return handOverOnDeath;
    }

    public void setHandOverOnDeath(boolean handOverOnDeath) {
        this.handOverOnDeath = handOverOnDeath;
    }

    public boolean steerView() {
        return steerView;
    }

    public void setSteerView(boolean steerView) {
        this.steerView = steerView;
    }

    public float turnSpeed() {
        return turnSpeed;
    }

    public void setTurnSpeed(float turnSpeed) {
        this.turnSpeed = turnSpeed;
    }

    public float framingPitch() {
        return framingPitch;
    }

    public void setFramingPitch(float framingPitch) {
        this.framingPitch = framingPitch;
    }

    public boolean faceTarget() {
        return faceTarget;
    }

    public void setFaceTarget(boolean faceTarget) {
        this.faceTarget = faceTarget;
    }

    public float faceTurnRate() {
        return faceTurnRate;
    }

    public void setFaceTurnRate(float faceTurnRate) {
        this.faceTurnRate = faceTurnRate;
    }

    public String aimAt() {
        return aimAt;
    }

    /** Takes effect from the next lock. */
    public void setAimAt(String aimAt) {
        this.aimAt = aimAt == null ? "" : aimAt;
    }

    public AssetRef marker() {
        return marker;
    }

    public void setMarker(AssetRef marker) {
        this.marker = marker == null ? AssetRef.EMPTY : marker;
    }

    public AssetRef edgeMarker() {
        return edgeMarker;
    }

    public void setEdgeMarker(AssetRef edgeMarker) {
        this.edgeMarker = edgeMarker == null ? AssetRef.EMPTY : edgeMarker;
    }

    /** Whether the facing is held now — for tests. */
    public boolean holdsFacing() {
        return facing != null;
    }
}
