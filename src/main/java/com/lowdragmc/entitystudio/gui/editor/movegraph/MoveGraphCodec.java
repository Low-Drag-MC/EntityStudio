package com.lowdragmc.entitystudio.gui.editor.movegraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.lowdraglib2.Platform;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * <b>A movement graph on disk</b>: its settings, its variables, its graph, and the IR the runtime
 * actually loads.
 *
 * <p>The same split an Animation Blueprint's asset has, for the same reason (design doc 07 §7): the
 * editor reads and writes all of it, and the runtime reads only {@link #IR_TAG}. So a server that
 * never opens an editor never touches a node model, and a graph that fails to translate loses its
 * IR segment rather than its document — a reader must tolerate the segment being absent.
 */
public final class MoveGraphCodec {

    public static final String GRAPH_TAG = "graph";
    public static final String VARIABLES_TAG = "variables";
    public static final String IR_TAG = "ir";
    public static final String MIX_MODE_TAG = "mixMode";
    public static final String PRIORITY_TAG = "priority";
    public static final String DURATION_TAG = "duration";
    public static final String FINISH_TAG = "finish";
    public static final String MODES_TAG = "modes";

    private MoveGraphCodec() {
    }

    public static CompoundTag write(MoveGraphDocument document) {
        CompoundTag root = new CompoundTag();
        root.put(GRAPH_TAG, document.graph().graphModel.serializeNBT(Platform.getFrozenRegistry()));

        ListTag variables = new ListTag();
        for (MoveGraphDocument.Var variable : document.variables()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", variable.name());
            // ⚠️ The type's ID, not its ordinal: VarType is an open registry, so an ordinal would
            // move the day anything registers a type before this one — the same call the transition
            // Result node's blend mode makes about names.
            tag.putString("type", variable.type().id());
            tag.putBoolean("state", variable.state());
            ListTag defaults = new ListTag();
            for (float value : variable.defaults()) {
                defaults.add(net.minecraft.nbt.FloatTag.valueOf(value));
            }
            tag.put("defaults", defaults);
            variables.add(tag);
        }
        root.put(VARIABLES_TAG, variables);

        root.putString(MIX_MODE_TAG, document.mixMode().name());
        root.putInt(PRIORITY_TAG, document.priority());
        root.putFloat(DURATION_TAG, document.duration());
        root.put(FINISH_TAG, writeFinish(document.finish()));
        ListTag modes = new ListTag();
        for (String mode : document.modes()) {
            modes.add(net.minecraft.nbt.StringTag.valueOf(mode));
        }
        root.put(MODES_TAG, modes);

        // ⚠️ Refreshed on every save, like a blueprint's: the IR is a derived segment, and one left
        // over from a previous shape of the graph is worse than none — the runtime would go on
        // running the old move while the editor showed the new one.
        root.put(IR_TAG, com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec
                .write(document.toIR()));
        return root;
    }

    public static MoveGraphDocument read(CompoundTag tag) {
        MoveGraphDocument document = new MoveGraphDocument(false);
        if (tag.get(GRAPH_TAG) instanceof CompoundTag graphTag) {
            document.graph().graphModel.deserializeNBT(Platform.getFrozenRegistry(), graphTag);
        }
        // deserializeNBT clears and rebuilds the model, so the fixed Proposed Move has to be put
        // back — the same dance AnimGraph does for its Output Pose
        document.graph().restoreFixedNodesAfterDeserialize();

        ListTag variables = tag.getList(VARIABLES_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < variables.size(); i++) {
            CompoundTag variable = variables.getCompound(i);
            VarType type = VarType.get(variable.getString("type"));
            if (type == null) {
                // a type this build does not have: the variable is dropped rather than guessed at,
                // and the graph that reads it reports an unknown variable, which names it
                continue;
            }
            ListTag defaults = variable.getList("defaults", Tag.TAG_FLOAT);
            float[] values = new float[type.width()];
            for (int c = 0; c < values.length && c < defaults.size(); c++) {
                values[c] = defaults.getFloat(c);
            }
            document.declare(new MoveGraphDocument.Var(variable.getString("name"), type, values,
                    variable.getBoolean("state")));
        }

        document.mixMode(parseMixMode(tag.getString(MIX_MODE_TAG)));
        document.priority(tag.getInt(PRIORITY_TAG));
        document.duration(tag.getFloat(DURATION_TAG));
        readFinish(tag.getCompound(FINISH_TAG), document.finish());
        ListTag modes = tag.getList(MODES_TAG, Tag.TAG_STRING);
        for (int i = 0; i < modes.size(); i++) {
            document.mode(modes.getString(i));
        }
        return document;
    }

    /**
     * ⚠️ By name and tolerantly: an unknown mix mode degrades to the additive one rather than
     * throwing inside a load. {@code LayeredMove.readBase} makes the same call for the same reason —
     * "adds to the mode" is the answer that cannot break a body.
     */
    private static MoveMixMode parseMixMode(String name) {
        for (MoveMixMode mode : MoveMixMode.values()) {
            if (mode.name().equals(name)) {
                return mode;
            }
        }
        return MoveMixMode.ADDITIVE_VELOCITY;
    }

    private static CompoundTag writeFinish(FinishVelocity finish) {
        CompoundTag tag = new CompoundTag();
        tag.putString("mode", finish.mode.name());
        tag.putFloat("x", finish.velocity.x);
        tag.putFloat("y", finish.velocity.y);
        tag.putFloat("z", finish.velocity.z);
        tag.putFloat("clamp", finish.clamp);
        return tag;
    }

    private static void readFinish(CompoundTag tag, FinishVelocity into) {
        into.maintain();
        for (FinishVelocity.Mode mode : FinishVelocity.Mode.values()) {
            if (mode.name().equals(tag.getString("mode"))) {
                switch (mode) {
                    case MAINTAIN -> into.maintain();
                    case SET -> into.settleAt(tag.getFloat("x"), tag.getFloat("y"), tag.getFloat("z"));
                    case CLAMP -> into.clampTo(tag.getFloat("clamp"));
                }
                return;
            }
        }
    }
}
