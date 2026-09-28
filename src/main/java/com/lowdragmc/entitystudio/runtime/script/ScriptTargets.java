package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Resolves a node's {@code target} pin the way Unreal resolves a {@code Target} pin — and then the
 * one step Unreal does not have to take, because our pin carries a place and the node acts through a
 * <i>component</i> at that place.
 *
 * <h2>What the pin means</h2>
 * <ul>
 *   <li><b>Not wired</b>: the script's owner — the object the script component sits on. Unreal's
 *       {@code self} default; a script that only ever acts on its own character never wires it.</li>
 *   <li><b>Wired, and what arrives is null</b>: <b>null</b>. The caller does nothing and says so
 *       once. Not the owner: a reference to a weapon that has not been set must not quietly turn
 *       "play the weapon's montage" into "play mine" (design doc 14 §7.4.3 — the same rule the
 *       animation blueprint's reference variables follow).</li>
 *   <li><b>Wired to a component</b> ({@link ESTarget}): that exact component when it is the kind the
 *       node needs, otherwise the object it sits on, searched like any other. Unity's rule, where
 *       {@code GetComponent} is the same call on a component as on its object.</li>
 * </ul>
 *
 * Wired-or-not is read off the node model, which is what the graph is; the value alone cannot
 * tell the two apart.
 *
 * <h2>One search, stated once</h2>
 *
 * <p>{@link #component} looks at the target object's own components first and then <b>down</b>,
 * depth-first, nested prefabs included ({@code getComponentInChildren}, doc 42 §7.1). That is one
 * decision for every node rather than one per node: before this, montage and animation-variable
 * nodes searched down, the FX nodes looked only at the object's own components, and which you got
 * depended on which node you had picked up — the shape README §3.0.3 names ("five traversals, three
 * boundary rules, which is not four decisions but zero").
 *
 * <p>Searching <b>up</b> is deliberately not on offer. A node that needs it says so in the graph, by
 * feeding the pin from a node whose name is the question, which is the only way an author can see
 * which way the answer came.
 *
 * <p>The script member nodes (doc 47) follow the same rules — {@code MemberTargets}' component rule is this search,
 * and says what it could not find through the warnings below — and remember what they found, per node, keyed on
 * the tree's structure epoch ({@code MemberTargets.TargetCache}), since the answer changes when a component is added.
 *
 * <p>⚠️ Here it is not cached, and each call is a subtree walk pruned by {@code hasComponentsInSubtree()}. It is
 * the cost of one pin read on one node execution, not of anything per bone; doc 24 §13.2 lists the
 * memo as an open performance item for these nodes.
 */
public final class ScriptTargets {

    /**
     * The pin's id on every node that has one.
     *
     * <p>⚠️⚠️⚠️ <b>Every node that calls anything in this class must declare it.</b>
     * {@code ExecContext.getInput} <b>throws</b> for a port that is not there rather than answering
     * the fallback beside it, and the exception is swallowed by the graph executor — so the node
     * simply stops, mid-graph, with nothing in the log above ground. Three new nodes were written
     * without it in one afternoon (Play Montage and Wait, Overlap Sphere, Apply Effect To Targets)
     * and each one presented as "the attack does nothing".
     */
    public static final String PORT = "target";

    private ScriptTargets() {
    }

    /**
     * <b>The body a movement or controller call aimed at nothing means</b>: the one the hit this run answers struck,
     * else the run's own — so {@code On Take Hit → knock it up} moves what was hit, and a jump pad with no hit to
     * answer pushes itself. Unreal's {@code self} default, and one step before it: a run answering a hit — the
     * attacker's, or the struck body's own — means the body that was struck. The movement nodes' rule, and the mover
     * and controller members' ({@code MemberTargets.drivingBody}).
     */
    @Nullable
    public static Entity bodyOf(@Nullable ScriptContext context) {
        if (context == null) {
            return null;
        }
        Hit hit = context.extra(Hit.class);
        if (hit != null && hit.target() != null) {
            return hit.target();
        }
        return context.hostEntity();
    }

    /**
     * <b>The primitive</b>: what the pin names, before anything is looked up on it — the object or
     * component wired in, or, unwired, the script's owner. The four calls below are the named answers
     * built on it; a node asks for this directly only when its own traversal rule differs from theirs
     * and it says so where a reader can see it (today: {@code Call Custom Script Event}, whose components an
     * object may legitimately have several of).
     */
    @Nullable
    public static ESTarget aimedAt(ExecContext ctx, @Nullable ScriptContext context, String node) {
        return aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node);
    }

    @Nullable
    public static ESTarget aimedAt(EvalContext ctx, @Nullable ScriptContext context, String node) {
        return aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node);
    }

    /**
     * The object a node was aimed at: the one wired in, the object a wired component sits on, or —
     * unwired — the script's owner.
     */
    @Nullable
    public static ESObject of(ExecContext ctx, @Nullable ScriptContext context, String node) {
        return objectOf(aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node), context, node);
    }

    @Nullable
    public static ESObject of(EvalContext ctx, @Nullable ScriptContext context, String node) {
        return objectOf(aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node), context, node);
    }

    /**
     * The component a node acts through: the target itself when it already is one of that kind, else
     * the first one at or below the target object. Null — with one warning per node and target — when
     * there is none, which is the answer every one of these nodes needs and only one of them used to
     * give.
     */
    @Nullable
    public static <T> T component(ExecContext ctx, @Nullable ScriptContext context, String node, Class<T> needed) {
        return componentOf(aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node),
                needed, context, node);
    }

    @Nullable
    public static <T> T component(EvalContext ctx, @Nullable ScriptContext context, String node, Class<T> needed) {
        return componentOf(aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node),
                needed, context, node);
    }

    /**
     * As {@link #component}, without the warning — for a kind of component that is <b>legitimately</b>
     * absent rather than missed. The FX players are the case and so far the only one: they are
     * client-only, so on a server the slot holds an {@code UnknownComponent} and every FX node is a
     * deliberate no-op. A warning there would fire on every server tick of a working prefab.
     *
     * <p>⚠️ A separate method rather than a flag: "may be absent" is a property of the component kind,
     * so it belongs to the call that names that kind, where a reader can see it and ask why.
     */
    @Nullable
    public static <T> T componentIfAny(ExecContext ctx, @Nullable ScriptContext context, String node, Class<T> needed) {
        ESTarget aimed = aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node);
        if (aimed == null) {
            return null;
        }
        if (needed.isInstance(aimed)) {
            return needed.cast(aimed);
        }
        ESObject object = aimed.targetObject();
        return object == null ? null : object.getComponentInChildren(needed);
    }

    /**
     * Every component of a kind at or below the target — the plural of {@link #component}, for the
     * nodes that act on all of them (a morph weight reaches every renderer that carries that shape).
     * Fills the given list, as {@code ESObject.getComponentsInChildren} does and for the same reason.
     */
    public static <T> List<T> components(ExecContext ctx, @Nullable ScriptContext context, String node,
                                         Class<T> needed, List<T> into) {
        return componentsOf(aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node),
                needed, into, context, node);
    }

    public static <T> List<T> components(EvalContext ctx, @Nullable ScriptContext context, String node,
                                         Class<T> needed, List<T> into) {
        return componentsOf(aim(ctx.getNode(), ctx.getInput(PORT, ESTarget.class, null), context, node),
                needed, into, context, node);
    }

    /** What the pin names, before anything is looked up on it. */
    @Nullable
    private static ESTarget aim(@Nullable NodeModel node, @Nullable ESTarget arrived,
                                @Nullable ScriptContext context, String what) {
        if (node == null) {
            // no model to read the wiring off — the one case that is neither "unwired" nor
            // "wired to nothing". Dropping is the failure the design allows; the owner is not
            ESRpc.warnOnce("target-no-model:" + what, "{} ran without a node model, so its target could not be read — the call was dropped", what);
            return null;
        }
        if (!wired(node, PORT)) {
            return context == null ? null : context.owner();
        }
        if (arrived == null) {
            warnNothingArrived(what, context);
        }
        return arrived;
    }

    @Nullable
    private static ESObject objectOf(@Nullable ESTarget aimed, @Nullable ScriptContext context, String what) {
        if (aimed == null) {
            return null;
        }
        ESObject object = aimed.targetObject();
        if (object == null) {
            warnOrphan(what, context);
        }
        return object;
    }

    // ---- what is said when a target is not there: one sentence each, for these nodes and the member nodes ----

    /** A target pin wired, and nothing arrived on it. Keyed on the owner too: two prefabs with the same unset reference each get told. */
    public static void warnNothingArrived(String what, @Nullable ScriptContext context) {
        String owner = ownerName(context);
        ESRpc.warnOnce("target-null:" + what + ":" + owner,
                "{}'s target on '{}' is wired but nothing arrived on it — the call was dropped", what, owner);
    }

    /** A component that is in nothing: reachable through a reference to one that was removed. */
    public static void warnOrphan(String what, @Nullable ScriptContext context) {
        String owner = ownerName(context);
        ESRpc.warnOnce("target-orphan:" + what + ":" + owner,
                "{}'s target on '{}' is a component that is not on any object — the call was dropped", what, owner);
    }

    /**
     * No component of the kind at or below the object aimed at. ⚠️ The message names all three things, because every
     * pair of them is a different mistake: the wrong node, the wrong object, or a prefab that is missing a component.
     */
    public static void warnNoComponent(String what, Class<?> needed, ESObject object) {
        ESRpc.warnOnce("target-no-component:" + what + ":" + needed.getSimpleName() + ":" + object.name(),
                "{} was aimed at '{}', which has no {} at or below it — the call was dropped",
                what, object.name(), needed.getSimpleName());
    }

    @Nullable
    private static <T> T componentOf(@Nullable ESTarget aimed, Class<T> needed,
                                     @Nullable ScriptContext context, String what) {
        if (aimed == null) {
            return null;
        }
        // aimed straight at it — an exposed ESComponent variable, a Get ESComponent output
        if (needed.isInstance(aimed)) {
            return needed.cast(aimed);
        }
        ESObject object = objectOf(aimed, context, what);
        if (object == null) {
            return null;
        }
        T found = object.getComponentInChildren(needed);
        if (found == null) {
            warnNoComponent(what, needed, object);
        }
        return found;
    }

    private static <T> List<T> componentsOf(@Nullable ESTarget aimed, Class<T> needed, List<T> into,
                                            @Nullable ScriptContext context, String what) {
        if (aimed == null) {
            return into;
        }
        if (needed.isInstance(aimed)) {
            into.add(needed.cast(aimed));
            return into;
        }
        ESObject object = objectOf(aimed, context, what);
        if (object == null) {
            return into;
        }
        object.getComponentsInChildren(needed, into);
        if (into.isEmpty()) {
            // ⚠️ Said for the plural too. "None of them" is the same authoring mistake as "not the
            // one", and a morph weight set on a prefab with no renderer under it used to be the one
            // failure in this family with neither a warning nor an output to read.
            warnNoComponent(what, needed, object);
        }
        return into;
    }

    /** The script's owner object by name, for a warning; {@code ?} off a tree. */
    public static String ownerName(@Nullable ScriptContext context) {
        return context == null || context.owner() == null ? "?" : context.owner().name();
    }

    /** Whether the node's target pin has a wire into it. A node without the pin counts as unwired. */
    public static boolean wired(@Nullable NodeModel node) {
        return wired(node, PORT);
    }

    /**
     * The target's <b>ability system component</b> — what every tag, attribute, effect and ability
     * node acts through — with the one warning they all want when it is missing.
     *
     * <p>⚠️ Here rather than three private copies. It was written three times (tags, effects,
     * abilities) before this, and the third was the one that made the point: the answer to "a body
     * with no ability system" has to be the same sentence everywhere, or an author debugging a
     * prefab that is missing the component reads three different stories about it.
     *
     * @param node the node's display name, for the warning
     */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent abilitySystem(
            ExecContext ctx, @Nullable ScriptContext context, String node) {
        return warnIfMissing(node, aimedAt(ctx, context, node));
    }

    /** {@link #abilitySystem(ExecContext, ScriptContext, String)} for a pure node. */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent abilitySystem(
            EvalContext ctx, @Nullable ScriptContext context, String node) {
        return warnIfMissing(node, aimedAt(ctx, context, node));
    }

    @Nullable
    private static com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent warnIfMissing(
            String node, @Nullable ESTarget target) {
        var system = com.lowdragmc.entitystudio.runtime.ability.AbilitySystems.of(target);
        if (system == null) {
            Object object = target == null ? null : target.targetObject();
            com.lowdragmc.entitystudio.runtime.rpc.ESRpc.warnOnce(
                    "no-asc:" + node + ":" + System.identityHashCode(object),
                    "{} asked a body with no Ability System component; it has none — add the "
                            + "component to the prefab whose gameplay state this is meant to touch", node);
        }
        return system;
    }

    /** Whether the named input pin of the node has a wire into it. */
    public static boolean wired(@Nullable NodeModel node, String pin) {
        if (node == null) {
            return false;
        }
        PortModel port = node.getInputsById().get(pin);
        return port != null && !port.getConnectedWires().isEmpty();
    }
}
