package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.compile.MoveGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    /** The compiled form of this asset, or null when it does not compile — said once per asset. */
    @Nullable
    public CompiledMoveGraph get(String ref, @Nullable CompoundTag asset) {
        if (asset == null) {
            return null;
        }
        return compiled.computeIfAbsent(asset, tag -> compile(ref, tag));
    }

    public void clear() {
        compiled.clear();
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
        CompiledMoveGraph graph = MoveGraphCompiler.compile(ref, ir, table, stateVariables,
                settings(asset), report);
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

    private static MoveGraphCompiler.Settings settings(CompoundTag asset) {
        MoveMixMode mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        for (MoveMixMode candidate : MoveMixMode.values()) {
            if (candidate.name().equals(asset.getString("mixMode"))) {
                mixMode = candidate;
                break;
            }
        }
        FinishVelocity finish = new FinishVelocity();
        CompoundTag finishTag = asset.getCompound("finish");
        if (FinishVelocity.Mode.SET.name().equals(finishTag.getString("mode"))) {
            finish.settleAt(finishTag.getFloat("x"), finishTag.getFloat("y"), finishTag.getFloat("z"));
        } else if (FinishVelocity.Mode.CLAMP.name().equals(finishTag.getString("mode"))) {
            finish.clampTo(finishTag.getFloat("clamp"));
        }
        ListTag modesTag = asset.getList("modes", Tag.TAG_STRING);
        String[] modes = new String[modesTag.size()];
        for (int i = 0; i < modes.length; i++) {
            modes[i] = modesTag.getString(i);
        }
        return new MoveGraphCompiler.Settings(mixMode, asset.getInt("priority"),
                asset.getFloat("duration"), finish, modes);
    }
}
