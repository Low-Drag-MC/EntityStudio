package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.warp.ConditionEvaluator;
import com.lowdragmc.entitystudio.core.warp.EntityLocator;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.SwitchOffCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffConditions;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.core.warp.WarpTargetSet;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The warp targets a body carries — Unreal's {@code UMotionWarpingComponent}, the half of it that is a store: the
 * targets by name, the switch-off conditions attached to them, and the API a script sets them through. The other half —
 * finding the windows and running the modifiers — lives on the montage's root motion move
 * ({@code MontageRootMotionMove}, {@code core.warp.MotionWarping}), which is where it rolls back.
 *
 * <p>Each side's gameplay code sets its own targets from its own world: the server's script in the handler of the
 * attack's RPC, the owning client's script where it predicted the attack. The server's set is replicated to every
 * client ({@code custom("warp_targets")}); a client's own is its prediction, replaced whole when the server's arrives.
 *
 * <p>What a steered body warps toward is the steering client's resolution of its targets (doc 54, overturning doc 34's
 * Q1 by the user's ruling of 2026-10-25): it rides each request ({@code MotionWarpingIntentBlock}, Unreal Mover's
 * {@code FMoverMotionWarpingInputs}), because the client draws the bodies its targets follow a few frames behind the
 * server, and two ends resolving their own warped toward two places. The server holds each one to its own of the same
 * name — no further off than the body it follows can have gone since — to the body it follows when it has none, and to
 * where this body would let go of it (its switch-off conditions; a place nothing here can let go of is not taken), so a
 * target is still not a way to ask the server to move you anywhere you like ({@code MotionWarpingIntentBlock.hold}). A
 * move that aims on the steering client alone (doc 54 §10) leaves the server's copy of these with nothing of its own.
 *
 * <p>Following targets are read every tick: a target made from an entity ({@link #addOrUpdateWarpTargetFromEntity})
 * with {@code follow} re-reads that entity before every solve ({@link #resolveInto}), on the side doing the solving;
 * the switch-off conditions are judged in the same pass, and their effects land on the targets here, so a
 * {@code CancelWarping} on the server removes the target for every watcher.
 *
 * <p>From a script (doc 47) the body's own is the target, found from wherever on the body the script is
 * ({@link MotionWarpings#of}); a body without one says so, once.
 */
@ScriptClass(category = "es_motion_warping")
public class MotionWarpingComponent extends ESComponent {

    public static final String TYPE = "motion_warping";

    private final WarpTargetSet targets = new WarpTargetSet();
    private final SwitchOffConditions conditions = new SwitchOffConditions();
    private final double[] scratch = new double[4];

    @Override
    public String type() {
        return TYPE;
    }

    // ---- targets: Unreal's AddOrUpdateWarpTarget* / RemoveWarpTarget* / FindWarpTarget ----

    /**
     * Puts a target in under its name, replacing one already there.
     *
     * @return false when refused: an empty name, or the set is full
     */
    public boolean addOrUpdateWarpTarget(@Nullable WarpTarget target) {
        if (target == null) {
            return false;
        }
        boolean added = targets.addOrUpdate(target);
        if (!added) {
            ESRpc.warnOnce(
                    "warp-targets-full:" + System.identityHashCode(this),
                    "a body already carries {} warp targets and '{}' was refused; remove the ones it no longer needs",
                    WarpTargetSet.MAX,
                    target.name());
            return false;
        }
        changed();
        return true;
    }

    public boolean addOrUpdateWarpTargetFromLocation(String name, double x, double y, double z) {
        return named(name) && addOrUpdateWarpTarget(WarpTarget.at(name, x, y, z));
    }

    public boolean addOrUpdateWarpTargetFromLocationAndYaw(String name, double x, double y, double z, float yaw) {
        return named(name) && addOrUpdateWarpTarget(WarpTarget.at(name, x, y, z, yaw));
    }

    /**
     * Puts a warp target of this name on the body at a fixed place, with no particular facing. Replaces one already
     * there.
     *
     * @param name     the warp target's name, as a warp notify names it
     * @param location where, in the level
     * @return false when refused: an empty name, or the body carries as many targets as it can
     * @implNote Unreal's {@code AddOrUpdateWarpTargetFromLocation}.
     */
    @ScriptCallable(name = "addOrUpdateWarpTargetFromLocation")
    public boolean addOrUpdateWarpTargetFromLocation(String name, Vector3d location) {
        return addOrUpdateWarpTargetFromLocation(name, location.x, location.y, location.z);
    }

    /**
     * Puts a warp target of this name on the body at a fixed place, facing Yaw. Replaces one already there.
     *
     * @param name     the warp target's name, as a warp notify names it
     * @param location where, in the level
     * @param yaw      the yaw the body ends up facing there, an entity's in degrees: 0 south, 90 west
     * @return false when refused: an empty name, or the body carries as many targets as it can
     * @implNote Unreal's {@code AddOrUpdateWarpTargetFromLocationAndRotation}. A yaw where Unreal takes a whole
     * rotation: a warp here turns the body about the vertical only.
     */
    @ScriptCallable(name = "addOrUpdateWarpTargetFromLocationAndYaw")
    public boolean addOrUpdateWarpTargetFromLocationAndYaw(String name, Vector3d location, float yaw) {
        return addOrUpdateWarpTargetFromLocationAndYaw(name, location.x, location.y, location.z, yaw);
    }

    /**
     * Puts a warp target of this name on the body at an entity, or at a bone of it. Replaces one already there.
     *
     * @param name           the warp target's name, as a warp notify names it
     * @param entity         the entity to warp to
     * @param bone           a bone of it to warp to; empty for the entity itself
     * @param follow         whether to keep re-reading it while the warp runs; off reads it once, at the next solve
     * @param direction      how the offset is read: the entity's own facing, the line from the entity to the body — a
     *                       positive forward then stops short of it — or the world's axes
     * @param offset         {@code x} forward, {@code y} up, {@code z} right, per the direction
     * @param rotationOffset degrees added to the facing
     * @return false when refused: an empty name, no entity, or the body carries as many targets as it can
     * @implNote Unreal's {@code AddOrUpdateWarpTargetFromComponent}.
     */
    @ScriptCallable(name = "addOrUpdateWarpTargetFromEntity")
    public boolean addOrUpdateWarpTargetFromEntity(
            String name,
            @Nullable Entity entity,
            String bone,
            boolean follow,
            OffsetDirection direction,
            Vector3f offset,
            float rotationOffset) {
        if (!named(name)) {
            return false;
        }
        if (entity == null) {
            ESRpc.warnOnce(
                    "warp-target-no-entity:" + name,
                    "a warp target '{}' was made from no entity; it was not added",
                    name);
            return false;
        }
        return addOrUpdateWarpTarget(
                WarpTarget.following(name, entity.getId(), bone, follow, direction, offset, rotationOffset));
    }

    /**
     * Puts a warp target of this name on the body at an object of an entity's prefab — a seat, a door, a marker put in
     * the prefab for it. Its place and facing are read, so a body warped to it ends up standing there facing the way
     * it faces. Replaces one already there.
     *
     * @param name           the warp target's name, as a warp notify names it
     * @param object         the object, on a prefab an entity wears or is
     * @param follow         whether to keep re-reading it while the warp runs; off reads it once, at the next solve
     * @param direction      how the offset is read: the object's own facing, the line from the object to the body, or
     *                       the world's axes
     * @param offset         {@code x} forward, {@code y} up, {@code z} right, per the direction
     * @param rotationOffset degrees added to the facing
     * @return false when refused: an empty name, an object on no entity, or the body carries as many targets as it can
     * @implNote Unreal's {@code AddOrUpdateWarpTargetFromComponent} given a scene component of another actor.
     */
    @ScriptCallable(name = "addOrUpdateWarpTargetFromObject")
    public boolean addOrUpdateWarpTargetFromObject(
            String name,
            @Nullable ESObject object,
            boolean follow,
            OffsetDirection direction,
            Vector3f offset,
            float rotationOffset) {
        if (!named(name)) {
            return false;
        }
        var tree = object == null ? null : object.tree();
        Entity host = tree == null ? null : tree.host();
        if (host == null) {
            ESRpc.warnOnce(
                    "warp-target-no-object:" + name,
                    "a warp target '{}' was made from no object, or one on no entity; it was not added",
                    name);
            return false;
        }
        return addOrUpdateWarpTarget(WarpTarget.following(
                name, host.getId(), "", object.mountId(), object.uuid(), follow, direction, offset, rotationOffset));
    }

    /**
     * Removes the warp target of this name and its switch-off conditions.
     *
     * @param name the warp target's name
     * @return whether there was one
     * @implNote Unreal's {@code RemoveWarpTarget}.
     */
    @ScriptCallable
    public boolean removeWarpTarget(String name) {
        boolean removed = targets.remove(name);
        conditions.remove(name);
        if (removed) {
            changed();
        }
        return removed;
    }

    /**
     * Removes the warp targets of these names and their switch-off conditions.
     *
     * @param names the warp targets' names
     * @return how many there were
     * @implNote Unreal's {@code RemoveWarpTargets}.
     */
    @ScriptCallable
    public int removeWarpTargets(List<String> names) {
        int removed = 0;
        for (String name : names) {
            if (name == null) {
                continue;
            }
            if (targets.remove(name)) {
                removed++;
            }
            conditions.remove(name);
        }
        if (removed > 0) {
            changed();
        }
        return removed;
    }

    /**
     * Removes every warp target on the body and their switch-off conditions. A condition attached to a name no
     * target has yet stays.
     *
     * @return how many targets there were
     * @implNote Unreal's {@code RemoveAllWarpTargets}, which keeps such a condition too.
     */
    @ScriptCallable
    public int removeAllWarpTargets() {
        for (WarpTarget target : targets.all()) {
            conditions.remove(target.name());
        }
        int removed = targets.removeAll();
        if (removed > 0) {
            changed();
        }
        return removed;
    }

    /**
     * The warp target of this name as it stands: read its place, facing and whether it follows off the target
     * itself; nothing when there is none.
     *
     * @param name the warp target's name
     * @return the target, or nothing
     * @implNote Unreal's {@code FindWarpTarget}, with execution pins as Unreal's has.
     */
    @Nullable
    @ScriptCallable
    public WarpTarget findWarpTarget(String name) {
        return targets.find(name);
    }

    /** The targets as they stand; read-only. */
    public List<WarpTarget> warpTargets() {
        return targets.all();
    }

    // ---- switch-off conditions: Unreal's AddSwitchOffCondition / RemoveSwitchOffConditions ----

    /**
     * Attaches a switch-off condition to the warp target of this name. Judged every tick while the body solves; its
     * effect lands on the target.
     *
     * @param targetName the warp target's name
     * @param condition  what to judge — one of the Create Switch Off … Condition functions'
     * @implNote Unreal's {@code AddSwitchOffCondition}.
     */
    @ScriptCallable
    public void addSwitchOffCondition(String targetName, @Nullable SwitchOffCondition condition) {
        if (condition == null || !named(targetName)) {
            return;
        }
        conditions.add(targetName, condition);
    }

    /**
     * Drops every switch-off condition attached to the warp target of this name.
     *
     * @param targetName the warp target's name
     * @return whether there were any
     */
    @ScriptCallable
    public boolean removeSwitchOffConditions(String targetName) {
        return conditions.remove(targetName);
    }

    public SwitchOffConditions switchOffConditions() {
        return conditions;
    }

    // ---- the tick ----

    /**
     * What the mover calls before it solves: every following target re-read from the world, the conditions judged and
     * applied, and the result copied into {@code out} — Unreal's {@code GetTargetTrasform} per target plus
     * {@code UpdateSwitchOffConditions}, done once per tick rather than per modifier.
     *
     * <p>{@code judgeConditions} is false while a client replays. A switch-off condition does not report, it
     * acts: {@code CANCEL_WARPING} deletes the target and its conditions, {@code CANCEL_FOLLOW} latches follow off, and
     * neither is undone by anything. That state lives on this component, which is deliberately outside the rollback
     * envelope the warp's own state is inside of — so a replay, which re-enters this method once per replayed tick with
     * that tick's intermediate position, could destroy a target the live world never gave a reason to destroy, and the
     * lunge would finish unwarped until the server's next replication. Unreal never meets this: its conditions are
     * judged in {@code UMotionWarpingComponent::UpdateWithContext}, once per frame, and its saved-move replay does not
     * re-enter it.
     *
     * @param owner    the body's feet, world — where the target-to-owner direction starts
     * @param locator  the world; {@link EntityLocator#NONE} leaves following targets where they were
     * @param scripts  what answers a script condition; null skips them
     * @param judgeConditions whether to judge and apply the switch-off conditions this call
     */
    public void resolveInto(
            WarpTargetSet out,
            Vector3d owner,
            float ownerYaw,
            EntityLocator locator,
            @Nullable ConditionEvaluator scripts,
            boolean judgeConditions) {
        boolean moved = false;
        for (int i = 0; i < targets.size(); i++) {
            WarpTarget target = targets.get(i);
            if (target.entityId() <= 0 || (!target.follow() && target.isResolved())) {
                continue;
            }
            boolean located = locator.locate(target.entityId(), target.bone(), target.mount(), target.object(), scratch)
                    // an object not found keeps the target where it was last read; one never read takes the bone's
                    || target.object() != null
                            && !target.isResolved()
                            && locator.locate(target.entityId(), target.bone(), scratch);
            if (located) {
                WarpTarget resolved = target.resolvedFrom(
                        scratch[0], scratch[1], scratch[2], (float) scratch[3], owner.x, owner.y, owner.z);
                if (!resolved.equals(target)) {
                    targets.addOrUpdate(resolved);
                    moved = true;
                }
            }
        }
        int before = targets.hashCode();
        if (judgeConditions) {
            conditions.evaluate(targets, owner, ownerYaw, locator, scripts);
        }
        if (moved || targets.hashCode() != before) {
            changed();
        }
        out.copyFrom(targets);
    }

    // ---- the wire ----

    /**
     * Whether this copy decides: the server's, or a tree with no entity under it, which is nobody's copy — the
     * same answer {@code AbilitySystemComponent} gives.
     */
    public boolean isAuthority() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        Entity host = tree == null ? null : tree.host();
        return host == null || !host.level().isClientSide();
    }

    private void changed() {
        if (isAuthority()) {
            markStateDirty();
        }
    }

    private static boolean named(String name) {
        if (name == null || name.isEmpty()) {
            ESRpc.warnOnce("warp-target-unnamed", "a warp target needs a name; an unnamed one was refused");
            return false;
        }
        return true;
    }

    /**
     * The targets travel as one field, whole: a client takes the server's set as its own, which is
     * the prediction being replaced by the answer. NET only — a target is a decision made now.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(MotionWarpingComponent.class)
                .custom(
                        "warp_targets",
                        ESStateField.NET,
                        MotionWarpingComponent::writeTargets,
                        MotionWarpingComponent::readTargets);
    }

    private void writeTargets(ESStateOut out) {
        targets.write(out);
    }

    private void readTargets(ESStateIn in) {
        targets.read(in);
    }

    @Override
    public String toString() {
        return "MotionWarpingComponent{targets=" + targets + (conditions.isEmpty() ? "" : ", conditions=" + conditions)
                + "}";
    }
}
