package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.AttackExclusion;
import com.lowdragmc.entitystudio.runtime.combat.AttackRules;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a script does about a hit</b> — design doc 32 §3.4, the third layer.
 *
 * <p>The window ({@code AttackNotify}) decides <i>what was hit</i> and nothing else. Everything after
 * that is here, in the graph, because it is the part every game answers differently: how much
 * damage, whether the head is worth double, whether a parry cancels it, what a combo counts.
 *
 * <h2>Two ways in</h2>
 *
 * <ul>
 *   <li>{@link OnHit} — the montage's window found something. This is the ordinary path.</li>
 *   <li>{@link AttackOverlap} / {@link AttackSweep} — the script <b>runs the pipeline itself</b>,
 *       with no notify anywhere: an explosion's area, a thrust between two points, a stomp on
 *       landing. They produce the same {@link Hit}s through the same event, so everything
 *       downstream is identical.</li>
 * </ul>
 *
 * <h2>⚠️ Damage is the server's</h2>
 *
 * <p>{@link ApplyDamage} refuses on a client and says so once. Health is a replicated field the
 * server owns; a client that changed it would be a client deciding everyone else's health, and the
 * only thing it would achieve locally is a health bar that snaps back. A hit carries
 * {@link Hit#authority()} so a graph can tell which side it is on without asking anything else.
 */
public final class EsCombatNodes {

    public static final String GROUP = "es_combat";

    /** The pin an attack's effect is picked on. */
    public static final String EFFECT_PIN = "effect";

    private EsCombatNodes() {
    }

    /**
     * The effect pin — an <b>input of the effect asset type</b>, so a variable or another node can feed it and the
     * library picker is its editor while it is unwired: an asset an author chooses is a pin of that asset's type, never
     * a String they have to type exactly.
     */
    static void defineEffectPin(IPortDefinitionContext ctx) {
        ctx.addInputPort(EFFECT_PIN, EsAssetTypeHandles.of(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.EFFECT))
                .withDefaultValue("")
                .build();
    }

    public static void init() {
    }

    @Nullable
    private static Hit hitOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Hit.class);
    }

    @Nullable
    private static Hit hitOf(EvalContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Hit.class);
    }

    private static Vector3f vec(Vec3 v) {
        return new Vector3f((float) v.x, (float) v.y, (float) v.z);
    }

    // ---- ① the event: Body.ON_HIT / Body.ON_TAKE_HIT, heard through the Event node ----------------

    /**
     * <b>A number the attack carries</b> — one of its Set By Caller rows, by tag: the same number its
     * effects read (Unreal's {@code GetSetByCallerMagnitude}, asked of the hit rather than of a spec).
     *
     * <p>What it is for: "this blow launches its victim eight blocks" lives on the montage beside the
     * animation, and the graph that queues the launch reads it here. Outside a hit's run there is nothing
     * to read and the pins answer their fallback.
     */
    @NodeAttribute(name = "es_get_hit_set_by_caller", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetHitSetByCaller extends AnnotatedNode {

        /** What {@code magnitude} answers when the attack carries no such row. */
        @InputPort
        public float fallback = 0f;
        @OutputPort
        public float magnitude;
        /** Whether the attack carried that row at all. */
        @OutputPort
        public boolean present;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(TAG_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            Hit hit = hitOf(ctx);
            GameplayTag tag = tagInput(ctx);
            Float fallback = ctx.getInput("fallback", Float.class, 0f);
            float otherwise = fallback == null ? 0f : fallback;
            boolean present = hit != null && hit.actions().hasSetByCaller(tag);
            ctx.setOutput("magnitude", present ? hit.actions().setByCallerMagnitude(tag, otherwise) : otherwise);
            ctx.setOutput("present", present);
        }
    }

    /** The pin a tag is typed into — the tag picker's, as every tag node's. */
    private static final String TAG_PIN = "tag";

    private static GameplayTag tagInput(EvalContext ctx) {
        GameplayTag tag = GameplayTag.tryOf(ctx.getInput(TAG_PIN, String.class, ""));
        return tag == null ? GameplayTag.NONE : tag;
    }

    /**
     * <b>Whether the attack is tagged so</b> — its Attack Tags, hierarchically ({@code attack} matches
     * an attack tagged {@code attack.heavy}): what a graph branches on to tell a heavy blow from a light
     * one without a chain of name comparisons.
     */
    @NodeAttribute(name = "es_hit_has_attack_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class HitHasAttackTag extends AnnotatedNode {

        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(TAG_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            Hit hit = hitOf(ctx);
            GameplayTag tag = tagInput(ctx);
            ctx.setOutput("has", hit != null && tag.isValid() && hit.actions().attackTags.hasTag(tag));
        }
    }

    // ---- ② the consequence -----------------------------------------------------------------------

    /**
     * <b>Hurts something, with an attacker</b> — Unreal's {@code ApplyDamage}, through
     * {@link EsDamage#apply}.
     *
     * <p>⚠️ The attacker is the point: KilaGraph's {@code mc_damage_entity} uses
     * {@code damageSources().generic()}, which has <b>no attacker</b> — so there is no "X was slain by
     * Y", no aggro, no player statistic or advancement, no enchantment hooks, and vanilla's knockback
     * has no direction to point in. Every one of those is a thing an author would report as a bug in
     * the combat system.
     *
     * <p>{@code damageType} empty is the ordinary case: a player's swing becomes
     * {@code player_attack}, another living thing's becomes {@code mob_attack}, anything else
     * generic. Naming a registered damage type id ({@code minecraft:magic}, a mod's own) builds that
     * type with the attacker attached instead.
     *
     * <p>{@code bypassCooldown} is Minecraft's own invulnerability window, which is ten ticks and
     * will swallow the second hit of any combo faster than half a second. Off is vanilla's feel; on
     * is what a hit-per-frame flurry needs, and neither is a default that suits both.
     *
     * <p>⚠️⚠️ <b>Unwired, it is about the other side of the hit being answered, seen from this
     * body</b>: in {@code On Hit} the body the swing struck, in {@code On Take Hit} the one who swung
     * — so thorns and a riposte are one node with nothing wired, and never this body hurting itself.
     * Damage to the body that hit struck is <b>point damage with that hit</b>
     * ({@link EsDamage#applyPoint(Hit, float, Entity, Entity, String)}), so the victim hears which part
     * and which window; a riposte is a new blow and carries none.
     */
    @NodeAttribute(name = "es_apply_damage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyDamage extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Who to hurt; unwired, the other side of the hit this run is answering — see the class note. */
        @InputPort
        public Entity target;
        @InputPort
        public float amount = 1f;
        /** Who is responsible; unwired, this body — or, answering its own swing, the swing's attacker. */
        @InputPort
        public Entity attacker;
        /** What did it — Unreal's Damage Causer, a thrown axe; unwired, the attacker. */
        @InputPort
        public Entity causer;
        /** A registered damage type id; empty picks player/mob/generic from the attacker. */
        @InputPort
        public String damageType = "";
        /**
         * Knockback <b>on top of</b> the damage's own: taking damage already pushes about 0.4 away from the
         * attacker in vanilla, unless the damage type is tagged {@code minecraft:no_knockback}. 0 adds none.
         */
        @InputPort
        public float knockback = 0f;
        /** Ignore Minecraft's ten-tick invulnerability window — see the class note. */
        @InputPort
        public boolean bypassCooldown = false;
        /** Whether any of it got through: vanilla refuses an invulnerable, dead or immune target. */
        @OutputPort(display = "es.pin.damaged")
        public boolean damaged;
        /** What got through — Unreal's return value: after armour, absorption and a Set Damage. */
        @OutputPort
        public float actualDamage;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Hit hit = hitOf(ctx);
            Entity self = context == null ? null : context.hostEntity();
            // answering a hit this body TOOK: the other side is the one who swung, and the blame is ours
            boolean taken = hit != null && self != null && hit.target() == self;
            Entity victim = ctx.getInput("target", Entity.class, null);
            if (victim == null && hit != null) {
                victim = taken ? hit.attacker() : hit.target();
            }
            Entity blame = ctx.getInput("attacker", Entity.class, null);
            if (blame == null) {
                blame = hit != null && hit.attacker() != null && !taken ? hit.attacker() : self;
            }
            float actual = 0f;
            if (victim != null && !victim.level().isClientSide()) {
                Float amount = ctx.getInput("amount", Float.class, 1f);
                if (Boolean.TRUE.equals(ctx.getInput("bypassCooldown", Boolean.class, false))) {
                    victim.invulnerableTime = 0;
                }
                Entity causer = ctx.getInput("causer", Entity.class, null);
                String type = ctx.getInput("damageType", String.class, "");
                float raw = amount == null ? 0f : amount;
                // ⚠️ NOT computed: this is the author's raw number, and Minecraft's armour and
                // enchants are meant to apply to it — unlike an effect's, which a formula has already
                // mitigated.
                actual = hit != null && hit.target() == victim
                        ? EsDamage.applyPoint(hit, raw, blame, causer, type)
                        : EsDamage.apply(victim, raw, blame, causer, type);
                Float knockback = ctx.getInput("knockback", Float.class, 0f);
                if (actual > 0f && knockback != null && knockback > 0f && blame != null
                        && victim instanceof LivingEntity living) {
                    // vanilla's own direction: from the attacker to the victim, flattened
                    living.knockback(knockback, blame.getX() - victim.getX(), blame.getZ() - victim.getZ());
                }
            } else if (victim != null && !com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(context)) {
                // ⚠️ Said once, not swallowed: a graph that looks like it deals damage and does not
                // is the hardest kind of nothing to debug. See the class note on why it may not. Not
                // for an ability's client run, whose server run deals it.
                WarnOnce.warn("apply-damage-client", "[es] Apply Damage ran on a client and did "
                        + "nothing: health is the server's. Gate the graph on Has Authority, or on "
                        + "the hit's own authority pin.");
            }
            ctx.setOutput("damaged", actual > 0f);
            ctx.setOutput("actualDamage", actual);
            ctx.flow("next");
        }
    }

    /**
     * <b>Hurts something at a point</b> — Unreal's {@code ApplyPointDamage}, through
     * {@link EsDamage#applyPoint}: the victim's {@code On Point Damage} reads where, which part and
     * from which way. The hit is usually a trace's ({@code Line Trace}'s blocking hit).
     */
    @NodeAttribute(name = "es_apply_point_damage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyPointDamage extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Who to hurt; unwired, whoever the hit met. */
        @InputPort
        public Entity target;
        @InputPort
        public float amount = 1f;
        /** Which way the blow travelled; left at zero it is worked out from the hit. */
        @InputPort
        public Vector3f hitFromDirection;
        /** Where it landed — Unreal's Hit Info. */
        @InputPort
        public HitResult hitInfo;
        /** Who is responsible; unwired, this body. */
        @InputPort
        public Entity attacker;
        /** What did it; unwired, the attacker. */
        @InputPort
        public Entity causer;
        @InputPort
        public String damageType = "";
        @OutputPort
        public float actualDamage;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            HitResult hit = ctx.getInput("hitInfo", HitResult.class, null);
            Entity victim = ctx.getInput("target", Entity.class, null);
            if (victim == null && hit != null) {
                victim = hit.entity();
            }
            Entity blame = ctx.getInput("attacker", Entity.class, null);
            if (blame == null && context != null) {
                blame = context.hostEntity();
            }
            float actual = 0f;
            if (com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(context)) {
                victim = null;   // an ability's client run: its server run deals it
            }
            if (victim != null && hit != null) {
                Vector3f from = ctx.getInput("hitFromDirection", Vector3f.class, null);
                Float amount = ctx.getInput("amount", Float.class, 1f);
                actual = EsDamage.applyPoint(victim, amount == null ? 0f : amount,
                        from == null || from.lengthSquared() == 0f ? null
                                : new Vec3(from.x, from.y, from.z).normalize(),
                        hit, blame, ctx.getInput("causer", Entity.class, null),
                        ctx.getInput("damageType", String.class, ""));
            } else if (victim != null) {
                ESRpc.warnOnce("apply-point-damage-no-hit", "Apply Point Damage ran with no Hit Info and "
                        + "dealt nothing — wire a trace's hit, or use Apply Damage");
            }
            ctx.setOutput("actualDamage", actual);
            ctx.flow("next");
        }
    }

    /** What the two radial nodes share. */
    abstract static class RadialDamageNode extends AnnotatedNode {

        /**
         * The epicentre: {@code origin} when it is wired or holds a place, else the middle of this body
         * — the untouched zero is "here", as the overlap nodes read their {@code at}.
         */
        @Nullable
        static Vec3 epicentre(ExecContext ctx) {
            Vector3f given = ctx.getInput("origin", Vector3f.class, null);
            if (given != null && (ScriptTargets.wired(ctx.getNode(), "origin") || given.lengthSquared() > 0f)) {
                return new Vec3(given.x, given.y, given.z);
            }
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Entity self = context == null ? null : context.hostEntity();
            if (self != null) {
                return self.getBoundingBox().getCenter();
            }
            // a tree put in the level by itself has no body to take the middle of: where the script's object stands
            ESObject owner = context == null ? null : context.owner();
            return owner == null || context.level() == null ? null : owner.levelPosition();
        }

        /** The level the blast is in: the causer's, or — a tree put in the level by itself — the script's own. */
        @Nullable
        static Level levelOf(ExecContext ctx, @Nullable Entity causer) {
            if (causer != null) {
                return causer.level();
            }
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            return context == null ? null : context.level();
        }

        @SuppressWarnings("unchecked")
        static List<Entity> ignored(ExecContext ctx) {
            List<Entity> given = ctx.getInput("ignoreActors", List.class, List.of());
            return given == null ? List.of() : given;
        }

        /** Unwired, this body — the one the blast leaves out, as Unreal leaves out its causer. */
        @Nullable
        static Entity orSelf(ExecContext ctx, String port) {
            Entity given = ctx.getInput(port, Entity.class, null);
            if (given != null) {
                return given;
            }
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            return context == null ? null : context.hostEntity();
        }

        static void finish(ExecContext ctx, List<Entity> victims) {
            ctx.setOutput("applied", !victims.isEmpty());
            ctx.setOutput("victims", victims);
            ctx.flow("next");
        }
    }

    /**
     * <b>Hurts everything around a point</b> — Unreal's {@code ApplyRadialDamage}: full at the centre,
     * falling off to nothing at the radius (or full everywhere); a wall on the prevention channel
     * shelters what stands behind it. See {@link EsDamage#applyRadialWithFalloff} for the rules.
     */
    @NodeAttribute(name = "es_apply_radial_damage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyRadialDamage extends RadialDamageNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** At the epicentre. */
        @InputPort
        public float baseDamage = 5f;
        /** The epicentre; left at zero, the middle of this body. */
        @InputPort
        public Vector3f origin;
        @InputPort
        public float damageRadius = 4f;
        @InputPort
        public String damageType = "";
        @InputPort
        public List<Entity> ignoreActors;
        /** What went off — left out of the blast; unwired, this body. */
        @InputPort
        public Entity causer;
        /** Who is responsible; unwired, this body. */
        @InputPort
        public Entity attacker;
        /** Full damage everywhere in the radius. */
        @InputPort
        public boolean doFullDamage = false;
        /** What a wall has to block to shelter a victim; empty shelters nobody. */
        @InputPort
        public String preventionChannel = CollisionChannels.VISIBILITY_ID;
        /** Whether the blast reached anybody. */
        @OutputPort
        public boolean applied;
        @OutputPort
        public List<Entity> victims;

        @Override
        public void execute(ExecContext ctx) {
            Vec3 at = epicentre(ctx);
            Entity causer = orSelf(ctx, "causer");
            Level level = levelOf(ctx, causer);
            List<Entity> victims = List.of();
            // an ability's client run leaves it to its server run, without the "on a client" warning
            if (at != null && level != null
                    && !com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(EsScriptEnv.contextOf(ctx))) {
                Float base = ctx.getInput("baseDamage", Float.class, 5f);
                Float radius = ctx.getInput("damageRadius", Float.class, 4f);
                victims = EsDamage.applyRadial(level, base == null ? 0f : base, at, radius == null ? 0f : radius,
                        ctx.getInput("damageType", String.class, ""), ignored(ctx), causer, orSelf(ctx, "attacker"),
                        Boolean.TRUE.equals(ctx.getInput("doFullDamage", Boolean.class, false)),
                        ctx.getInput("preventionChannel", String.class, CollisionChannels.VISIBILITY_ID));
            }
            finish(ctx, victims);
        }
    }

    /**
     * <b>Hurts everything around a point, with a falloff</b> — Unreal's
     * {@code ApplyRadialDamageWithFalloff}: {@code baseDamage} inside the inner radius,
     * {@code minimumDamage} at the outer one, {@code (1 − t)^falloff} between.
     */
    @NodeAttribute(name = "es_apply_radial_damage_with_falloff", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyRadialDamageWithFalloff extends RadialDamageNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public float baseDamage = 5f;
        @InputPort
        public float minimumDamage = 0f;
        /** The epicentre; left at zero, the middle of this body. */
        @InputPort
        public Vector3f origin;
        @InputPort
        public float damageInnerRadius = 1f;
        @InputPort
        public float damageOuterRadius = 4f;
        /** The exponent between the two radii; 0 is none. */
        @InputPort
        public float damageFalloff = 1f;
        @InputPort
        public String damageType = "";
        @InputPort
        public List<Entity> ignoreActors;
        @InputPort
        public Entity causer;
        @InputPort
        public Entity attacker;
        @InputPort
        public String preventionChannel = CollisionChannels.VISIBILITY_ID;
        @OutputPort
        public boolean applied;
        @OutputPort
        public List<Entity> victims;

        @Override
        public void execute(ExecContext ctx) {
            Vec3 at = epicentre(ctx);
            Entity causer = orSelf(ctx, "causer");
            Level level = levelOf(ctx, causer);
            List<Entity> victims = List.of();
            if (at != null && level != null
                    && !com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(EsScriptEnv.contextOf(ctx))) {
                victims = EsDamage.applyRadialWithFalloff(level, number(ctx, "baseDamage", 5f),
                        number(ctx, "minimumDamage", 0f), at, number(ctx, "damageInnerRadius", 1f),
                        number(ctx, "damageOuterRadius", 4f), number(ctx, "damageFalloff", 1f),
                        ctx.getInput("damageType", String.class, ""), ignored(ctx), causer, orSelf(ctx, "attacker"),
                        ctx.getInput("preventionChannel", String.class, CollisionChannels.VISIBILITY_ID));
            }
            finish(ctx, victims);
        }

        private static float number(ExecContext ctx, String port, float fallback) {
            Float value = ctx.getInput(port, Float.class, fallback);
            return value == null ? fallback : value;
        }
    }

    // ---- ③ the pipeline without a notify ---------------------------------------------------------

    /**
     * <b>One sweep or overlap, right now, through the whole pipeline</b> — the answer to "I do not
     * want to author a notify for this", put together by {@link Attacks} exactly as a window is.
     *
     * <p>What it shares with the notify: the volumes, the types, the exclusions, the ledger, the wall
     * check, the events and the actions. What it does not have is a window over time — it asks once,
     * and a script that wants a window calls it from {@code Tick} with a {@code window} name.
     */
    private static int run(ExecContext ctx, @Nullable ScriptContext context, String node,
                          boolean swept, double fromX, double fromY, double fromZ,
                          double toX, double toY, double toZ, List<Entity> into) {
        ESObject owner = context == null ? null : context.owner();
        var tree = owner == null ? null : owner.tree();
        if (tree == null || tree.host() == null) {
            return 0;
        }
        String name = string(ctx, "window", node);
        String only = string(ctx, "onlyObjectTypes", "").trim();
        AttackRules rules = new AttackRules()
                .onlyObjectTypes(only.isEmpty() ? new String[0] : only.split("\\s*,\\s*"))
                .maxHits(maxHits(ctx))
                .hitSelf(flag(ctx, "hitSelf"))
                .hitVehicle(flag(ctx, "hitOwnMount"))
                .hitAllies(flag(ctx, "hitAllies"))
                .lineOfSight(!Boolean.FALSE.equals(ctx.getInput("lineOfSight", Boolean.class, true)));
        Attacks.Attack attack = Attacks.by(tree).named(name).rules(rules).actions(actionsOf(ctx));
        ColliderComponent volume = wiredCollider(ctx);
        if (volume != null) {
            attack.volume(volume);
        } else {
            attack.volumes(string(ctx, "sourceChannel", CollisionChannels.ATTACK_ID), "");
        }
        List<Hit> hits = swept
                ? attack.sweep(new Vec3(fromX, fromY, fromZ), new Vec3(toX, toY, toZ))
                : attack.overlap();
        for (Hit hit : hits) {
            if (hit.target() != null && !into.contains(hit.target())) {
                into.add(hit.target());
            }
        }
        return hits.size();
    }

    /** The action pins, as the window's table: an effect, a Set By Caller row, the tags and the events. */
    private static com.lowdragmc.entitystudio.runtime.combat.AttackActions actionsOf(ExecContext ctx) {
        var actions = new com.lowdragmc.entitystudio.runtime.combat.AttackActions();
        String effect = ctx.getInput(EFFECT_PIN, String.class, "");
        if (effect != null && !effect.isEmpty()) {
            actions.effect(effect);
        }
        GameplayTag setByCaller = tagPin(ctx, SET_BY_CALLER_PIN);
        if (setByCaller.isValid()) {
            actions.setByCaller(setByCaller, ctx.getFloat("setByCallerMagnitude", 0f));
        }
        actions.attackTags = com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(
                ctx.getInput(ATTACK_TAGS_PIN, String.class, ""));
        actions.eventToInstigator(tagPin(ctx, EVENT_TO_INSTIGATOR_PIN));
        actions.eventToTarget(tagPin(ctx, EVENT_TO_TARGET_PIN));
        actions.whenBlocked(flag(ctx, "whenBlocked"));
        return actions;
    }

    private static final String SET_BY_CALLER_PIN = "setByCaller";
    private static final String ATTACK_TAGS_PIN = "attackTags";
    private static final String EVENT_TO_INSTIGATOR_PIN = "eventToInstigator";
    private static final String EVENT_TO_TARGET_PIN = "eventToTarget";

    private static GameplayTag tagPin(ExecContext ctx, String pin) {
        GameplayTag tag = GameplayTag.tryOf(ctx.getInput(pin, String.class, ""));
        return tag == null ? GameplayTag.NONE : tag;
    }

    /** The action pins both attack nodes share — the picker pins, which are typed rather than Strings. */
    private static void defineActionPins(IPortDefinitionContext ctx) {
        defineEffectPin(ctx);
        ctx.addInputPort(SET_BY_CALLER_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
        ctx.addInputPort(ATTACK_TAGS_PIN, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
        ctx.addInputPort(EVENT_TO_INSTIGATOR_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
        ctx.addInputPort(EVENT_TO_TARGET_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
    }

    @Nullable
    private static ColliderComponent wiredCollider(ExecContext ctx) {
        ESComponent given = ctx.getInput("collider", ESComponent.class, null);
        return given instanceof ColliderComponent collider ? collider : null;
    }

    private static String string(ExecContext ctx, String port, String fallback) {
        String value = ctx.getInput(port, String.class, fallback);
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static boolean flag(ExecContext ctx, String port) {
        return Boolean.TRUE.equals(ctx.getInput(port, Boolean.class, false));
    }

    private static int maxHits(ExecContext ctx) {
        Integer value = ctx.getInput("maxHits", Integer.class, 0);
        return value == null ? 0 : Math.max(0, value);
    }

    /**
     * <b>Everything the volume is touching right now becomes a hit</b> — an explosion's area, a
     * stomp on landing, a shockwave. One call, one answer; no notify anywhere.
     *
     * <p>The difference from {@code Component Overlap Actors} (a query node) is what comes out: that
     * one answers what is there and stops, this one produces real {@link Hit}s, so {@link OnHit} and
     * {@link ApplyDamage} and everything else downstream work exactly as they do for a montage's
     * window.
     */
    @NodeAttribute(name = "es_attack_overlap", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AttackOverlap extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** The volume to attack with; unwired, every collider on this prefab on the attack channel. */
        @InputPort
        public ESComponent collider;
        /** The object type of the volumes to swing, and what the swing asks as — whoever answers it is hit. */
        @InputPort
        public String sourceChannel = CollisionChannels.ATTACK_ID;
        /** What the hits are called, so {@code On Hit} can filter them. */
        @InputPort
        public String window = "";
        @InputPort
        public int maxHits = 0;
        @InputPort
        public boolean hitSelf = false;
        @InputPort
        public boolean hitOwnMount = false;
        @InputPort
        public boolean hitAllies = false;
        /**
         * The object types the swing may hit, separated by commas — {@code es:hurt} for authored hurt
         * boxes only; empty for whoever answers the attack, bodies included. The notify's setting of
         * the same name.
         */
        @InputPort
        public String onlyObjectTypes = "";
        /** A wall between this body's eyes and the point stops the hit — the window's rule of the same name. */
        @InputPort
        public boolean lineOfSight = true;
        /** The number the Set By Caller pin's tag is given. The picker pins beside it are defined below. */
        @InputPort
        public float setByCallerMagnitude = 0f;
        /** Whether the effect and events run for a hit a shield stopped — a guard break. */
        @InputPort
        public boolean whenBlocked = false;
        /** How many hits this call produced. */
        @OutputPort
        public int hits;
        @OutputPort
        public List<Entity> entities;

        /** The action pins — an effect, a Set By Caller row, the attack's tags and its two events. */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineActionPins(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            List<Entity> found = new ArrayList<>(1);
            int hits = run(ctx, EsScriptEnv.contextOf(ctx), "Attack Overlap", false,
                    0, 0, 0, 0, 0, 0, found);
            ctx.setOutput("hits", hits);
            ctx.setOutput("entities", found);
            ctx.flow("next");
        }
    }

    /**
     * <b>The same, swept between two points</b> — a thrust, a projectile's step, a dash through a
     * crowd. Everything on the segment is met, in order, and the first volume that blocks the attack
     * channel ends it.
     */
    @NodeAttribute(name = "es_attack_sweep", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AttackSweep extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESComponent collider;
        /** Both ends, in world space. */
        @InputPort
        public Vector3f from;
        @InputPort
        public Vector3f to;
        @InputPort
        public String sourceChannel = CollisionChannels.ATTACK_ID;
        @InputPort
        public String window = "";
        @InputPort
        public int maxHits = 0;
        @InputPort
        public boolean hitSelf = false;
        @InputPort
        public boolean hitOwnMount = false;
        @InputPort
        public boolean hitAllies = false;
        @InputPort
        public String onlyObjectTypes = "";
        /** A wall between the sweep's start and the point stops the hit — as seen from where it starts. */
        @InputPort
        public boolean lineOfSight = true;
        @InputPort
        public float setByCallerMagnitude = 0f;
        @InputPort
        public boolean whenBlocked = false;
        @OutputPort
        public int hits;
        @OutputPort
        public List<Entity> entities;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineActionPins(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            Vector3f from = ctx.getInput("from", Vector3f.class, null);
            Vector3f to = ctx.getInput("to", Vector3f.class, null);
            List<Entity> found = new ArrayList<>(1);
            int hits = 0;
            if (from != null && to != null) {
                hits = run(ctx, EsScriptEnv.contextOf(ctx), "Attack Sweep", true,
                        from.x, from.y, from.z, to.x, to.y, to.z, found);
            }
            ctx.setOutput("hits", hits);
            ctx.setOutput("entities", found);
            ctx.flow("next");
        }
    }

    // ---- being hit (doc 33 §35): the half only the attacker had ------------------------------

    @Nullable
    private static DamageEvents.Info damageOf(@Nullable ScriptContext context) {
        if (context == null) {
            return null;
        }
        DamageEvents.Incoming incoming = context.extra(DamageEvents.Incoming.class);
        return incoming != null ? incoming.info() : context.extra(DamageEvents.Info.class);
    }

    @Nullable
    private static DamageEvents.Info damageOf(ExecContext ctx) {
        return damageOf(EsScriptEnv.contextOf(ctx));
    }

    /**
     * <b>Refuses the damage being offered</b> — only meaningful inside an {@code On Damage Incoming}.
     *
     * <p>⚠️ A node rather than a second exec pin on the entry, because refusing is a <i>decision the
     * graph reaches</i> — after a tag check, a stamina check, a parry window — and an entry pin
     * would have to be wired before any of that could be asked.
     */
    @NodeAttribute(name = "es_cancel_damage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CancelDamage extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** False when this ran outside an On Damage Incoming, where there is nothing to refuse. */
        @OutputPort
        public boolean refused;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            DamageEvents.Incoming incoming = context == null ? null
                    : context.extra(DamageEvents.Incoming.class);
            if (incoming != null) {
                incoming.cancel();
            } else {
                ESRpc.warnOnce("cancel-damage-outside",
                        "Cancel Damage ran outside an On Damage Incoming and refused nothing");
            }
            ctx.setOutput("refused", incoming != null);
            ctx.flow("next");
        }
    }

    /**
     * <b>Changes the damage being offered</b> — only meaningful inside an {@code On Damage Incoming}: a
     * headshot doubling the blow, a guard halving it. Unreal does this in a {@code TakeDamage} override.
     *
     * <p>⚠️ Not a second armour: this body's own formula and Minecraft's mitigations still work on the
     * new number, after this. Never below zero — a negative blow would heal.
     */
    @NodeAttribute(name = "es_set_damage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetDamage extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What arrives instead. */
        @InputPort
        public float amount = 0f;
        /** False when this ran outside an On Damage Incoming, where there is nothing to change. */
        @OutputPort
        public boolean set;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            DamageEvents.Incoming incoming = context == null ? null
                    : context.extra(DamageEvents.Incoming.class);
            if (incoming != null) {
                Float amount = ctx.getInput("amount", Float.class, 0f);
                incoming.setAmount(Math.max(0f, amount == null ? 0f : amount));
            } else {
                ESRpc.warnOnce("set-damage-outside",
                        "Set Damage ran outside an On Damage Incoming and changed nothing");
            }
            ctx.setOutput("set", incoming != null);
            ctx.flow("next");
        }
    }

    /**
     * <b>Where a damage landed</b> — Unreal's {@code GetBestHitInfo}: our aimed damage's hit, the nearest
     * part a blast reached, where a vanilla arrow or a vanilla player's swing met the victim.
     * {@code found} is false for the rest — a mob's melee, a fall — where there is no honest answer.
     */
    @NodeAttribute(name = "es_get_hit_from_damage_source", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetHitFromDamageSource extends AnnotatedNode {
        /** Unwired, the damage this run is answering. */
        @InputPort
        public DamageSource source;
        /** Whose hit; unwired, the victim of the damage this run is answering, else this body. */
        @InputPort
        public Entity victim;
        @OutputPort
        public HitResult hit;
        @OutputPort
        public boolean found;
        /** The struck volume's object name, or empty. */
        @OutputPort
        public String part = "";
        /** Which way it travelled — Unreal's impulse direction; zero when nothing says. */
        @OutputPort
        public Vector3f direction;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            DamageEvents.Info info = damageOf(context);
            DamageSource source = ctx.getInput("source", DamageSource.class, null);
            if (source == null && info != null) {
                source = info.source();
            }
            Entity victim = ctx.getInput("victim", Entity.class, null);
            if (victim == null) {
                victim = info != null ? info.victim() : context == null ? null : context.hostEntity();
            }
            HitResult hit = EsDamage.hitOf(source, victim);
            ctx.setOutput("hit", hit);
            ctx.setOutput("found", hit != null);
            ctx.setOutput("part", hit == null ? "" : hit.partName());
            ctx.setOutput("direction", vec(EsDamage.directionOf(source, victim)));
        }
    }

    /**
     * <b>Where a damage came from, seen from the body it arrives at</b> — the angle between the way the
     * body faces and the way to the damage's source ({@link EsDamage#angleFrom}), and whether a guard held
     * up in front would take it ({@link EsDamage#isGuardable}): Minecraft's shield rule, with the width of
     * the guard a pin. What a block is decided by, and a hit reaction's direction.
     */
    @NodeAttribute(name = "es_get_damage_angle", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetDamageAngle extends AnnotatedNode {
        /** Unwired, the damage this run is answering. */
        @InputPort
        public DamageSource source;
        /** Whose facing; unwired, the victim of the damage this run is answering, else this body. */
        @InputPort
        public Entity victim;
        /** How far either side of straight ahead still counts as in front — a raised shield's is 90. */
        @InputPort
        public float halfAngle = 90f;
        /** Degrees off straight ahead, positive to the right; 0 when {@code known} is false. */
        @OutputPort
        public float angle;
        /** Whether the damage says where it came from: false for a fall, starving, the void. */
        @OutputPort
        public boolean known;
        /** Known, and less than {@code halfAngle} off straight ahead. */
        @OutputPort
        public boolean inFront;
        /** In front, and nothing about it gets past a guard — see {@link EsDamage#bypassesGuard}. */
        @OutputPort
        public boolean blockable;
        /**
         * Known, and nothing about it gets past a guard, whichever way it came — what a guard that covers every
         * side takes. {@code blockable} is this, in front.
         */
        @OutputPort
        public boolean guardable;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            DamageEvents.Info info = damageOf(context);
            DamageSource source = ctx.getInput("source", DamageSource.class, null);
            if (source == null && info != null) {
                source = info.source();
            }
            Entity victim = ctx.getInput("victim", Entity.class, null);
            if (victim == null) {
                victim = info != null ? info.victim() : context == null ? null : context.hostEntity();
            }
            Float half = ctx.getInput("halfAngle", Float.class, 90f);
            float halfAngle = half == null ? 90f : half;
            float angle = EsDamage.angleFrom(source, victim);
            boolean known = !Float.isNaN(angle);
            boolean inFront = known && Math.abs(angle) < halfAngle;
            ctx.setOutput("angle", known ? angle : 0f);
            ctx.setOutput("known", known);
            boolean guardable = known && !EsDamage.bypassesGuard(source);
            ctx.setOutput("inFront", inFront);
            ctx.setOutput("blockable", inFront && guardable);
            ctx.setOutput("guardable", guardable);
        }
    }

    /**
     * <b>Knocks a body back</b> — Minecraft's own knockback ({@link EsDamage#knockBack}), the push a hit
     * gives, away from {@code from} along the ground: what a raised shield does to whoever struck it. The
     * body's knockback resistance and its ability system's dial apply, as to any other push.
     *
     * <p>⚠️ The server's, as damage is: a push on a client would be undone by the next position the
     * server sends.
     */
    @NodeAttribute(name = "es_knock_back", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class KnockBack extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Who to push. */
        @InputPort
        public Entity target;
        /** Minecraft's units: a hit's own push is 0.4, a raised shield's 0.5. */
        @InputPort
        public float strength = 0.4f;
        /** What it is pushed away from; unwired, this body. */
        @InputPort
        public Entity from;
        /** False for a body that is not living, on a client, or for a strength of nothing. */
        @OutputPort
        public boolean pushed;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Entity target = ctx.getInput("target", Entity.class, null);
            Entity from = ctx.getInput("from", Entity.class, null);
            if (from == null && context != null) {
                from = context.hostEntity();
            }
            Float strength = ctx.getInput("strength", Float.class, 0.4f);
            // unwired, from here: this body, or where a tree put in the level by itself stands
            Vec3 source = from != null ? from.position()
                    : context != null && context.tree() != null && context.level() != null
                    ? context.tree().levelOrigin(1f) : null;
            boolean pushed = EsDamage.knockBack(target, strength == null ? 0f : strength, source);
            if (!pushed && target != null && target.level().isClientSide()
                    && !com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(context)) {
                WarnOnce.warn("knock-back-client", "[es] Knock Back ran on a client and did nothing: a push "
                        + "is the server's. Gate the graph on Has Authority.");
            }
            ctx.setOutput("pushed", pushed);
            ctx.flow("next");
        }
    }

    /**
     * <b>Whether two bodies are on the same side</b> — the rule an attack's Hit Allies leaves out by
     * ({@link AttackExclusion#allied}): what an aura that helps only friends filters the bodies in it
     * with (doc 41 §15 #12).
     */
    @NodeAttribute(name = "es_is_allied", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsAllied extends AnnotatedNode {
        /** One of them; unwired, the body this script runs on. */
        @InputPort
        public Entity actor;
        @InputPort
        public Entity other;
        @OutputPort
        public boolean allied;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity actor = ctx.getInput("actor", Entity.class, null);
            if (actor == null) {
                ScriptContext context = EsScriptEnv.contextOf(ctx);
                actor = context == null ? null : context.hostEntity();
            }
            Entity other = ctx.getInput("other", Entity.class, null);
            ctx.setOutput("allied", actor != null && other != null && AttackExclusion.allied(actor, other));
        }
    }
}
