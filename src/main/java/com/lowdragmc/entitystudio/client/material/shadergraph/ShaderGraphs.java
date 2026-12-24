package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Shader graphs as shaders (design doc 77 §3.1): a material names a graph asset as it names {@code es:lit}, and runs
 * on it the same way — its parameters, its textures, the scripts that set them, batching and saving are the shader
 * material's, with nothing of their own. Unreal's Material and Material Instance.
 *
 * <p>A graph is compiled once per asset as saved ({@link #COMPILED}, a derived asset kind, so loading, unloading and
 * re-saving it in the editor behave as every other asset's); its programs are built on first draw. Client only: a
 * server reads a material on a graph as {@code es:lit} and keeps its parameters as they were written.
 */
public final class ShaderGraphs {

    /**
     * A graph asset compiled into a shader. Client-only like the graph; defined here rather than with the other kinds,
     * which a server loads.
     */
    public static final ESAssetKind<GraphShader> COMPILED = ESAssetKind.builder(
                    "compiled_shader_graph", GraphShader.class)
            .derivedFrom(ESAssetKinds.SHADER_GRAPH, ShaderGraphs::compile)
            .build();

    private static final AssetRegistry<CompoundTag> REGISTERED = AssetRegistry.of(ESAssetKinds.SHADER_GRAPH);

    /**
     * How long a lookup trusts what it found before asking the library again — what notices a re-save in the editor.
     * The renderer asks for a material's shader several times a draw; the library is not built to be asked that often.
     */
    private static final long RECHECK_NANOS = 500_000_000L;

    /** How long nothing asks for a graph before its being deleted is looked for, and how often that is done. */
    private static final long IDLE_NANOS = 10_000_000_000L;

    private static long swept = System.nanoTime();

    /** What each id named when last asked, null for nothing: the material refs drawn, a handful. */
    private static final Map<String, Known> KNOWN = new ConcurrentHashMap<>();

    /** The program is the shader's for as long as the library answers with the same shader: a re-save builds anew. */
    private record Known(@Nullable GraphShader shader, @Nullable GraphProgram program, long checkedAt) {}

    /**
     * Programs no id names any more: closed between frames, as passes already made for this one may still draw with
     * them. A graph is registered and taken away on any thread.
     */
    private static final Queue<GraphProgram> REPLACED = new ConcurrentLinkedQueue<>();

    private ShaderGraphs() {}

    /** Makes graphs shaders — from client setup. */
    public static void install() {
        Shaders.addSource(id -> {
            GraphShader shader = find(id);
            return shader == null ? null : shader.description();
        });
        ShaderPrograms.addSource(ShaderGraphs::programOf);
    }

    /**
     * Registers a graph built in code as a shader under {@code id}, as a graph asset would be: a material names it by
     * that id, and the editor lists it with the graphs. The first registration of an id is kept.
     *
     * @return the graph's saved form now registered under {@code id}
     */
    public static CompoundTag register(String id, ESShaderGraph graph) {
        CompoundTag registered = REGISTERED.register(id, ESShaderGraphResource.INSTANCE.serializeGraph(graph));
        replaced(KNOWN.remove(id), null);
        return registered;
    }

    /** Takes a {@link #register}ed graph away; materials naming it draw as {@code es:lit} from then on. */
    public static void unregister(String id) {
        REGISTERED.unregister(id);
        replaced(KNOWN.remove(id), null);
    }

    private static void replaced(@Nullable Known known, @Nullable GraphProgram by) {
        if (known != null && known.program() != null && known.program() != by) {
            REPLACED.add(known.program());
        }
    }

    /** Frees what the graphs replaced or gone since the last frame held. Render thread, before a frame draws. */
    public static void beginFrame() {
        forgetDeleted();
        for (GraphProgram program = REPLACED.poll(); program != null; program = REPLACED.poll()) {
            // a lookup that ran while another thread took the id away has put its program back
            if (!known(program)) {
                program.close();
            }
        }
    }

    /** A graph deleted or renamed is noticed by the next lookup of its id, and nothing may ever look it up again. */
    private static void forgetDeleted() {
        long now = System.nanoTime();
        if (now - swept < IDLE_NANOS) {
            return;
        }
        swept = now;
        KNOWN.forEach((id, known) -> {
            if (now - known.checkedAt() >= IDLE_NANOS
                    && ESAssets.client().getKnown(ESAssetKinds.SHADER_GRAPH, id) == null
                    && KNOWN.remove(id, known)) {
                replaced(known, null);
            }
        });
    }

    private static boolean known(GraphProgram program) {
        for (Known known : KNOWN.values()) {
            if (known.program() == program) {
                return true;
            }
        }
        return false;
    }

    /** The resources were read again, and with them the GLSL a graph's code imports. Render thread. */
    public static void reload() {
        for (Known known : KNOWN.values()) {
            if (known.program() != null) {
                known.program().reload();
            }
        }
    }

    /**
     * The graph {@code id} names, compiled — or null when it names none. On the render thread the library is asked
     * again every half second, so a graph saved in the editor is drawn as saved; elsewhere only what the render thread
     * found is answered, as the library is the client's.
     */
    @Nullable
    public static GraphShader find(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        id = canonical(id);
        Known known = KNOWN.get(id);
        if (!RenderSystem.isOnRenderThread()) {
            return known == null ? null : known.shader();
        }
        long now = System.nanoTime();
        if (known != null && now - known.checkedAt() < RECHECK_NANOS) {
            return known.shader();
        }
        GraphShader found = ESAssets.client().get(COMPILED, id);
        // a graph that does not compile has no program, so a material on it is drawn as es:lit is: by the pack's own
        // program under a shader pack, not by ours
        GraphProgram program = known != null && known.shader() == found
                ? known.program()
                : found == null || found.error() != null ? null : new GraphProgram(found);
        replaced(KNOWN.put(id, new Known(found, program, now)), program);
        return found;
    }

    /**
     * The id as the library knows it, which is what a compiled graph's description carries: a registered graph picked in
     * the editor is named in the picker's spelling, and the library asks for it by its bare id.
     */
    private static String canonical(String id) {
        return RegistryRefs.isPickerRef(id) ? RegistryRefs.bareId(id) : id;
    }

    /**
     * Why the graph {@code id} names does not draw — it does not compile, breaks a rule a shader keeps, or the driver
     * refused its GLSL — or null when it does or names none.
     */
    @Nullable
    public static Component errorOf(@Nullable String id) {
        GraphShader shader = find(id);
        if (shader == null) {
            return null;
        }
        if (shader.error() != null) {
            return shader.error();
        }
        Known known = KNOWN.get(canonical(id));
        return known == null || known.shader() != shader || known.program() == null
                ? null
                : known.program().error();
    }

    /**
     * Asks the library again on the next lookup of every id, as the render caches are released. The programs stay
     * while the library answers with the same compiled graph: a model re-import releases those caches too, and a graph
     * does not depend on a model.
     */
    public static void forget() {
        long stale = System.nanoTime() - RECHECK_NANOS;
        KNOWN.replaceAll((id, known) -> new Known(known.shader(), known.program(), stale));
    }

    @Nullable
    private static ShaderProgram programOf(ShaderDescription shader) {
        // what the id names now, not only for this description: one resolved before a re-save is drawn with the new
        // program until the frame ends, rather than built from the old one and thrown away again
        Known known = KNOWN.get(shader.id());
        return known == null || known.program() == null ? null : known.program().program();
    }

    @Nullable
    private static GraphShader compile(String ref, CompoundTag asset) {
        RenderTypeGraph graph;
        try {
            graph = ESShaderGraphResource.INSTANCE.deserializeGraph(asset, null);
        } catch (RuntimeException e) {
            return GraphShader.failed(
                    ref,
                    ESShaderGraph.normalizeSettings(null),
                    Component.translatable(
                            "es.shader_graph.error.read", e.getMessage() == null ? e.toString() : e.getMessage()));
        }
        return graph instanceof ESShaderGraph esGraph
                ? GraphShader.compile(ref, esGraph)
                : GraphShader.failed(
                        ref, graph.getSettings(), Component.translatable("es.shader_graph.error.read", ref));
    }
}
