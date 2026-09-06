package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;

/**
 * How a notify with {@code @Configurable} fields is saved and loaded: LDLib2's persisted-field
 * walk, the same one every {@code ESComponent} and input trigger uses — so the Details rows and
 * the file on disk come from one declaration.
 *
 * <p>Two base classes share this ({@link ConfiguredInstantNotify}, {@link ConfiguredStateNotify})
 * because a notify is either an instant or a state and Java has one superclass slot.
 *
 * <p>Deserialised under {@link InspectorRefresh#whileLoading()} for the same reason a component is:
 * a {@code @ConfigSetter} runs on this path as well as on the inspector's, and reading a value out
 * of a file is not somebody editing it.
 */
final class NotifyPersistence {

    private NotifyPersistence() {
    }

    static CompoundTag save(IPersistedSerializable notify) {
        return notify.serializeNBT(ESRegistries.lookup());
    }

    static void load(IPersistedSerializable notify, CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            notify.deserializeNBT(ESRegistries.lookup(), tag == null ? new CompoundTag() : tag);
        }
    }
}
