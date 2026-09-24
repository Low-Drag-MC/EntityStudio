package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.AttackRules;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitContext;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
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

    private EsCombatNodes() {
    }

    public static void init() {
    }

    /** What every hit entry answers, so a component can index and filter them. */
    public interface HitEntry extends ScriptHostedEntry {
        /** The window name this entry is limited to; empty for any. */
        String filter();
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

    private static Vector3f vec(net.minecraft.world.phys.Vec3 v) {
        return new Vector3f((float) v.x, (float) v.y, (float) v.z);
    }

    // ---- ① the event -----------------------------------------------------------------------------

    /**
     * <b>Runs when this body's attack window hit something.</b>
     *
     * <p>Everything the window found is on the pins: who was hit, which <b>part</b> of them
     * ({@code part} — a hurt volume's object name, empty for a plain Minecraft entity), where, which
     * way, whether something blocked it, whether this is the first hit of the window on that body,
     * and whether this side may act on it ({@code authority}).
     *
     * <p>{@code window} filters by the window's Name — {@code Light}, {@code Heavy} — so one graph
     * can answer several attacks differently; empty hears them all, which is what {@code window} the
     * output pin is for.
     *
     * <p>⚠️ <b>Fires on both sides.</b> The server's hit is the one that may deal damage; a client
     * gets the same call for what it may do alone — a spark, a sound, a frame of hit-stop. Gate with
     * {@code authority} or with {@code Switch Has Authority}.
     */
    @NodeAttribute(name = "es_on_hit", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnHit extends AnnotatedNode implements HitEntry {

        /** Which window's hits this reacts to, by its Name; empty hears every window. */
        @Option
        public String window = "";

        @ExecOutputPort
        public ExecutionFlow next;
        /** What was hit. Null only for a volume on a tree that rides no entity. */
        @OutputPort
        public Entity target;
        /** Whose swing it was — this body, ordinarily. */
        @OutputPort
        public Entity attacker;
        /** The hurt volume's object name — {@code Head}, {@code Chest}; empty for a plain entity. */
        @OutputPort
        public String part = "";
        @OutputPort
        public Vector3f point;
        /** From the hit point back towards the blade. */
        @OutputPort
        public Vector3f normal;
        /** Whether the part answers this attack with Block — a shield, a parry. */
        @OutputPort
        public boolean blocked;
        /** False for a re-hit: the window has hit this body before. */
        @OutputPort
        public boolean first;
        /** Whether this side decides. Only the server's hits may deal damage. */
        @OutputPort
        public boolean authority;
        /** The window's own Name, for a handler that listens to all of them. */
        @OutputPort
        public String name = "";

        @Override
        public String filter() {
            return optionValue("window", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            Hit hit = hitOf(ctx);
            // Null is normal rather than a failure: the editor pulls these pins to draw them long
            // before anything has been hit, and every node here answers its declared default.
            ctx.setOutput("target", hit == null ? null : hit.target());
            ctx.setOutput("attacker", hit == null ? null : hit.attacker());
            ctx.setOutput("part", hit == null ? "" : hit.targetPartName());
            ctx.setOutput("point", hit == null ? new Vector3f() : vec(hit.point()));
            ctx.setOutput("normal", hit == null ? new Vector3f(0f, 1f, 0f) : new Vector3f(hit.normal()));
            ctx.setOutput("blocked", hit != null && hit.blocked());
            ctx.setOutput("first", hit == null || hit.firstHitOnTarget());
            ctx.setOutput("authority", hit == null || hit.authority());
            ctx.setOutput("name", hit == null ? "" : hit.window());
            ctx.flow("next");
        }
    }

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
     * <b>Hurts something, with an attacker.</b>
     *
     * <p>⚠️ The whole reason this exists rather than KilaGraph's {@code mc_damage_entity}: that one
     * uses {@code damageSources().generic()}, which has <b>no attacker</b> — so there is no "X was
     * slain by Y", no aggro, no player statistic or advancement, no enchantment hooks, and vanilla's
     * knockback has no direction to point in. Every one of those is a thing an author would report
     * as a bug in the combat system.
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
        /** Who did it; unwired, this body — or, answering its own swing, the swing's attacker. */
        @InputPort
        public Entity attacker;
        /** A registered damage type id; empty picks player/mob/generic from the attacker. */
        @InputPort
        public String damageType = "";
        /** Vanilla melee knockback, away from the attacker. 0 for none; vanilla's own swing is about 0.4. */
        @InputPort
        public float knockback = 0f;
        /** Ignore Minecraft's ten-tick invulnerability window — see the class note. */
        @InputPort
        public boolean bypassCooldown = false;
        /** Whether it actually took damage: vanilla refuses an invulnerable, dead or immune target. */
        @OutputPort
        public boolean damaged;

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
            Entity source = ctx.getInput("attacker", Entity.class, null);
            if (source == null) {
                source = hit != null && hit.attacker() != null && !taken ? hit.attacker() : self;
            }
            boolean damaged = false;
            if (victim != null && !victim.level().isClientSide()) {
                Float amount = ctx.getInput("amount", Float.class, 1f);
                damaged = hurt(victim, source, ctx.getInput("damageType", String.class, ""),
                        amount == null ? 0f : amount,
                        Boolean.TRUE.equals(ctx.getInput("bypassCooldown", Boolean.class, false)));
                Float knockback = ctx.getInput("knockback", Float.class, 0f);
                if (damaged && knockback != null && knockback > 0f && source != null
                        && victim instanceof LivingEntity living) {
                    // vanilla's own direction: from the attacker to the victim, flattened
                    living.knockback(knockback, source.getX() - victim.getX(), source.getZ() - victim.getZ());
                }
            } else if (victim != null) {
                // ⚠️ Said once, not swallowed: a graph that looks like it deals damage and does not
                // is the hardest kind of nothing to debug. See the class note on why it may not.
                WarnOnce.warn("apply-damage-client", "[es] Apply Damage ran on a client and did "
                        + "nothing: health is the server's. Gate the graph on Has Authority, or on "
                        + "the hit's own authority pin.");
            }
            ctx.setOutput("damaged", damaged);
            ctx.flow("next");
        }

        private static boolean hurt(Entity victim, @Nullable Entity attacker, @Nullable String type,
                                    float amount, boolean bypassCooldown) {
            if (bypassCooldown) {
                victim.invulnerableTime = 0;
            }
            var source = damageSource(victim.level(), attacker, type);
            // ⚠️ NOT computed: this is the author's raw number, and Minecraft's armour and enchants
            // are meant to apply to it — unlike an effect's, which a formula has already mitigated.
            // The origin still travels, and so does the window's hit when this node was reached from
            // inside an On Hit and hurts the body that hit struck (HitContext inherits it), which is
            // what lets the receiving body know which swing and which part it was.
            try (var scope = com.lowdragmc.entitystudio.runtime.combat.HitContext.enter(
                    com.lowdragmc.entitystudio.runtime.combat.HitContext.Origin.SCRIPT,
                    source, victim, null, false)) {
                return victim.hurt(source, amount);
            }
        }

        /**
         * The source, with the attacker on it — see the class note.
         *
         * <p>⚠️ Moved to {@link com.lowdragmc.entitystudio.runtime.combat.DamageSources} when the
         * ability system gained a second need for it: an effect's damage now goes through
         * {@code hurt()} too, and two spellings of "who hit you" would make the death message depend
         * on whether the author used a node or an effect.
         */
        private static DamageSource damageSource(Level level, @Nullable Entity attacker, @Nullable String type) {
            return com.lowdragmc.entitystudio.runtime.combat.DamageSources.of(level, attacker, type);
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
                ? attack.sweep(new net.minecraft.world.phys.Vec3(fromX, fromY, fromZ),
                new net.minecraft.world.phys.Vec3(toX, toY, toZ))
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
        String effect = ctx.getInput(EsEffectNodes.EFFECT_PIN, String.class, "");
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
        EsEffectNodes.defineEffectPin(ctx);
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

    /** The shared half of the two damage entries. */
    public interface DamageEntry extends com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry {
    }

    @Nullable
    private static DamageEvents.Info damageOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        if (context == null) {
            return null;
        }
        DamageEvents.Incoming incoming = context.extra(DamageEvents.Incoming.class);
        return incoming != null ? incoming.info() : context.extra(DamageEvents.Info.class);
    }

    /** Writes the pins both entries share, so a field added later reaches both. */
    private static void publishDamage(ExecContext ctx, @Nullable DamageEvents.Info info) {
        ctx.setOutput("amount", info == null ? 0f : info.amount());
        ctx.setOutput("attacker", info == null ? null : info.attacker());
        ctx.setOutput("origin", info == null ? HitContext.Origin.VANILLA.name() : info.origin().name());
        ctx.setOutput("part", info == null ? "" : info.partName());
        ctx.setOutput("window", info == null || info.hit() == null ? "" : info.hit().window());
    }

    /**
     * <b>This body was damaged</b> — Unreal's {@code OnTakeAnyDamage}, and the event this project
     * had no equivalent of.
     *
     * <p>⚠️⚠️ <b>It fires for the world's damage too.</b> {@code On Hit} only ever fired for our own
     * attack windows and only on the <i>attacker</i>, so a zombie hitting an authored character
     * produced nothing anywhere. Fall damage, a creeper, another mod's spell and our own sword all
     * arrive here, told apart by {@code Origin}.
     *
     * <p>⚠️ After the fact: the health bar already says it, and nothing here can refuse it. To
     * refuse, use {@code On Damage Incoming}.
     */
    @NodeAttribute(name = "es_on_damaged", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnDamaged extends AnnotatedNode implements DamageEntry {

        @ExecOutputPort
        public ExecutionFlow next;
        /** What got through — after armour, not what was swung. */
        @OutputPort
        public float amount;
        /** Who did it. Null for fall damage, drowning, the void. */
        @OutputPort
        public Entity attacker;
        /** {@code VANILLA}, {@code ATTACK_WINDOW}, {@code EFFECT} or {@code SCRIPT}. */
        @OutputPort
        public String origin = "";
        /** Which of this body's hurt volumes, when an attack window named one. Empty otherwise. */
        @OutputPort
        public String part = "";
        /** The attacking window's Name, when there was one. Empty for the world's own damage. */
        @OutputPort
        public String window = "";

        @Override
        public void execute(ExecContext ctx) {
            publishDamage(ctx, damageOf(ctx));
            ctx.flow("next");
        }
    }

    /**
     * <b>This body is about to be damaged</b>, and the graph may refuse it —
     * {@code LivingIncomingDamageEvent}'s moment.
     *
     * <p>⚠️⚠️ <b>There is no "set the amount", deliberately.</b> What a hit is worth is the effect
     * formula's decision (the executions, the vanilla mitigation dials); a second place to change it
     * would be two subsystems quietly disagreeing about this body's armour. Unreal's
     * {@code OnTakeAnyDamage} is read-only for the same reason. Use {@code Cancel Damage} to refuse
     * it outright, and an effect to change what it is worth.
     */
    @NodeAttribute(name = "es_on_damage_incoming", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnDamageIncoming extends AnnotatedNode implements DamageEntry {

        @ExecOutputPort
        public ExecutionFlow next;
        /** What is about to be taken, before this body's own mitigations finish with it. */
        @OutputPort
        public float amount;
        @OutputPort
        public Entity attacker;
        @OutputPort
        public String origin = "";
        @OutputPort
        public String part = "";
        @OutputPort
        public String window = "";

        @Override
        public void execute(ExecContext ctx) {
            publishDamage(ctx, damageOf(ctx));
            ctx.flow("next");
        }
    }

    /**
     * <b>Somebody's attack found this body</b> — the defender's side of {@code On Hit}, which is the
     * attacker's (doc 41 §6.3).
     *
     * <p>{@code blocked} says whether one of this body's volumes stopped it — a shield, a guard — and
     * {@code part} which one was struck. A block used to have an entry of its own and a plain hit
     * none at all, so a body could hear that its shield was struck and never that its head was.
     *
     * <p>⚠️⚠️ <b>Runs before the attacking window's own actions</b> (its effect): a guard raised
     * here — a tag, a block flag — is already there when the effect checks its requirements. That
     * ordering is why a parry can be written as "on take hit, if blocked, grant Parrying".
     *
     * <p>⚠️ Fires on <b>both sides</b>, like {@code On Hit}: gate what the server owns with
     * {@code authority}.
     */
    @NodeAttribute(name = "es_on_take_hit", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnTakeHit extends AnnotatedNode implements HitEntry {

        /** Which attacking window's hits this reacts to, by its Name; empty hears every one. */
        @Option
        public String window = "";

        @ExecOutputPort
        public ExecutionFlow next;
        /** Whose swing it was. */
        @OutputPort
        public Entity attacker;
        /** Which of this body's volumes was struck — {@code Head}, {@code Shield}; empty for the body itself. */
        @OutputPort
        public String part = "";
        @OutputPort
        public Vector3f point;
        /** From the hit point back towards the blade. */
        @OutputPort
        public Vector3f normal;
        /** Whether that volume stopped the attack — its response to the attack was Block. */
        @OutputPort
        public boolean blocked;
        /** False for a re-hit: the window has hit this body before. */
        @OutputPort
        public boolean first;
        /** Whether this side decides. */
        @OutputPort
        public boolean authority;
        /** The attacking window's own Name. */
        @OutputPort
        public String name = "";

        @Override
        public String filter() {
            return optionValue("window", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            Hit hit = hitOf(ctx);
            ctx.setOutput("attacker", hit == null ? null : hit.attacker());
            ctx.setOutput("part", hit == null ? "" : hit.targetPartName());
            ctx.setOutput("point", hit == null ? new Vector3f() : vec(hit.point()));
            ctx.setOutput("normal", hit == null ? new Vector3f(0f, 1f, 0f) : new Vector3f(hit.normal()));
            ctx.setOutput("blocked", hit != null && hit.blocked());
            ctx.setOutput("first", hit == null || hit.firstHitOnTarget());
            ctx.setOutput("authority", hit == null || hit.authority());
            ctx.setOutput("name", hit == null ? "" : hit.window());
            ctx.flow("next");
        }
    }

    /**
     * <b>This body dealt damage</b> — Unreal's {@code OnInstigatedAnyDamage}: whoever's health went
     * down, by whatever this body was the cause of (its swing, its arrow, its effect).
     *
     * <p>Where life steal, a combo meter or "on kill" logic lives: the attacker never heard about the
     * damage it did, only about the hit, and a hit is not damage — a blocked one does none, and
     * neither does one a shield or absorption hearts took all of, so none of those run this.
     *
     * <p>⚠️ Unreal sends it to the instigating <b>controller</b> ({@code AController::InstigatedAnyDamage},
     * {@code Actor.cpp:3476}); here it is the body that caused it — {@code source.getEntity()}, so an
     * arrow's shooter rather than the arrow — because a Minecraft mob has no controller to send it to.
     *
     * <p>⚠️ Server only, because damage is.
     */
    @NodeAttribute(name = "es_on_instigated_any_damage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnInstigatedAnyDamage extends AnnotatedNode implements DamageEntry {

        @ExecOutputPort
        public ExecutionFlow next;
        /** What got through. */
        @OutputPort
        public float amount;
        /** Who took it. */
        @OutputPort
        public Entity victim;
        @OutputPort
        public String origin = "";
        /** Which of the victim's hurt volumes, when an attack window named one. */
        @OutputPort
        public String part = "";
        @OutputPort
        public String window = "";

        @Override
        public void execute(ExecContext ctx) {
            DamageEvents.Info info = damageOf(ctx);
            ctx.setOutput("amount", info == null ? 0f : info.amount());
            ctx.setOutput("victim", info == null ? null : info.victim());
            ctx.setOutput("origin", info == null ? HitContext.Origin.VANILLA.name() : info.origin().name());
            ctx.setOutput("part", info == null ? "" : info.partName());
            ctx.setOutput("window", info == null || info.hit() == null ? "" : info.hit().window());
            ctx.flow("next");
        }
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
}
