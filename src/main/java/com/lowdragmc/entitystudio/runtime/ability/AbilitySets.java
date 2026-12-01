package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Ability sets made in Java, named by id wherever an ability set file would be. A registered set is shared and must
 * not change; registering twice keeps the first.
 */
public final class AbilitySets {

    private static final AssetRegistry<AbilitySetDef> REGISTRY = AssetRegistry.of(ESAssetKinds.ABILITY_SET);

    private AbilitySets() {}

    /**
     * Registers a set under {@code id}, unless one already is: the first is kept and returned, a later one changes
     * nothing. The id is matched as written, case and all — unlike effects, Java abilities and attribute sets, whose
     * registries replace and lower-case.
     */
    public static AbilitySetDef register(String id, AbilitySetDef set) {
        return REGISTRY.register(id, set);
    }

    public static AbilitySetDef register(ResourceLocation id, AbilitySetDef set) {
        return REGISTRY.register(id, set);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    @Nullable
    public static AbilitySetDef get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
