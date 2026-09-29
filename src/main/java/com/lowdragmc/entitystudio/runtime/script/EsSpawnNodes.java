package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * <b>Putting a prefab into the world, and taking it away</b> — Unreal's {@code Spawn Actor from Class} and
 * {@code Destroy Actor}: on the server on a body of its own ({@link StudioEntities}), which the players near it
 * are told about; on a client, in that client's level by itself ({@link LocalPrefabs}).
 */
public final class EsSpawnNodes {

    /** With the other script nodes. */
    private static final String GROUP = "es_script";

    private EsSpawnNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    /**
     * <b>Spawn Prefab</b> — Unreal's {@code Spawn Actor from Class} ({@code K2Node_SpawnActorFromClass}): the
     * prefab picked as the class, standing where it is told, with the class's spawn parameters as the pins under
     * it — set before its {@code Begin Play}, which runs before the node goes on.
     *
     * <p>⚠️ On the machine that runs the node. On the server it stands on a body of its own, which every player
     * near it is told about as any body is — Unreal's actor that replicates — unless {@code Server Only} keeps it
     * there. On a client it goes into that client's level alone, as Unreal's spawn on a client does. A script
     * runs on the server and on every client that has its body, so gate the spawn on the side that should make it.
     */
    @NodeAttribute(name = "es_spawn_prefab", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SpawnPrefab extends AnnotatedNode implements SpawnClassPins.Spawner {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Where it stands, in the level. */
        @InputPort
        public Vector3f location = new Vector3f();
        /** Pitch, yaw and roll in degrees, in the level — the three {@code Set World Rotation} takes. */
        @InputPort
        public Vector3f rotation = new Vector3f();
        /** Spawned on the server, told to no player — Unreal's actor with {@code Replicates} off. */
        @InputPort
        public boolean serverOnly;
        /** Who it is spawned for — Unreal's {@code Instigator} pin; unwired, nobody. */
        @InputPort
        public Entity instigator;
        /** Its root; nothing when the class could not be spawned here. */
        @OutputPort
        public ESObject spawned;

        private static final Set<String> TAKEN = Set.of("trigger", "next", "location", "rotation", "serverOnly",
                "instigator", "spawned");

        @Override
        public String classRef() {
            return optionValue(SpawnClassPins.CLASS_OPTION, String.class, "");
        }

        @Override
        public String mirror() {
            return optionValue(SpawnClassPins.MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            SpawnClassPins.defineOptions(ctx, "es.node.option.prefab_class", null);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            SpawnClassPins.definePins(ctx, SpawnClassPins.parameters(classRef(), mirror()), TAKEN);
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext script = EsScriptEnv.contextOf(ctx);
            Level level = script == null ? null : script.level();
            String ref = ctx.getOption(SpawnClassPins.CLASS_OPTION, String.class, "");
            ResourceLocation prefabClass = SpawnClassPins.classOf(ref);
            PrefabInstance made = null;
            if (level == null || prefabClass == null) {
                WarnOnce.warn("spawn-prefab-class:" + ref, level == null
                        ? "[es] Spawn Prefab ran with no level to spawn into — an editor's document"
                        : "[es] Spawn Prefab has no class picked, so it spawned nothing");
            } else {
                List<SpawnParameters.Parameter> parameters =
                        SpawnParameters.of(prefabClass, ESAssets.installed(level.isClientSide()));
                Map<String, Object> values = SpawnClassPins.read(ctx, parameters, TAKEN);
                Vector3f at = ctx.getInput("location", Vector3f.class, new Vector3f());
                Vector3f turn = ctx.getInput("rotation", Vector3f.class, new Vector3f());
                // built as Set World Rotation builds it, so a Get Transform's reading round-trips
                Quaternionf inLevel = new Quaternionf().rotationYXZ((float) Math.toRadians(turn.y),
                        (float) Math.toRadians(turn.x), (float) Math.toRadians(turn.z));
                Boolean serverOnly = ctx.getInput("serverOnly", Boolean.class, false);
                Entity instigator = ctx.getInput("instigator", Entity.class, null);
                Consumer<PrefabInstance> beforeBeginPlay = tree -> {
                    tree.setInstigator(instigator);
                    SpawnParameters.apply(tree, values);
                };
                Vec3 where = new Vec3(at.x, at.y, at.z);
                if (level instanceof ServerLevel server) {
                    StudioEntity body = StudioEntities.spawn(server, prefabClass, where, inLevel,
                            StudioEntities.Options.DEFAULT.withServerOnly(serverOnly != null && serverOnly),
                            beforeBeginPlay);
                    made = body == null ? null : ESEntityRuntime.instance(body, ESMount.BODY);
                } else {
                    made = LocalPrefabs.spawn(level, prefabClass, where, inLevel, beforeBeginPlay);
                }
            }
            ctx.setOutput("spawned", made == null ? null : made.root());
            ctx.flow("next");
        }
    }

    /**
     * <b>Mount Prefab</b> — puts a prefab on an entity, worn under the mount {@code id}: a player, a mob, a body with
     * a body of its own already. What {@code /es mount} does, from a script — and the Java is
     * {@link IESEntity#addESMount}. Unreal has no one node for it; its nearest is spawning an actor and attaching it,
     * and a mount is both at once: the prefab's tree rides the entity, drawn and ticked with it.
     *
     * <p>⚠️ The server's, as a mount is: it is sent to every player who sees the entity, and one set on a client is
     * overwritten by the next word from the server. The same prefab under an id it is already worn as changes
     * nothing — its tree is kept, and whatever it is counting goes on; another prefab under that id replaces it.
     */
    @NodeAttribute(name = "es_mount_prefab", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MountPrefab extends AnnotatedNode {
        public static final String PREFAB_PIN = "prefab";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Who wears it; unwired, this body. */
        @InputPort
        public Entity target;
        /** Which mount — one entity wears one prefab under each id. */
        @InputPort
        public String mountId = "";
        /** It moves and turns the body ({@link ESMountFlags#CONTROL}). */
        @InputPort
        public boolean control;
        /** The body's own model is not drawn under it ({@link ESMountFlags#HIDE_HOST_RENDER}). */
        @InputPort
        public boolean hideHostRender;
        /** Scaled to the body's size ({@link ESMountFlags#FIT_HOST}). */
        @InputPort
        public boolean fitHost;
        /** False on a client, with no prefab, or with no id. */
        @OutputPort
        public boolean mounted;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(PREFAB_PIN, EsAssetTypeHandles.of(ESAssetKinds.PREFAB)).build();
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext script = EsScriptEnv.contextOf(ctx);
            Entity wearer = ctx.getInput("target", Entity.class, null);
            if (wearer == null && script != null) {
                wearer = script.hostEntity();
            }
            Object picked = ctx.getInputRaw(PREFAB_PIN);
            ResourceLocation prefab = picked == null ? null : ResourceLocation.tryParse(picked.toString());
            String id = ctx.getInput("mountId", String.class, "");
            boolean mounted = false;
            if (wearer == null || prefab == null || id == null || id.isEmpty()) {
                WarnOnce.warn("mount-prefab-missing:" + prefab + ":" + id,
                        "[es] Mount Prefab had no {} to mount", wearer == null ? "body" : prefab == null ? "prefab" : "id");
            } else if (wearer.level().isClientSide()) {
                WarnOnce.warn("mount-prefab-client:" + prefab, "[es] Mount Prefab ran on a client for {}: a mount "
                        + "is the server's to put on — gate it on Has Authority", prefab);
            } else {
                int flags = ESMountFlags.with(ESMountFlags.with(ESMountFlags.with(ESMountFlags.NONE,
                        ESMountFlags.CONTROL, flag(ctx, "control")),
                        ESMountFlags.HIDE_HOST_RENDER, flag(ctx, "hideHostRender")),
                        ESMountFlags.FIT_HOST, flag(ctx, "fitHost"));
                IESEntity.of(wearer).addESMount(new ESMount(id, prefab, flags));
                mounted = true;
            }
            ctx.setOutput("mounted", mounted);
            ctx.flow("next");
        }

        private static boolean flag(ExecContext ctx, String port) {
            Boolean on = ctx.getInput(port, Boolean.class, false);
            return on != null && on;
        }
    }

    /**
     * <b>Get Instigator</b> — Unreal's {@code GetInstigator}: who the prefab the target is in was spawned for
     * ({@link PrefabInstance#instigator}, the Spawn Prefab node's pin). Unwired, the script's own. Nobody when the
     * spawn said nobody, and on a client's copy of a body a server spawned — Unreal replicates it, here it is the
     * spawning side's.
     */
    @NodeAttribute(name = "es_get_instigator", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetInstigator extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public Entity instigator;
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            ESObject object = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Instigator");
            PrefabInstance tree = object == null ? null : object.tree();
            Entity instigator = tree == null ? null : tree.instigator();
            ctx.setOutput("instigator", instigator);
            ctx.setOutput("found", instigator != null);
        }
    }

    /**
     * <b>Destroy Prefab</b> — Unreal's {@code Destroy Actor}: the prefab the target is in is taken out of the world —
     * its body with it, when it is a body's own ({@link StudioEntities}); the mount it is worn as, when some other
     * entity wears it ({@link MountPrefab}); the tree, when it stands by itself. Unwired, the script's own.
     *
     * <p>⚠️ A body and a mount are the server's to take away, as a replicated actor is its authority's: on a client
     * this says so and does nothing.
     */
    @NodeAttribute(name = "es_destroy_prefab", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class DestroyPrefab extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;

        @Override
        public void execute(ExecContext ctx) {
            ESObject object = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Destroy Prefab");
            PrefabInstance tree = object == null ? null : object.tree();
            Entity host = tree == null ? null : tree.host();
            if (tree != null && tree.isPlaced()) {
                LocalPrefabs.destroy(tree);
            } else if (host != null && host.level().isClientSide()) {
                WarnOnce.warn("destroy-prefab-client:" + tree.prefabRef(),
                        "[es] Destroy Prefab ran on a client for {}, which is the server's to take away — gate it on "
                                + "Has Authority", tree.prefabRef());
            } else if (host instanceof StudioEntity body && ESEntityRuntime.instance(body, ESMount.BODY) == tree) {
                body.discard();
            } else if (host != null) {
                ESEntityRuntime runtime = ESEntityRuntime.of(host);
                String worn = runtime == null ? "" : runtime.mountIdOf(tree);
                if (!worn.isEmpty()) {
                    IESEntity.of(host).removeESMount(worn);
                }
            }
            ctx.flow("next");
        }
    }
}
