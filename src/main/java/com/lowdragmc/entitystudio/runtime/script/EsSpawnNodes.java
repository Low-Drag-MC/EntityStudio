package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ReplicatedPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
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
 * <b>Putting a prefab into the world by itself, and taking it away</b> — Unreal's {@code Spawn Actor from Class}
 * and {@code Destroy Actor}, for a prefab with no entity under it ({@link LocalPrefabs}).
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
     * <p>⚠️ On the machine that runs the node — Unreal's actor that does not replicate. A script runs on the
     * server and on every client that has its body, so a spawn from one puts up a copy on each; gate it on the
     * side that should have one. With {@code Replicates}, a spawn on the server is also sent to every player
     * near it, who puts up a copy of their own ({@link ReplicatedPrefabs}) — Unreal's actor that replicates, and
     * as there, a spawn on a client stays on that client.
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
        /** Spawned on the server, the clients near it are sent a copy — Unreal's {@code bReplicates}. */
        @InputPort
        public boolean replicates;
        /** Who it is spawned for — Unreal's {@code Instigator} pin; unwired, nobody. */
        @InputPort
        public Entity instigator;
        /** Its root; nothing when the class could not be spawned here. */
        @OutputPort
        public ESObject spawned;

        private static final Set<String> TAKEN = Set.of("trigger", "next", "location", "rotation", "replicates",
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
                Boolean replicated = ctx.getInput("replicates", Boolean.class, false);
                Entity instigator = ctx.getInput("instigator", Entity.class, null);
                Consumer<PrefabInstance> beforeBeginPlay = tree -> {
                    tree.setInstigator(instigator);
                    SpawnParameters.apply(tree, values);
                };
                made = replicated != null && replicated && level instanceof ServerLevel server
                        ? ReplicatedPrefabs.spawn(server, prefabClass, new Vec3(at.x, at.y, at.z), inLevel,
                                beforeBeginPlay)
                        : LocalPrefabs.spawn(level, prefabClass, new Vec3(at.x, at.y, at.z), inLevel, beforeBeginPlay);
            }
            ctx.setOutput("spawned", made == null ? null : made.root());
            ctx.flow("next");
        }
    }

    /**
     * <b>Destroy Prefab</b> — Unreal's {@code Destroy Actor}: the prefab standing by itself that the target is in
     * is taken out of the world. Unwired, the script's own.
     *
     * <p>⚠️ A prefab mounted on an entity is not one: it goes with its mount, and this says so and does nothing.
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
            if (tree != null && tree.isPlaced()) {
                LocalPrefabs.destroy(tree);
            } else if (tree != null) {
                WarnOnce.warn("destroy-prefab-mounted:" + tree.prefabRef(),
                        "[es] Destroy Prefab was aimed at {}, which is mounted on an entity rather than standing "
                                + "by itself — it goes when its mount does", tree.prefabRef());
            }
            ctx.flow("next");
        }
    }
}
