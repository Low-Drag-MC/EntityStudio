package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Every variable another Animation Blueprint declares, by name in declaration order — what a node naming that blueprint
 * lists and types its pin by ({@link EsEventNodes.GetMainVariable}). The variables of the Java updates it runs are among
 * them: the editor declares those on the blueprint.
 *
 * <p>Read off the variable list of the graph's IR, on whichever side has the asset, and cached by that tag's identity,
 * so a re-save is seen on the next ask. A blueprint made in Java has no IR and lists nothing.
 */
public final class BlueprintVariables {

    private record Parsed(WeakReference<CompoundTag> tag, Map<String, VarType> variables) {}

    private static final Map<String, Parsed> CACHE = new ConcurrentHashMap<>();

    private BlueprintVariables() {}

    /** Empty when the blueprint cannot be read on either side. */
    public static Map<String, VarType> declared(@Nullable String blueprintRef) {
        if (blueprintRef == null || blueprintRef.isEmpty()) {
            return Map.of();
        }
        CompoundTag tag = ESAssets.client().get(ESAssetKinds.BLUEPRINT_IR, blueprintRef);
        if (tag == null) {
            tag = ESAssets.server().get(ESAssetKinds.BLUEPRINT_IR, blueprintRef);
        }
        if (tag == null) {
            return Map.of();
        }
        Parsed cached = CACHE.get(blueprintRef);
        if (cached != null && cached.tag().get() == tag) {
            return cached.variables();
        }
        Map<String, VarType> variables = new LinkedHashMap<>();
        try {
            for (IRVariable variable : AnimGraphIRCodec.read(tag).variables()) {
                variables.put(variable.name(), variable.type());
            }
        } catch (RuntimeException e) {
            // a graph that does not decode lists nothing, as one that is not there
            variables.clear();
        }
        // not Map.copyOf, which loses the order the picker lists them in
        Map<String, VarType> read = variables.isEmpty() ? Map.of() : Collections.unmodifiableMap(variables);
        CACHE.put(blueprintRef, new Parsed(new WeakReference<>(tag), read));
        return read;
    }

    /** The named variable's type, or null when the blueprint does not declare it (or cannot be read). */
    @Nullable
    public static VarType typeOf(@Nullable String blueprintRef, @Nullable String name) {
        return name == null || name.isEmpty() ? null : declared(blueprintRef).get(name);
    }
}
