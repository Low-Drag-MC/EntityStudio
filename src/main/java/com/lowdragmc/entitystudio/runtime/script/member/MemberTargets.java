package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a member is called on</b> — the {@code Target} pin of a {@code Call Function}, {@code Get} or
 * {@code Set} node, per class: what the pin is, what it means left unwired, and what a wired value means.
 * Unreal's {@code Target} pin, {@code DefaultToSelf} and {@code WorldContext}
 * ({@code CallFunctionHandler.cpp:711-763}) answered once per class instead of once per function.
 *
 * <p>The rules follow the ones every hand-written node here already followed ({@code ScriptTargets}):
 * unwired is the script's own; wired but nothing arrived is <b>not</b> the script's own — the call is
 * dropped and said once — because a reference to a weapon that was never set must not quietly turn into
 * "do it to me".
 *
 * <table>
 *   <tr><th>class</th><th>rule</th></tr>
 *   <tr><td>a component</td><td>{@link #components}: the pin is the component's class and also takes an
 *       object, or any component, of the tree; the answer is the first of the kind at or below the object
 *       (every one of them for an {@code each} function) — {@code GetComponent} on an object, as Unity has
 *       it. Unwired, the script's owner object.</td></tr>
 *   <tr><td>{@code ESObject}</td><td>the object; unwired, the script's owner.</td></tr>
 *   <tr><td>anything else</td><td>{@link #plain}: the pin is the class, and a value of it is the target.
 *       Unwired is nothing.</td></tr>
 * </table>
 *
 * <p>A class that means something else registers its own ({@link #register}): a target the run supplies with
 * no pin at all ({@link #fromRun} — a tree's timers, Unreal's {@code WorldContext}), one that rides on another
 * type's pin ({@link #adapted} — a body is picked by its entity), what drives a body, found from it on every call
 * ({@link #drivingBody} — its mover, its controller), one that is legitimately absent on a server and says nothing
 * when it is ({@link Rule#quiet}).
 *
 * <p>⚠️ Asked on every call, so a rule answers out of the node's {@link TargetCache} where it can: the component
 * under an object is looked for once per change of that object's structure, not once per call.
 */
public final class MemberTargets {

    /** No targets. */
    static final Object[] NONE = new Object[0];

    /** How to find what a member is called on. */
    public interface Rule {

        /** The target pin's type, or null for no pin: the run says what the target is. */
        @Nullable
        TypeHandle pin(Class<?> owner);

        /**
         * What a call on {@code owner} is made on, or null for nothing. {@code wired} is what arrived on the pin — null
         * when there is no pin or it is unwired, which means the run's own; a wired pin that brought nothing never
         * gets this far.
         */
        @Nullable
        Object target(@Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache);

        /**
         * Everything an {@code each} member is called on — the one target, unless the rule knows of several. The
         * array is not changed afterwards: a call made through it may run this same node again.
         */
        default Object[] targets(
                @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
            Object one = target(wired, context, owner, cache);
            return one == null ? NONE : cache.one(one);
        }

        /** Whether an object, or a component of any kind, of the tree may be wired into the pin. */
        default boolean takesTreeReferences() {
            return false;
        }

        /** Absence is normal — an FX player on a server — so nothing is said when there is no target. */
        default boolean quiet() {
            return false;
        }

        /**
         * Whether an unwired pin means the script's own, which its label then says, for a member of {@code owner}. A
         * plain value has no "own"; nor has the bare {@code ESComponent}, which names no kind to look for.
         */
        default boolean ownWhenUnwired(Class<?> owner) {
            return true;
        }

        /** What the pin means, for the node's description. */
        default Component describe(Class<?> owner, boolean each) {
            return Component.translatable(
                    ownWhenUnwired(owner) ? "es.node.member.target.own" : "es.node.member.target.plain",
                    MemberDocs.name(owner));
        }

        /**
         * Says once that a call on {@code owner} found nothing to be made on — never asked of a {@link #quiet} rule.
         *
         * @param wired what arrived on the pin, as {@link #target} was given it
         * @param what  the member's name, as the warning says it
         */
        default void warnNone(@Nullable Object wired, ScriptContext context, Class<?> owner, String what) {
            String where = ScriptTargets.ownerName(context);
            WarnOnce.warn(
                    "target-none:" + what + ":" + where,
                    "{} on '{}' found no {} to act on — the call was dropped",
                    what,
                    where,
                    owner.getSimpleName());
        }

        /**
         * Whether a graph of {@code graphType} has a target for the class's members at all — their menu entries are
         * left out of every other kind of graph. Unreal's menu offers a function whose target defaults to self only
         * to Blueprints of that class ({@code GameplayAbility}'s own functions in an ability's graph). Everywhere,
         * unless {@link #onlyIn} says otherwise.
         */
        default boolean availableIn(Class<?> graphType) {
            return true;
        }

        /**
         * The rule a graph of {@code graphType} aims by — this one, unless {@link #perGraph} says a kind of graph
         * aims differently: an Animation Blueprint's reads the mover it animates, a script's the body it runs on.
         */
        default Rule inGraph(Class<?> graphType) {
            return this;
        }
    }

    /**
     * A rule that answers as another does wherever it says nothing of its own — what {@link #perGraph} and
     * {@link #onlyIn} are made of, so a question added to {@link Rule} later is forwarded rather than answered with
     * its default by a wrapper that did not know of it.
     */
    private abstract static class Forwarding implements Rule {
        protected final Rule rule;

        Forwarding(Rule rule) {
            this.rule = rule;
        }

        @Override
        @Nullable
        public TypeHandle pin(Class<?> owner) {
            return rule.pin(owner);
        }

        @Override
        @Nullable
        public Object target(
                @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
            return rule.target(wired, context, owner, cache);
        }

        @Override
        public Object[] targets(
                @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
            return rule.targets(wired, context, owner, cache);
        }

        @Override
        public boolean takesTreeReferences() {
            return rule.takesTreeReferences();
        }

        @Override
        public boolean quiet() {
            return rule.quiet();
        }

        @Override
        public boolean ownWhenUnwired(Class<?> owner) {
            return rule.ownWhenUnwired(owner);
        }

        @Override
        public Component describe(Class<?> owner, boolean each) {
            return rule.describe(owner, each);
        }

        @Override
        public void warnNone(@Nullable Object wired, ScriptContext context, Class<?> owner, String what) {
            rule.warnNone(wired, context, owner, what);
        }

        @Override
        public boolean availableIn(Class<?> graphType) {
            return rule.availableIn(graphType);
        }

        @Override
        public Rule inGraph(Class<?> graphType) {
            return rule.inGraph(graphType);
        }
    }

    /**
     * {@code inIt} in graphs of {@code graphType} and its subclasses, {@code elsewhere} in every other — one class
     * aimed two ways by two kinds of graph: an Animation Blueprint's pin takes the mover it reads, as Unreal's takes a
     * {@code UMoverComponent}, where a script's takes the body the mover moves.
     */
    public static Rule perGraph(Class<?> graphType, Rule inIt, Rule elsewhere) {
        return new Forwarding(elsewhere) {
            @Override
            public boolean availableIn(Class<?> type) {
                return inGraph(type).availableIn(type);
            }

            @Override
            public Rule inGraph(Class<?> type) {
                return graphType.isAssignableFrom(type) ? inIt.inGraph(type) : elsewhere.inGraph(type);
            }
        };
    }

    /** The rule a graph of {@code graphType} aims a member declared on {@code owner} by. */
    public static Rule ruleFor(Class<?> owner, Class<?> graphType) {
        return ruleFor(owner).inGraph(graphType);
    }

    /**
     * {@code rule}, for graphs of {@code graphType} and its subclasses alone — a class whose target only one kind of
     * graph's run has: an ability activation's, a calculation run's.
     */
    public static Rule onlyIn(Class<?> graphType, Rule rule) {
        return new Forwarding(rule) {
            @Override
            public boolean availableIn(Class<?> type) {
                return graphType.isAssignableFrom(type) && rule.availableIn(type);
            }
        };
    }

    /** {@code rule}, offered in every kind of graph but {@code graphType} and its own kinds. */
    public static Rule notIn(Class<?> graphType, Rule rule) {
        return new Forwarding(rule) {
            @Override
            public boolean availableIn(Class<?> type) {
                return !graphType.isAssignableFrom(type) && rule.availableIn(type);
            }
        };
    }

    /**
     * {@code rule}, except that an unwired pin means what the run was started for when it is one of the class — the
     * input component whose handler is running, wherever in the tree the script is — and {@code rule}'s own only when
     * it is not.
     */
    public static Rule runFirst(Function<ScriptContext, Object> fromRun, Rule rule) {
        return new Forwarding(rule) {
            @Override
            @Nullable
            public Object target(
                    @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
                Object own = wired == null && context != null ? fromRun.apply(context) : null;
                return owner.isInstance(own) ? own : rule.target(wired, context, owner, cache);
            }

            @Override
            public Object[] targets(
                    @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
                Object own = wired == null && context != null ? fromRun.apply(context) : null;
                return owner.isInstance(own) ? cache.one(own) : rule.targets(wired, context, owner, cache);
            }

            /** Still first in every kind of graph: what aims the call there is this, around that graph's rule. */
            @Override
            public Rule inGraph(Class<?> graphType) {
                Rule inIt = rule.inGraph(graphType);
                return inIt == rule ? this : runFirst(fromRun, inIt);
            }
        };
    }

    /**
     * A pin of the class that, left unwired, means the run's own — Unreal's {@code DefaultToSelf} Target of a class's
     * public function in that class's own Blueprint: an ability's Get Cooldown Time Remaining in its own graph, aimed at
     * itself unless another ability is wired in.
     *
     * <p>⚠️ The pin and the reading of a wired value are {@link #plain}'s, but nothing else is: a {@link Forwarding} round
     * it would hand its own {@code inGraph} — the plain rule — to {@link #runFirst}, which would wrap that instead and say
     * the pin means nothing when unwired.
     */
    public static Rule pinOrRun(Function<ScriptContext, Object> fromRun) {
        return runFirst(fromRun, new Rule() {
            @Override
            public TypeHandle pin(Class<?> owner) {
                return PLAIN.pin(owner);
            }

            @Override
            @Nullable
            public Object target(
                    @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
                return PLAIN.target(wired, context, owner, cache);
            }
        });
    }

    /**
     * <b>What a node found last time</b>, kept for its next call — one per member node (per node and executor, in a
     * graph a crowd shares: {@link MemberCallScope}), so a script calling a component's method every tick does not
     * search the tree every tick.
     *
     * <p>A component found under an object stays found while the object's structure does:
     * {@code ESObject.structureEpoch} is bumped, on the object and every ancestor, by every add, remove, reorder and
     * reparent below it — the same number the ticking list and the replication slots are rebuilt on. An adapted
     * value stays while its source is the same object.
     *
     * <p>⚠️ What the node was last aimed at is held until it is aimed elsewhere or its runner goes with its tree —
     * one of each per node, never more: an entity a script last aimed at stays reachable from here after it is
     * removed, for that long and no longer. A notify's runner is the asset's, not a tree's, and is dropped when the
     * client leaves the world ({@code ScriptNotifyRunner.releaseClientSide}).
     */
    public static final class TargetCache {
        @Nullable
        private ESObject oneAt;

        @Nullable
        private Class<?> oneType;

        private int oneEpoch;

        @Nullable
        private Object one;

        @Nullable
        private ESObject allAt;

        @Nullable
        private Class<?> allType;

        private int allEpoch;
        private Object[] all = NONE;

        @Nullable
        private Object single;

        private Object[] singleArray = NONE;

        @Nullable
        private Object adaptedFrom;

        @Nullable
        private Object adapted;

        /** The first {@code type} at or below {@code object}, or null. */
        @Nullable
        public Object componentBelow(ESObject object, Class<?> type) {
            int epoch = object.structureEpoch();
            if (object != oneAt || type != oneType || epoch != oneEpoch) {
                one = object.getComponentInChildren(type);
                oneAt = object;
                oneType = type;
                oneEpoch = epoch;
            }
            return one;
        }

        /** Every {@code type} at or below {@code object}, in tree order. */
        public Object[] componentsBelow(ESObject object, Class<?> type) {
            int epoch = object.structureEpoch();
            if (object != allAt || type != allType || epoch != allEpoch) {
                all = object.getComponentsInChildren(type, new ArrayList<>()).toArray();
                allAt = object;
                allType = type;
                allEpoch = epoch;
            }
            return all;
        }

        /** {@code value} as the only target. */
        public Object[] one(Object value) {
            if (value != single) {
                singleArray = new Object[] {value};
                single = value;
            }
            return singleArray;
        }

        /** What {@code adapter} makes of {@code source}, made again only for another source. */
        @Nullable
        public Object adapt(Object source, Function<Object, Object> adapter) {
            if (source != adaptedFrom) {
                adapted = adapter.apply(source);
                adaptedFrom = source;
            }
            return adapted;
        }
    }

    private static final Map<Class<?>, Rule> REGISTERED = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Rule> RESOLVED = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Rule> REGISTERED_OWN = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Rule> RESOLVED_OWN = new ConcurrentHashMap<>();

    private MemberTargets() {}

    /**
     * A class's own rule, for it and everything that extends or implements it — unless something nearer
     * registers one.
     */
    public static void register(Class<?> type, Rule rule) {
        REGISTERED.put(type, rule);
        RESOLVED.clear();
        // a class with no rule of its own for its hidden parameters fills them by this one
        RESOLVED_OWN.clear();
    }

    /**
     * What a hidden parameter of a class is filled with — the run's own object, in the kind of graph that runs as one, with
     * no pin: the activation an ability task waits in, where the class's members take any ability wired into their
     * Target pin. For it and everything that extends or implements it; a class without one fills its hidden parameters
     * by the rule its members are aimed by ({@link #register}).
     */
    public static void registerOwn(Class<?> type, Rule rule) {
        REGISTERED_OWN.put(type, rule);
        RESOLVED_OWN.clear();
    }

    /** The rule for a member declared on {@code owner}: its own, the nearest supertype's, else the default. */
    public static Rule ruleFor(Class<?> owner) {
        return RESOLVED.computeIfAbsent(owner, MemberTargets::resolve);
    }

    /**
     * What a hidden parameter of {@code owner} is filled by ({@link #registerOwn}): its own rule, the nearest supertype's,
     * else the rule its members are aimed by.
     */
    public static Rule ownRuleFor(Class<?> owner) {
        return RESOLVED_OWN.computeIfAbsent(owner, type -> {
            Rule own = nearest(REGISTERED_OWN, type);
            return own != null ? own : ruleFor(type);
        });
    }

    /** {@code registered}'s rule for {@code owner} or its nearest supertype, or null. */
    @Nullable
    private static Rule nearest(Map<Class<?>, Rule> registered, Class<?> owner) {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            Rule own = registered.get(c);
            if (own != null) {
                return own;
            }
            for (Class<?> implemented : c.getInterfaces()) {
                Rule inherited = registered.get(implemented);
                if (inherited != null) {
                    return inherited;
                }
            }
        }
        return null;
    }

    private static Rule resolve(Class<?> owner) {
        Rule registered = nearest(REGISTERED, owner);
        if (registered != null) {
            return registered;
        }
        if (ESComponent.class.isAssignableFrom(owner)) {
            return components(false);
        }
        if (ESObject.class.isAssignableFrom(owner)) {
            return OBJECT;
        }
        return plain(false);
    }

    /**
     * Whether a member node's pin of type {@code destination} may take a wire carrying {@code source} although
     * Java would not assign one to the other: a pin of one kind of component takes an object, or a component
     * of any kind, of the tree — the value is resolved when the node runs, as a target pin's is. A pin of any
     * component at all takes only a component: there is no one kind to look for below an object.
     */
    public static boolean acceptsTreeReference(Class<?> destination, Class<?> source) {
        // any of the tree's, however exactly it is typed: Break Hit Result's Component is a ColliderComponent pin
        if (!ESTarget.class.isAssignableFrom(source) || destination == ESComponent.class) {
            return false;
        }
        return ESComponent.class.isAssignableFrom(destination)
                || ruleFor(destination).takesTreeReferences();
    }

    // ---- self, for a DefaultToSelf parameter ----

    /**
     * Whether a parameter of this type has a "self" to default to: the owner object, the body the script runs on, or
     * what the run is — the ability whose graph it is ({@link LatentHost}).
     */
    static boolean hasSelf(Class<?> type) {
        return type.isAssignableFrom(ESObject.class)
                || type.isAssignableFrom(Entity.class)
                || LatentHost.class.isAssignableFrom(type);
    }

    /** The script's self as a parameter of {@code type} wants it, or null. */
    @Nullable
    static Object selfFor(Class<?> type, @Nullable ScriptContext context) {
        if (context == null) {
            return null;
        }
        if (type.isAssignableFrom(ESObject.class)) {
            return context.owner();
        }
        if (type.isInstance(context.latent())) {
            // what the run is — the ability whose graph it is, Unreal's self in an ability Blueprint
            return context.latent();
        }
        return type.isAssignableFrom(Entity.class) ? context.hostEntity() : null;
    }

    // ---- the rules ----

    /**
     * A component of the tree: the pin is its class; an object, or a component of another kind, is searched
     * at and below for the first of this kind — every one for an {@code each} function.
     *
     * @param quiet for a component that is legitimately missing — FX on a server
     */
    public static Rule components(boolean quiet) {
        return quiet ? QUIET_COMPONENTS : COMPONENTS;
    }

    private static final Rule COMPONENTS = new ComponentRule(false);
    private static final Rule QUIET_COMPONENTS = new ComponentRule(true);

    private record ComponentRule(boolean quiet) implements Rule {
        @Override
        public TypeHandle pin(Class<?> owner) {
            return PinTypes.componentHandle(owner);
        }

        @Override
        @Nullable
        public Object target(
                @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
            if (owner.isInstance(wired)) {
                return wired;
            }
            // unwired, a component of the very kind running the graph is that one — Unreal's self: an Animation
            // Blueprint's own montages, not the first blueprint found on its object
            if (wired == null && context != null && !anyKind(owner) && owner.isInstance(context.component())) {
                return context.component();
            }
            ESObject at = anyKind(owner) ? null : searchedFrom(wired, context);
            return at == null ? null : cache.componentBelow(at, owner);
        }

        @Override
        public Object[] targets(
                @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
            if (owner.isInstance(wired)) {
                return cache.one(wired);
            }
            ESObject at = anyKind(owner) ? null : searchedFrom(wired, context);
            return at == null ? NONE : cache.componentsBelow(at, owner);
        }

        /**
         * A member of every component — declared on {@code ESComponent} itself: there is no one kind to look for below
         * an object, so the component has to be wired in, as Unreal's component functions want their target; unwired
         * is nothing, and the pin takes a component only ({@link #acceptsTreeReference}).
         */
        private static boolean anyKind(Class<?> owner) {
            return owner == ESComponent.class;
        }

        @Override
        public boolean ownWhenUnwired(Class<?> owner) {
            return !anyKind(owner);
        }

        /** Unwired, the script's owner; wired, the object a reference names. */
        @Nullable
        private static ESObject searchedFrom(@Nullable Object wired, @Nullable ScriptContext context) {
            if (wired == null) {
                return context == null ? null : context.owner();
            }
            return wired instanceof ESTarget target ? target.targetObject() : null;
        }

        /** The hand-written nodes' sentences ({@code ScriptTargets}): a removed component, or none of the kind below. */
        @Override
        public void warnNone(@Nullable Object wired, ScriptContext context, Class<?> owner, String what) {
            ESObject at = anyKind(owner) ? null : searchedFrom(wired, context);
            if (at != null) {
                ScriptTargets.warnNoComponent(what, owner, at);
            } else if (wired instanceof ESTarget && !anyKind(owner)) {
                ScriptTargets.warnOrphan(what, context);
            } else {
                Rule.super.warnNone(wired, context, owner, what);
            }
        }

        @Override
        public boolean takesTreeReferences() {
            return true;
        }

        @Override
        public Component describe(Class<?> owner, boolean each) {
            if (anyKind(owner)) {
                return Component.translatable("es.node.member.target.plain", MemberDocs.name(owner));
            }
            return Component.translatable(
                    each ? "es.node.member.target.each" : "es.node.member.target.component", MemberDocs.name(owner));
        }
    }

    /** An object of the tree; unwired, the script's owner. */
    private static final Rule OBJECT = new Rule() {
        @Override
        public TypeHandle pin(Class<?> owner) {
            return EsScriptTypeHandles.OBJECT;
        }

        @Override
        @Nullable
        public Object target(
                @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
            Object object = wired == null
                    ? context == null ? null : context.owner()
                    : wired instanceof ESTarget target ? target.targetObject() : null;
            return owner.isInstance(object) ? object : null;
        }

        @Override
        public void warnNone(@Nullable Object wired, ScriptContext context, Class<?> owner, String what) {
            if (wired instanceof ESTarget) {
                ScriptTargets.warnOrphan(what, context);
            } else {
                Rule.super.warnNone(wired, context, owner, what);
            }
        }

        @Override
        public boolean takesTreeReferences() {
            return true;
        }

        @Override
        public Component describe(Class<?> owner, boolean each) {
            return Component.translatable("es.node.member.target.object");
        }
    };

    /**
     * A component the body has one of, found by its own search rather than below the object — from wherever on the
     * body the script is, as a weapon's script reaches its wearer's: a motion warping component, an ability system.
     * The pin is the component's own and takes an object, or a component of any kind, of the tree; unwired, the
     * search starts from the script's owner.
     *
     * @param find   the search, from an object or a component of one; null for none
     * @param advice what to do about a body that has none, said once with the member's name
     */
    public static Rule searched(Function<ESTarget, Object> find, String advice) {
        return new Rule() {
            @Override
            public TypeHandle pin(Class<?> owner) {
                return PinTypes.componentHandle(owner);
            }

            @Override
            @Nullable
            public Object target(
                    @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
                if (owner.isInstance(wired)) {
                    return wired;
                }
                ESTarget from = wired == null
                        ? context == null ? null : context.owner()
                        : wired instanceof ESTarget target ? target : null;
                Object found = from == null ? null : find.apply(from);
                return owner.isInstance(found) ? found : null;
            }

            @Override
            public boolean takesTreeReferences() {
                return true;
            }

            @Override
            public void warnNone(@Nullable Object wired, ScriptContext context, Class<?> owner, String what) {
                if (wired instanceof ESTarget target && target.targetObject() == null) {
                    ScriptTargets.warnOrphan(what, context);
                    return;
                }
                String where = ScriptTargets.ownerName(context);
                WarnOnce.warn(
                        "target-none:" + what + ":" + where,
                        "{} on '{}' asked a body with no {} — {}",
                        what,
                        where,
                        owner.getSimpleName(),
                        advice);
            }

            @Override
            public Component describe(Class<?> owner, boolean each) {
                return Component.translatable("es.node.member.target.searched", MemberDocs.name(owner));
            }
        };
    }

    /**
     * What drives a body — the mover moving it, the controller steering it — found from the body: the entity wired in;
     * unwired, the one the hit this run answers struck, else the run's own ({@code ScriptTargets.bodyOf}), as every
     * movement node aims. Looked up on every call and never kept: which mover or controller drives a body changes
     * with what is mounted on it, and a controller that stopped steering it must not keep being told what to do.
     *
     * @param find   the thing driving a body, or null for none; handed the member's class, which a family of classes
     *               behind one rule tells apart by — a mover's settings bundles
     * @param advice what to do about a body that has none, said once with the member's name
     */
    public static Rule drivingBody(BiFunction<Entity, Class<?>, Object> find, String advice) {
        return new Rule() {
            @Override
            public TypeHandle pin(Class<?> owner) {
                return KGTypeHandles.ENTITY;
            }

            @Override
            @Nullable
            public Object target(
                    @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
                Entity body =
                        wired instanceof Entity entity ? entity : wired == null ? ScriptTargets.bodyOf(context) : null;
                Object found = body == null ? null : find.apply(body, owner);
                return owner.isInstance(found) ? found : null;
            }

            @Override
            public void warnNone(@Nullable Object wired, ScriptContext context, Class<?> owner, String what) {
                Entity body =
                        wired instanceof Entity entity ? entity : wired == null ? ScriptTargets.bodyOf(context) : null;
                if (body == null) {
                    Rule.super.warnNone(wired, context, owner, what);
                    return;
                }
                if (ESEntityRuntime.of(body) == null) {
                    // a body with no prefab at all — a vanilla zombie a hit struck — has none by nature, and no prefab
                    // to add one to: answering nothing is the whole answer, as the tag nodes this replaced gave it
                    return;
                }
                String where = ScriptTargets.ownerName(context);
                WarnOnce.warn(
                        "target-none:" + what + ":" + where,
                        "{} on '{}' was aimed at a body with no {} driving it " + "— {}",
                        what,
                        where,
                        owner.getSimpleName(),
                        advice);
            }

            @Override
            public Component describe(Class<?> owner, boolean each) {
                return Component.translatable("es.node.member.target.driving", MemberDocs.name(owner));
            }
        };
    }

    /**
     * A value of the class itself; unwired means none.
     *
     * @param quiet for a value that is legitimately missing — an FX playback on a server
     */
    public static Rule plain(boolean quiet) {
        return quiet ? QUIET_PLAIN : PLAIN;
    }

    private static final Rule PLAIN = new PlainRule(false);
    private static final Rule QUIET_PLAIN = new PlainRule(true);

    private record PlainRule(boolean quiet) implements Rule {
        @Override
        public TypeHandle pin(Class<?> owner) {
            return PinTypes.resolve(owner, "").handle();
        }

        /** What arrived, read as the pin carries the class — a tag rides as its name — as a parameter of it would be. */
        @Override
        @Nullable
        public Object target(
                @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
            if (wired == null || owner.isInstance(wired)) {
                return wired;
            }
            Object read = PinTypes.resolve(owner, "").java(wired);
            return owner.isInstance(read) ? read : null;
        }

        @Override
        public boolean ownWhenUnwired(Class<?> owner) {
            return false;
        }
    }

    /**
     * No pin: the run supplies the target — Unreal's {@code WorldContext}, filled in and hidden. A tree's
     * timers are the tree the script runs on, and there is no other one to aim at; the run's own queries are the
     * run's context itself.
     *
     * @param supplier called on every call, so it should hand over something that already exists; a pull with no
     *                 run behind it — the editor drawing a pin — hands it {@link ScriptContext#STANDALONE}, which
     *                 answers as a world with nothing in it would
     */
    public static Rule fromRun(Function<ScriptContext, Object> supplier, boolean quiet) {
        return new Rule() {
            @Override
            @Nullable
            public TypeHandle pin(Class<?> owner) {
                return null;
            }

            @Override
            @Nullable
            public Object target(
                    @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
                Object target = supplier.apply(context != null ? context : ScriptContext.STANDALONE);
                return owner.isInstance(target) ? target : null;
            }

            @Override
            public boolean quiet() {
                return quiet;
            }
        };
    }

    /**
     * The target rides on another type's pin — Unreal's {@code SetActorEnableCollision} is aimed at an actor,
     * and our body facade is picked by its entity. Unwired, whatever the run's own is.
     *
     * @param pin         the pin's type
     * @param adapter     a wired value to the target, or null — made again only when the value is another one
     * @param self        the run's own, or null
     * @param description what the pin means, for the node's description
     */
    public static Rule adapted(
            TypeHandle pin,
            Function<Object, Object> adapter,
            Function<ScriptContext, Object> self,
            Component description) {
        return new Rule() {
            @Override
            public TypeHandle pin(Class<?> owner) {
                return pin;
            }

            @Override
            public Component describe(Class<?> owner, boolean each) {
                return description;
            }

            @Override
            @Nullable
            public Object target(
                    @Nullable Object wired, @Nullable ScriptContext context, Class<?> owner, TargetCache cache) {
                Object source = wired != null ? wired : context == null ? null : self.apply(context);
                if (source == null || owner.isInstance(source)) {
                    return source;
                }
                Object target = cache.adapt(source, adapter);
                return owner.isInstance(target) ? target : null;
            }
        };
    }
}
