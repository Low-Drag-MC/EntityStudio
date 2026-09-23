package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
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
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a script asks the query layer</b> — doc 28 §6, at the level an author works in.
 *
 * <h2>An attack volume is a collider, so a swing asks its own collider</h2>
 *
 * <p>{@link OverlapCollider} takes no shape pins, and that is the design rather than an economy: the
 * blade's arc is authored as a {@code collider} on the blade's bone, with the channel and the
 * response table an author already filled in, and it is already in the world following that bone.
 * Asking it what it currently touches needs no second description of the same shape — which is
 * Unreal's arrangement too, where an {@code AnimNotifyState} sweeps the weapon's own collision
 * primitive rather than one typed into the notify.
 *
 * <p>{@link Trace} is the other shape of question: a line between two points, for the cases with no
 * volume of their own — an arrow's flight, a camera looking for something in the way, a check that
 * there is line of sight.
 *
 * <h2>⚠️ Asking is not deciding</h2>
 *
 * <p>Both run wherever the script runs, both sides included, because a client predicting its own
 * swing has to be able to ask. <b>Acting</b> on the answer — damage, knockback, anything another
 * player can see — is the server's, and a graph that applies damage from a client's answer is a
 * graph that lets a client decide everyone else's health. The usual {@code Has Authority} gate
 * belongs between the question and the consequence, not around the question.
 */
public final class EsCollisionNodes {

    public static final String GROUP = "es_collision";

    private EsCollisionNodes() {
    }

    public static void init() {
    }

    /**
     * The collider a node acts on — {@link ScriptTargets#component}, like every other node that acts
     * through one.
     *
     * <p>⚠️⚠️ This used to walk {@code target.components()} by hand, which looks at the target object
     * and <b>nothing below it</b>. Every rig in this repository mounts its volumes on bone children —
     * {@code SwordCharacterExample.addBladeVolume} puts the blade's collider on the blade joint — so
     * aimed at a prefab root, which is what an unwired pin means, it found nothing, answered "hit
     * nothing", and said so nowhere. {@code ScriptTargets.component} searches at or below the target
     * and warns once per node when there is none; the hand-rolled version predates it.
     */
    @Nullable
    private static ColliderComponent colliderOf(ExecContext ctx, @Nullable ScriptContext context,
                                                String node) {
        return ScriptTargets.component(ctx, context, node, ColliderComponent.class);
    }

    private static String channel(ExecContext ctx, String port, String fallback) {
        String value = ctx.getInput(port, String.class, fallback);
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static Vector3f vec(ExecContext ctx, String port) {
        Vector3f value = ctx.getInput(port, Vector3f.class, null);
        return value == null ? new Vector3f() : value;
    }

    private static net.minecraft.world.phys.Vec3 point(Vector3f v) {
        return new net.minecraft.world.phys.Vec3(v.x, v.y, v.z);
    }

    private static boolean flag(ExecContext ctx, String port) {
        Boolean value = ctx.getInput(port, Boolean.class, false);
        return value != null && value;
    }

    private static final Quaternionf UPRIGHT = new Quaternionf();

    // ---- overlap, as a pair ----

    /**
     * What an {@code On Overlap} run carries — the volume and what walked into or out of it.
     *
     * <p>A record rather than two pins fished out of the context for the reason {@code Hit} is one:
     * an entry node reads it whole, and a second field added later reaches every node that wants it
     * without a second lookup path.
     */
    public record Overlap(ColliderComponent volume, Entity other, boolean begin) {
    }

    /** The shared half of the two overlap entries — which volume's overlaps this one hears. */
    public interface OverlapEntry extends com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry {
        /** The object name of the volume this is limited to; empty hears every volume on the tree. */
        String filter();
    }

    @Nullable
    private static Overlap overlapOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Overlap.class);
    }

    /**
     * <b>Something walked into one of this body's volumes</b> — Unreal's
     * {@code OnComponentBeginOverlap}.
     *
     * <p>⚠️⚠️ <b>Paired with {@link OnOverlapEnd}, and that is the point of it.</b> An attack's
     * {@code On Hit} reports an event that happened and has nothing to say afterwards; this pair
     * reports a <b>state</b>, which is what standing in fire, holding a beam on a target and being
     * inside a trigger all are. Anything that has to stop when the body leaves needs the other half.
     *
     * <p>⚠️ The volume has to have <b>Overlap Events</b> switched on. Off is the default here, unlike
     * Unreal's, and the reason is not that Box3D cannot produce the pairs — it can, and our volumes
     * are already sensors. It is that a pig carries no volume of ours and so is not in that world at
     * all, which makes the sweep over ordinary entities the part that costs, and that part is per
     * volume per tick whatever the backend does. See {@code ColliderComponent}.
     *
     * <p>⚠️ Fires on <b>both sides</b>, like every other collision event: colliders are placed on
     * the client too. Gate anything the server owns with {@code Switch Has Authority}.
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

        @Override
        public String filter() {
            return optionValue("volume", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            Overlap overlap = overlapOf(ctx);
            ctx.setOutput("other", overlap == null ? null : overlap.other());
            ctx.setOutput("name", overlap == null ? "" : volumeName(overlap.volume()));
            ctx.flow("next");
        }
    }

    /**
     * <b>Something stopped overlapping one of this body's volumes</b> — Unreal's
     * {@code OnComponentEndOverlap}.
     *
     * <p>⚠️⚠️ <b>It also fires for reasons that are not movement</b>, and a graph has to be written
     * for that: the volume being switched off, losing the pose that placed it, or being released all
     * end every overlap they were holding. That is Unreal's rule too — <i>"End all overlaps that
     * exist, in case GetGenerateOverlapEvents() was true last tick"</i> — and the alternative is a
     * door that stays open because the thing that opened it stopped existing.
     */
    @NodeAttribute(name = "es_on_overlap_end", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnOverlapEnd extends AnnotatedNode implements OverlapEntry {

        /** Which volume's overlaps, by its object's Name; empty hears every volume on this tree. */
        @Option
        public String volume = "";

        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What left.
         *
         * <p>⚠️ Still handed over when the body has been removed from the world — it is the object
         * that was inside, and a graph keeping a count has to be able to take it back off. Ask
         * {@code Is Alive} if that matters.
         */
        @OutputPort
        public Entity other;
        @OutputPort
        public String name = "";

        @Override
        public String filter() {
            return optionValue("volume", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            Overlap overlap = overlapOf(ctx);
            ctx.setOutput("other", overlap == null ? null : overlap.other());
            ctx.setOutput("name", overlap == null ? "" : volumeName(overlap.volume()));
            ctx.flow("next");
        }
    }

    /** The object a volume sits on, which is what an author named it by. */
    static String volumeName(@Nullable ColliderComponent volume) {
        var owner = volume == null ? null : volume.owner();
        return owner == null ? "" : owner.name();
    }

    /**
     * <b>Everything inside a volume right now</b> — Unreal's {@code GetOverlappingActors}, read off
     * the set the volume already keeps.
     *
     * <p>⚠️⚠️ <b>Not a query.</b> {@code Overlap Collider} asks the world and costs a sweep;
     * this reads what {@code On Overlap Begin} / {@code End} have been maintaining, so it is free
     * and — more importantly — it <b>agrees with those events</b>. A graph that counted begins and
     * ends by hand and a graph that asked here would otherwise be able to disagree, which is a bug
     * nobody could reproduce.
     *
     * <p>⚠️ Empty unless the volume has <b>Overlap Events</b> switched on: with it off nothing is
     * being maintained, and answering with a fresh sweep would make this node silently mean two
     * different things.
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
                    "Get Overlapping", ColliderComponent.class);
            List<Entity> found = volume == null ? List.of() : volume.overlapping();
            ctx.setOutput("entities", new ArrayList<>(found));
            ctx.setOutput("count", found.size());
        }
    }

    /**
     * <b>Whether one body is inside a volume right now</b> — Unreal's {@code IsOverlappingActor}.
     *
     * <p>Reads the same maintained set {@link GetOverlapping} does; see its note about why that is
     * not the same as asking the world.
     */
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
                    "Is Overlapping", ColliderComponent.class);
            Entity who = ctx.getInput("other", Entity.class, null);
            ctx.setOutput("inside", volume != null && who != null && volume.overlapping().contains(who));
        }
    }

    // ---- the switch ----

    /**
     * <b>Turns a collider on or off</b> — Unreal's {@code SetCollisionEnabled}.
     *
     * <p>A volume that is off is invisible to attacks, traces and overlaps alike. That is what makes
     * a shield that only blocks while raised, a hurt box that opens on a boss's weak point, and a
     * trigger that arms itself once.
     *
     * <p>⚠️⚠️ <b>Two states, not Unreal's four.</b> {@code ECollisionEnabled}'s {@code PhysicsOnly}
     * and {@code QueryAndPhysics} name simulation — a body that pushes and is pushed — and this
     * layer has none of that by construction. On is Unreal's {@code QueryOnly}; off is
     * {@code NoCollision}.
     *
     * <p>⚠️⚠️⚠️ <b>Do NOT gate this on authority.</b> The flag is not replicated — Unreal's is not
     * either ({@code UPrimitiveComponent} has no {@code DOREPLIFETIME} at all) — because a script
     * runs on <b>every</b> copy of the entity and a montage plays on all of them, so an ordinary
     * graph path already switches both sides. Putting this behind {@code Switch Has Authority} is
     * the one way to make them disagree, and the symptom is a client showing hits the server
     * refuses, which reads as lag rather than as a bug.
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

    /** <b>Whether a collider is switched on</b> — the reading half of {@link SetCollisionEnabled}. */
    @NodeAttribute(name = "es_is_collision_enabled", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsCollisionEnabled extends AnnotatedNode {
        /** Which volume. See {@link SetCollisionEnabled#target}. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean enabled;
        /**
         * ⚠️ Told apart from {@code enabled} on purpose: a collider that is not there reads as off,
         * and "off" and "not found" are different problems with the same symptom.
         */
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

    // ---- the two questions ----

    /**
     * <b>Everything an attack volume is touching right now.</b>
     *
     * <p>Called from inside a montage's attack window, once a tick, with the blade's own collider.
     * Answers nothing while the volume is out of the world — a bone-mounted collider outside a
     * posed window, which on a server is most of the time and is exactly the state
     * {@code ServerPoseEvaluation} decides.
     */
    @NodeAttribute(name = "es_overlap_collider", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OverlapCollider extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * The volume to ask with: a collider, or an object to find one at or below; unwired, the
         * script's owner.
         *
         * <p>⚠️ <b>One pin, not two.</b> There was a second {@code collider} pin beside this one,
         * from before {@link ESTarget} existed — and a pin that takes a component as readily as an
         * object is exactly what it was introduced to remove ("without a second pin, a cast node, or
         * a node that quietly ignores half of what it is given").
         */
        @InputPort
        public ESTarget target;
        /** What kind of volume to look for. The other body's hurt boxes, ordinarily. */
        @InputPort
        public String targetChannel = CollisionChannels.HURT_ID;
        /** Off, so a swing does not begin by hitting the body it is swung from. */
        @InputPort
        public boolean includeSelf = false;
        @OutputPort
        public List<Entity> entities;
        /** False when nothing was touched — <b>and</b> when the volume was not in the world at all. */
        @OutputPort
        public boolean hit;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ColliderComponent volume = colliderOf(ctx, context, "Overlap Collider");
            List<Entity> found = new ArrayList<>(1);
            if (volume != null) {
                // ⚠️ Before asking, not after. A collider ticks after the animation that moves it,
                // and this node runs earlier — from a script component at DEFAULT order, or from an
                // attack notify fired inside the animation update. Without the pull, every swing
                // would be tested against last tick's blade.
                volume.syncNow();
            }
            if (volume != null && volume.isInWorld()) {
                Entity host = volume.host();
                Level level = host == null ? null : host.level();
                if (level != null) {
                    found.addAll(CollisionQueries.overlap(level, volume.shape(),
                            volume.worldPositionAbsolute(), volume.worldRotation(),
                            volume.channel(), channel(ctx, "targetChannel", CollisionChannels.HURT_ID),
                            flag(ctx, "includeSelf") ? null : host));
                }
            }
            ctx.setOutput("entities", found);
            ctx.setOutput("hit", !found.isEmpty());
            ctx.flow("next");
        }
    }

    /**
     * <b>Everything within a radius of a body</b> — Unreal's {@code SphereOverlapActors}.
     *
     * <p>The other two queries ask about a <b>shape somebody authored</b>: a blade's collider, a
     * line between two points. This one asks about a number, which is what an area attack is — the
     * explosion, the shockwave, the aura. ⚠️ Without it the only way to write one was to author a
     * collider the size of the area and mount it on the body, which is a modelling job for what
     * should be a field on a node.
     *
     * <p>⚠️ The sphere is centred on the target's <b>eye-height-free</b> position — its feet — and
     * not on its middle, so "within three blocks" means the same thing for a tall body and a short
     * one. Unreal centres on the actor location for the same reason.
     */
    @NodeAttribute(name = "es_overlap_sphere", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OverlapSphere extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to centre on. Unwired is this script's own body. */
        @InputPort
        public ESTarget target;
        /**
         * <b>Where the sphere is</b>, in world space — Unreal's {@code SpherePos}.
         *
         * <p>⚠️⚠️ Unwired means "on {@link #target}", which is why it is a separate pin rather than
         * the only way to say it: an explosion under the caster's feet and an explosion where the
         * arrow landed are both ordinary, and a node that could only do the first would send every
         * author back to writing the entity's position out by hand.
         *
         * <p>⚠️ Zero is a legal place to want a sphere, so this cannot use "all zeroes means
         * unwired" the way a scale or a colour could — an unwired pin delivers its type's zero, not
         * null. The pin is left null-by-default for exactly that reason: null is the only value that
         * cannot also be an answer.
         */
        @InputPort
        public Vector3f at;
        /** Blocks. */
        @InputPort
        public float radius = 3f;
        @InputPort
        public String targetChannel = CollisionChannels.HURT_ID;
        @InputPort
        public boolean includeSelf = false;

        @OutputPort
        public List<Entity> entities;
        @OutputPort
        public boolean hit;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ESObject aimed = ScriptTargets.of(ctx, context, "Overlap Sphere");
            var tree = aimed == null ? null : aimed.tree();
            Entity body = tree == null ? null : tree.host();
            Float radius = ctx.getInput("radius", Float.class, 3f);
            List<Entity> found = new ArrayList<>(1);
            if (body != null && body.level() != null && radius != null && radius > 0f) {
                var shape = com.lowdragmc.entitystudio.core.collision.EsShape.sphere(radius);
                String target = channel(ctx, "targetChannel", CollisionChannels.HURT_ID);
                Entity except = flag(ctx, "includeSelf") ? null : body;
                Vector3f given = ctx.getInput("at", Vector3f.class, null);
                net.minecraft.world.phys.Vec3 at = given == null
                        ? body.position()
                        : new net.minecraft.world.phys.Vec3(given.x, given.y, given.z);
                found.addAll(CollisionQueries.overlap(body.level(), shape, at,
                        new org.joml.Quaternionf(), CollisionChannels.ATTACK_ID, target, except));
                // ⚠️⚠️⚠️ And everything that declares no volumes of ours, which is almost everything
                // a character fights: a pig has no hurt box, it has a bounding box. Without this the
                // node answers an empty list against every ordinary mob in the game and reads as
                // "the area attack does not work". The same split PlainBodies exists for on the hit
                // path — a query that only found authored bodies would be a query for our own demos.
                var plain = new java.util.ArrayList<com.lowdragmc.entitystudio.runtime.combat.PlainBodies.PlainHit>();
                com.lowdragmc.entitystudio.runtime.combat.PlainBodies.sweep(body.level(), except,
                        shape, at.x, at.y, at.z, at.x, at.y, at.z, target, null, plain);
                for (var hit : plain) {
                    if (!found.contains(hit.entity())) {
                        found.add(hit.entity());
                    }
                }
            }
            ctx.setOutput("entities", found);
            ctx.setOutput("hit", !found.isEmpty());
            ctx.flow("next");
        }
    }

    /**
     * <b>A line between two points, and what is in the way.</b>
     *
     * <p>Everything met is reported in order; the first volume whose response to {@code queryChannel}
     * is {@code Block} ends the trace and comes out of {@code blocker}. An arrow that should not
     * pass through a shield and a camera that should not see through a wing are the same question.
     */
    @NodeAttribute(name = "es_trace", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Trace extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Both ends, in world space. */
        @InputPort
        public Vector3f from;
        @InputPort
        public Vector3f to;
        /** What the trace <i>is</i>, which is what each volume's response table answers about. */
        @InputPort
        public String queryChannel = CollisionChannels.ATTACK_ID;
        @InputPort
        public String targetChannel = CollisionChannels.HURT_ID;
        @InputPort
        public boolean includeSelf = false;
        /** Everything met, nearest first — including whatever blocked it. */
        @OutputPort
        public List<Entity> entities;
        /** The one that stopped the trace, or null when nothing did. */
        @OutputPort
        public Entity blocker;
        /** Where the trace first met something. Zero when it met nothing. */
        @OutputPort
        public Vector3f point;
        @OutputPort
        public boolean hit;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Entity self = context == null ? null : context.hostEntity();
            List<Entity> entities = new ArrayList<>(1);
            Entity blocker = null;
            Vector3f point = new Vector3f();
            if (self != null) {
                // ⚠️ A graph's vector pin is a float, so a trace's ends are already only as good as
                // a float at that magnitude — accurate near spawn, a block out at eleven million.
                // Nothing here can improve on what the pin carried; what it must not do is lose
                // more, which is why everything after this point is a Vec3.
                List<CollisionQueries.Contact> contacts = CollisionQueries.cast(self.level(), null,
                        point(vec(ctx, "from")), UPRIGHT, point(vec(ctx, "to")),
                        channel(ctx, "queryChannel", CollisionChannels.ATTACK_ID),
                        channel(ctx, "targetChannel", CollisionChannels.HURT_ID),
                        flag(ctx, "includeSelf") ? null : self);
                for (CollisionQueries.Contact contact : contacts) {
                    if (contact.entity() != null && !entities.contains(contact.entity())) {
                        entities.add(contact.entity());
                    }
                }
                CollisionQueries.Contact first = CollisionQueries.first(contacts);
                if (first != null) {
                    point.set((float) first.point().x, (float) first.point().y,
                            (float) first.point().z);
                }
                CollisionQueries.Contact stopped = CollisionQueries.blocker(contacts);
                blocker = stopped == null ? null : stopped.entity();
            }
            ctx.setOutput("entities", entities);
            ctx.setOutput("blocker", blocker);
            ctx.setOutput("point", point);
            ctx.setOutput("hit", !entities.isEmpty());
            ctx.flow("next");
        }
    }
}
