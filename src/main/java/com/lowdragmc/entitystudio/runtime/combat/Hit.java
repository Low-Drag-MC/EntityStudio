package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>One thing an attack found</b> — what was met, as the query layer answers it ({@link HitResult}),
 * and who attacked, as the attack fixed it when it started ({@link AttackInfo}) — doc 41 §7.4.
 * Unreal's {@code FGameplayAbilityTargetData_SingleTargetHit} is the same pair: a hit result and the
 * ability that made it.
 *
 * <p><b>The part is a volume, not a bone name.</b> Unreal reports {@code FHitResult::BoneName}, which
 * cannot tell two volumes on one bone apart; {@link #targetPart()} is the volume itself, and the object
 * it is mounted on says what the author called it ({@link #targetPartName()}).
 *
 * <p>⚠️ <b>And it is null for a plain Minecraft entity</b> — a cow, a zombie, a boat. Those carry no
 * volume of ours and are met as the box Minecraft gives them (their body, doc 41 §3.4), so there is no
 * part to name and {@link #targetPartName()} is empty. A graph that multiplies damage by the part has
 * to cope with a body that has none, which is most bodies in the game.
 *
 * @param result           what was met, where and how — the target is its entity, the part its volume
 * @param attack           who attacked, and as what
 * @param source           the attack volume that met the target; for a window's own shape, the
 *                         temporary volume it swings
 * @param sourceBone       the bone that shape hangs on; empty for a volume of the prefab
 * @param fraction         how far through this tick's sweep the contact was, {@code [0, 1]}; zero for
 *                         a target the volume was already inside
 * @param firstHitOnTarget whether this is the attack's first hit on this target; false for a re-hit
 *                         under a re-hit interval
 */
@ScriptClass(category = "es_combat")
public record Hit(HitResult result, AttackInfo attack, @Nullable ColliderComponent source, String sourceBone,
                  float fraction, boolean firstHitOnTarget) {

    public Hit {
        sourceBone = sourceBone == null ? "" : sourceBone;
    }

    /**
     * A hit on {@code target} made up by hand — what an ability or a test hands the pipeline when no
     * sweep found it: {@code part} the volume struck or null for its body.
     */
    public static Hit on(@Nullable Entity target, @Nullable ColliderComponent part, Vec3 point, Vector3f normal,
                         boolean blocked, AttackInfo attack) {
        String type = part != null ? part.objectType() : CollisionChannels.BODY_ID;
        HitResult result = new HitResult(target, part, null, null, type, point, point, new Vector3f(normal),
                0f, 0.0, point, point, blocked, true, null);
        return new Hit(result, attack, null, "", 0f, true);
    }

    // ---- what was met ----

    /** The entity that was hit, or null for a volume on a tree riding nothing. */
    @Nullable
    public Entity target() {
        return result.entity();
    }

    /** The volume that was hit — the part; null for a plain entity. */
    @Nullable
    public ColliderComponent targetPart() {
        return result.volume();
    }

    /** Where, in level space. */
    public Vec3 point() {
        return result.impactPoint();
    }

    /** The surface normal at the point, pointing back at the attack volume. */
    public Vector3f normal() {
        return result.normal();
    }

    /**
     * Whether the part answers the attack with {@code BLOCK} — the shield case: the sweep stopped here
     * and nothing behind it was met.
     *
     * <p>⚠️ A vanilla hit asks the other way: its query is {@code es:vanilla_aim}, which every part
     * blocks so that an arrow stops at the first one it meets — so what it says about a shield is the
     * part's answer to a blade ({@code es:attack}), and a body is never a shield.
     */
    public boolean blocked() {
        if (attack.vanilla()) {
            ColliderComponent part = result.volume();
            return part != null && part.responseTo(CollisionChannels.ATTACK_ID) == ChannelResponse.BLOCK;
        }
        return result.blocking();
    }

    /** The part's surface, for a spark or a sound — {@link GameplayTag#NONE} for a plain body. */
    public GameplayTag surface() {
        return result.surface();
    }

    /**
     * The name of the object the part is mounted on — {@code Head}, {@code Chest} — or empty for a
     * plain entity, which has no part.
     */
    public String targetPartName() {
        return result.partName();
    }

    /** The target's prefab tree, for a handler that wants its components; null when it has none. */
    @Nullable
    public PrefabInstance targetTree() {
        ColliderComponent part = result.volume();
        ESObject owner = part == null ? null : part.owner();
        return owner == null ? null : owner.tree();
    }

    // ---- who attacked ----

    @Nullable
    public Entity attacker() {
        return attack.attacker();
    }

    @Nullable
    public PrefabInstance attackerTree() {
        return attack.attackerTree();
    }

    /** The attack's name — what {@code On Hit} filters on. */
    public String window() {
        return attack.name();
    }

    public int windowId() {
        return attack.windowId();
    }

    public int montageInstanceId() {
        return attack.montageInstanceId();
    }

    public AttackActions actions() {
        return attack.actions();
    }

    // ---- what a script asks of the hit it answers (doc 47) ----

    /**
     * A number the attack carries — one of its Set By Caller rows, by tag: the same number its effects read (Unreal's
     * {@code GetSetByCallerMagnitude}, asked of the hit rather than of a spec).
     *
     * <p>What it is for: "this blow launches its victim eight blocks" lives on the montage beside the animation, and the
     * graph that queues the launch reads it here. Outside a hit's run there is nothing to read, and it answers
     * {@code defaultIfNotFound}.
     *
     * @param dataTag           the row's tag
     * @param defaultIfNotFound what it answers when the attack carries no such row
     */
    @ScriptCallable(pure = true)
    public float getSetByCallerMagnitude(GameplayTag dataTag, float defaultIfNotFound) {
        return hasSetByCallerMagnitude(dataTag) ? actions().setByCallerMagnitude(dataTag, defaultIfNotFound)
                : defaultIfNotFound;
    }

    /**
     * Whether the attack carries a Set By Caller row under the tag at all.
     *
     * @param dataTag the row's tag
     */
    @ScriptCallable(pure = true)
    public boolean hasSetByCallerMagnitude(GameplayTag dataTag) {
        return actions().hasSetByCaller(dataTag);
    }

    /**
     * Whether the attack is tagged so — its Attack Tags, hierarchically ({@code attack} matches an attack tagged
     * {@code attack.heavy}): what a graph branches on to tell a heavy blow from a light one without a chain of name
     * comparisons.
     *
     * @param tagToCheck the tag
     */
    @ScriptCallable(pure = true)
    public boolean hasAttackTag(GameplayTag tagToCheck) {
        return tagToCheck.isValid() && actions().attackTags.hasTag(tagToCheck);
    }

    public boolean authority() {
        return attack.authority();
    }

    /** What struck — the arrow, for a vanilla projectile; the attacker for a swing. */
    @Nullable
    public Entity causer() {
        return attack.causer();
    }

    /** Whether Minecraft's own aiming produced it rather than an attack of ours. */
    public boolean vanilla() {
        return attack.vanilla();
    }

    @Override
    public String toString() {
        Entity target = target();
        return "Hit[" + window() + " on " + (target == null ? "nothing" : target.getName().getString())
                + (targetPart() == null ? " (plain)" : "/" + targetPartName()) + " at " + fraction
                + (blocked() ? " blocked" : "") + (authority() ? "" : " (client)") + "]";
    }
}
