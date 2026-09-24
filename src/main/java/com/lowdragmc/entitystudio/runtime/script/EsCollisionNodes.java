package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.Overlap;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A volume's own events and switch, from a graph</b> — its overlaps and whether it is on
 * (doc 41 §4, §6). Asking the layer a question is {@link EsCollisionQueryNodes}.
 *
 * <h2>⚠️ Asking is not deciding</h2>
 *
 * <p>These run wherever the script runs, both sides included. <b>Acting</b> on an answer — damage,
 * knockback, anything another player can see — is the server's; the {@code Has Authority} gate
 * belongs between the event and the consequence, not around the switch.
 */
public final class EsCollisionNodes {

    public static final String GROUP = "es_collision";

    private EsCollisionNodes() {
    }

    public static void init() {
    }

    /**
     * The collider a node acts on — {@link ScriptTargets#component}: at or below the target, so aimed
     * at a prefab root it finds the volume on a bone child, and it warns once when there is none.
     */
    @Nullable
    private static ColliderComponent colliderOf(ExecContext ctx, @Nullable ScriptContext context,
                                                String node) {
        return ScriptTargets.component(ctx, context, node, ColliderComponent.class);
    }

    private static boolean flag(ExecContext ctx, String port) {
        Boolean value = ctx.getInput(port, Boolean.class, false);
        return value != null && value;
    }

    // ---- overlap, as a pair ----

    /** The shared half of the two volume overlap entries — which volume's overlaps this one hears. */
    public interface OverlapEntry extends com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry {
        /** The object name of the volume this is limited to; empty hears every volume on the tree. */
        String filter();
    }

    /** What an overlap run carries — the {@link Overlap} the delegate was handed, read whole. */
    @Nullable
    private static Overlap overlapOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Overlap.class);
    }

    /**
     * <b>Something walked into one of this body's volumes</b> — Unreal's
     * {@code OnComponentBeginOverlap}.
     *
     * <p>⚠️⚠️ Paired with {@link OnOverlapEnd}: an attack's {@code On Hit} reports an event, this pair
     * reports a <b>state</b> — standing in fire, holding a beam on a target, being inside a trigger —
     * and anything that has to stop when the body leaves needs the other half.
     *
     * <p>⚠️ The volume has to have <b>Overlap Events</b> on, and so does the other side when it is a
     * volume (Unreal's rule). Both volumes of a pair hear it — a trigger and the blade that entered
     * it both run their own. Fires on <b>both sides</b>; gate what the server owns.
     */
    @NodeAttribute(name = "es_on_overlap_begin", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnOverlapBegin extends AnnotatedNode implements OverlapEntry {

        /** Which volume's overlaps, by its object's Name; empty hears every volume on this tree. */
        @Option
        public String volume = "";

        @ExecOutputPort
        public ExecutionFlow next;
        /** What walked in. */
        @OutputPort
        public Entity other;
        /** The volume it walked into, so one handler can serve several. */
        @OutputPort
        public String name = "";
        /** The other side's volume, by its object's Name; empty when it was a body that walked in. */
        @OutputPort
        public String otherPart = "";

        @Override
        public String filter() {
            return optionValue("volume", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            publishOverlap(ctx, overlapOf(ctx));
            ctx.flow("next");
        }
    }

    /** Writes the pins both volume entries share, so a field added later reaches both. */
    private static void publishOverlap(ExecContext ctx, @Nullable Overlap overlap) {
        ctx.setOutput("other", overlap == null ? null : overlap.other());
        ctx.setOutput("name", overlap == null ? "" : volumeName(overlap.volume()));
        ctx.setOutput("otherPart", overlap == null ? "" : volumeName(overlap.otherVolume()));
    }

    /**
     * <b>Something stopped overlapping one of this body's volumes</b> — Unreal's
     * {@code OnComponentEndOverlap}.
     *
     * <p>⚠️⚠️ It also fires for reasons that are not movement — the volume switched off, losing its
     * pose, released. Unreal's rule too; the alternative is a door left open because what opened it
     * stopped existing.
     */
    @NodeAttribute(name = "es_on_overlap_end", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnOverlapEnd extends AnnotatedNode implements OverlapEntry {

        /** Which volume's overlaps, by its object's Name; empty hears every volume on this tree. */
        @Option
        public String volume = "";

        @ExecOutputPort
        public ExecutionFlow next;
        /** What left — still handed over when it has been removed from the world, so a count can be taken back. */
        @OutputPort
        public Entity other;
        @OutputPort
        public String name = "";
        @OutputPort
        public String otherPart = "";

        @Override
        public String filter() {
            return optionValue("volume", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            publishOverlap(ctx, overlapOf(ctx));
            ctx.flow("next");
        }
    }

    /**
     * <b>This body started overlapping another</b> — Unreal's {@code OnActorBeginOverlap}: the first
     * pair between the two, whichever of its volumes (or its body) and whichever of theirs.
     *
     * <p>⚠️⚠️ <b>The other side hears it too.</b> A pig that walks into a trigger is told it did, with
     * no volume of its own and no script on the trigger's tree — the half the volume events alone
     * never had. Never between a body and itself.
     *
     * <p>⚠️ Fires on <b>both sides</b>; gate what the server owns.
     */
    @NodeAttribute(name = "es_on_actor_begin_overlap", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnActorBeginOverlap extends AnnotatedNode
            implements com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry {

        @ExecOutputPort
        public ExecutionFlow next;
        /** The other body. */
        @OutputPort
        public Entity other;

        @Override
        public void execute(ExecContext ctx) {
            Overlap overlap = overlapOf(ctx);
            ctx.setOutput("other", overlap == null ? null : overlap.other());
            ctx.flow("next");
        }
    }

    /**
     * <b>This body stopped overlapping another</b> — Unreal's {@code OnActorEndOverlap}: the last pair
     * between the two ended, including because one of them left the world or switched its collision
     * off.
     */
    @NodeAttribute(name = "es_on_actor_end_overlap", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnActorEndOverlap extends AnnotatedNode
            implements com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry {

        @ExecOutputPort
        public ExecutionFlow next;
        /** The other body — still handed over when it has been removed from the world. */
        @OutputPort
        public Entity other;

        @Override
        public void execute(ExecContext ctx) {
            Overlap overlap = overlapOf(ctx);
            ctx.setOutput("other", overlap == null ? null : overlap.other());
            ctx.flow("next");
        }
    }

    /** The object a volume sits on, which is what an author named it by. */
    static String volumeName(@Nullable ColliderComponent volume) {
        var owner = volume == null ? null : volume.owner();
        return owner == null ? "" : owner.name();
    }

    /**
     * <b>Everything inside a volume right now</b> — Unreal's {@code GetOverlappingActors}, read off the
     * set the volume keeps, so it agrees with the events. Not a query: empty unless the volume has
     * Overlap Events on.
     */
    @NodeAttribute(name = "es_get_overlapping", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetOverlapping extends AnnotatedNode {
        /** Which volume: a collider, or an object to find one at or below; unwired, the owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public List<Entity> entities;
        /** How many — so the commonest question needs no list node. */
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Overlapping Actors", ColliderComponent.class);
            List<Entity> found = volume == null ? List.of() : volume.overlapping();
            ctx.setOutput("entities", new ArrayList<>(found));
            ctx.setOutput("count", found.size());
        }
    }

    /** <b>Whether one body is inside a volume right now</b> — Unreal's {@code IsOverlappingActor}. */
    @NodeAttribute(name = "es_is_overlapping", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsOverlapping extends AnnotatedNode {
        /** Which volume. See {@link GetOverlapping#target}. */
        @InputPort
        public ESTarget target;
        /** Who to ask about. */
        @InputPort
        public Entity other;
        @OutputPort
        public boolean inside;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Is Overlapping Actor", ColliderComponent.class);
            Entity who = ctx.getInput("other", Entity.class, null);
            ctx.setOutput("inside", volume != null && who != null && volume.isOverlapping(who));
        }
    }

    // ---- the switch ----

    /**
     * <b>Turns a collider on or off</b> — Unreal's {@code SetCollisionEnabled}; at runtime it wins over
     * any open borrow (doc 41 §4.3). A volume that is off is invisible to attacks, traces and overlaps.
     *
     * <p>⚠️⚠️⚠️ <b>Do NOT gate this on authority.</b> The switch is not replicated — Unreal's is not
     * either — because a script runs on every copy of the entity; putting it behind
     * {@code Switch Has Authority} is the one way to make the two sides disagree.
     */
    @NodeAttribute(name = "es_set_collision_enabled", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetCollisionEnabled extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Which volume: a collider, or an object to find one at or below; unwired, the owner. */
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean enabled = true;
        /** False when there was no collider to switch. */
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ColliderComponent volume = colliderOf(ctx, context, "Set Collision Enabled");
            if (volume != null) {
                volume.setCollisionEnabled(flag(ctx, "enabled"));
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /**
     * <b>Lights a collider for a while without owning its switch</b> (doc 41 §4.3) — what an attack
     * window does to its blades, from a graph: on while any borrow is open, back to its switch when the
     * last one is returned, so two things lighting one volume cannot switch each other off. Ours; Unreal
     * only has {@code SetCollisionEnabled}, which is the other way in and still here.
     *
     * <p>⚠️ Keep the lease and return it: a lease never returned is a volume left on.
     */
    @NodeAttribute(name = "es_borrow_collision", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BorrowCollision extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Which volume: a collider, or an object to find one at or below; unwired, the owner. */
        @InputPort
        public ESTarget target;
        /** What {@code Return Collision} takes; nothing when there was no collider. */
        @OutputPort
        public CollisionLease lease;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Borrow Collision");
            ctx.setOutput("lease", volume == null ? null : volume.lease());
            ctx.flow("next");
        }
    }

    /** <b>Gives a borrowed switch back</b>; returning one twice, or nothing, is harmless. */
    @NodeAttribute(name = "es_return_collision", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ReturnCollision extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public CollisionLease lease;

        @Override
        public void execute(ExecContext ctx) {
            CollisionLease held = ctx.getInput("lease", CollisionLease.class, null);
            if (held != null) {
                held.close();
            }
            ctx.flow("next");
        }
    }

    /** <b>Whether a collider is on right now</b> — the reading half of {@link SetCollisionEnabled}, borrows included. */
    @NodeAttribute(name = "es_is_collision_enabled", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsCollisionEnabled extends AnnotatedNode {
        /** Which volume. See {@link SetCollisionEnabled#target}. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean enabled;
        /** Told apart from {@code enabled}: "off" and "not found" are different problems with one symptom. */
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Is Collision Enabled", ColliderComponent.class);
            ctx.setOutput("enabled", volume != null && volume.isCollisionEnabled());
            ctx.setOutput("found", volume != null);
        }
    }
}
