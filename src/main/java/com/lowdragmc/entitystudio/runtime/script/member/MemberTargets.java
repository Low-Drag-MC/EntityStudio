package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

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
 * type's pin ({@link #adapted} — a body is picked by its entity), one that is legitimately absent on a
 * server and says nothing when it is ({@link Rule#quiet}).
 */
public final class MemberTargets {

    /** How to find what a member is called on. */
    public interface Rule {

        /** The target pin's type, or null for no pin: the run says what the target is. */
        @Nullable
        TypeHandle pin(Class<?> owner);

        /** Unwired — or no pin — as the run means it. Adds nothing when there is nothing. */
        void unwired(@Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into);

        /** What a wired value means. {@code value} is never null here. */
        void wired(Object value, @Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into);

        /** Whether an object, or a component of any kind, of the tree may be wired into the pin. */
        default boolean takesTreeReferences() {
            return false;
        }

        /** Absence is normal — an FX player on a server — so nothing is said when there is no target. */
        default boolean quiet() {
            return false;
        }

        /** Whether an unwired pin means the script's own, which its label then says. A plain value has no "own". */
        default boolean ownWhenUnwired() {
            return true;
        }

        /** What the pin means, for the node's description. */
        default Component describe(Class<?> owner, boolean each) {
            return Component.translatable(ownWhenUnwired() ? "es.node.member.target.own" : "es.node.member.target.plain",
                    owner.getSimpleName());
        }
    }

    private static final Map<Class<?>, Rule> REGISTERED = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Rule> RESOLVED = new ConcurrentHashMap<>();

    private MemberTargets() {
    }

    /**
     * A class's own rule, for it and everything that extends or implements it — unless something nearer
     * registers one.
     */
    public static void register(Class<?> type, Rule rule) {
        REGISTERED.put(type, rule);
        RESOLVED.clear();
    }

    /** The rule for a member declared on {@code owner}: its own, the nearest supertype's, else the default. */
    public static Rule ruleFor(Class<?> owner) {
        return RESOLVED.computeIfAbsent(owner, MemberTargets::resolve);
    }

    private static Rule resolve(Class<?> owner) {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            Rule own = REGISTERED.get(c);
            if (own != null) {
                return own;
            }
            for (Class<?> implemented : c.getInterfaces()) {
                Rule inherited = REGISTERED.get(implemented);
                if (inherited != null) {
                    return inherited;
                }
            }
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
        if (source != ESObject.class && source != ESComponent.class && source != ESTarget.class
                || destination == ESComponent.class) {
            return false;
        }
        return ESComponent.class.isAssignableFrom(destination) || ruleFor(destination).takesTreeReferences();
    }

    // ---- self, for a DefaultToSelf parameter ----

    /** Whether a parameter of this type has a "self" to default to: the owner object, or the body the script runs on. */
    static boolean hasSelf(Class<?> type) {
        return type.isAssignableFrom(ESObject.class) || type.isAssignableFrom(Entity.class);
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
        public void unwired(@Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
            if (context != null && context.owner() != null) {
                search(context.owner(), owner, each, into);
            }
        }

        @Override
        public void wired(Object value, @Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
            if (owner.isInstance(value)) {
                into.add(value);
            } else if (value instanceof ESTarget target && target.targetObject() != null) {
                search(target.targetObject(), owner, each, into);
            }
        }

        @Override
        public boolean takesTreeReferences() {
            return true;
        }

        @Override
        public Component describe(Class<?> owner, boolean each) {
            return Component.translatable(each ? "es.node.member.target.each" : "es.node.member.target.component",
                    owner.getSimpleName());
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static void search(ESObject object, Class<?> owner, boolean each, List<Object> into) {
            if (each) {
                // the list takes whatever is of the owner's kind; the cast only erases what Java cannot say
                object.getComponentsInChildren((Class) owner, (List) into);
            } else {
                Object found = object.getComponentInChildren(owner);
                if (found != null) {
                    into.add(found);
                }
            }
        }
    }

    /** An object of the tree; unwired, the script's owner. */
    private static final Rule OBJECT = new Rule() {
        @Override
        public TypeHandle pin(Class<?> owner) {
            return EsScriptTypeHandles.OBJECT;
        }

        @Override
        public void unwired(@Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
            if (context != null && owner.isInstance(context.owner())) {
                into.add(context.owner());
            }
        }

        @Override
        public void wired(Object value, @Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
            Object object = value instanceof ESTarget target ? target.targetObject() : null;
            if (owner.isInstance(object)) {
                into.add(object);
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

        @Override
        public void unwired(@Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
        }

        @Override
        public void wired(Object value, @Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
            if (owner.isInstance(value)) {
                into.add(value);
            }
        }

        @Override
        public boolean ownWhenUnwired() {
            return false;
        }
    }

    /**
     * No pin: the run supplies the target — Unreal's {@code WorldContext}, filled in and hidden. A tree's
     * timers are the tree the script runs on, and there is no other one to aim at.
     */
    public static Rule fromRun(Function<ScriptContext, Object> supplier, boolean quiet) {
        return new Rule() {
            @Override
            @Nullable
            public TypeHandle pin(Class<?> owner) {
                return null;
            }

            @Override
            public void unwired(@Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
                Object target = context == null ? null : supplier.apply(context);
                if (owner.isInstance(target)) {
                    into.add(target);
                }
            }

            @Override
            public void wired(Object value, @Nullable ScriptContext context, Class<?> owner, boolean each,
                              List<Object> into) {
                unwired(context, owner, each, into);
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
     * @param adapter     a wired value to the target, or null
     * @param self        the run's own, or null
     * @param description what the pin means, for the node's description
     */
    public static Rule adapted(TypeHandle pin, Function<Object, Object> adapter,
                               Function<ScriptContext, Object> self, Component description) {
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
            public void unwired(@Nullable ScriptContext context, Class<?> owner, boolean each, List<Object> into) {
                Object own = context == null ? null : self.apply(context);
                if (own != null) {
                    wired(own, context, owner, each, into);
                }
            }

            @Override
            public void wired(Object value, @Nullable ScriptContext context, Class<?> owner, boolean each,
                              List<Object> into) {
                Object target = owner.isInstance(value) ? value : adapter.apply(value);
                if (owner.isInstance(target)) {
                    into.add(target);
                }
            }
        };
    }

    // ---- saying what went wrong, once ----

    /** A wired target that brought nothing: the call is dropped. */
    static void warnNothingArrived(Rule rule, String node, @Nullable ScriptContext context) {
        if (!rule.quiet()) {
            String owner = ownerName(context);
            WarnOnce.warn("member-target-null:" + node + ":" + owner,
                    "{}'s target on '{}' is wired but nothing arrived on it — the call was dropped", node, owner);
        }
    }

    /** No target found: unwired with no self, or an object without the component. */
    static void warnNotFound(Rule rule, String node, Class<?> owner, @Nullable ScriptContext context) {
        if (!rule.quiet()) {
            String where = ownerName(context);
            WarnOnce.warn("member-target-none:" + node + ":" + owner.getName() + ":" + where,
                    "{} on '{}' found no {} to act on — the call was dropped", node, where, owner.getSimpleName());
        }
    }

    private static String ownerName(@Nullable ScriptContext context) {
        return context == null || context.owner() == null ? "?" : context.owner().name();
    }
}
