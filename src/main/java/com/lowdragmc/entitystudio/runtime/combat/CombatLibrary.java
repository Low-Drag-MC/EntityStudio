package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Combat's script library — Unreal's damage functions ({@code UGameplayStatics}' "Game|Damage"), and what a script
 * does around them: what the hit it answers carries, an attack run with no notify, where a damage came from, a push
 * (doc 32 §3.4, doc 47). What it does to damage being offered is {@link DamageEvents.Incoming}'s.
 *
 * <p>Damage is the server's. Health is a replicated field the server owns; a client that changed it would be a client
 * deciding everyone else's health, and all it would achieve locally is a health bar that snaps back. So damage and
 * pushes do nothing on a client — and say so once, except in an ability's client run, whose server run deals them.
 */
@ScriptClass(category = "es_combat")
public final class CombatLibrary {

    private CombatLibrary() {}

    // ---- the hit this run answers: On Hit, On Take Hit ----

    /**
     * A number the attack carries for whoever answers it — one of its hit parameters, by tag, read off the hit this run
     * answers. No effect reads these; an effect's own numbers are given to it alone.
     *
     * <p>What it is for: "this blow launches its victim eight blocks" lives on the montage beside the animation, and the
     * graph that queues the launch reads it here. Outside a hit's run there is nothing to read, and it answers the
     * default.
     *
     * @param dataTag           the parameter's tag
     * @param defaultIfNotFound what it answers when the attack carries no such parameter
     * @implNote Unreal's {@code GetSetByCallerMagnitude} in shape, asked of the hit this run answers rather than of a
     *     spec — Unreal's ability holds such numbers itself and has no window to carry them.
     */
    @ScriptCallable(pure = true, keywords = "set by caller")
    public static float getHitParameter(ScriptContext context, GameplayTag dataTag, float defaultIfNotFound) {
        Hit hit = context.extra(Hit.class);
        return hit == null ? defaultIfNotFound : hit.actions().getHitParameter(dataTag, defaultIfNotFound);
    }

    /**
     * Whether the attack this run answers carries a hit parameter under the tag at all; false outside a hit's run.
     *
     * @param dataTag the parameter's tag
     */
    @ScriptCallable(pure = true, keywords = "set by caller")
    public static boolean hitHasParameter(ScriptContext context, GameplayTag dataTag) {
        Hit hit = context.extra(Hit.class);
        return hit != null && hit.actions().hasHitParameter(dataTag);
    }

    /**
     * Whether the attack this run answers is tagged so — its Attack Tags, hierarchically ({@code attack} matches an
     * attack tagged {@code attack.heavy}): what a graph branches on to tell a heavy blow from a light one without a chain
     * of name comparisons. False outside a hit's run.
     *
     * @param tagToCheck the tag
     */
    @ScriptCallable(pure = true)
    public static boolean hitHasAttackTag(ScriptContext context, GameplayTag tagToCheck) {
        Hit hit = context.extra(Hit.class);
        return hit != null && tagToCheck.isValid() && hit.actions().attackTags.hasTag(tagToCheck);
    }

    // ---- damage ----

    /**
     * Hurts something, with an attacker. The attacker is what makes it damage: the death message, the aggro, the kill
     * credit and vanilla's knockback direction all come from it.
     *
     * <p>That is the difference from the Damage Entity node, which deals generic damage with no attacker: no "X was slain
     * by Y", no aggro, no player statistic or advancement, no enchantment hooks, and vanilla's knockback has no direction
     * to point in.
     *
     * <p>Unwired, Damaged Actor is the other side of the hit being answered, seen from this body: in {@code On Hit} the
     * body the swing struck, in {@code On Take Hit} the one who swung — so thorns and a riposte are one node with nothing
     * wired, and it never hurts this body itself. Damage dealt to the body the hit struck is point damage carrying that
     * hit, so the victim hears which part and which window; a riposte is a new blow and carries none.
     *
     * <p>Minecraft's invulnerability window is ten ticks and will swallow the second hit of any combo faster than half a
     * second: Bypass Cooldown off is vanilla's feel, on is what a hit-per-frame flurry needs.
     *
     * <p>Server only: health is the server's, and on a client it does nothing (an ability's client run leaves it to its
     * server run).
     *
     * @param damagedActor    who to hurt; unwired, the other side of the hit this run is answering
     * @param baseDamage      the author's raw number: Minecraft's armour, resistance and enchantments reduce it, as they
     *                        reduce an effect's, and the target's damage taken multiplies it
     * @param eventInstigator who is responsible; unwired, this body — or, answering its own swing, the swing's attacker
     * @param damageCauser    what did it — a thrown axe; unwired, the instigator
     * @param damageType      a registered damage type id ({@code minecraft:magic}); empty picks a player's or a mob's
     *                        attack from the instigator, otherwise a plain hit that armour still reduces
     * @param knockback       a push on top of the damage's own, given only when some damage got through: taking damage
     *                        already pushes about 0.4 away from the attacker in vanilla, unless the damage type is
     *                        tagged {@code minecraft:no_knockback}. Neither moves a body in super armour
     * @param bypassCooldown  ignore Minecraft's ten-tick invulnerability window
     * @param hitAllies       hurt the instigator's teammates too; off, a teammate takes nothing unless the team lets its
     *                        members hurt each other, or this is the body an attack told to strike allies struck
     * @return what got through, after armour, absorption and a Set Damage — 0 for an invulnerable, dead or immune
     *         target, or a teammate
     * @implNote Unreal's {@code ApplyDamage}; the result is what its return value is too.
     */
    @ScriptCallable(keywords = {"hurt", "attack", "health"})
    public static float applyDamage(
            ScriptContext context,
            @Nullable Entity damagedActor,
            @ScriptPin(defaultValue = "1") float baseDamage,
            @Nullable Entity eventInstigator,
            @Nullable Entity damageCauser,
            String damageType,
            float knockback,
            boolean bypassCooldown,
            boolean hitAllies) {
        Hit hit = context.extra(Hit.class);
        Entity self = context.hostEntity();
        // answering a hit this body TOOK: the other side is the one who swung, and the blame is ours. A hit on a
        // vanilla part is its owner's (Body.ownerOf)
        boolean taken = hit != null && self != null && Body.ownerOf(hit.target()) == self;
        Entity victim = damagedActor;
        if (victim == null && hit != null) {
            victim = taken ? hit.attacker() : hit.target();
        }
        Entity blame = eventInstigator;
        if (blame == null) {
            blame = hit != null && hit.attacker() != null && !taken ? hit.attacker() : self;
        }
        if (victim == null) {
            return 0f;
        }
        if (victim.level().isClientSide()) {
            if (!AbilityActivation.isClientRun(context)) {
                // said once, not swallowed: a graph that looks like it deals damage and does not is the hardest kind of
                // nothing to debug
                WarnOnce.warn(
                        "apply-damage-client",
                        "Apply Damage ran on a client and did nothing: health is "
                                + "the server's. Gate the graph on Has Authority, or on the hit's own authority pin.");
            }
            return 0f;
        }
        if (bypassCooldown) {
            // the owner's timer, not a part's: a part's hurt() is its owner's
            Body.ownerOf(victim).invulnerableTime = 0;
        }
        // on the body the hit struck, the attack's own Hit Allies counts too (TeamDamageGate)
        float actual = hit != null && Body.ownerOf(hit.target()) == Body.ownerOf(victim)
                ? EsDamage.applyPoint(hit, baseDamage, blame, damageCauser, damageType, hitAllies)
                : EsDamage.apply(victim, baseDamage, blame, damageCauser, damageType, hitAllies);
        if (actual > 0f && knockback > 0f && blame != null) {
            // vanilla's own direction, away from the attacker along the ground — and refused by super armour, as any
            // push
            EsDamage.knockBack(victim, knockback, blame.position());
        }
        return actual;
    }

    /**
     * Hurts something at a point: the victim's {@code On Point Damage} reads where, which part and from which way. The
     * hit is usually a trace's blocking hit; with no Hit Info it deals nothing (use Apply Damage). Server only.
     *
     * @param damagedActor     who to hurt; unwired, whoever the hit met
     * @param baseDamage       the raw number
     * @param hitFromDirection which way the blow travelled; left at zero it is worked out from the hit
     * @param hitInfo          where it landed
     * @param eventInstigator  who is responsible; unwired, this body
     * @param damageCauser     what did it; unwired, the instigator
     * @param damageType       a registered damage type id; empty picks from the instigator
     * @param hitAllies        hurt the instigator's teammates too; off, a teammate takes nothing unless the team lets
     *                         its members hurt each other
     * @return what got through
     * @implNote Unreal's {@code ApplyPointDamage}.
     */
    @ScriptCallable(keywords = {"hurt", "headshot"})
    public static float applyPointDamage(
            ScriptContext context,
            @Nullable Entity damagedActor,
            @ScriptPin(defaultValue = "1") float baseDamage,
            @Nullable Vector3f hitFromDirection,
            @Nullable HitResult hitInfo,
            @Nullable Entity eventInstigator,
            @Nullable Entity damageCauser,
            String damageType,
            boolean hitAllies) {
        Entity victim = damagedActor != null ? damagedActor : hitInfo == null ? null : hitInfo.entity();
        if (victim == null || AbilityActivation.isClientRun(context)) {
            return 0f; // nobody, or an ability's client run: its server run deals it
        }
        if (hitInfo == null) {
            ESRpc.warnOnce(
                    "apply-point-damage-no-hit",
                    "Apply Point Damage ran with no Hit Info and dealt nothing — "
                            + "wire a trace's hit, or use Apply Damage");
            return 0f;
        }
        Entity blame = eventInstigator != null ? eventInstigator : context.hostEntity();
        Vec3 from = hitFromDirection == null || hitFromDirection.lengthSquared() == 0f
                ? null
                : new Vec3(hitFromDirection.x, hitFromDirection.y, hitFromDirection.z).normalize();
        return EsDamage.applyPoint(victim, baseDamage, from, hitInfo, blame, damageCauser, damageType, hitAllies);
    }

    /**
     * Hurts everything around a point: full at the centre, falling off to nothing at the radius (or full everywhere); a
     * wall on the prevention channel shelters what stands behind it.
     *
     * <p>Every body and every volume in the radius is a candidate; each is struck only if a line from the centre to its
     * middle meets nothing else first, and each victim takes the damage of its nearest part. Server only.
     *
     * @param baseDamage              at the epicentre
     * @param origin                  the epicentre; left at zero, the middle of this body, or where a prefab put in the
     *                                level by itself stands
     * @param damageRadius            how far it reaches, in blocks
     * @param damageType              a registered damage type id — {@code minecraft:explosion}; empty picks from the
     *                                instigator
     * @param ignoreActors            bodies it leaves alone
     * @param damageCauser            what went off — the blast leaves it out, and it shelters nobody
     * @param instigatedBy            who is responsible
     * @param doFullDamage            full damage everywhere in the radius
     * @param damagePreventionChannel what a wall has to block to shelter a victim — {@code es:visibility}, which every
     *                                block blocks; empty shelters nobody
     * @param hitAllies               hurt the instigator's teammates too; off, they are left out unless the team lets
     *                                its members hurt each other
     * @return the bodies it reached
     * @implNote Unreal's {@code ApplyRadialDamage}, which leaves the causer out too. Unreal answers only whether any body
     * was reached.
     */
    @ScriptCallable(keywords = {"explosion", "blast", "area"})
    public static List<Entity> applyRadialDamage(
            ScriptContext context,
            @ScriptPin(defaultValue = "5") float baseDamage,
            @Nullable Vector3f origin,
            @ScriptPin(defaultValue = "4") float damageRadius,
            String damageType,
            @Nullable List<Entity> ignoreActors,
            @ScriptPin(defaultToSelf = true) @Nullable Entity damageCauser,
            @ScriptPin(defaultToSelf = true) @Nullable Entity instigatedBy,
            boolean doFullDamage,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.VISIBILITY_ID)
                    String damagePreventionChannel,
            boolean hitAllies) {
        Vec3 at = epicentre(context, origin);
        Level level = damageCauser != null ? damageCauser.level() : context.level();
        // an ability's client run leaves it to its server run, without the "on a client" warning
        if (at == null || level == null || AbilityActivation.isClientRun(context)) {
            return List.of();
        }
        return EsDamage.applyRadial(
                level,
                baseDamage,
                at,
                damageRadius,
                damageType,
                ignoreActors == null ? List.of() : ignoreActors,
                damageCauser,
                instigatedBy,
                doFullDamage,
                damagePreventionChannel,
                hitAllies);
    }

    /**
     * Hurts everything around a point, with a falloff: the base damage inside the inner radius, the minimum at the outer
     * one, {@code (1 − t)^falloff} between. Candidates and shelter as Apply Radial Damage; each victim takes the damage
     * of its nearest part.
     *
     * @param baseDamage              inside the inner radius
     * @param minimumDamage           at the outer radius
     * @param origin                  the epicentre; left at zero, the middle of this body
     * @param damageInnerRadius       full damage inside it
     * @param damageOuterRadius       nothing beyond it
     * @param damageFalloff           the exponent between the two radii; 0 is none
     * @param damageType              a registered damage type id; empty picks from the instigator
     * @param ignoreActors            bodies it leaves alone
     * @param damageCauser            what went off — left out of the blast
     * @param instigatedBy            who is responsible
     * @param damagePreventionChannel what a wall has to block to shelter a victim; empty shelters nobody
     * @param hitAllies               hurt the instigator's teammates too; off, they are left out unless the team lets
     *                                its members hurt each other
     * @return the bodies it reached
     * @implNote Unreal's {@code ApplyRadialDamageWithFalloff}.
     */
    @ScriptCallable(keywords = {"explosion", "blast", "area"})
    public static List<Entity> applyRadialDamageWithFalloff(
            ScriptContext context,
            @ScriptPin(defaultValue = "5") float baseDamage,
            float minimumDamage,
            @Nullable Vector3f origin,
            @ScriptPin(defaultValue = "1") float damageInnerRadius,
            @ScriptPin(defaultValue = "4") float damageOuterRadius,
            @ScriptPin(defaultValue = "1") float damageFalloff,
            String damageType,
            @Nullable List<Entity> ignoreActors,
            @ScriptPin(defaultToSelf = true) @Nullable Entity damageCauser,
            @ScriptPin(defaultToSelf = true) @Nullable Entity instigatedBy,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.VISIBILITY_ID)
                    String damagePreventionChannel,
            boolean hitAllies) {
        Vec3 at = epicentre(context, origin);
        Level level = damageCauser != null ? damageCauser.level() : context.level();
        if (at == null || level == null || AbilityActivation.isClientRun(context)) {
            return List.of();
        }
        return EsDamage.applyRadialWithFalloff(
                level,
                baseDamage,
                minimumDamage,
                at,
                damageInnerRadius,
                damageOuterRadius,
                damageFalloff,
                damageType,
                ignoreActors == null ? List.of() : ignoreActors,
                damageCauser,
                instigatedBy,
                damagePreventionChannel,
                hitAllies);
    }

    /**
     * The epicentre: the origin when it holds a place, else the middle of this body — the untouched zero is "here", as
     * the overlap functions read theirs; a tree put in the level by itself has no body, and stands where its object does.
     */
    @Nullable
    private static Vec3 epicentre(ScriptContext context, @Nullable Vector3f origin) {
        if (origin != null && origin.lengthSquared() > 0f) {
            return new Vec3(origin.x, origin.y, origin.z);
        }
        Entity self = context.hostEntity();
        if (self != null) {
            return self.getBoundingBox().getCenter();
        }
        ESObject owner = context.owner();
        return owner == null || context.level() == null ? null : owner.levelPosition();
    }

    // ---- an attack, with no notify ----

    /**
     * Everything the volume is touching right now becomes a hit — an explosion's area, a stomp on landing, a shockwave:
     * one sweep of the whole pipeline, put together exactly as an attack window is. The volumes, the types, the
     * exclusions, the ledger, the wall check, the events and the actions are the window's; what it does not have is a
     * window over time — it asks once, and each call starts a fresh ledger, so called from {@code Tick} it hits whoever
     * is still inside again every tick.
     *
     * <p>The difference from Component Overlap Actors is what comes out: that one answers what is there and stops, this
     * one produces real hits, so {@code On Hit}, Apply Damage and everything downstream work exactly as they do for a
     * montage's window.
     *
     * @param collider             the volume to attack with; unwired, every collider on this prefab on the source channel
     * @param sourceChannel        the object type of the volumes to swing, and what the swing asks as — whoever answers it
     *                             is hit; with Collider wired, that collider's own type instead
     * @param window               what the hits are called, so {@code On Hit} can filter them; empty is Attack Overlap
     * @param maxHits              stop after this many; 0 is no limit
     * @param hitSelf              whether this body may be hit
     * @param hitOwnMount          whether what this body rides may be hit
     * @param hitAllies            whether bodies on this body's side may be hit
     * @param onlyObjectTypes      the object types the swing may hit, separated by commas — {@code es:hurt} for authored
     *                             hurt boxes only; empty for whoever answers the attack, bodies included
     * @param lineOfSight          a wall between this body's eyes and the point stops the hit
     * @param effect               the effect each hit applies, as a window's
     * @param effectParameter      the tag of a parameter the effect is given — a number it reads, such as
     *                             {@code data.damage}
     * @param effectParameterValue that parameter's number
     * @param attackTags           the attack's own tags — what Hit Has Attack Tag reads
     * @param eventToInstigator    a gameplay event sent to this body for each hit
     * @param eventToTarget        a gameplay event sent to each body hit
     * @param whenBlocked          whether the effect and events run for a hit a shield stopped — a guard break
     * @return the hits, in the order met — Get Actors From Hits for who, its length for how many
     */
    @ScriptCallable(keywords = {"hitbox", "area", "stomp"})
    public static List<HitResult> attackOverlap(
            ScriptContext context,
            @Nullable ColliderComponent collider,
            @ScriptPin(kind = "collision_object_type", defaultValue = CollisionChannels.ATTACK_ID) String sourceChannel,
            String window,
            int maxHits,
            boolean hitSelf,
            boolean hitOwnMount,
            boolean hitAllies,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @ScriptPin(defaultValue = "true") boolean lineOfSight,
            @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String effect,
            GameplayTag effectParameter,
            float effectParameterValue,
            @Nullable GameplayTagContainer attackTags,
            GameplayTag eventToInstigator,
            GameplayTag eventToTarget,
            boolean whenBlocked) {
        return attack(
                context,
                "Attack Overlap",
                null,
                null,
                collider,
                sourceChannel,
                window,
                maxHits,
                hitSelf,
                hitOwnMount,
                hitAllies,
                onlyObjectTypes,
                lineOfSight,
                effect,
                effectParameter,
                effectParameterValue,
                attackTags,
                eventToInstigator,
                eventToTarget,
                whenBlocked);
    }

    /**
     * The same, swept between two points — a thrust, a projectile's step, a dash through a crowd. Each volume, at its own
     * shape and turn, is carried from From to To; what it meets is met in order, and the first thing that blocks the
     * attack channel ends it — a volume such as a raised shield, met by the whole shape, or a block or a physics body,
     * met only by the sweep's middle line.
     *
     * @param collider             the volume to attack with; unwired, every collider on this prefab on the source channel
     * @param from                 where it starts, in the level
     * @param to                   where it ends, in the level
     * @param sourceChannel        the object type of the volumes to swing, and what the swing asks as; with Collider
     *                             wired, that collider's own type instead
     * @param window               what the hits are called; empty is Attack Sweep
     * @param maxHits              stop after this many; 0 is no limit
     * @param hitSelf              whether this body may be hit
     * @param hitOwnMount          whether what this body rides may be hit
     * @param hitAllies            whether bodies on this body's side may be hit
     * @param onlyObjectTypes      the object types the swing may hit, separated by commas
     * @param lineOfSight          a wall between the sweep's start and the point stops the hit
     * @param effect               the effect each hit applies
     * @param effectParameter      the tag of a parameter the effect is given — a number it reads, such as
     *                             {@code data.damage}
     * @param effectParameterValue that parameter's number
     * @param attackTags           the attack's own tags
     * @param eventToInstigator    a gameplay event sent to this body for each hit
     * @param eventToTarget        a gameplay event sent to each body hit
     * @param whenBlocked          whether the effect and events run for a hit a shield stopped
     * @return the hits, in the order met
     */
    @ScriptCallable(keywords = {"hitbox", "thrust", "dash"})
    public static List<HitResult> attackSweep(
            ScriptContext context,
            @Nullable ColliderComponent collider,
            @Nullable Vector3f from,
            @Nullable Vector3f to,
            @ScriptPin(kind = "collision_object_type", defaultValue = CollisionChannels.ATTACK_ID) String sourceChannel,
            String window,
            int maxHits,
            boolean hitSelf,
            boolean hitOwnMount,
            boolean hitAllies,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @ScriptPin(defaultValue = "true") boolean lineOfSight,
            @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String effect,
            GameplayTag effectParameter,
            float effectParameterValue,
            @Nullable GameplayTagContainer attackTags,
            GameplayTag eventToInstigator,
            GameplayTag eventToTarget,
            boolean whenBlocked) {
        if (from == null || to == null) {
            return List.of();
        }
        return attack(
                context,
                "Attack Sweep",
                new Vec3(from.x, from.y, from.z),
                new Vec3(to.x, to.y, to.z),
                collider,
                sourceChannel,
                window,
                maxHits,
                hitSelf,
                hitOwnMount,
                hitAllies,
                onlyObjectTypes,
                lineOfSight,
                effect,
                effectParameter,
                effectParameterValue,
                attackTags,
                eventToInstigator,
                eventToTarget,
                whenBlocked);
    }

    private static List<HitResult> attack(
            ScriptContext context,
            String called,
            @Nullable Vec3 from,
            @Nullable Vec3 to,
            @Nullable ColliderComponent collider,
            String sourceChannel,
            String window,
            int maxHits,
            boolean hitSelf,
            boolean hitOwnMount,
            boolean hitAllies,
            String onlyObjectTypes,
            boolean lineOfSight,
            String effect,
            GameplayTag effectParameter,
            float effectParameterValue,
            @Nullable GameplayTagContainer attackTags,
            GameplayTag eventToInstigator,
            GameplayTag eventToTarget,
            boolean whenBlocked) {
        ESObject owner = context.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        if (tree == null || tree.host() == null) {
            return List.of();
        }
        String only = onlyObjectTypes == null ? "" : onlyObjectTypes.trim();
        AttackRules rules = new AttackRules()
                .onlyObjectTypes(only.isEmpty() ? new String[0] : only.split("\\s*,\\s*"))
                .maxHits(Math.max(0, maxHits))
                .hitSelf(hitSelf)
                .hitVehicle(hitOwnMount)
                .hitAllies(hitAllies)
                .lineOfSight(lineOfSight);
        AttackActions actions = new AttackActions();
        if (effect != null && !effect.isEmpty()) {
            actions.effect(effect);
        }
        if (effectParameter != null && effectParameter.isValid()) {
            actions.setByCaller(effectParameter, effectParameterValue);
        }
        // a copy: the actions keep it, and a pin's container is the pin's
        actions.attackTags = attackTags == null ? new GameplayTagContainer() : attackTags.copy();
        actions.eventToInstigator(eventToInstigator == null ? GameplayTag.NONE : eventToInstigator);
        actions.eventToTarget(eventToTarget == null ? GameplayTag.NONE : eventToTarget);
        actions.whenBlocked(whenBlocked);
        Attacks.Attack attack = Attacks.by(tree)
                .named(window == null || window.isEmpty() ? called : window)
                .rules(rules)
                .actions(actions);
        if (collider != null) {
            attack.volume(collider);
        } else {
            attack.volumes(
                    sourceChannel == null || sourceChannel.isEmpty() ? CollisionChannels.ATTACK_ID : sourceChannel, "");
        }
        List<Hit> hits = from != null && to != null ? attack.sweep(from, to) : attack.overlap();
        List<HitResult> out = new ArrayList<>(hits.size());
        for (Hit hit : hits) {
            out.add(hit.result());
        }
        return out;
    }

    // ---- where a damage came from ----

    /**
     * Where a damage landed: our aimed damage's hit, the nearest part a blast reached, where a vanilla arrow or a
     * vanilla player's swing met the victim. Break Hit Result reads the part, the point, the normal.
     *
     * <p>Nothing for a mob's melee, a fall, a creeper: no hit is made up for them, as a made-up hit would name a part
     * nobody struck. Not Null tells.
     *
     * @param damageSource the damage; unwired, the one this run is answering
     * @param victim       whose hit; unwired, the victim of the damage this run is answering, else this body
     * @implNote Unreal's {@code GetBestHitInfo}, which makes a hit up when there is none (the victim's centre, from the
     * instigator).
     */
    @Nullable
    @ScriptCallable(pure = true)
    public static HitResult getHitFromDamageSource(
            ScriptContext context, @Nullable DamageSource damageSource, @Nullable Entity victim) {
        return EsDamage.hitOf(sourceOf(context, damageSource), victimOf(context, victim));
    }

    /**
     * Which way a damage travelled — out from a blast's centre, along a shot, or from whoever dealt it toward the
     * victim; zero when nothing says.
     *
     * @param damageSource the damage; unwired, the one this run is answering
     * @param victim       whose; unwired, the victim of the damage this run is answering, else this body
     * @implNote Unreal's impulse direction from {@code GetBestHitInfo}.
     */
    @ScriptCallable(pure = true)
    public static Vector3f getDamageDirection(
            ScriptContext context, @Nullable DamageSource damageSource, @Nullable Entity victim) {
        Vec3 direction = EsDamage.directionOf(sourceOf(context, damageSource), victimOf(context, victim));
        return new Vector3f((float) direction.x, (float) direction.y, (float) direction.z);
    }

    /**
     * Where a damage came from, seen from the body it arrives at — the angle between the way the body faces and the way
     * to the damage's source, measured flat: a hit reaction's direction.
     *
     * <p>The source is where Minecraft says the damage came from: its own position when it has one (an explosion's
     * centre), else where the thing that did it stands — the zombie, the arrow. A fall, starving or the void come from
     * nowhere (Is Damage Direction Known).
     *
     * <p>Measured from the body's facing, which a mover writes every tick — not the head's, which is what Minecraft's own
     * shield asks. A character whose camera looks one way while its body holds its guard another is guarded where the
     * body is. So are the other questions about a damage's direction here.
     *
     * @param damageSource the damage; unwired, the one this run is answering
     * @param victim       whose facing; unwired, the victim of the damage this run is answering, else this body
     * @return degrees off straight ahead: 0 in front, ±180 behind, positive to the right — the sign Calculate Direction
     *         gives a walk; 0 when the damage does not say where it came from
     */
    @ScriptCallable(
            pure = true,
            keywords = {"direction", "hit reaction"})
    public static float getDamageAngle(
            ScriptContext context, @Nullable DamageSource damageSource, @Nullable Entity victim) {
        float angle = EsDamage.angleFrom(sourceOf(context, damageSource), victimOf(context, victim));
        return Float.isNaN(angle) ? 0f : angle;
    }

    /**
     * Whether a damage says where it came from: false for a fall, starving, the void.
     *
     * @param damageSource the damage; unwired, the one this run is answering
     * @param victim       whose; unwired, the victim of the damage this run is answering, else this body
     */
    @ScriptCallable(pure = true)
    public static boolean isDamageDirectionKnown(
            ScriptContext context, @Nullable DamageSource damageSource, @Nullable Entity victim) {
        return !Float.isNaN(EsDamage.angleFrom(sourceOf(context, damageSource), victimOf(context, victim)));
    }

    /**
     * Whether a damage came from in front: known, and less than the half angle off straight ahead.
     *
     * @param damageSource the damage; unwired, the one this run is answering
     * @param victim       whose facing; unwired, the victim of the damage this run is answering, else this body
     * @param halfAngle    how far either side of straight ahead still counts as in front — a raised shield's is 90
     */
    @ScriptCallable(pure = true)
    public static boolean isDamageInFront(
            ScriptContext context,
            @Nullable DamageSource damageSource,
            @Nullable Entity victim,
            @ScriptPin(defaultValue = "90") float halfAngle) {
        float angle = EsDamage.angleFrom(sourceOf(context, damageSource), victimOf(context, victim));
        return !Float.isNaN(angle) && Math.abs(angle) < halfAngle;
    }

    /**
     * Whether a guard that covers every side would take a damage: known, and nothing about it gets past a guard — not a
     * damage type tagged {@code minecraft:bypasses_shield} (magic, starving, a falling anvil…), not an arrow that
     * pierces. Minecraft's shield rule without its facing; Is Damage Blockable is this, in front.
     *
     * @param damageSource the damage; unwired, the one this run is answering
     * @param victim       whose; unwired, the victim of the damage this run is answering, else this body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"block", "shield", "parry"})
    public static boolean isDamageGuardable(
            ScriptContext context, @Nullable DamageSource damageSource, @Nullable Entity victim) {
        DamageSource source = sourceOf(context, damageSource);
        return !Float.isNaN(EsDamage.angleFrom(source, victimOf(context, victim))) && !EsDamage.bypassesGuard(source);
    }

    /**
     * Whether a guard held up in front would take a damage: Minecraft's shield rule, with the width of the guard a pin —
     * in front, and guardable. What a block is decided by.
     *
     * @param damageSource the damage; unwired, the one this run is answering
     * @param victim       whose facing; unwired, the victim of the damage this run is answering, else this body
     * @param halfAngle    how far either side of straight ahead the guard covers — a raised shield's is 90
     */
    @ScriptCallable(
            pure = true,
            keywords = {"block", "shield", "parry"})
    public static boolean isDamageBlockable(
            ScriptContext context,
            @Nullable DamageSource damageSource,
            @Nullable Entity victim,
            @ScriptPin(defaultValue = "90") float halfAngle) {
        return EsDamage.isGuardable(sourceOf(context, damageSource), victimOf(context, victim), halfAngle);
    }

    /** The damage this run is answering — an {@code On Damage Incoming}'s, or one of the damage events'. */
    @Nullable
    private static DamageEvents.Info damageOf(ScriptContext context) {
        DamageEvents.Incoming incoming = context.extra(DamageEvents.Incoming.class);
        return incoming != null ? incoming.info() : context.extra(DamageEvents.Info.class);
    }

    @Nullable
    private static DamageSource sourceOf(ScriptContext context, @Nullable DamageSource given) {
        if (given != null) {
            return given;
        }
        DamageEvents.Info info = damageOf(context);
        return info == null ? null : info.source();
    }

    @Nullable
    private static Entity victimOf(ScriptContext context, @Nullable Entity given) {
        if (given != null) {
            return given;
        }
        DamageEvents.Info info = damageOf(context);
        return info != null ? info.victim() : context.hostEntity();
    }

    // ---- pushes and sides ----

    /**
     * Knocks a body back — Minecraft's own knockback, the push a hit gives, away from From along the ground: a guard
     * pushing back whoever struck it, say. The body's knockback resistance and its ability system's
     * {@code es:vanilla_knockback} apply, as to any other push; a body a mover drives is pushed the same way, the mover
     * taking the push up as a move of its own. A body in super armour ({@code state.super_armor}) is not moved.
     *
     * <p>Server only, as damage is: a push on a client would be undone by the next position the server sends.
     *
     * @param actor    who to push. Wire an On Damage Incoming's Causer to push back what struck: the zombie for its
     *                 swing, the arrow — which is not living and is not pushed — for an arrow
     * @param strength Minecraft's units: a hit's own push is 0.4, a raised shield's 0.5
     * @param from     what it is pushed away from; unwired, this body — or where a prefab put in the level by itself
     *                 stands
     * @return false for a body that is not living, on a client, for a strength of nothing, or for a body in super
     *         armour
     */
    @ScriptCallable(keywords = {"push", "knockback"})
    public static boolean knockBack(
            ScriptContext context,
            @Nullable Entity actor,
            @ScriptPin(defaultValue = "0.4") float strength,
            @Nullable Entity from) {
        Entity pusher = from != null ? from : context.hostEntity();
        Vec3 source = pusher != null
                ? pusher.position()
                : context.tree() != null && context.level() != null
                        ? context.tree().levelOrigin(1f)
                        : null;
        boolean pushed = EsDamage.knockBack(actor, strength, source);
        if (!pushed && actor != null && actor.level().isClientSide() && !AbilityActivation.isClientRun(context)) {
            WarnOnce.warn(
                    "knock-back-client",
                    "Knock Back ran on a client and did nothing: a push is the "
                            + "server's. Gate the graph on Has Authority.");
        }
        return pushed;
    }

    /**
     * Whether two bodies are on the same side: the same scoreboard team, a tamed animal and its owner, or two bodies
     * whose teams (Set Team) are friendly (Get Team Attitude Towards) — asked both ways round, because Minecraft's own
     * answer is not symmetric.
     * What an aura that helps only friends filters the bodies in it with. Two bodies on no team are not.
     *
     * <p>An attack with Hit Allies off leaves these out — but still strikes friends by our teams when the attacker's team
     * lets its members hurt each other (Can Cause Damage).
     *
     * @param actor one of them
     * @param other the other
     */
    @ScriptCallable(
            pure = true,
            keywords = {"team", "friend", "ally"})
    public static boolean isAllied(@ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity other) {
        return actor != null && other != null && AttackExclusion.allied(actor, other);
    }
}
