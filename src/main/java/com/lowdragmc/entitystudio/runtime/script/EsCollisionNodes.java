package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.Overlap;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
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
        /** The volume itself — Unreal's Overlapped Component. */
        @OutputPort
        public ESComponent overlappedComponent;
        /** The other side's volume itself — Unreal's Other Comp; none when it was a body. */
        @OutputPort
        public ESComponent otherComp;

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
        ctx.setOutput("overlappedComponent", overlap == null ? null : overlap.volume());
        ctx.setOutput("otherComp", overlap == null ? null : overlap.otherVolume());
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
        @OutputPort
        public ESComponent overlappedComponent;
        @OutputPort
        public ESComponent otherComp;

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

    /**
     * <b>The volumes a volume is overlapping right now</b> — Unreal's {@code GetOverlappingComponents}; bodies
     * are not volumes, so a body inside is in {@code Get Overlapping Actors} and not here.
     */
    @NodeAttribute(name = "es_get_overlapping_components", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetOverlappingComponents extends AnnotatedNode {
        /** Which volume. See {@link GetOverlapping#target}. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public List<ESComponent> components;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Overlapping Components", ColliderComponent.class);
            List<ColliderComponent> found = volume == null ? List.of() : volume.overlappingVolumes();
            ctx.setOutput("components", new ArrayList<ESComponent>(found));
            ctx.setOutput("count", found.size());
        }
    }

    /** <b>Whether one volume is inside another right now</b> — Unreal's {@code IsOverlappingComponent}. */
    @NodeAttribute(name = "es_is_overlapping_component", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsOverlappingComponent extends AnnotatedNode {
        /** Which volume. See {@link GetOverlapping#target}. */
        @InputPort
        public ESTarget target;
        /** The other volume — an overlap's Other Comp, a Get ESComponent. */
        @InputPort
        public ESComponent component;
        @OutputPort
        public boolean inside;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Is Overlapping Component", ColliderComponent.class);
            ESComponent other = ctx.getInput("component", ESComponent.class, null);
            ctx.setOutput("inside", volume != null && other instanceof ColliderComponent otherVolume
                    && volume.isOverlapping(otherVolume));
        }
    }

    /**
     * <b>Everything overlapping any part of a body</b> — Unreal's {@code AActor::GetOverlappingActors}, where
     * the node above is the component's: read off the entity-level pairs, so it agrees with On Actor Begin
     * and End Overlap.
     */
    @NodeAttribute(name = "es_get_overlapping_actors_of_actor", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetOverlappingActorsOfActor extends AnnotatedNode {
        /** Whose; unwired, the body this script runs on. */
        @InputPort
        public Entity actor;
        @OutputPort
        public List<Entity> entities;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity actor = actorOf(ctx);
            List<Entity> found = actor == null ? List.of() : Body.of(actor).overlappingEntities();
            ctx.setOutput("entities", new ArrayList<>(found));
            ctx.setOutput("count", found.size());
        }
    }

    /** <b>Whether one body overlaps another</b> — Unreal's {@code AActor::IsOverlappingActor}. */
    @NodeAttribute(name = "es_is_overlapping_actor_of_actor", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsOverlappingActorOfActor extends AnnotatedNode {
        /** Whose; unwired, the body this script runs on. */
        @InputPort
        public Entity actor;
        @InputPort
        public Entity other;
        @OutputPort
        public boolean inside;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity actor = actorOf(ctx);
            Entity other = ctx.getInput("other", Entity.class, null);
            ctx.setOutput("inside", actor != null && other != null && Body.of(actor).isOverlapping(other));
        }
    }

    /** The {@code actor} pin; unwired, the body this script runs on. */
    @Nullable
    private static Entity actorOf(EvalContext ctx) {
        Entity wired = ctx.getInput("actor", Entity.class, null);
        return wired != null ? wired : hostOf(EsScriptEnv.contextOf(ctx));
    }

    @Nullable
    private static Entity actorOf(ExecContext ctx) {
        Entity wired = ctx.getInput("actor", Entity.class, null);
        return wired != null ? wired : hostOf(EsScriptEnv.contextOf(ctx));
    }

    @Nullable
    private static Entity hostOf(@Nullable ScriptContext context) {
        return context == null ? null : context.hostEntity();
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

    // ---- the rest of a volume's settings: Unreal's PrimitiveComponent collision functions ----

    /** <b>Puts a collider on a preset</b> — Unreal's {@code SetCollisionProfileName}: its switch, type and responses become the preset's. */
    @NodeAttribute(name = "es_set_collision_profile_name", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetCollisionProfileName extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Which volume. See {@link SetCollisionEnabled#target}. */
        @InputPort
        public ESTarget target;
        @InputPort
        public String profile = "";
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Set Collision Profile Name");
            String profile = ctx.getInput("profile", String.class, "");
            if (volume != null && profile != null && !profile.isBlank()) {
                volume.setProfile(profile.trim());
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /** <b>The preset a collider follows</b> — Unreal's {@code GetCollisionProfileName}; {@code custom} once edited. */
    @NodeAttribute(name = "es_get_collision_profile_name", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetCollisionProfileName extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public String profile = "";
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Collision Profile Name", ColliderComponent.class);
            ctx.setOutput("profile", volume == null ? "" : volume.profile());
            ctx.setOutput("found", volume != null);
        }
    }

    /** <b>Makes a collider a different kind of thing</b> — Unreal's {@code SetCollisionObjectType}; it becomes Custom. */
    @NodeAttribute(name = "es_set_collision_object_type", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetCollisionObjectType extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String objectType = "";
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Set Collision Object Type");
            String type = ctx.getInput("objectType", String.class, "");
            if (volume != null && type != null && !type.isBlank()) {
                volume.setObjectType(type.trim());
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /** <b>What kind of thing a collider is</b> — Unreal's {@code GetCollisionObjectType}. */
    @NodeAttribute(name = "es_get_collision_object_type", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetCollisionObjectType extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public String objectType = "";
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Collision Object Type", ColliderComponent.class);
            ctx.setOutput("objectType", volume == null ? "" : volume.objectType());
            ctx.setOutput("found", volume != null);
        }
    }

    /** <b>Changes one row of a collider's responses</b> — Unreal's {@code SetCollisionResponseToChannel}. */
    @NodeAttribute(name = "es_set_collision_response_to_channel", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetCollisionResponseToChannel extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String channel = "";
        @InputPort
        public ChannelResponse response = ChannelResponse.BLOCK;
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Set Collision Response To Channel");
            String channel = ctx.getInput("channel", String.class, "");
            ChannelResponse response = ctx.getInput("response", ChannelResponse.class, ChannelResponse.BLOCK);
            if (volume != null && channel != null && !channel.isBlank() && response != null) {
                volume.setResponse(channel.trim(), response);
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /** <b>Sets every row of a collider's responses</b> — Unreal's {@code SetCollisionResponseToAllChannels}. */
    @NodeAttribute(name = "es_set_collision_response_to_all_channels", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetCollisionResponseToAllChannels extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public ChannelResponse response = ChannelResponse.BLOCK;
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx),
                    "Set Collision Response To All Channels");
            ChannelResponse response = ctx.getInput("response", ChannelResponse.class, ChannelResponse.BLOCK);
            if (volume != null && response != null) {
                volume.setResponseToAll(response);
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /** <b>What a collider does about one channel</b> — Unreal's {@code GetCollisionResponseToChannel}. */
    @NodeAttribute(name = "es_get_collision_response_to_channel", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetCollisionResponseToChannel extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public String channel = "";
        @OutputPort
        public ChannelResponse response;
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Collision Response To Channel", ColliderComponent.class);
            String channel = ctx.getInput("channel", String.class, "");
            ctx.setOutput("response", volume == null || channel == null || channel.isBlank() ? ChannelResponse.IGNORE
                    : volume.responseTo(channel.trim()));
            ctx.setOutput("found", volume != null);
        }
    }

    /** <b>Whether a collider reports overlaps</b> — Unreal's {@code SetGenerateOverlapEvents}; off ends the ones it holds. */
    @NodeAttribute(name = "es_set_generate_overlap_events", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetGenerateOverlapEvents extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean generate = true;
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Set Generate Overlap Events");
            if (volume != null) {
                volume.setGenerateOverlapEvents(flag(ctx, "generate"));
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /** <b>Whether a collider reports overlaps</b> — Unreal's {@code GetGenerateOverlapEvents}. */
    @NodeAttribute(name = "es_get_generate_overlap_events", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetGenerateOverlapEvents extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean generate;
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Generate Overlap Events", ColliderComponent.class);
            ctx.setOutput("generate", volume != null && volume.isGeneratingOverlapEvents());
            ctx.setOutput("found", volume != null);
        }
    }

    /**
     * <b>Makes a collider not see one body, or see it again</b> — Unreal's {@code IgnoreActorWhenMoving}, which
     * as there counts for its overlaps as well as its own queries: a thrown knife leaving the hand that threw it.
     */
    @NodeAttribute(name = "es_ignore_actor_when_moving", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IgnoreActorWhenMoving extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Entity actor;
        @InputPort
        public boolean shouldIgnore = true;
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Ignore Actor When Moving");
            Entity actor = ctx.getInput("actor", Entity.class, null);
            if (volume != null && actor != null) {
                volume.ignoreWhenOverlapping(actor, flag(ctx, "shouldIgnore"));
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /** <b>The bodies a collider does not see</b> — Unreal's {@code Get Move Ignore Actors}. */
    @NodeAttribute(name = "es_get_move_ignore_actors", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMoveIgnoreActors extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public List<Entity> entities;
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Move Ignore Actors", ColliderComponent.class);
            ctx.setOutput("entities", volume == null ? new ArrayList<>() : new ArrayList<>(volume.ignoredWhenOverlapping()));
            ctx.setOutput("found", volume != null);
        }
    }

    /** <b>Makes a collider see every body again</b> — Unreal's {@code Clear Move Ignore Actors}. */
    @NodeAttribute(name = "es_clear_move_ignore_actors", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ClearMoveIgnoreActors extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Clear Move Ignore Actors");
            if (volume != null) {
                volume.clearIgnoredWhenOverlapping();
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /**
     * <b>Makes a collider not see one other collider, or see it again</b> — Unreal's
     * {@code IgnoreComponentWhenMoving}: Ignore Actor When Moving for one part of a body rather than all of it.
     */
    @NodeAttribute(name = "es_ignore_component_when_moving", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IgnoreComponentWhenMoving extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        /** The collider to leave out — an overlap's Other Comp, a Get ESComponent. */
        @InputPort
        public ESComponent component;
        @InputPort
        public boolean shouldIgnore = true;
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Ignore Component When Moving");
            ESComponent other = ctx.getInput("component", ESComponent.class, null);
            if (volume != null && other instanceof ColliderComponent otherVolume) {
                volume.ignoreVolumeWhenOverlapping(otherVolume, flag(ctx, "shouldIgnore"));
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    /** <b>The colliders a collider does not see</b> — Unreal's {@code Get Move Ignore Components}. */
    @NodeAttribute(name = "es_get_move_ignore_components", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMoveIgnoreComponents extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public List<ESComponent> components;
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Move Ignore Components", ColliderComponent.class);
            ctx.setOutput("components", volume == null ? new ArrayList<ESComponent>()
                    : new ArrayList<ESComponent>(volume.ignoredVolumesWhenOverlapping()));
            ctx.setOutput("found", volume != null);
        }
    }

    /** <b>Makes a collider see every collider again</b> — Unreal's {@code Clear Move Ignore Components}. */
    @NodeAttribute(name = "es_clear_move_ignore_components", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ClearMoveIgnoreComponents extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean found;

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = colliderOf(ctx, EsScriptEnv.contextOf(ctx), "Clear Move Ignore Components");
            if (volume != null) {
                volume.clearIgnoredVolumesWhenOverlapping();
            }
            ctx.setOutput("found", volume != null);
            ctx.flow("next");
        }
    }

    // ---- a body's own switches: Unreal's actor-level ones ----

    /**
     * <b>Takes a body out of collision, or puts it back</b> — Unreal's {@code SetActorEnableCollision}: its
     * body and every volume it carries leave every query and every overlap, which end on the spot. Vanilla
     * movement is not touched.
     */
    @NodeAttribute(name = "es_set_actor_enable_collision", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetActorEnableCollision extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Whose; unwired, the body this script runs on. */
        @InputPort
        public Entity actor;
        @InputPort
        public boolean enabled = true;

        @Override
        public void execute(ExecContext ctx) {
            Entity actor = actorOf(ctx);
            if (actor != null) {
                Body.of(actor).setCollisionEnabled(flag(ctx, "enabled"));
            }
            ctx.flow("next");
        }
    }

    /** <b>Whether a body takes part in collision</b> — Unreal's {@code GetActorEnableCollision}. */
    @NodeAttribute(name = "es_get_actor_enable_collision", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetActorEnableCollision extends AnnotatedNode {
        @InputPort
        public Entity actor;
        @OutputPort
        public boolean enabled;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity actor = actorOf(ctx);
            ctx.setOutput("enabled", actor != null && Body.of(actor).isCollisionEnabled());
        }
    }

    /**
     * <b>Whether triggers notice a body</b> — {@code SetGenerateOverlapEvents} on a Pawn's capsule, which ours
     * is not a component to call it on: off, no volume sees the body and the pairs it is in end at once.
     * Its own volumes keep their own switches.
     */
    @NodeAttribute(name = "es_set_body_generate_overlap_events", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetBodyGenerateOverlapEvents extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Entity actor;
        @InputPort
        public boolean generate = true;

        @Override
        public void execute(ExecContext ctx) {
            Entity actor = actorOf(ctx);
            if (actor != null) {
                Body.of(actor).setGenerateOverlapEvents(flag(ctx, "generate"));
            }
            ctx.flow("next");
        }
    }
}
