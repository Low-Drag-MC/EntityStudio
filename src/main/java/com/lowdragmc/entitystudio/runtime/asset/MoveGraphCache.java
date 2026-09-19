package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.compile.MoveGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>A movement graph asset, compiled once and shared</b> — what both sides' resolvers answer with.
 *
 * <p>Unreal's {@code ULayeredMoveLogic} is one object behind every activation of it; this is that
 * object's cache. A resolver compiling per call would compile once per mover per tick, and a graph
 * is a compiler run over a node set — not something to do twenty times a second.
 *
 * <h2>⚠️ It reads the IR, never the document</h2>
 *
 * <p>The asset carries both: the editor's node models and the {@code ir} segment translated from
 * them. Only the second is read here, which is what lets a <b>dedicated server</b> run an authored
 * move at all — it has no editor, no toolkit graph models and no reason to have any. The same split
 * an Animation Blueprint already has (design doc 07 §7).
 *
 * <p>⚠️ Keyed by the asset tag's identity rather than by its reference. Re-saving an asset in the
 * editor produces a new tag, so a cache keyed by name would go on running the graph the author had
 * before the edit — which is the shape of "my change did nothing".
 */
public final class MoveGraphCache {

    private final Map<CompoundTag, CompiledMoveGraph> compiled = new ConcurrentHashMap<>();

    /**
     * Assets that did not compile.
     *
     * <p>⚠️⚠️ A second set, because {@code computeIfAbsent} <b>does not store a null result</b> —
     * so "said once per asset" was not true of the one case that says anything: a graph with an
     * authoring error was recompiled, and its whole error list re-logged, on <i>every</i> call.
     * {@code MoveGraphAssets.compiled} asks both the client and the server library, so a melee
     * script naming a broken graph printed two full error dumps per swing.
     */
    private final Set<CompoundTag> failed = ConcurrentHashMap.newKeySet();

    /**
     * The frame layout everything in {@link #compiled} was compiled against.
     *
     * <p>⚠️⚠️ A compiled program holds <b>indices</b> into {@code MoveGraphContext}, and that layout
     * grows when a movement block registers — which happens on class load, so it can happen long
     * after the first graph compiled. A program kept across that reads whatever now lives at the
     * index it remembers: not a crash, a graph quietly reading the wrong quantity.
     */
    private volatile int generation = MoveGraphContext.generation();

    /** The compiled form of this asset, or null when it does not compile — said once per asset. */
    @Nullable
    public CompiledMoveGraph get(String ref, @Nullable CompoundTag asset) {
        if (asset == null) {
            return null;
        }
        int current = MoveGraphContext.generation();
        if (current != generation) {
            // ⚠️ Said out loud: it invalidates every compilation, and after start-up it should
            // never happen — the same reasoning ESStateSchema.generation() gives for logging its own
            EntityStudio.LOGGER.info("[es] a movement block registered, so the frame layout grew — "
                    + "recompiling {} movement graph(s)", compiled.size());
            compiled.clear();
            failed.clear();
            generation = current;
        }
        if (failed.contains(asset)) {
            return null;   // already tried, already said so
        }
        CompiledMoveGraph graph = compiled.computeIfAbsent(asset, tag -> compile(ref, tag));
        if (graph == null) {
            failed.add(asset);
        }
        return graph;
    }

    public void clear() {
        compiled.clear();
        failed.clear();
    }

    @Nullable
    private static CompiledMoveGraph compile(String ref, CompoundTag asset) {
        if (!(asset.get("ir") instanceof CompoundTag irTag)) {
            EntityStudio.LOGGER.warn("[es] the movement graph '{}' has no compiled segment — it was "
                    + "saved by an editor that could not translate it", ref);
            return null;
        }
        IRGraph ir = AnimGraphIRCodec.read(irTag);
        List<String> names = new ArrayList<>();
        List<VarType> types = new ArrayList<>();
        List<Float> defaults = new ArrayList<>();
        int stateVariables = readVariables(asset, names, types, defaults);

        float[] flat = new float[defaults.size()];
        for (int i = 0; i < flat.length; i++) {
            flat[i] = defaults.get(i);
        }
        ParameterTable table = new ParameterTable(names.toArray(new String[0]),
                types.toArray(new VarType[0]), flat);

        CompileReport report = new CompileReport();
        CompiledMoveGraph graph = MoveGraphCompiler.compile(ref, ir, table, stateVariables, report);
        if (graph == null) {
            // ⚠️ Said, and said with the reasons: a move that resolves to nothing is inert, and an
            // inert move is indistinguishable on screen from one that was never queued.
            EntityStudio.LOGGER.warn("[es] the movement graph '{}' did not compile: {}", ref,
                    report.errors());
        }
        return graph;
    }

    /**
     * Reads the declared variables, parameters first.
     *
     * <p>⚠️ Re-ordered here rather than trusted: the split is by index, so the two halves have to be
     * contiguous however the asset happens to list them. {@code MoveGraphDocument} keeps them that
     * way, but an asset is a file and a file can have been edited by anything.
     *
     * @return how many of them are state
     */
    private static int readVariables(CompoundTag asset, List<String> names, List<VarType> types,
                                     List<Float> defaults) {
        ListTag declared = asset.getList("variables", Tag.TAG_COMPOUND);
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

    private static void read(CompoundTag variable, List<String> names, List<VarType> types,
                             List<Float> defaults) {
        VarType type = VarType.get(variable.getString("type"));
        if (type == null) {
            return;   // a type this build does not have; the graph reading it names it as unknown
        }
        names.add(variable.getString("name"));
        types.add(type);
        ListTag values = variable.getList("defaults", Tag.TAG_FLOAT);
        for (int c = 0; c < type.width(); c++) {
            defaults.add(c < values.size() ? values.getFloat(c) : 0f);
        }
    }

}
