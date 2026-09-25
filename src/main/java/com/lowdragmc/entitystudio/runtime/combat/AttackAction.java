package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One more thing a hit does</b> — an action of a kind Java registered ({@link AttackActionTypes}),
 * on an attack's {@link AttackActions#more} list (doc 41 §14): a grab, a knock into the air, a
 * game's own bookkeeping. Run after the attack's effects and events, on the side with authority, for
 * every hit those run for ({@link AttackActions#runFor}).
 *
 * <p>Its settings are its {@code @Configurable} fields: the inspector draws them under the kind's name
 * and the file carries them, from one declaration — as a notify's are.
 *
 * <p>⚠️ Unreal has nothing to copy here: it has no attack actions at all (see {@link AttackActions}).
 * The list being open is the point of it being a list.
 */
public abstract class AttackAction implements IConfigurable, IPersistedSerializable {

    /** The kind — what the file stores and the add menu lists. */
    public abstract AttackActionTypes.Type<?> type();

    /** Does it, for {@code hit}. The same instance serves every hit of the attack: keep no state here. */
    public abstract void run(Hit hit);

    public CompoundTag save() {
        return serializeNBT(ESRegistries.lookup());
    }

    public void load(@Nullable CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            deserializeNBT(ESRegistries.lookup(), tag == null ? new CompoundTag() : tag);
        }
    }
}
