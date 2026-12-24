package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * The assets a saved script graph names on its pins, read off the tag without loading the graph: every constant is
 * saved as {@code {type, value, defaultValue}}, an asset pin's type being {@code ES_ASSET_<KIND>}
 * ({@code EsAssetTypeHandles}) and an effect pin's {@code ES_FX_ASSET}. And the cues its tag pins name, which are found
 * by tag alone.
 *
 * <p>Walks the whole tag, so subgraphs, local functions and variables' defaults are covered. A wired pin keeps the
 * constant it had, so a little more than will run may be loaded; a reference worked out at run time is not seen.
 */
final class GraphConstants {

    private static final String ASSET_PREFIX = "ES_ASSET_";
    private static final String FX = "ES_FX_ASSET";
    private static final String TAG = "ES_GAMEPLAY_TAG";

    private GraphConstants() {}

    static void walk(Tag tag, PreloadContext context) {
        walk(tag, kinds(), context, 0);
    }

    private static void walk(Tag tag, Map<String, ESAssetKind<?>> kinds, PreloadContext context, int depth) {
        if (depth > 64) {
            return;
        }
        if (tag instanceof CompoundTag compound) {
            String type = compound.getString("type");
            if (!type.isEmpty()
                    && (compound.contains("value", Tag.TAG_STRING)
                            || compound.contains("defaultValue", Tag.TAG_STRING))) {
                named(type, compound.getString("value"), kinds, context);
                named(type, compound.getString("defaultValue"), kinds, context);
            }
            for (String key : compound.getAllKeys()) {
                Tag child = compound.get(key);
                if (child instanceof CompoundTag || child instanceof ListTag) {
                    walk(child, kinds, context, depth + 1);
                }
            }
        } else if (tag instanceof ListTag list) {
            for (Tag child : list) {
                if (child instanceof CompoundTag || child instanceof ListTag) {
                    walk(child, kinds, context, depth + 1);
                }
            }
        }
    }

    private static void named(String type, String value, Map<String, ESAssetKind<?>> kinds, PreloadContext context) {
        if (value.isEmpty()) {
            return;
        }
        if (FX.equals(type)) {
            context.fx(value);
        } else if (TAG.equals(type)) {
            // whether it is a cue's is whether anything answers it
            context.cue(GameplayTag.tryOf(value));
        } else if (type.startsWith(ASSET_PREFIX)) {
            ESAssetKind<?> kind = kinds.get(type);
            if (kind != null) {
                context.asset(kind, value);
            }
        }
    }

    /** Pin type id → kind, as {@code EsAssetTypeHandles} spells them; asked afresh, as add-ons register kinds late. */
    private static Map<String, ESAssetKind<?>> kinds() {
        Map<String, ESAssetKind<?>> kinds = new HashMap<>();
        for (ESAssetKind<?> kind : ESAssetKinds.all()) {
            kinds.put(ASSET_PREFIX + kind.id().toUpperCase(Locale.ROOT), kind);
        }
        kinds.put(ASSET_PREFIX + ESAssetKinds.PREFAB.id().toUpperCase(Locale.ROOT), ESAssetKinds.PREFAB);
        return kinds;
    }
}
