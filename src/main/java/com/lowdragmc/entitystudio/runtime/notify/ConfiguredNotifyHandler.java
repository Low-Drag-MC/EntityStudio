package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;

/**
 * A {@link NotifyHandler} whose settings are its {@code @Configurable} fields — the inspector rows
 * and the saved form from one declaration, the way every {@code ESComponent} and every input
 * trigger already works.
 *
 * <p>This is Unreal's {@code UAnimNotify} subclass with {@code UPROPERTY(EditAnywhere)} members:
 * the author picks the kind from a menu, the kind's fields appear beneath it, and the clip file
 * carries both. {@code core} cannot name LDLib2, so the {@link NotifyHandler} interface only asks
 * for {@link #save} and {@link #load}; this is the one implementation of those that a kind with
 * annotated fields needs, and a kind with a genuinely non-field shape may implement the interface
 * directly instead.
 *
 * <p>Deserialised under {@link InspectorRefresh#whileLoading()} for the same reason a component is:
 * a {@code @ConfigSetter} runs on this path as well as on the inspector's, and reading a value out
 * of a clip file is not somebody editing it.
 */
public abstract class ConfiguredNotifyHandler implements NotifyHandler, IConfigurable, IPersistedSerializable {

    @Override
    public CompoundTag save() {
        return serializeNBT(ESRegistries.lookup());
    }

    @Override
    public void load(CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            deserializeNBT(ESRegistries.lookup(), tag);
        }
    }

    @Override
    public String toString() {
        return type().id();
    }
}
