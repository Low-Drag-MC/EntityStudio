package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSenseSettings;
import net.minecraft.nbt.CompoundTag;

/**
 * <b>An {@code es_sense} on disk</b> — a sense written as a graph (doc 50 §6, Unreal's {@code UAISense_Blueprint}):
 *
 * <pre>
 *   graph:    &lt;graph model NBT&gt;     (omitted when nobody has drawn one)
 *   settings: { notify: "ON_PERCEPTION_CHANGE", newPawns: 1, allPawns: 1 }     (omitted for the defaults)
 * </pre>
 *
 * <p>The graph nested under a key, as {@link CalculationCodec}'s, so the class defaults have somewhere to be.
 */
public final class SenseCodec {

    /** The resource type's name, which is also the folder and the file suffix. */
    public static final String TYPE = "es_sense";

    public static final String GRAPH = "graph";
    private static final String SETTINGS = "settings";

    private SenseCodec() {
    }

    public static CompoundTag write(CompoundTag graph, ScriptSenseSettings settings) {
        CompoundTag tag = new CompoundTag();
        if (graph != null && !graph.isEmpty()) {
            tag.put(GRAPH, graph);
        }
        if (!settings.equals(ScriptSenseSettings.NONE)) {
            CompoundTag defaults = new CompoundTag();
            defaults.putString("notify", settings.notifyType().name());
            defaults.putBoolean("newPawns", settings.wantsNewPawnNotification());
            defaults.putBoolean("allPawns", settings.autoRegistersAllPawnsAsSources());
            tag.put(SETTINGS, defaults);
        }
        return tag;
    }

    /** The graph inside a payload — the same nested instance every time, which is what a runner's cache compares. */
    public static CompoundTag graphOf(CompoundTag payload) {
        return payload.getCompound(GRAPH);
    }

    public static ScriptSenseSettings settingsOf(CompoundTag payload) {
        if (!payload.contains(SETTINGS)) {
            return ScriptSenseSettings.NONE;
        }
        CompoundTag defaults = payload.getCompound(SETTINGS);
        AISense.NotifyType notify;
        try {
            notify = AISense.NotifyType.valueOf(defaults.getString("notify"));
        } catch (IllegalArgumentException unknown) {
            notify = AISense.NotifyType.ON_EVERY_PERCEPTION;
        }
        return new ScriptSenseSettings(notify, defaults.getBoolean("newPawns"), defaults.getBoolean("allPawns"));
    }
}
