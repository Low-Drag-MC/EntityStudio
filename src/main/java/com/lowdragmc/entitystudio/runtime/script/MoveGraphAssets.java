package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a movement graph declares, readable from a node while the script is being edited.</b>
 *
 * <p>The counterpart of {@link ScriptAssets} for the other kind of graph: {@code Queue Layered Move}
 * offers one pin per parameter of the move it names, so it has to know their names and types before
 * anything runs.
 *
 * <p>⚠️ Answered from the <b>compiled</b> graph rather than by re-reading the asset's NBT, which is
 * what {@link ScriptAssets} has to do. It is safe here for a reason worth stating: a movement graph
 * is compiled to {@code ExprProgram}s with no toolkit graph model in the way, so nothing is being
 * deserialised inside {@code defineNode()} — which is the hazard that forced the other one to parse
 * tags by hand. And it is <i>better</i>, because the compiler is the thing that decides which half
 * of the variable table is parameters.
 */
public final class MoveGraphAssets {

    private MoveGraphAssets() {
    }

    /**
     * The compiled move, from whichever side has the library.
     *
     * <p>The client first: while a script is being edited there is no server, and while one is
     * running the editor's library is the authored one.
     */
    @Nullable
    public static CompiledMoveGraph compiled(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        CompiledMoveGraph graph = PrefabAssets.client().moveGraph(ref);
        return graph != null ? graph : PrefabAssets.server().moveGraph(ref);
    }

    /**
     * The parameters a caller may fill in, as pins.
     *
     * <p>⚠️⚠️ Falls back to {@code mirror} — the packed copy a caller saved — when nothing can
     * resolve the reference. Without that a script opened before its library loaded, or on a
     * dedicated server, would define <b>no parameter pins</b>, and a pin that does not exist takes
     * its wire with it: the graph would come back quietly rewired. {@code CallCustomEvent} carries
     * the same fallback for the same reason.
     *
     * @param mirror {@link EventParams#write packed} parameters, or empty
     */
    public static List<EventParams.Param> parameters(@Nullable String ref, String mirror) {
        CompiledMoveGraph graph = compiled(ref);
        if (graph == null) {
            return EventParams.parse(mirror);
        }
        // ⚠️ The declared defaults travel with the names. An untouched pin reads back as zero, not
        // as null, so a default left behind here is a default no caller can ever receive — see
        // EventParams.Param, which has the story of the one that was.
        float[] defaults = graph.newParameters();
        List<EventParams.Param> params = new ArrayList<>(graph.parameters().size());
        for (CompiledMoveGraph.Parameter parameter : graph.parameters()) {
            params.add(new EventParams.Param(parameter.name(), handleOf(parameter.type()),
                    defaultOf(parameter, defaults)));
        }
        return params;
    }

    /**
     * What the author's declaration put in the slot, as the pin's type wants it.
     *
     * <p>⚠️ A vector reads three slots. Answering a {@code Float} for one would set a pin of the
     * wrong type, which the toolkit takes quietly.
     */
    @Nullable
    private static Object defaultOf(CompiledMoveGraph.Parameter parameter, float[] defaults) {
        int slot = parameter.slot();
        int width = parameter.type().width();
        if (slot < 0 || slot + width > defaults.length) {
            return null;
        }
        return switch (width) {
            case 1 -> defaults[slot];
            case 3 -> new org.joml.Vector3f(defaults[slot], defaults[slot + 1], defaults[slot + 2]);
            default -> null;
        };
    }

    /**
     * The pin type for a declared parameter.
     *
     * <p>⚠️ An INT parameter gets a FLOAT pin, because the machine underneath has only floats and a
     * pin that promised an integer would be promising something the move cannot keep.
     */
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle handleOf(VarType type) {
        return EsTypeHandles.forVarType(type);
    }
}
