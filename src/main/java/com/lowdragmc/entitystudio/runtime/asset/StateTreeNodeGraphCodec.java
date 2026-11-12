package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeNodeGraphSettings;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;

/**
 * <b>An {@code es_state_tree_node} on disk</b> — a state tree task, condition, evaluator or consideration written as a graph
 * (doc 52 §4.1, Unreal's Blueprint StateTree nodes):
 *
 * <pre>
 *   graph:    &lt;graph model NBT&gt;     (omitted when nobody has drawn one)
 *   settings: {base: "TASK", …its class defaults' saved fields ({@link StateTreeNodeGraphSettings})}
 * </pre>
 *
 * <p>The graph nested under a key, as {@link SenseCodec}'s; the settings read once per payload — every node made of it asks
 * on each look.
 */
public final class StateTreeNodeGraphCodec {

    /** The resource type's name, which is also the folder and the file suffix. */
    public static final String TYPE = "es_state_tree_node";

    public static final String GRAPH = "graph";
    private static final String SETTINGS = "settings";

    /** The settings read from each payload: a payload never changes, a save makes a new one. */
    private static final Map<CompoundTag, StateTreeNodeGraphSettings> SETTINGS_OF =
            Collections.synchronizedMap(new WeakHashMap<>());

    private StateTreeNodeGraphCodec() {}

    public static CompoundTag write(CompoundTag graph, StateTreeNodeGraphSettings settings) {
        CompoundTag tag = new CompoundTag();
        if (graph != null && !graph.isEmpty()) {
            tag.put(GRAPH, graph);
        }
        tag.put(SETTINGS, PersistedParser.serializeNBT(settings, ESRegistries.lookup()));
        return tag;
    }

    /** The graph inside a payload — the same nested instance every time, which is what a runner's cache compares. */
    public static CompoundTag graphOf(CompoundTag payload) {
        return payload.getCompound(GRAPH);
    }

    /** ⚠️ Shared by every reader of the payload: nothing may change it — an editor reads its own ({@link #readSettings}). */
    public static StateTreeNodeGraphSettings settingsOf(CompoundTag payload) {
        return SETTINGS_OF.computeIfAbsent(payload, StateTreeNodeGraphCodec::readSettings);
    }

    /** The payload's settings read anew — an instance of the caller's own, to change. */
    public static StateTreeNodeGraphSettings readSettings(CompoundTag payload) {
        StateTreeNodeGraphSettings settings = new StateTreeNodeGraphSettings();
        try {
            PersistedParser.deserializeNBT(payload.getCompound(SETTINGS), settings, ESRegistries.lookup());
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "state-tree-node-settings-unreadable",
                    e,
                    "a state tree node graph's settings could not be read in full; what could not is left at its default");
        }
        return settings;
    }
}
