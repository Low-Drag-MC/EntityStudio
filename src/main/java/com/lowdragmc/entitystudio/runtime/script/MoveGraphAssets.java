package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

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

    private MoveGraphAssets() {}

    /**
     * The compiled move, from whichever side has the library.
     *
     * <p>The client first: while a script is being edited there is no server, and while one is
     * running the editor's library is the authored one.
     */
    @Nullable
    public static CompiledMoveGraph compiled(@Nullable String ref) {
        CompiledMoveGraph graph = ESAssets.client().get(ESAssetKinds.COMPILED_MOVE_GRAPH, ref);
        return graph != null ? graph : ESAssets.server().get(ESAssetKinds.COMPILED_MOVE_GRAPH, ref);
    }

    /** Whether the reference names a move this side can queue — a built-in, or a graph that compiles. */
    public static boolean resolves(@Nullable String ref) {
        return BuiltInMoveGraphs.get(ref) != null || compiled(ref) != null;
    }

    /**
     * The parameters a caller may fill in, as pins.
     *
     * <p>⚠️⚠️ Falls back to {@code mirror} — the packed copy a caller saved — when nothing can
     * resolve the reference. Without that a script opened before its library loaded, or on a
     * dedicated server, would define <b>no parameter pins</b>, and a pin that does not exist takes
     * its wire with it: the graph would come back quietly rewired. {@code CallCustomScriptEvent} carries
     * the same fallback for the same reason.
     *
     * @param mirror {@link EventParams#write packed} parameters, or empty
     */
    public static List<EventParams.Param> parameters(@Nullable String ref, String mirror) {
        // one of Unreal's shipped moves, in Java: its pins are its own, and it has no graph to compile
        BuiltInMoveGraphs.Entry builtIn = BuiltInMoveGraphs.get(ref);
        if (builtIn != null) {
            return builtIn.parameters();
        }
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
            params.add(new EventParams.Param(
                    parameter.name(), handleOf(parameter.type()), defaultOf(parameter, defaults)));
        }
        return params;
    }

    /**
     * What the author's declaration put in the slot, <b>as the type of the pin it is going on</b>.
     *
     * <p>⚠️⚠️⚠️ It has to agree with {@link #handleOf}, which is {@code EsTypeHandles.forVarType},
     * and the two do not agree by construction — this reads a width and that reads a <i>widget</i>.
     * A {@code BOOL} parameter is width 1 and gets a {@code BOOL} pin, so answering the raw float
     * for it would put a {@code Float} default on a checkbox. The toolkit takes a mismatched
     * default <b>quietly</b>, which is the kind of wrong that turns up much later as a pin that
     * will not edit.
     *
     * <p>Null for anything not covered, which is the safe direction: no default simply means the
     * pin starts at its type's zero, the behaviour before declared defaults existed at all.
     */
    @Nullable
    private static Object defaultOf(CompiledMoveGraph.Parameter parameter, float[] defaults) {
        int slot = parameter.slot();
        VarType type = parameter.type();
        int width = type.width();
        if (slot < 0 || width < 1 || slot + width > defaults.length || type.isReference()) {
            return null;
        }
        if (type.widget() == VarType.Widget.BOOLEAN) {
            return defaults[slot] != 0f;
        }
        return switch (width) {
            case 1 -> defaults[slot];
            case 2 -> new Vector2f(defaults[slot], defaults[slot + 1]);
            case 3 -> new Vector3f(defaults[slot], defaults[slot + 1], defaults[slot + 2]);
            case 4 -> new Vector4f(defaults[slot], defaults[slot + 1], defaults[slot + 2], defaults[slot + 3]);
            default -> null;
        };
    }

    /**
     * The pin type for a declared parameter.
     *
     * <p>⚠️ An INT parameter gets a FLOAT pin, because the machine underneath has only floats and a
     * pin that promised an integer would be promising something the move cannot keep.
     */
    private static TypeHandle handleOf(VarType type) {
        return EsTypeHandles.forVarType(type);
    }
}
