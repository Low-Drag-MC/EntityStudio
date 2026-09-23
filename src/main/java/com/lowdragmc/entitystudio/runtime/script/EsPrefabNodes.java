package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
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
 *       "mine" ({@code Get Host Entity} took no target), and which prefab a tree even <i>is</i> was
 *       not reachable at all.</li>
 *   <li><b>Back down into another one</b> — nothing took an {@code Entity} as an input. KilaGraph's
 *       {@code mc/*} library hands out entities all day (in a radius, under the crosshair, the
 *       nearest player) and every one of them was a dead end here.</li>
 * </ul>
 *
 * <p>So the world search stays KilaGraph's, and this is the bridge: {@link GetEntityPrefab} and
 * {@link FindComponentOnEntity} take an entity and give back the tree, and {@link GetPrefab} and
 * {@link GetHostEntityOf} go the other way.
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
 * and are not interchangeable, even though neither stops at a nested prefab any more (doc 42 §7.1).
 * A node that searches upward says so in its name; the ones that search downward are the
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

    /** The object above this one, or nothing at the tree's root — Unity's {@code transform.parent}. */
    @NodeAttribute(name = "es_get_parent", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetParent extends AnnotatedNode {
        /** What to ask: an object, or a component of one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public ESObject object;
        @OutputPort
        public boolean ok;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Parent");
            ESObject parent = from == null ? null : from.parent();
            ctx.setOutput("object", parent);
            ctx.setOutput("ok", parent != null);
        }
    }

    /** The objects directly under this one, in Hierarchy order — <b>not</b> the whole subtree. */
    @NodeAttribute(name = "es_get_children", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetChildren extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public List<ESObject> objects;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Children");
            List<ESObject> children = from == null ? List.of() : List.copyOf(from.childObjects());
            ctx.setOutput("objects", children);
            ctx.setOutput("count", children.size());
        }
    }

    /**
     * The top of this object's tree. ⚠️ The <b>tree's</b> root, which a nested prefab's contents are
     * part of — a sword mounted under a hand answers the character's root, not the sword's.
     */
    @NodeAttribute(name = "es_get_root", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetRoot extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public ESObject object;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Root");
            ctx.setOutput("object", from == null ? null : from.root());
        }
    }

    /** What an object is called and whether it is switched on — the fields the Hierarchy shows. */
    @NodeAttribute(name = "es_get_object_info", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetObjectInfo extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public String name = "";
        /** Its own switch and its ancestors' — what decides whether it runs. */
        @OutputPort
        public boolean active;
        /** Its own switch alone, as the Hierarchy's eye shows it. */
        @OutputPort
        public boolean enabled;
        @OutputPort
        public boolean visible;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get ESObject Info");
            ctx.setOutput("name", from == null ? "" : from.name());
            ctx.setOutput("active", from != null && from.isActiveInTree());
            ctx.setOutput("enabled", from != null && from.isEnabled());
            ctx.setOutput("visible", from != null && from.isVisibleInTree());
        }
    }

    /** Switches an object — and everything under it — on or off. Unity's {@code SetActive}. */
    @NodeAttribute(name = "es_set_object_enabled", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetObjectEnabled extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean enabled = true;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Set ESObject Enabled");
            Boolean value = ctx.getInput("enabled", Boolean.class, true);
            if (from != null) {
                from.setEnabled(value == null || value);
            }
            ctx.setOutput("ok", from != null);
            ctx.flow("next");
        }
    }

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
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            EsScriptNodes.defineComponentTypeOption(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get ESComponent In Parent");
            String id = ctx.getOption(EsScriptNodes.TYPE_OPTION, String.class, "");
            ESComponent found = from == null ? null
                    : from.getComponentInParent(ESComponent.class,
                            candidate -> EsScriptNodes.matchesType(candidate, id));
            ctx.setOutput("component", found);
            ctx.setOutput("ok", found != null);
        }
    }

    // ---- where it is ----

    /**
     * Where an object is. {@code worldPosition} is in the level's blocks, which is what a particle
     * or a raycast wants; the local ones are what the Inspector shows.
     *
     * <p>⚠️ The world position is only as fresh as the last frame that drew the entity: a bone's
     * matrix comes from the pose the animation computed. On a server there is no pose, so a driven
     * bone answers its bind position.
     */
    @NodeAttribute(name = "es_get_transform", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetTransform extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public Vector3f worldPosition = new Vector3f();
        @OutputPort
        public Vector3f localPosition = new Vector3f();
        @OutputPort
        public Vector3f localScale = new Vector3f(1f, 1f, 1f);
        /**
         * Yaw, pitch and roll in degrees — <b>the same three {@code Set Local Rotation} takes</b>, so
         * "turn another five degrees" is a read, an add and a write rather than a trip through
         * another representation.
         */
        @OutputPort
        public Vector3f localRotation = new Vector3f();
        /** The same, after every parent <b>and the entity</b> — what the object is actually facing. */
        @OutputPort
        public Vector3f worldRotation = new Vector3f();
        /**
         * Unity's {@code lossyScale} and Unreal's {@code GetWorldScale3D}: every parent's scale
         * multiplied together, including the import scale the prefab's host carries.
         *
         * <p>⚠️ Read-only, and "lossy" is why — see {@link SetLocalScale}.
         */
        @OutputPort
        public Vector3f worldScale = new Vector3f(1f, 1f, 1f);
        /** Unit vector, in the level: where the object's own +Z points after every parent. */
        @OutputPort
        public Vector3f forward = new Vector3f(0f, 0f, 1f);
        /** Unit vector: the object's own +Y. */
        @OutputPort
        public Vector3f up = new Vector3f(0f, 1f, 0f);
        /** Unit vector: {@code forward × up}, which is the side a body turns towards as its yaw grows. */
        @OutputPort
        public Vector3f right = new Vector3f(-1f, 0f, 0f);

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Transform");
            if (from == null) {
                ctx.setOutput("worldPosition", new Vector3f());
                ctx.setOutput("localPosition", new Vector3f());
                ctx.setOutput("localScale", new Vector3f(1f, 1f, 1f));
                ctx.setOutput("localRotation", new Vector3f());
                ctx.setOutput("worldRotation", new Vector3f());
                ctx.setOutput("worldScale", new Vector3f(1f, 1f, 1f));
                ctx.setOutput("forward", new Vector3f(0f, 0f, 1f));
                ctx.setOutput("up", new Vector3f(0f, 1f, 0f));
                ctx.setOutput("right", new Vector3f(-1f, 0f, 0f));
                return;
            }
            ESTransform transform = from.transform();
            // ⚠️ Copies. localPosition() and friends hand out the live vectors, and localToWorld()
            // a scratch matrix reused on the next call — a pin that published either would be
            // publishing something that changes underneath whoever reads it.
            ctx.setOutput("localPosition", new Vector3f(transform.localPosition()));
            ctx.setOutput("localScale", new Vector3f(transform.localScale()));
            ctx.setOutput("localRotation", degreesOf(transform.localRotation()));
            // ⚠️ Every world answer off ONE matrix. Position used to come from the level matrix and
            // rotation from ESTransform.rotation(), which stops at the tree's root and so left out
            // the entity's own yaw — "spawn something at World Position facing World Rotation" then
            // mixed two spaces and pointed the wrong way on any body that had turned.
            Matrix4f world = worldMatrixOf(from);
            ctx.setOutput("worldPosition", world.getTranslation(new Vector3f()));
            ctx.setOutput("worldRotation",
                    degreesOf(world.getUnnormalizedRotation(new Quaternionf()).normalize()));
            ctx.setOutput("worldScale", world.getScale(new Vector3f()));
            Vector3f forward = world.transformDirection(new Vector3f(0f, 0f, 1f)).normalize();
            Vector3f up = world.transformDirection(new Vector3f(0f, 1f, 0f)).normalize();
            ctx.setOutput("forward", forward);
            ctx.setOutput("up", up);
            ctx.setOutput("right", forward.cross(up, new Vector3f()).normalize());
        }
    }

    /**
     * A rotation as the yaw/pitch/roll degrees the Inspector and {@code Set Local Rotation} use.
     *
     * <p>⚠️ <b>YXZ, and it has to match the writer exactly.</b> {@code Set Local Rotation} builds its
     * quaternion with {@code rotationYXZ(yaw, pitch, roll)}, so the only decomposition that round
     * trips is that order's own — any other gives back three numbers that rebuild a different
     * rotation, and "read it, add five degrees, write it back" then drifts a little every time it
     * runs. {@code EsPrefabNodesTest} holds the round trip.
     *
     * <p>The vector is laid out as the writer reads it: {@code x} pitch, {@code y} yaw, {@code z}
     * roll, which is also JOML's own order for {@code getEulerAnglesYXZ}.
     */
    private static Vector3f degreesOf(Quaternionfc rotation) {
        Vector3f radians = new Quaternionf(rotation).normalize().getEulerAnglesYXZ(new Vector3f());
        return new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y),
                (float) Math.toDegrees(radians.z));
    }

    /**
     * The object's place in level space: its place in the tree, then the tree's on its host.
     * {@code localToWorld()} alone stops at the tree's root — it does not know the entity.
     *
     * <p>Every world-space answer in this file comes through here, so position, rotation, scale and
     * the three axes cannot end up describing different spaces from each other.
     */
    private static Matrix4f worldMatrixOf(ESObject object) {
        Matrix4f local = new Matrix4f(object.transform().localToWorld());
        PrefabInstance tree = object.tree();
        return tree == null ? local : tree.hostToWorld(new Matrix4f(), 1f).mul(local);
    }

    /** The inverse of {@link #worldMatrixOf}'s host half — what a world-space write is undone by. */
    private static Matrix4f worldToHostOf(ESObject object) {
        PrefabInstance tree = object.tree();
        return tree == null ? new Matrix4f() : tree.hostToWorld(new Matrix4f(), 1f).invert();
    }

    /** Moves an object within its parent — the Inspector's Position row, from a script. */
    @NodeAttribute(name = "es_set_local_position", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetLocalPosition extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Vector3f position = new Vector3f();
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Set Local Position");
            Vector3f value = ctx.getInput("position", Vector3f.class, null);
            if (from != null && value != null) {
                from.transform().localPosition(value.x, value.y, value.z);
            }
            ctx.setOutput("ok", from != null);
            ctx.flow("next");
        }
    }

    /** Turns an object within its parent, in degrees around Y then X then Z. */
    @NodeAttribute(name = "es_set_local_rotation", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetLocalRotation extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        /** Yaw, pitch, roll in degrees — the same three the Inspector shows. */
        @InputPort
        public Vector3f rotation = new Vector3f();
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Set Local Rotation");
            Vector3f value = ctx.getInput("rotation", Vector3f.class, null);
            if (from != null && value != null) {
                from.transform().localRotation(new Quaternionf().rotationYXZ(
                        (float) Math.toRadians(value.y), (float) Math.toRadians(value.x),
                        (float) Math.toRadians(value.z)));
            }
            ctx.setOutput("ok", from != null);
            ctx.flow("next");
        }
    }

    /**
     * Scales an object — the third of the transform's three, so that what {@code Get Transform}
     * reads can also be written.
     *
     * <p>⚠️ <b>Local only, and there is no world counterpart to write</b> — unlike Position and
     * Rotation, which have one. {@code Get Transform} does report a World Scale, but it is Unity's
     * <i>lossy</i> scale: the product of every parent's, which "set it to 2" could only honour by
     * dividing that product out, and which stops meaning what it meant the moment the object is
     * re-parented. Unity refuses the same write for the same reason.
     */
    @NodeAttribute(name = "es_set_local_scale", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetLocalScale extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Vector3f scale = new Vector3f(1f, 1f, 1f);
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Set Local Scale");
            Vector3f value = ctx.getInput("scale", Vector3f.class, null);
            if (from != null && value != null) {
                from.transform().localScale(new Vector3f(value));
            }
            ctx.setOutput("ok", from != null);
            ctx.flow("next");
        }
    }

    /**
     * Places an object at a point in the <b>level</b>, leaving its children where they are relative
     * to it — Unreal's {@code SetWorldLocation}, Unity's {@code transform.position}.
     *
     * <p>The point is in the same space {@code Get Transform}'s World Position answers in, so a read,
     * an offset and a write land where the arithmetic says. It is undone through the entity and then
     * through every parent, which is what makes "put the sword tip here" work on a body that has
     * turned.
     *
     * <p>⚠️ <b>A bone an animation is driving cannot be moved</b>, and says so through {@code ok}
     * rather than by appearing to work: the next pose overwrites whatever was written, so accepting
     * it would show the object snapping back and explain nothing. Same rule as the editor's gizmo.
     *
     * <p>⚠️ So {@code ok} means <b>"it was written"</b> here and on {@code Set World Rotation},
     * where {@code Set Local Position} and its two neighbours mean only "an object was found" — the
     * local three write into the TRS whatever is driving it and say as much in their tooltips, while
     * {@code ESTransform.rotation} refuses outright, which would leave a bare "found it" reporting
     * success for a turn that never happened.
     *
     * <p>⚠️ <b>A world position on a pin is a float, and a float's resolution follows its
     * magnitude.</b> Near spawn the gap between two representable values is a ten-thousandth of a
     * block; at a million blocks out it is 6 cm, and at eleven million a whole block. That is the
     * same limit {@code PrefabInstance.hostToWorld} documents, and it is why an offset from
     * {@code Get Transform}'s own reading — "two blocks in front of me" — keeps its precision where
     * an absolute coordinate typed into the pin does not.
     */
    @NodeAttribute(name = "es_set_world_position", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetWorldPosition extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Vector3f position = new Vector3f();
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Set World Position");
            Vector3f value = ctx.getInput("position", Vector3f.class, null);
            boolean done = false;
            if (from != null && value != null && !from.transform().isDrivenByPose()) {
                Vector3f inTree = worldToHostOf(from).transformPosition(new Vector3f(value));
                from.transform().setWorldPosition(inTree.x, inTree.y, inTree.z);
                done = true;
            }
            ctx.setOutput("ok", done);
            ctx.flow("next");
        }
    }

    /**
     * Turns an object to face a direction in the <b>level</b> — Unreal's {@code SetWorldRotation}.
     *
     * <p>Yaw, pitch and roll in degrees, the same three {@code Get Transform}'s World Rotation
     * answers and {@code Set Local Rotation} takes, so the three read the same way round.
     *
     * <p>⚠️ Refused on a bone an animation is driving, and reports it — see {@link SetWorldPosition}.
     */
    @NodeAttribute(name = "es_set_world_rotation", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetWorldRotation extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        /** Yaw, pitch, roll in degrees, in the level. */
        @InputPort
        public Vector3f rotation = new Vector3f();
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Set World Rotation");
            Vector3f value = ctx.getInput("rotation", Vector3f.class, null);
            boolean done = false;
            if (from != null && value != null && !from.transform().isDrivenByPose()) {
                // built the way degreesOf takes it apart, so a read and a write round trip
                Quaternionf inLevel = new Quaternionf().rotationYXZ(
                        (float) Math.toRadians(value.y), (float) Math.toRadians(value.x),
                        (float) Math.toRadians(value.z));
                // out of the level and into the tree, which is the space ESTransform.rotation writes
                Quaternionf inTree = worldToHostOf(from)
                        .getUnnormalizedRotation(new Quaternionf()).normalize().mul(inLevel);
                from.transform().rotation(inTree);
                done = true;
            }
            ctx.setOutput("ok", done);
            ctx.flow("next");
        }
    }

    // ---- across to the entity, and back ----

    /**
     * The entity a prefab is mounted on — for <b>any</b> object, not only this script's. Feed it to
     * KilaGraph's {@code mc/*} library: damage it, teleport it, ask where it is looking.
     */
    @NodeAttribute(name = "es_get_host_entity_of", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetHostEntityOf extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public Entity entity;
        @OutputPort
        public boolean ok;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Host Entity Of");
            PrefabInstance tree = from == null ? null : from.tree();
            Entity host = tree == null ? null : tree.host();
            ctx.setOutput("entity", host);
            ctx.setOutput("ok", host != null);
        }
    }

    /**
     * The world this script is running in — <b>the key to KilaGraph's world library</b>, every node
     * of which takes a {@code Level} and none of which could be reached from a script before: the
     * entities in a radius, what block is where, a raycast. Null in the editor, where a document is
     * not in a world.
     */
    @NodeAttribute(name = "es_get_level", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetLevel extends AnnotatedNode {
        @OutputPort
        public net.minecraft.world.level.Level level;
        @OutputPort
        public boolean ok;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            net.minecraft.world.level.Level level = context == null ? null : context.level();
            ctx.setOutput("level", level);
            ctx.setOutput("ok", level != null);
        }
    }

    /**
     * Which prefab an object belongs to: the asset it was made from, the mount it is on, and that
     * tree's root. The answer to "what is this thing I just found".
     */
    @NodeAttribute(name = "es_get_prefab", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetPrefab extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        /** The prefab's id, {@code entitystudio:character}; empty for a tree built in code. */
        @OutputPort
        public String prefab = "";
        /** Which mount of the entity it is on, {@code body}; empty when the tree is not on one. */
        @OutputPort
        public String mount = "";
        @OutputPort
        public ESObject root;
        @OutputPort
        public boolean ok;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject from = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Prefab");
            PrefabInstance tree = from == null ? null : from.tree();
            ctx.setOutput("prefab", tree == null || tree.prefabRef() == null ? "" : tree.prefabRef().toString());
            ctx.setOutput("mount", tree == null || tree.entity() == null ? "" : tree.entity().mountIdOf(tree));
            ctx.setOutput("root", tree == null ? null : tree.root());
            ctx.setOutput("ok", tree != null);
        }
    }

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
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            EsScriptNodes.defineComponentTypeOption(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ESEntityRuntime runtime = runtimeOf(ctx, "Find ESComponent On Entity");
            String id = ctx.getOption(EsScriptNodes.TYPE_OPTION, String.class, "");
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
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            EsScriptNodes.defineComponentTypeOption(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ESEntityRuntime runtime = runtimeOf(ctx, "Find ESComponents On Entity");
            String id = ctx.getOption(EsScriptNodes.TYPE_OPTION, String.class, "");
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
