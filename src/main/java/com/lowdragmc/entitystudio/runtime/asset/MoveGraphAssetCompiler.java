package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.compile.MoveGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * A movement graph asset, compiled — how {@code ESAssetKinds.COMPILED_MOVE_GRAPH} is derived, once per asset instance
 * per side and shared by every body running it, as Unreal's {@code ULayeredMoveLogic} is one object behind every
 * activation.
 *
 * <p>It reads the {@code ir} segment, never the editor's node models, which is what lets a dedicated server run an
 * authored move at all; the same split an Animation Blueprint has (design doc 07 §7).
 *
 * <p>A compiled program holds indices into {@link MoveGraphContext}, whose layout grows when a movement block registers
 * (on class load, possibly long after the first compile). So the kind is
 * {@code invalidatedBy(MoveGraphContext::generation)}: a program kept across that would read whatever now lives at the
 * index it remembers.
 */
public final class MoveGraphAssetCompiler {

    private MoveGraphAssetCompiler() {}

    /** The compiled form of this asset, or null when it does not compile — said, with the reasons. */
    @Nullable
    public static CompiledMoveGraph compile(String ref, CompoundTag asset) {
        if (!(asset.get("ir") instanceof CompoundTag irTag)) {
            EntityStudio.LOGGER.warn(
                    "[es] the movement graph '{}' has no compiled segment — it was "
                            + "saved by an editor that could not translate it",
                    ref);
            return null;
        }
        CompileReport report = new CompileReport();
        CompiledMoveGraph graph =
                compile(ref, AnimGraphIRCodec.read(irTag), asset.getList("variables", Tag.TAG_COMPOUND), report);
        if (graph == null) {
            // logged with the reasons: a move that resolves to nothing is inert, and an inert move looks on
            // screen exactly like one that was never queued
            EntityStudio.LOGGER.warn("[es] the movement graph '{}' did not compile: {}", ref, report.errors());
        }
        return graph;
    }

    /**
     * Compiles the asset's two segments: its translated form and the variables it declares. Also how the editor checks
     * the graph it is drawing, so what the editor says is what the game will.
     *
     * @return the compiled graph, or null with the reasons in {@code report}
     */
    @Nullable
    public static CompiledMoveGraph compile(String ref, IRGraph ir, ListTag variables, CompileReport report) {
        List<String> names = new ArrayList<>();
        List<VarType> types = new ArrayList<>();
        List<Float> defaults = new ArrayList<>();
        int stateVariables = readVariables(variables, names, types, defaults);

        float[] flat = new float[defaults.size()];
        for (int i = 0; i < flat.length; i++) {
            flat[i] = defaults.get(i);
        }
        ParameterTable table = new ParameterTable(names.toArray(new String[0]), types.toArray(new VarType[0]), flat);
        return MoveGraphCompiler.compile(ref, ir, table, stateVariables, report);
    }

    /**
     * Reads the declared variables, parameters first.
     *
     * <p>Re-ordered here rather than trusted: the split is by index, so the two halves have to be contiguous however
     * the asset lists them. {@code MoveGraphDocument} keeps them that way, but a file can have been edited by anything.
     *
     * @return how many of them are state
     */
    private static int readVariables(ListTag declared, List<String> names, List<VarType> types, List<Float> defaults) {
        List<CompoundTag> parameters = new ArrayList<>();
        List<CompoundTag> state = new ArrayList<>();
        for (int i = 0; i < declared.size(); i++) {
            CompoundTag variable = declared.getCompound(i);
            (variable.getBoolean("state") ? state : parameters).add(variable);
        }
        for (CompoundTag variable : parameters) {
            read(variable, names, types, defaults);
        }
        int before = names.size();
        for (CompoundTag variable : state) {
            read(variable, names, types, defaults);
        }
        return names.size() - before;
    }

    private static void read(CompoundTag variable, List<String> names, List<VarType> types, List<Float> defaults) {
        VarType type = VarType.get(variable.getString("type"));
        if (type == null) {
            return; // a type this build does not have; the graph reading it names it as unknown
        }
        names.add(variable.getString("name"));
        types.add(type);
        ListTag values = variable.getList("defaults", Tag.TAG_FLOAT);
        for (int c = 0; c < type.width(); c++) {
            defaults.add(c < values.size() ? values.getFloat(c) : 0f);
        }
    }
}
