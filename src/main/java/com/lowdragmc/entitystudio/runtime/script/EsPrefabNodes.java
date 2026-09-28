package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Getting about the object model from a script</b> — the half that was missing.
 *
 * <p>What a script could do before was reach around <i>inside</i> its own tree: an object by name, a
 * component on one. What it could not do at all was cross the two boundaries that matter:
 *
 * <ul>
 *   <li><b>Up out of the tree</b> — the entity a prefab is mounted on was reachable only as
 *       "mine", and which prefab a tree even <i>is</i> was not reachable at all.</li>
 *   <li><b>Back down into another one</b> — nothing took an {@code Entity} as an input. KilaGraph's
 *       {@code mc/*} library hands out entities all day (in a radius, under the crosshair, the
 *       nearest player) and every one of them was a dead end here.</li>
 * </ul>
 *
 * <p>So the world search stays KilaGraph's, and this is the bridge: {@link GetEntityPrefab} and
 * {@link FindComponentOnEntity} take an entity and give back the tree; the way back — an object's host entity,
 * its prefab, its mount — and the tree itself (parent, children, root, the switches, where it is) are
 * {@code ESObject}'s and {@code ESTransform}'s script functions (doc 47).
 *
 * <h2>⚠️ Two rules that are easy to get wrong here</h2>
 *
 * <p><b>These values do not outlive the run.</b> An {@code ESObject}, an {@code ESComponent}, an
 * {@code Entity} handed out here is the live thing, and the runner drops what a run published as
 * soon as nothing is pending (doc 24 §14.4 — we have no GC to null a reference to a destroyed
 * object). Keep an id or a reference across ticks, not one of these.
 *
 * <p><b>The searches say which way they go.</b> {@code getComponentInChildren} and
 * {@code getComponentInParent} answer different questions — what is under me, what am I inside —
 * and are not interchangeable. A node that searches upward says so in its name; the ones that search downward are the
 * {@code Get ESComponent}s that already existed.
 */
public final class EsPrefabNodes {

    /** With the other script nodes. */
    private static final String GROUP = "es_script";

    private EsPrefabNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    // ---- around the tree ----

    /**
     * The nearest component of a kind <b>at or above</b> this object — the other direction from
     * {@code Get ESComponent}, and the one that finds the character's mover from a bone.
     *
     * <p>⚠️ Stops after the object that begins a nested prefab: from inside a mounted sword, the
     * sword's own components are yours and the character's are not (README §3.0.3).
     */
    @NodeAttribute(name = "es_get_component_in_parent", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetComponentInParent extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public ESComponent component;
        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            EsScriptNodes.defineComponentTypePin(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get ESComponent In Parent");
            String id = ctx.getInput(EsScriptNodes.TYPE_PIN, String.class, "");
            ESComponent found = from == null ? null
                    : from.getComponentInParent(ESComponent.class,
                            candidate -> EsScriptNodes.matchesType(candidate, id));
            ctx.setOutput("component", found);
            ctx.setOutput("ok", found != null);
        }
    }

    // ---- across to the entity, and back ----

    /**
     * The prefabs on an entity — <b>this is the way in</b> from anything KilaGraph's world library
     * found. {@code mount} empty gives every mount's root in order; naming one gives that one.
     */
    @NodeAttribute(name = "es_get_entity_prefabs", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetEntityPrefab extends AnnotatedNode {
        /** Whose. Unwired, this script's own host — the same entity {@code Get Host Entity} gives. */
        @InputPort
        public Entity entity;
        /** Which mount, {@code body}; empty for all of them. */
        @InputPort
        public String mount = "";
        @OutputPort
        public List<ESObject> roots;
        /** The mount ids, in the same order as {@code roots}. */
        @OutputPort
        public List<String> mounts;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            ESEntityRuntime runtime = runtimeOf(ctx, "Get Entity Prefabs");
            String wanted = ctx.getInput("mount", String.class, "");
            List<ESObject> roots = new ArrayList<>();
            List<String> mounts = new ArrayList<>();
            if (runtime != null) {
                for (String id : runtime.mountIds()) {
                    if (wanted != null && !wanted.isEmpty() && !wanted.equals(id)) {
                        continue;
                    }
                    PrefabInstance tree = runtime.instance(id);
                    if (tree != null) {
                        roots.add(tree.root());
                        mounts.add(id);
                    }
                }
            }
            ctx.setOutput("roots", roots);
            ctx.setOutput("mounts", mounts);
            ctx.setOutput("count", roots.size());
        }
    }

    /**
     * A component of a kind anywhere on an entity — every mount of it, a driving one first.
     * {@code ESEntityRuntime.find}'s question: "which one describes this entity".
     */
    @NodeAttribute(name = "es_find_component_on_entity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FindComponentOnEntity extends AnnotatedNode {
        @InputPort
        public Entity entity;
        @OutputPort
        public ESComponent component;
        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            EsScriptNodes.defineComponentTypePin(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ESEntityRuntime runtime = runtimeOf(ctx, "Find ESComponent On Entity");
            String id = ctx.getInput(EsScriptNodes.TYPE_PIN, String.class, "");
            // ⚠️ find, not findAll: the ranking this node's whole point is ("a driving mount first")
            // lives in find. Walking findAll and taking the first took mount order instead, so an
            // observing prefab attached before the driving one answered for the entity.
            ESComponent found = runtime == null ? null
                    : runtime.find(ESComponent.class, candidate -> EsScriptNodes.matchesType(candidate, id));
            ctx.setOutput("component", found);
            ctx.setOutput("ok", found != null);
        }
    }

    /** Every component of a kind on an entity, across its mounts. */
    @NodeAttribute(name = "es_find_components_on_entity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FindComponentsOnEntity extends AnnotatedNode {
        @InputPort
        public Entity entity;
        @OutputPort
        public List<ESComponent> components;
        @OutputPort
        public int count;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            EsScriptNodes.defineComponentTypePin(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ESEntityRuntime runtime = runtimeOf(ctx, "Find ESComponents On Entity");
            String id = ctx.getInput(EsScriptNodes.TYPE_PIN, String.class, "");
            List<ESComponent> found = new ArrayList<>();
            if (runtime != null) {
                for (ESComponent candidate : runtime.findAll(ESComponent.class, new ArrayList<>())) {
                    if (EsScriptNodes.matchesType(candidate, id)) {
                        found.add(candidate);
                    }
                }
            }
            ctx.setOutput("components", found);
            ctx.setOutput("count", found.size());
        }
    }

    /**
     * The entity an {@code entity} pin names, or — unwired — the script's own host. Null when the
     * entity carries no prefab at all, which is most entities and not an error.
     */
    @Nullable
    private static ESEntityRuntime runtimeOf(EvalContext ctx, String what) {
        Entity entity = ctx.getInput("entity", Entity.class, null);
        if (entity == null) {
            if (ScriptTargets.wired(ctx.getNode(), "entity")) {
                // wired to nothing: the same rule the target pin follows, and for the same reason
                return null;
            }
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            entity = context == null ? null : context.hostEntity();
        }
        return entity == null ? null : ESEntityRuntime.of(entity);
    }
}
