package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CalculationDef;
import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An {@code es_calculation} on disk</b>:
 *
 * <pre>
 *   graph:    &lt;graph model NBT&gt;     (omitted when nobody has drawn one)
 *   settings: { capture: [...], requiresPassedInTags: 1, invalidScoped: [...], transient: [...] }
 * </pre>
 *
 * <p>The graph is nested under a key so the class defaults can sit beside it, as in {@link AbilityCodec}.
 */
public final class CalculationCodec {

    /** The resource type's name, which is also the folder and the file suffix. */
    public static final String TYPE = "es_calculation";

    public static final String GRAPH = "graph";
    private static final String SETTINGS = "settings";

    private CalculationCodec() {
    }

    public static CompoundTag write(CalculationDef calculation) {
        CompoundTag tag = new CompoundTag();
        if (calculation.hasGraph()) {
            tag.put(GRAPH, calculation.graph());
        }
        if (!calculation.settings().isEmpty()) {
            tag.put(SETTINGS, writeSettings(calculation.settings()));
        }
        return tag;
    }

    /** @param id the asset's own name — the reference an execution row names */
    public static CalculationDef read(String id, CompoundTag tag) {
        return new CalculationDef(id, graphOf(tag), readSettings(tag.getCompound(SETTINGS)));
    }

    /**
     * The graph inside a payload; empty for a calculation nobody has drawn. Public because
     * {@code CalculationExecution} needs the graph and nothing else.
     */
    public static CompoundTag graphOf(CompoundTag payload) {
        return payload.getCompound(GRAPH);
    }

    public static CompoundTag writeSettings(CalculationSettings settings) {
        CompoundTag tag = new CompoundTag();
        if (!settings.capture().isEmpty()) {
            tag.put("capture", writeCaptures(settings.capture()));
        }
        if (settings.requiresPassedInTags()) {
            tag.putBoolean("requiresPassedInTags", true);
        }
        if (!settings.invalidScopedModifiers().isEmpty()) {
            tag.put("invalidScoped", writeCaptures(settings.invalidScopedModifiers()));
        }
        if (!settings.transientNames().isEmpty()) {
            tag.put("transient", TagNbt.writeTags(settings.transientNames()));
        }
        return tag;
    }

    public static CalculationSettings readSettings(CompoundTag tag) {
        if (tag.isEmpty()) {
            return CalculationSettings.NONE;
        }
        return new CalculationSettings(
                readCaptures(tag.getList("capture", Tag.TAG_COMPOUND)),
                tag.getBoolean("requiresPassedInTags"),
                readCaptures(tag.getList("invalidScoped", Tag.TAG_COMPOUND)),
                TagNbt.readTags(tag, "transient"));
    }

    private static ListTag writeCaptures(List<AttributeCapture> captures) {
        ListTag list = new ListTag();
        for (AttributeCapture capture : captures) {
            if (!capture.isEmpty()) {
                list.add(EffectCodec.writeCapture(capture));
            }
        }
        return list;
    }

    private static List<AttributeCapture> readCaptures(ListTag list) {
        List<AttributeCapture> captures = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            AttributeCapture capture = EffectCodec.readCapture(list.getCompound(i));
            if (!capture.isEmpty()) {
                captures.add(capture);
            }
        }
        return captures;
    }
}
